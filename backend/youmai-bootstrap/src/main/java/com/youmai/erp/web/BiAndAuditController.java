package com.youmai.erp.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.audit.SysAuditLog;
import com.youmai.erp.common.audit.SysAuditLogMapper;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.fms.entity.FmsOrderProfit;
import com.youmai.erp.fms.service.AfterSalesRmaService;
import com.youmai.erp.fms.service.FinanceReconcileService;
import com.youmai.erp.oms.entity.OmsRmaOrder;
import com.youmai.erp.scm.service.ReplenishmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Tag(name = "10. 跨境 BI 经营分析、报表导出与全局审计中心")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class BiAndAuditController {

    private final FinanceReconcileService financeService;
    private final ReplenishmentService replenishmentService;
    private final AfterSalesRmaService rmaService;
    private final SysAuditLogMapper auditLogMapper;

    @Operation(summary = "聚合当前授权视角的跨境多维经营 BI 指标（供 ECharts 大屏渲染）")
    @GetMapping("/bi/analytics")
    public Result<Map<String, Object>> analytics() {
        List<FmsOrderProfit> profits = financeService.listAuthorizedProfits(null, "ALL");
        List<Map<String, Object>> replPlans = replenishmentService.computeReplenishmentPlans(null);
        List<OmsRmaOrder> rmas = rmaService.listAuthorizedRmas("ALL");

        // 1. 按平台聚合 GMV、净毛利与单量
        Map<String, BigDecimal> platRev = new LinkedHashMap<>();
        Map<String, BigDecimal> platGp = new LinkedHashMap<>();
        Map<String, Integer> platCnt = new LinkedHashMap<>();
        for (String p : List.of("AMAZON", "TIKTOK", "SHOPEE")) {
            platRev.put(p, BigDecimal.ZERO);
            platGp.put(p, BigDecimal.ZERO);
            platCnt.put(p, 0);
        }

        BigDecimal totalRev = BigDecimal.ZERO;
        BigDecimal totalPurchase = BigDecimal.ZERO;
        BigDecimal totalPlatFee = BigDecimal.ZERO;
        BigDecimal totalWmsFee = BigDecimal.ZERO;
        BigDecimal totalGp = BigDecimal.ZERO;

        for (FmsOrderProfit pr : profits) {
            String p = pr.getPlatform() == null ? "AMAZON" : pr.getPlatform().toUpperCase();
            platRev.merge(p, pr.getRevenueCny(), BigDecimal::add);
            platGp.merge(p, pr.getGrossProfitCny(), BigDecimal::add);
            platCnt.merge(p, 1, Integer::sum);

            totalRev = totalRev.add(pr.getRevenueCny());
            totalPurchase = totalPurchase.add(pr.getPurchaseCostCny());
            totalPlatFee = totalPlatFee.add(pr.getPlatformFeeCny());
            totalWmsFee = totalWmsFee.add(pr.getWmsFeeCny());
            totalGp = totalGp.add(pr.getGrossProfitCny());
        }

        BigDecimal rmaLoss = rmas.stream()
                .map(r -> r.getRefundCnyAmount() == null ? BigDecimal.ZERO : r.getRefundCnyAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal avgMargin = totalRev.compareTo(BigDecimal.ZERO) > 0
                ? totalGp.multiply(BigDecimal.valueOf(100)).divide(totalRev, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        List<Map<String, Object>> platformSeries = new ArrayList<>();
        for (String p : platRev.keySet()) {
            platformSeries.add(Map.of(
                    "platform", p,
                    "revenueCny", platRev.get(p).setScale(2, RoundingMode.HALF_UP),
                    "grossProfitCny", platGp.get(p).setScale(2, RoundingMode.HALF_UP),
                    "orderCount", platCnt.get(p)
            ));
        }

        List<Map<String, Object>> costBreakdown = List.of(
                Map.of("name", "国内采购成本", "value", totalPurchase.setScale(2, RoundingMode.HALF_UP)),
                Map.of("name", "平台佣金与手续费", "value", totalPlatFee.setScale(2, RoundingMode.HALF_UP)),
                Map.of("name", "海外仓操作与尾程运费", "value", totalWmsFee.setScale(2, RoundingMode.HALF_UP)),
                Map.of("name", "售后退货潜在损耗", "value", rmaLoss.setScale(2, RoundingMode.HALF_UP)),
                Map.of("name", "净毛利留存", "value", totalGp.max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP))
        );

        long redAlerts = replPlans.stream().filter(m -> "RED_AIR".equals(m.get("riskLevel"))).count();
        long yellowAlerts = replPlans.stream().filter(m -> "YELLOW_SEA".equals(m.get("riskLevel"))).count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalRevenueCny", totalRev.setScale(2, RoundingMode.HALF_UP));
        out.put("totalGrossProfitCny", totalGp.setScale(2, RoundingMode.HALF_UP));
        out.put("avgProfitMarginPct", avgMargin);
        out.put("rmaCount", rmas.size());
        out.put("rmaExposureCny", rmaLoss.setScale(2, RoundingMode.HALF_UP));
        out.put("redStockoutCount", redAlerts);
        out.put("yellowStockoutCount", yellowAlerts);
        out.put("platformSeries", platformSeries);
        out.put("costBreakdown", costBreakdown);
        out.put("warehouseDos", replPlans);
        return Result.ok(out);
    }

    @Operation(summary = "导出当前授权店铺的多币种毛利对账报表 (UTF-8 BOM CSV)")
    @GetMapping("/bi/export/profits.csv")
    public ResponseEntity<byte[]> exportProfitsCsv() {
        List<FmsOrderProfit> profits = financeService.listAuthorizedProfits(null, "ALL");
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("ERP订单号,平台,店铺ID,回款(CNY),采购成本(CNY),平台佣金(CNY),海外仓运费(CNY),单笔毛利(CNY),毛利率(%),对账状态,备注\n");
        for (FmsOrderProfit p : profits) {
            sb.append(String.format("%s,%s,%d,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%s,\"%s\"\n",
                    p.getOrderNo(), p.getPlatform(), p.getShopId(),
                    p.getRevenueCny(), p.getPurchaseCostCny(), p.getPlatformFeeCny(),
                    p.getWmsFeeCny(), p.getGrossProfitCny(), p.getProfitRate(),
                    p.getReconcileStatus(), p.getDiffRemark() == null ? "" : p.getDiffRemark().replace("\"", "'")));
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=youmai-profit-reconcile.csv")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Operation(summary = "导出海外仓智能补货建议表 (UTF-8 BOM CSV)")
    @GetMapping("/bi/export/replenishment.csv")
    public ResponseEntity<byte[]> exportReplenishmentCsv() {
        List<Map<String, Object>> plans = replenishmentService.computeReplenishmentPlans(null);
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("海外仓,SKU,规格,当前可用,头程在途,日均销量,可用可售天数,含在途可售天数,风险等级,建议补货量,建议物流,预估海运费(CNY),预估空运费(CNY)\n");
        for (Map<String, Object> m : plans) {
            sb.append(String.format("%s,%s,\"%s\",%s,%s,%s,%s,%s,%s,%s,%s,%s,%s\n",
                    m.get("warehouseCode"), m.get("skuCode"), m.get("specName"),
                    m.get("availableStock"), m.get("inTransitStock"), m.get("avgDailySales"),
                    m.get("availableDos"), m.get("totalDos"), m.get("riskLabel"),
                    m.get("suggestedQty"), m.get("suggestedTransport"),
                    m.get("estSeaFreightCny"), m.get("estAirFreightCny")));
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=youmai-replenishment-plan.csv")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Operation(summary = "查询企业级 AOP 全局敏感操作审计日志")
    @GetMapping("/audit/logs")
    public Result<List<SysAuditLog>> listAuditLogs(
            @RequestParam(defaultValue = "ALL") String module,
            @RequestParam(defaultValue = "ALL") String status) {
        LambdaQueryWrapper<SysAuditLog> qw = new LambdaQueryWrapper<SysAuditLog>()
                .eq(SysAuditLog::getTenantId, AuthContextHolder.getTenantId())
                .orderByDesc(SysAuditLog::getId)
                .last("LIMIT 100");
        if (module != null && !module.isBlank() && !"ALL".equalsIgnoreCase(module)) {
            qw.eq(SysAuditLog::getModule, module.toUpperCase());
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            qw.eq(SysAuditLog::getStatus, status.toUpperCase());
        }
        return Result.ok(auditLogMapper.selectList(qw));
    }
}
