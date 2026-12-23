package com.youmai.erp.web;

import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.audit.AuditAction;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.oms.entity.OmsOrderStatusLog;
import com.youmai.erp.oms.entity.OmsShipmentInfo;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import com.youmai.erp.oms.statemachine.OrderEventEnum;
import com.youmai.erp.oms.statemachine.OrderStatusEnum;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "4. 跨境订单履约与 COLA 状态机")
@RestController
@RequestMapping("/api/oms")
@RequiredArgsConstructor
public class OmsController {

    private final OrderFulfillmentService orderService;

    @Operation(summary = "多条件组合检索跨境订单（强制租户+授权店铺数据隔离）")
    @GetMapping("/orders")
    public Result<List<Map<String, Object>>> searchOrders(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "ALL") String platform,
            @RequestParam(defaultValue = "ALL") String status,
            @RequestParam(required = false) Long shopId) {
        return Result.ok(orderService.searchOrders(keyword, platform, status, shopId));
    }

    @Operation(summary = "查看指定订单的 COLA 状态机流转审计日志")
    @GetMapping("/orders/{orderNo}/logs")
    public Result<List<OmsOrderStatusLog>> listOrderLogs(@PathVariable String orderNo) {
        return Result.ok(orderService.listOrderLogs(orderNo));
    }

    @AuditAction(module = "OMS", action = "PUSH_TO_WMS", detail = "推单至海外仓出库并回传尾程运单号")
    @Operation(summary = "推单至第三方海外仓出库并回传尾程运单号至跨境平台（支持人工审单指定海外仓放行）")
    @PostMapping("/orders/{orderNo}/push-wms")
    public Result<Map<String, Object>> pushToWms(
            @PathVariable String orderNo,
            @RequestParam(required = false) Long warehouseId) {
        AuthContextHolder.get().requirePermission("oms:fulfill", "推单至第三方海外仓出库");
        return Result.ok(orderService.pushToOverseasWarehouseAndShip(orderNo, warehouseId));
    }

    @Operation(summary = "取消订单并原子释放海外仓预占库存")
    @PostMapping("/orders/{orderNo}/cancel")
    public Result<Map<String, Object>> cancelOrder(
            @PathVariable String orderNo,
            @RequestParam(defaultValue = "运营人工取消并释放海外仓预占库存") String reason) {
        AuthContextHolder.get().requirePermission("oms:fulfill", "取消订单并释放库存");
        orderService.cancelOrderAndReleaseStock(orderNo, reason);
        return Result.ok(Map.of("orderNo", orderNo, "status", OrderStatusEnum.CANCELLED.name()));
    }

    @Operation(summary = "确认买家妥投完成订单")
    @PostMapping("/orders/{orderNo}/complete")
    public Result<Map<String, Object>> completeOrder(@PathVariable String orderNo) {
        OrderStatusEnum next = orderService.fireOrderEvent(orderNo, OrderEventEnum.BUYER_DELIVERED, null, null, "尾程签收妥投完成");
        return Result.ok(Map.of("orderNo", orderNo, "status", next.name()));
    }

    @Operation(summary = "扫描发货超 15 天未妥投的异常物流单（XXL-Job 手动演练入口）")
    @PostMapping("/shipments/scan-overdue")
    public Result<List<OmsShipmentInfo>> scanOverdue() {
        return Result.ok(orderService.scanOverdueUnDeliveredShipments());
    }
}
