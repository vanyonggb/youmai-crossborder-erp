package com.youmai.erp.fms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.youmai.erp.common.audit.AuditAction;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.fms.entity.FmsOrderProfit;
import com.youmai.erp.inventory.entity.InvWarehouse;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.oms.entity.OmsOrderItem;
import com.youmai.erp.oms.entity.OmsOrderMain;
import com.youmai.erp.oms.entity.OmsRmaOrder;
import com.youmai.erp.oms.mapper.OmsRmaOrderMapper;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import com.youmai.erp.oms.statemachine.OrderEventEnum;
import com.youmai.erp.oms.statemachine.OrderStatusEnum;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 跨境售后退货与海外仓质检中心（RMA）：
 * 1) 闭环 COLA 状态机 SHIPPED -> AFTER_SALE 节点 + Amazon 48h 倒计时预警
 * 2) 海外仓质检判定：良品(GOOD)原子回增海外仓可用库存与 Redis；残次品(DEFECTIVE)记残次仓不回流可售
 * 3) 退款审批联动财务红冲(REFUND)，自动重算订单真实净毛利
 */
@Service
@RequiredArgsConstructor
public class AfterSalesRmaService {

    private final OmsRmaOrderMapper rmaMapper;
    private final OrderFulfillmentService orderService;
    private final OverseasStockService stockService;
    private final FinanceReconcileService financeService;

    public List<OmsRmaOrder> listAuthorizedRmas(String status) {
        UserContext ctx = AuthContextHolder.get();
        LambdaQueryWrapper<OmsRmaOrder> qw = new LambdaQueryWrapper<OmsRmaOrder>()
                .eq(OmsRmaOrder::getTenantId, ctx.getTenantId())
                .orderByDesc(OmsRmaOrder::getId);
        if (!ctx.isAllShops()) {
            if (ctx.getAuthorizedShopIds().isEmpty()) return Collections.emptyList();
            qw.in(OmsRmaOrder::getShopId, ctx.getAuthorizedShopIds());
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            qw.eq(OmsRmaOrder::getRmaStatus, status.toUpperCase());
        }
        return rmaMapper.selectList(qw);
    }

    @Transactional(rollbackFor = Exception.class)
    @AuditAction(module = "RMA", action = "CREATE_RMA", detail = "发起跨境售后退货RMA申请")
    public OmsRmaOrder createRma(String orderNo, String rmaType, String reason, BigDecimal refundOrigAmount) {
        OmsOrderMain order = orderService.getOrderByNo(orderNo);
        AuthContextHolder.get().requireShopPermission(order.getShopId());
        if (!List.of("SHIPPED", "COMPLETED", "AFTER_SALE").contains(order.getOrderStatus())) {
            throw new BizException(400, "仅已发货/已完成订单可发起售后退货，当前状态: " + order.getOrderStatus());
        }
        List<OmsOrderItem> items = orderService.listOrderItems(order.getOrderNo());
        if (items.isEmpty()) throw new BizException(404, "订单无商品明细");
        OmsOrderItem first = items.get(0);

        // 若订单仍在 SHIPPED 状态，通过 COLA 状态机正式推进至 AFTER_SALE
        if (OrderStatusEnum.SHIPPED.name().equals(order.getOrderStatus())) {
            orderService.fireOrderEvent(order.getOrderNo(), OrderEventEnum.OPEN_AFTER_SALE,
                    null, null, "发起跨境售后 RMA：" + reason);
        }

        BigDecimal origAmt = (refundOrigAmount != null && refundOrigAmount.compareTo(BigDecimal.ZERO) > 0)
                ? refundOrigAmount : first.getUnitPrice();
        BigDecimal rate = financeService.getExchangeRateToCny(order.getCurrency());
        BigDecimal cnyAmt = origAmt.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        String rmaNo = "RMA" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%02d", new Random().nextInt(100));

        OmsRmaOrder rma = OmsRmaOrder.builder()
                .tenantId(order.getTenantId())
                .rmaNo(rmaNo)
                .orderNo(order.getOrderNo())
                .shopId(order.getShopId())
                .platform(order.getPlatform())
                .warehouseId(order.getWarehouseId() != null ? order.getWarehouseId() : 301L)
                .skuId(first.getSkuId())
                .skuCode(first.getSkuCode())
                .qty(1)
                .rmaType(rmaType == null || rmaType.isBlank() ? "RETURN_REFUND" : rmaType.toUpperCase())
                .reason(reason == null || reason.isBlank() ? "买家退货申请" : reason)
                .rmaStatus("REFUND_ONLY".equalsIgnoreCase(rmaType) ? "PENDING" : "RETURNING")
                .qcResult("WAIT_QC")
                .refundCurrency(order.getCurrency())
                .refundOrigAmount(origAmt)
                .refundCnyAmount(cnyAmt)
                .financeSynced(0)
                // Amazon 48小时未处理自动退款红线倒计时
                .deadlineUtc(LocalDateTime.now(ZoneOffset.UTC).plusHours("AMAZON".equalsIgnoreCase(order.getPlatform()) ? 48 : 72))
                .operator(AuthContextHolder.get().getUsername())
                .build();
        rmaMapper.insert(rma);
        return rma;
    }

