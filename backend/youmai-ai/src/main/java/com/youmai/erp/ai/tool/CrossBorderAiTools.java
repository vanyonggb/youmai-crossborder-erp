package com.youmai.erp.ai.tool;

import com.youmai.erp.ai.entity.AiToolCallLog;
import com.youmai.erp.ai.mapper.AiToolCallLogMapper;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.sentinel.SentinelRateGuard;
import com.youmai.erp.fms.entity.FmsOrderProfit;
import com.youmai.erp.fms.service.FinanceReconcileService;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.oms.entity.OmsOrderMain;
import com.youmai.erp.oms.entity.OmsShipmentInfo;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import com.youmai.erp.scm.service.ReplenishmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.Supplier;

/**
 * Spring AI 只读业务工具集（Tool Calling）：
 * - 严格只读白名单（禁止 AI 直接改库存、推单或动账）
 * - 执行前强制执行店铺归属鉴权（防越权查他人店铺订单与毛利）
 * - Sentinel 限流熔断保护 + 全链路审计入库 ai_tool_call_log
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CrossBorderAiTools {

    private final OrderFulfillmentService orderService;
    private final OverseasStockService stockService;
    private final FinanceReconcileService financeService;
    private final ReplenishmentService replenishmentService;
    private final SentinelRateGuard sentinelRateGuard;
    private final AiToolCallLogMapper auditLogMapper;

    @Tool(description = "只读查询指定跨境订单号（ERP单号如YM202612200001或平台单号）的履约状态、分配海外仓和尾程物流运单号")
    public String queryCrossBorderOrder(
            @ToolParam(description = "ERP订单号或外部平台单号") String orderNo) {
        return runAuditedTool("queryCrossBorderOrder", "orderNo=" + mask(orderNo), () -> {
            OmsOrderMain order = orderService.getOrderByNo(orderNo.trim());
            AuthContextHolder.get().requireShopPermission(order.getShopId());
            OmsShipmentInfo ship = orderService.getShipmentByOrderNo(order.getOrderNo());
            StringBuilder sb = new StringBuilder();
            sb.append("订单 ").append(order.getOrderNo())
              .append("（平台:").append(order.getPlatform()).append("-").append(order.getSite())
              .append("，平台单号:").append(order.getPlatformOrderId())
              .append("，店铺ID:").append(order.getShopId()).append("）\n")
              .append("- 当前状态：").append(order.getOrderStatus())
              .append("，订单金额：").append(order.getTotalAmount()).append(" ").append(order.getCurrency())
              .append("，目的国：").append(order.getCountryCode()).append("\n");
            if (order.getHoldReason() != null && !order.getHoldReason().isBlank()) {
                sb.append("- 审单挂起原因：").append(order.getHoldReason()).append("\n");
            }
            if (ship != null) {
                sb.append("- 物流运单：承运商 ").append(ship.getCarrierCode())
                  .append("，运单号 ").append(ship.getTrackingNo())
                  .append("，派送状态 ").append(ship.getDeliverStatus())
                  .append("，平台回传 ").append(ship.getPlatformCallbackStatus());
            } else {
                sb.append("- 物流运单：尚未出库生成尾程运单号");
            }
            return sb.toString();
        });
    }

    @Tool(description = "只读查询指定跨境SKU编码在各海外仓的实物镜像、预占库存和可用库存数量")
    public String queryOverseasStock(
            @ToolParam(description = "SKU编码，如SKU-A01；留空返回全部") String skuCode,
            @ToolParam(description = "海外仓编码，如US_WEST或SEA_SG；留空返回全部") String warehouseCode) {
        return runAuditedTool("queryOverseasStock", "sku=" + skuCode + ",wh=" + warehouseCode, () -> {
            List<InvOverseasStock> rows = stockService.listStocks(skuCode, warehouseCode);
            if (rows.isEmpty()) {
                return "未查询到匹配的海外仓库存记录（sku=" + skuCode + ", warehouse=" + warehouseCode + "）。";
            }
            StringBuilder sb = new StringBuilder("海外仓实时库存镜像如下：\n");
            for (InvOverseasStock r : rows) {
                sb.append(String.format("- [%s] %s：实物镜像 %d 件 | 预占 %d 件 | 可用 %d 件（最近对账差异 %d）\n",
                        r.getWarehouseCode(), r.getSkuCode(), r.getPhysicalStock(),
                        r.getLockedStock(), r.getAvailableStock(), r.getReconcileDiff()));
            }
            return sb.toString();
        });
    }

    @Tool(description = "只读查询指定店铺（或当前账号全部授权店铺）的近期跨境回款额、平台佣金、海外仓运费与毛利汇总")
    public String queryShopProfitSummary(
            @ToolParam(description = "店铺ID，如101(Amazon US)、102(TikTok US)、103(Shopee SG)；传null查全部已授权店铺") Long shopId) {
        return runAuditedTool("queryShopProfitSummary", "shopId=" + shopId, () -> {
            List<FmsOrderProfit> profits = financeService.listAuthorizedProfits(shopId, "ALL");
            if (profits.isEmpty()) {
                return "当前授权范围内暂无已结算毛利单据。";
            }
            BigDecimal rev = BigDecimal.ZERO, cost = BigDecimal.ZERO, platFee = BigDecimal.ZERO, wmsFee = BigDecimal.ZERO, gp = BigDecimal.ZERO;
            long diffCount = 0;
            for (FmsOrderProfit p : profits) {
                rev = rev.add(p.getRevenueCny());
                cost = cost.add(p.getPurchaseCostCny());
                platFee = platFee.add(p.getPlatformFeeCny());
                wmsFee = wmsFee.add(p.getWmsFeeCny());
                gp = gp.add(p.getGrossProfitCny());
                if ("DIFF_RED".equals(p.getReconcileStatus())) diffCount++;
            }
            return String.format("授权范围内共核算 %d 笔已结算订单：\n- 总回款：%.2f CNY\n- 采购成本：%.2f CNY | 平台佣金：%.2f CNY | 海外仓运费：%.2f CNY\n- 合计净毛利：%.2f CNY（异常差异标红单：%d 笔）",
                    profits.size(), rev, cost, platFee, wmsFee, gp, diffCount);
        });
    }

    @Tool(description = "只读查询当前账号授权店铺中财务对账标红异常（DIFF_RED，如运费异常偏高或毛利率偏低）的订单明细")
    public String listReconcileDiffOrders() {
        return runAuditedTool("listReconcileDiffOrders", "reconcileStatus=DIFF_RED", () -> {
            List<FmsOrderProfit> diffs = financeService.listAuthorizedProfits(null, "DIFF_RED");
            if (diffs.isEmpty()) {
                return "当前授权店铺暂无标红对账异常订单。";
            }
            StringBuilder sb = new StringBuilder("当前授权店铺共发现 " + diffs.size() + " 笔标红对账异常单：\n");
            for (FmsOrderProfit d : diffs) {
                sb.append(String.format("- 单号 %s（店铺%d / %s）：回款 %.2f CNY，海外仓运费 %.2f CNY，毛利 %.2f CNY（%.2f%%），原因：%s\n",
                        d.getOrderNo(), d.getShopId(), d.getPlatform(), d.getRevenueCny(),
                        d.getWmsFeeCny(), d.getGrossProfitCny(), d.getProfitRate(), d.getDiffRemark()));
            }
            return sb.toString();
        });
    }

    @Tool(description = "只读查询各海外仓 SKU 的断货风险预警、可售天数(DOS)、在途库存与智能补货建议（海运/空运）")
    public String queryReplenishmentAlerts(
            @ToolParam(description = "海外仓编码，如US_WEST或SEA_SG；留空查全部海外仓") String warehouseCode) {
        return runAuditedTool("queryReplenishmentAlerts", "wh=" + warehouseCode, () -> {
            var plans = replenishmentService.computeReplenishmentPlans(warehouseCode);
            if (plans.isEmpty()) {
                return "当前暂无海外仓补货预测数据。";
            }
            StringBuilder sb = new StringBuilder("海外仓智能补货预测与断货预警清单如下：\n");
            for (var p : plans) {
                sb.append(String.format("- [%s] %s：可用 %s 件 + 在途 %s 件，日均销量 %s，可用可售 %.1f 天（含在途 %.1f 天）→ 【%s】建议补货 %s 件（方式：%s）\n",
                        p.get("warehouseCode"), p.get("skuCode"), p.get("availableStock"), p.get("inTransitStock"),
                        p.get("avgDailySales"), ((Number) p.get("availableDos")).doubleValue(),
                        ((Number) p.get("totalDos")).doubleValue(), p.get("riskLabel"), p.get("suggestedQty"), p.get("suggestedTransport")));
            }
            return sb.toString();
        });
    }

    private String runAuditedTool(String toolName, String maskedArgs, Supplier<String> action) {
        long start = System.currentTimeMillis();
        UserContext ctx = AuthContextHolder.get();
        String resultCode = "OK";
        try {
            return sentinelRateGuard.execute(
                    SentinelRateGuard.RES_AI_TOOL_CALL,
                    action,
                    () -> {
                        throw new BizException(429, "AI实时查数触发Sentinel限流降级，请稍后重试或转人工处理");
                    }
            );
        } catch (BizException e) {
            resultCode = e.getCode() == 403 ? "DENIED_UNAUTHORIZED" : (e.getCode() == 429 ? "RATE_LIMITED" : "BIZ_ERROR");
            return e.getMessage();
        } catch (Exception e) {
            resultCode = "ERROR";
            log.error("[AI-Tool] execution error tool={}", toolName, e);
            return "实时业务查数异常，建议转人工核查：" + e.getMessage();
        } finally {
            long costMs = System.currentTimeMillis() - start;
            try {
                auditLogMapper.insert(AiToolCallLog.builder()
                        .tenantId(ctx.getTenantId())
                        .userId(ctx.getUserId())
                        .sessionId("")
                        .toolName(toolName)
                        .maskedArgs(maskedArgs)
                        .resultCode(resultCode)
                        .durationMs(costMs)
                        .build());
            } catch (Exception ignored) {}
        }
    }

    private String mask(String val) {
        if (val == null || val.length() <= 6) return val;
        return val.substring(0, 4) + "***" + val.substring(val.length() - 3);
    }
}
