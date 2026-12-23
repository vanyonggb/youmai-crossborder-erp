package com.youmai.erp.fms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.redis.RedisDistributedLock;
import com.youmai.erp.fms.entity.FmsCurrencyRate;
import com.youmai.erp.fms.entity.FmsFeeDetail;
import com.youmai.erp.fms.entity.FmsOrderProfit;
import com.youmai.erp.fms.mapper.FmsCurrencyRateMapper;
import com.youmai.erp.fms.mapper.FmsFeeDetailMapper;
import com.youmai.erp.fms.mapper.FmsOrderProfitMapper;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.oms.entity.OmsOrderItem;
import com.youmai.erp.oms.entity.OmsOrderMain;
import com.youmai.erp.oms.mapper.OmsOrderMainMapper;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * 轻量级跨境财务对账与单笔毛利核算服务：
 * - 每日拉取平台佣金与海外仓运费账单
 * - (order_no, fee_type) 联合唯一索引 + Redis 分布式锁严防超时重试重复入账
 * - 全链路 BigDecimal 精准核算毛利与毛利率，异常标红 DIFF_RED
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinanceReconcileService {

    private final FmsCurrencyRateMapper rateMapper;
    private final FmsFeeDetailMapper feeDetailMapper;
    private final FmsOrderProfitMapper profitMapper;
    private final OmsOrderMainMapper orderMainMapper;
    private final OrderFulfillmentService orderService;
    private final ProductCacheService productCacheService;
    private final CrossBorderSandboxService sandboxService;
    private final RedisDistributedLock distributedLock;

    @XxlJob("dailyFinanceReconcileJob")
    public Map<String, Object> reconcileShippedOrders(boolean simulateAbnormalFreight) {
        Long tenantId = AuthContextHolder.getTenantId();
        List<OmsOrderMain> shipped = orderMainMapper.selectList(
                new LambdaQueryWrapper<OmsOrderMain>()
                        .eq(OmsOrderMain::getTenantId, tenantId)
                        .in(OmsOrderMain::getOrderStatus, List.of("SHIPPED", "COMPLETED"))
        );

        int newlyInsertedFees = 0;
        int duplicateBlockedFees = 0;
        int profitUpdated = 0;

        for (OmsOrderMain order : shipped) {
            Map<String, Integer> stats = reconcileSingleOrder(order, simulateAbnormalFreight);
            newlyInsertedFees += stats.get("inserted");
            duplicateBlockedFees += stats.get("duplicates");
            profitUpdated++;
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("ordersChecked", shipped.size());
        summary.put("newlyInsertedFees", newlyInsertedFees);
        summary.put("duplicateBlockedFees", duplicateBlockedFees);
        summary.put("profitUpdated", profitUpdated);
        return summary;
    }

    public Map<String, Integer> reconcileSingleOrder(OmsOrderMain order, boolean simulateAbnormalFreight) {
        String lockKey = "erp:lock:fms:recon:" + order.getOrderNo();
        return distributedLock.executeWithLock(lockKey, 2000, 8000, () -> {
            List<CrossBorderSandboxService.MockBillItem> bills = sandboxService.pullDailyBillsForOrder(
                    order.getOrderNo(), order.getPlatform(), order.getCurrency(), order.getTotalAmount(), simulateAbnormalFreight);

            int inserted = 0;
            int duplicates = 0;
            for (CrossBorderSandboxService.MockBillItem bill : bills) {
                BigDecimal rate = getExchangeRateToCny(bill.getCurrency());
                BigDecimal cnyAmt = bill.getAmount().multiply(rate).setScale(2, RoundingMode.HALF_UP);
                // 幂等入库：(order_no, fee_type) 唯一索引 + 查重双保险
                FmsFeeDetail existing = feeDetailMapper.selectOne(
                        new LambdaQueryWrapper<FmsFeeDetail>()
                                .eq(FmsFeeDetail::getOrderNo, bill.getOrderNo())
                                .eq(FmsFeeDetail::getFeeType, bill.getFeeType())
                );
                if (existing != null) {
                    duplicates++;
                    continue;
                }
                try {
                    feeDetailMapper.insert(FmsFeeDetail.builder()
                            .tenantId(order.getTenantId())
                            .orderNo(bill.getOrderNo())
                            .shopId(order.getShopId())
                            .feeType(bill.getFeeType())
                            .origCurrency(bill.getCurrency())
                            .origAmount(bill.getAmount())
                            .exchangeRate(rate)
                            .cnyAmount(cnyAmt)
                            .billDate(LocalDate.now())
                            .sourceRefNo(bill.getRefNo())
                            .build());
                    inserted++;
                } catch (DuplicateKeyException dup) {
                    duplicates++;
                }
            }

            recalculateOrderProfit(order);
            return Map.of("inserted", inserted, "duplicates", duplicates);
        });
    }

    public FmsOrderProfit recalculateOrderProfit(OmsOrderMain order) {
        List<FmsFeeDetail> fees = feeDetailMapper.selectList(
                new LambdaQueryWrapper<FmsFeeDetail>().eq(FmsFeeDetail::getOrderNo, order.getOrderNo())
        );

        BigDecimal revenue = BigDecimal.ZERO;
        BigDecimal platformFee = BigDecimal.ZERO;
        BigDecimal wmsFee = BigDecimal.ZERO;
        for (FmsFeeDetail f : fees) {
            switch (f.getFeeType()) {
                case "PAYOUT", "REFUND" -> revenue = revenue.add(f.getCnyAmount());
                case "COMMISSION", "PAYMENT_FEE" -> platformFee = platformFee.add(f.getCnyAmount());
                case "WMS_OP", "WMS_FREIGHT" -> wmsFee = wmsFee.add(f.getCnyAmount());
                default -> {}
            }
        }

        BigDecimal purchaseCost = BigDecimal.ZERO;
        for (OmsOrderItem it : orderService.listOrderItems(order.getOrderNo())) {
            MdmProductSku sku = productCacheService.getSkuByCode(order.getTenantId(), it.getSkuCode());
            if (sku != null) {
                purchaseCost = purchaseCost.add(sku.getPurchaseCostCny().multiply(BigDecimal.valueOf(it.getQty())));
            }
        }

        BigDecimal grossProfit = revenue.subtract(purchaseCost).subtract(platformFee).subtract(wmsFee)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal profitRate = revenue.compareTo(BigDecimal.ZERO) > 0
                ? grossProfit.multiply(BigDecimal.valueOf(100)).divide(revenue, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        String status = "NORMAL";
        String remark = "对账一致";
        if (grossProfit.compareTo(BigDecimal.ZERO) < 0) {
            status = "DIFF_RED";
            remark = "负毛利预警(" + grossProfit + " CNY)，请核查运费与定价";
        } else if (profitRate.compareTo(new BigDecimal("15.00")) < 0) {
            status = "DIFF_RED";
            remark = "毛利率偏低(" + profitRate + "% < 15%)或海外仓运费异常，待财务人工复核";
        }

        FmsOrderProfit existing = profitMapper.selectOne(
                new LambdaQueryWrapper<FmsOrderProfit>().eq(FmsOrderProfit::getOrderNo, order.getOrderNo())
        );
        if (existing == null) {
            FmsOrderProfit p = FmsOrderProfit.builder()
                    .tenantId(order.getTenantId())
                    .orderNo(order.getOrderNo())
                    .shopId(order.getShopId())
                    .platform(order.getPlatform())
                    .revenueCny(revenue)
                    .purchaseCostCny(purchaseCost)
                    .platformFeeCny(platformFee)
                    .wmsFeeCny(wmsFee)
                    .grossProfitCny(grossProfit)
                    .profitRate(profitRate)
                    .reconcileStatus(status)
                    .diffRemark(remark)
                    .build();
            profitMapper.insert(p);
            return p;
        } else {
            existing.setRevenueCny(revenue);
            existing.setPurchaseCostCny(purchaseCost);
            existing.setPlatformFeeCny(platformFee);
            existing.setWmsFeeCny(wmsFee);
            existing.setGrossProfitCny(grossProfit);
            existing.setProfitRate(profitRate);
            existing.setReconcileStatus(status);
            existing.setDiffRemark(remark);
            profitMapper.updateById(existing);
            return existing;
        }
    }

    public List<FmsOrderProfit> listAuthorizedProfits(Long shopId, String reconcileStatus) {
        UserContext ctx = AuthContextHolder.get();
        LambdaQueryWrapper<FmsOrderProfit> qw = new LambdaQueryWrapper<FmsOrderProfit>()
                .eq(FmsOrderProfit::getTenantId, ctx.getTenantId())
                .orderByDesc(FmsOrderProfit::getUpdateTime);
        if (!ctx.isAllShops()) {
            if (ctx.getAuthorizedShopIds().isEmpty()) return Collections.emptyList();
            qw.in(FmsOrderProfit::getShopId, ctx.getAuthorizedShopIds());
        }
        if (shopId != null) {
            ctx.requireShopPermission(shopId);
            qw.eq(FmsOrderProfit::getShopId, shopId);
        }
        if (reconcileStatus != null && !reconcileStatus.isBlank() && !"ALL".equalsIgnoreCase(reconcileStatus)) {
            qw.eq(FmsOrderProfit::getReconcileStatus, reconcileStatus);
        }
        return profitMapper.selectList(qw);
    }

    public List<FmsFeeDetail> listFeesByOrder(String orderNo) {
        return feeDetailMapper.selectList(
                new LambdaQueryWrapper<FmsFeeDetail>().eq(FmsFeeDetail::getOrderNo, orderNo)
        );
    }

    public BigDecimal getExchangeRateToCny(String currency) {
        FmsCurrencyRate r = rateMapper.selectById(currency.toUpperCase());
        return r != null ? r.getRateToCny() : BigDecimal.ONE;
    }

    /**
     * 售后 RMA 退款红冲入账（写入负向 REFUND 费用并重算订单真实净毛利，幂等防重复红冲）
     */
    public FmsOrderProfit recordRmaRefundRedInk(OmsOrderMain order, String rmaNo, String currency, BigDecimal origRefundAmount) {
        BigDecimal rate = getExchangeRateToCny(currency);
        BigDecimal negOrig = origRefundAmount.abs().negate();
        BigDecimal negCny = negOrig.multiply(rate).setScale(2, RoundingMode.HALF_UP);

        FmsFeeDetail existing = feeDetailMapper.selectOne(
                new LambdaQueryWrapper<FmsFeeDetail>()
                        .eq(FmsFeeDetail::getOrderNo, order.getOrderNo())
                        .eq(FmsFeeDetail::getFeeType, "REFUND")
        );
        if (existing == null) {
            try {
                feeDetailMapper.insert(FmsFeeDetail.builder()
                        .tenantId(order.getTenantId())
                        .orderNo(order.getOrderNo())
                        .shopId(order.getShopId())
                        .feeType("REFUND")
                        .origCurrency(currency.toUpperCase())
                        .origAmount(negOrig)
                        .exchangeRate(rate)
                        .cnyAmount(negCny)
                        .billDate(LocalDate.now())
                        .sourceRefNo("RMA-" + rmaNo)
                        .build());
            } catch (DuplicateKeyException ignored) {}
        }
        return recalculateOrderProfit(order);
    }
}
