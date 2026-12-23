package com.youmai.erp.web;

import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.oms.entity.OmsShipmentInfo;
import com.youmai.erp.oms.entity.OmsWarehouseRule;
import com.youmai.erp.oms.service.LogisticsRuleAndTrackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "9. 动态分仓规则引擎与尾程物流轨迹追踪")
@RestController
@RequestMapping("/api/logistics")
@RequiredArgsConstructor
public class LogisticsController {

    private final LogisticsRuleAndTrackService logisticsService;

    @Operation(summary = "查询动态分仓规则列表")
    @GetMapping("/rules")
    public Result<List<OmsWarehouseRule>> listRules() {
        return Result.ok(logisticsService.listRoutingRules());
    }

    @Operation(summary = "新增或热更新动态分仓规则（自动刷新 Redis 缓存，不发版即生效）")
    @PostMapping("/rules")
    public Result<OmsWarehouseRule> saveRule(@RequestBody OmsWarehouseRule rule) {
        AuthContextHolder.get().requirePermission("oms:fulfill", "配置动态分仓规则");
        return Result.ok(logisticsService.saveRoutingRule(rule));
    }

    @Operation(summary = "删除动态分仓规则")
    @DeleteMapping("/rules/{id}")
    public Result<Void> deleteRule(@PathVariable Long id) {
        AuthContextHolder.get().requirePermission("oms:fulfill", "删除动态分仓规则");
        logisticsService.deleteRoutingRule(id);
        return Result.ok();
    }

    @Operation(summary = "查询指定订单的尾程物流轨迹时间轴")
    @GetMapping("/tracks/{orderNo}")
    public Result<Map<String, Object>> getTracks(@PathVariable String orderNo) {
        return Result.ok(logisticsService.getTrackingTimeline(orderNo));
    }

    @Operation(summary = "主动同步承运商 (USPS / NinjaVan) 最新轨迹节点（幂等防重）")
    @PostMapping("/tracks/{orderNo}/sync")
    public Result<Map<String, Object>> syncTracks(@PathVariable String orderNo) {
        return Result.ok(logisticsService.syncCarrierTracking(orderNo));
    }

    @Operation(summary = "对超时未妥投运单发起海外仓丢件开查索赔 (Claim)")
    @PostMapping("/shipments/{orderNo}/claim")
    public Result<OmsShipmentInfo> openClaim(
            @PathVariable String orderNo,
            @RequestParam(required = false) String remark) {
        AuthContextHolder.get().requirePermission("oms:fulfill", "发起海外仓丢件开查Claim");
        return Result.ok(logisticsService.openCarrierClaim(orderNo, remark));
    }
}