    /**
     * 海外仓收货质检回调：GOOD 良品原子回增海外仓可用库存并刷新 Redis；DEFECTIVE 残次品入残次仓不计入可售
     */
    @Transactional(rollbackFor = Exception.class)
    @AuditAction(module = "RMA", action = "WMS_QC_INSPECT", detail = "海外仓退货质检判定良品/残次")
    public OmsRmaOrder inspectWarehouseReturn(Long rmaId, String qcResult) {
        OmsRmaOrder rma = rmaMapper.selectById(rmaId);
        if (rma == null) throw new BizException(404, "售后单不存在");
        AuthContextHolder.get().requireShopPermission(rma.getShopId());
        if (!"WAIT_QC".equals(rma.getQcResult())) {
            throw new BizException(409, "该售后单已完成海外仓质检，禁止重复入库: " + rma.getQcResult());
        }

        String normQc = "GOOD".equalsIgnoreCase(qcResult) ? "GOOD" : "DEFECTIVE";
        InvWarehouse wh = stockService.getWarehouseById(rma.getWarehouseId());
        String whCode = wh != null ? wh.getWarehouseCode() : "US_WEST";

        if ("GOOD".equals(normQc)) {
            stockService.receiveInboundOrRestock(
                    rma.getTenantId(), rma.getRmaNo(), rma.getWarehouseId(), whCode,
                    rma.getSkuId(), rma.getSkuCode(), rma.getQty(),
                    "RMA_RESTOCK", false,
                    "海外仓退货质检判定【良品】，自动重新上架并刷新Redis可用库存"
            );
            rma.setRmaStatus("QC_GOOD_RESTOCKED");
        } else {
            stockService.recordDefectiveReturn(
                    rma.getTenantId(), rma.getRmaNo(), rma.getWarehouseId(),
                    rma.getSkuId(), rma.getSkuCode(), rma.getQty(),
                    "海外仓退货质检判定【残次品】，转残次隔离仓报废，不回流可售"
            );
            rma.setRmaStatus("QC_DEFECTIVE_SCRAPPED");
        }
        rma.setQcResult(normQc);
        rmaMapper.updateById(rma);
        return rma;
    }

    /**
     * 审批退款并执行财务红冲重算订单真实净毛利
     */
    @Transactional(rollbackFor = Exception.class)
    @AuditAction(module = "RMA", action = "APPROVE_REFUND_RED_INK", detail = "售后退款审批并触发财务红冲重算毛利")
    public Map<String, Object> approveRefundAndSyncFinance(Long rmaId) {
        OmsRmaOrder rma = rmaMapper.selectById(rmaId);
        if (rma == null) throw new BizException(404, "售后单不存在");
        AuthContextHolder.get().requireShopPermission(rma.getShopId());
        if (rma.getFinanceSynced() != null && rma.getFinanceSynced() == 1) {
            throw new BizException(409, "该售后单已完成退款财务红冲，禁止重复退款");
        }

        OmsOrderMain order = orderService.getOrderByNo(rma.getOrderNo());
        FmsOrderProfit updatedProfit = financeService.recordRmaRefundRedInk(
                order, rma.getRmaNo(), rma.getRefundCurrency(), rma.getRefundOrigAmount());

        rma.setRmaStatus("REFUNDED");
        rma.setFinanceSynced(1);
        rmaMapper.updateById(rma);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rma", rma);
        out.put("updatedProfit", updatedProfit);
        return out;
    }
}
