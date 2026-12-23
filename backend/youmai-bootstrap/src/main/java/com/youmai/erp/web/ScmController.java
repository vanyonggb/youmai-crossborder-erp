package com.youmai.erp.web;

import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.scm.entity.ScmHeadShipment;
import com.youmai.erp.scm.entity.ScmPurchaseOrder;
import com.youmai.erp.scm.entity.ScmSupplier;
import com.youmai.erp.scm.service.ReplenishmentService;
import com.youmai.erp.scm.service.ScmSupplyChainService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Tag(name = "7. 供应链采购、头程物流与智能补货中心")
@RestController
@RequestMapping("/api/scm")
@RequiredArgsConstructor
public class ScmController {

    private final ScmSupplyChainService scmService;
    private final ReplenishmentService replenishmentService;

    @Operation(summary = "查询国内工厂与供应商列表")
    @GetMapping("/suppliers")
    public Result<List<ScmSupplier>> listSuppliers() {
        return Result.ok(scmService.listSuppliers());
    }

    @Operation(summary = "查询国内采购单列表 (PO)")
    @GetMapping("/pos")
    public Result<List<ScmPurchaseOrder>> listPos(@RequestParam(defaultValue = "ALL") String status) {
        return Result.ok(scmService.listPurchaseOrders(status));
    }

    @Operation(summary = "新建国内供应链采购单 (PO)")
    @PostMapping("/pos")
    public Result<ScmPurchaseOrder> createPo(@RequestBody Map<String, Object> body) {
        AuthContextHolder.get().requirePermission("scm:manage", "新建采购单");
        Long supplierId = Long.valueOf(String.valueOf(body.getOrDefault("supplierId", 1)));
        String skuCode = String.valueOf(body.getOrDefault("skuCode", "SKU-A01"));
        int qty = Integer.parseInt(String.valueOf(body.getOrDefault("qty", 100)));
        BigDecimal unitCost = body.get("unitCostCny") != null && !String.valueOf(body.get("unitCostCny")).isBlank()
                ? new BigDecimal(String.valueOf(body.get("unitCostCny"))) : null;
        String targetWh = String.valueOf(body.getOrDefault("targetWarehouseCode", "US_WEST"));
        String remark = String.valueOf(body.getOrDefault("remark", ""));
        return Result.ok(scmService.createPurchaseOrder(supplierId, skuCode, qty, unitCost, targetWh, remark));
    }

    @Operation(summary = "审批采购单 (DRAFT -> APPROVED)")
    @PostMapping("/pos/{poId}/approve")
    public Result<ScmPurchaseOrder> approvePo(@PathVariable Long poId) {
        AuthContextHolder.get().requirePermission("scm:manage", "审批采购单");
        return Result.ok(scmService.approvePurchaseOrder(poId));
    }

    @Operation(summary = "采购单质检收货并按移动加权平均法更新 SKU 成本与清理 Redis 缓存")
    @PostMapping("/pos/{poId}/receive")
    public Result<Map<String, Object>> receivePo(@PathVariable Long poId) {
        AuthContextHolder.get().requirePermission("scm:manage", "采购质检收货");
        return Result.ok(scmService.receivePurchaseOrder(poId));
    }

    @Operation(summary = "查询头程海空运备货发货单列表")
    @GetMapping("/shipments")
    public Result<List<Map<String, Object>>> listHeadShipments() {
        return Result.ok(scmService.listHeadShipments());
    }

    @Operation(summary = "创建头程国际物流发货单（自动计算实重 vs 体积重取大计费，计入海外仓在途库存）")
    @PostMapping("/shipments")
    public Result<Map<String, Object>> createHeadShipment(@RequestBody Map<String, Object> body) {
        AuthContextHolder.get().requirePermission("scm:manage", "创建头程发货单");
        Long whId = Long.valueOf(String.valueOf(body.getOrDefault("warehouseId", 301)));
        String mode = String.valueOf(body.getOrDefault("transportMode", "SEA"));
        String hsCode = String.valueOf(body.getOrDefault("hsCode", "8504.40.99"));
        String skuCode = String.valueOf(body.getOrDefault("skuCode", "SKU-A02"));
        int qty = Integer.parseInt(String.valueOf(body.getOrDefault("qty", 100)));
        int boxCount = Integer.parseInt(String.valueOf(body.getOrDefault("boxCount", 5)));
        BigDecimal len = body.get("boxLengthCm") != null ? new BigDecimal(String.valueOf(body.get("boxLengthCm"))) : null;
        BigDecimal wid = body.get("boxWidthCm") != null ? new BigDecimal(String.valueOf(body.get("boxWidthCm"))) : null;
        BigDecimal hei = body.get("boxHeightCm") != null ? new BigDecimal(String.valueOf(body.get("boxHeightCm"))) : null;
        BigDecimal actW = body.get("actualWeightKg") != null && !String.valueOf(body.get("actualWeightKg")).isBlank()
                ? new BigDecimal(String.valueOf(body.get("actualWeightKg"))) : null;
        return Result.ok(scmService.createHeadShipment(whId, mode, hsCode, skuCode, qty, boxCount, len, wid, hei, actW));
    }

    @Operation(summary = "推进头程节点（装箱 -> 头程报关清关 -> 海空运在途）")
    @PostMapping("/shipments/{shipmentId}/advance")
    public Result<ScmHeadShipment> advanceHeadShipment(@PathVariable Long shipmentId) {
        AuthContextHolder.get().requirePermission("scm:manage", "推进头程报关与运输节点");
        return Result.ok(scmService.advanceHeadShipment(shipmentId));
    }

    @Operation(summary = "海外仓头程签收入库（分布式锁防重签收 -> 核销在途 -> 原子递增可用库存并刷新 Redis）")
    @PostMapping("/shipments/{shipmentId}/receive")
    public Result<Map<String, Object>> receiveHeadShipment(@PathVariable Long shipmentId) {
        AuthContextHolder.get().requirePermission("scm:manage", "头程海外仓签收入库");
        return Result.ok(scmService.receiveHeadShipment(shipmentId));
    }

    @Operation(summary = "智能补货预测与断货风险预警列表（计算 DOS、在途库存与海空运建议）")
    @GetMapping("/replenishment")
    public Result<List<Map<String, Object>>> listReplenishment(@RequestParam(required = false) String warehouseCode) {
        return Result.ok(replenishmentService.computeReplenishmentPlans(warehouseCode));
    }

    @Operation(summary = "一键将补货预警转化为供应链采购单 (PO)")
    @PostMapping("/replenishment/to-po")
    public Result<ScmPurchaseOrder> convertReplenishmentToPo(@RequestBody Map<String, Object> body) {
        AuthContextHolder.get().requirePermission("scm:manage", "一键生成补货采购单");
        String whCode = String.valueOf(body.getOrDefault("warehouseCode", "US_WEST"));
        String skuCode = String.valueOf(body.getOrDefault("skuCode", "SKU-A02"));
        int qty = Integer.parseInt(String.valueOf(body.getOrDefault("suggestedQty", 100)));
        return Result.ok(replenishmentService.convertAlertToPo(whCode, skuCode, qty));
    }
}
