package com.youmai.erp.web;

import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.entity.InvStockFlow;
import com.youmai.erp.inventory.entity.InvWarehouse;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.entity.MdmProductSpu;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Tag(name = "3. 商品 SKU 缓存与海外仓防超卖库存中心")
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final ProductCacheService productCacheService;
    private final OverseasStockService overseasStockService;
    private final CrossBorderSandboxService sandboxService;

    @Operation(summary = "查询跨境 SPU 列表")
    @GetMapping("/spus")
    public Result<List<MdmProductSpu>> listSpus() {
        return Result.ok(productCacheService.listAllSpus());
    }

    @Operation(summary = "查询跨境 SKU 列表")
    @GetMapping("/skus")
    public Result<List<MdmProductSku>> listSkus() {
        return Result.ok(productCacheService.listAllSkus());
    }

    @Operation(summary = "按编码查询单个 SKU（走 Redis + MySQL 二级缓存）")
    @GetMapping("/skus/{skuCode}")
    public Result<Map<String, Object>> getSkuCached(@PathVariable String skuCode) {
        MdmProductSku sku = productCacheService.getSkuByCode(AuthContextHolder.getTenantId(), skuCode);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("sku", sku);
        res.put("cacheHitRatePct", Math.round(productCacheService.getCacheHitRate() * 100.0) / 100.0);
        return Result.ok(res);
    }

    @Operation(summary = "更新 SKU 采购成本/售价（先写 MySQL 再删 Redis 缓存）")
    @PutMapping("/skus/{skuId}/pricing")
    public Result<MdmProductSku> updatePricing(@PathVariable Long skuId, @RequestBody Map<String, Object> body) {
        AuthContextHolder.get().requirePermission("inventory:write", "调整SKU售价与成本");
        BigDecimal cost = body.get("purchaseCostCny") != null ? new BigDecimal(String.valueOf(body.get("purchaseCostCny"))) : null;
        BigDecimal price = body.get("salePriceUsd") != null ? new BigDecimal(String.valueOf(body.get("salePriceUsd"))) : null;
        return Result.ok(productCacheService.updateSkuPricing(skuId, cost, price));
    }

    @Operation(summary = "查询海外仓配置列表")
    @GetMapping("/warehouses")
    public Result<List<InvWarehouse>> listWarehouses() {
        return Result.ok(overseasStockService.listWarehouses());
    }

    @Operation(summary = "查询海外仓共享库存镜像表")
    @GetMapping("/stocks")
    public Result<List<InvOverseasStock>> listStocks(
            @RequestParam(required = false) String skuCode,
            @RequestParam(required = false) String warehouseCode) {
        return Result.ok(overseasStockService.listStocks(skuCode, warehouseCode));
    }

    @Operation(summary = "查询近期库存变动幂等流水")
    @GetMapping("/flows")
    public Result<List<InvStockFlow>> listFlows(@RequestParam(required = false) String skuCode) {
        return Result.ok(overseasStockService.listRecentFlows(skuCode));
    }

    @Operation(summary = "触发海外仓实物镜像全量对账（以 WMS 实物为准自动平账）")
    @PostMapping("/reconcile")
    public Result<List<Map<String, Object>>> reconcileWms() {
        return Result.ok(overseasStockService.reconcileWithOverseasWms());
    }

    @Operation(summary = "沙箱调节第三方海外仓 WMS 实物库存（用于制造盘差测试每日对账）")
    @PostMapping("/mock/adjust-wms-stock")
    public Result<Map<String, Object>> adjustMockWms(@RequestBody Map<String, Object> body) {
        String whCode = String.valueOf(body.getOrDefault("warehouseCode", "US_WEST"));
        String skuCode = String.valueOf(body.getOrDefault("skuCode", "SKU-A01"));
        int qty = Integer.parseInt(String.valueOf(body.getOrDefault("physicalStock", 145)));
        sandboxService.adjustWmsPhysicalStockForDemo(whCode, skuCode, qty);
        return Result.ok(Map.of("warehouseCode", whCode, "skuCode", skuCode, "wmsPhysicalStock", qty));
    }

    @Operation(summary = "一键执行 250 并发线程抢占 100 件海外仓共享库存压测（实时验证 Redis Lua 零超卖与 QPS）")
    @PostMapping("/stress-test-lua")
    public Result<Map<String, Object>> runLuaConcurrencyStressTest(
            @RequestParam(defaultValue = "301") Long warehouseId,
            @RequestParam(defaultValue = "2002") Long skuId,
            @RequestParam(defaultValue = "SKU-A02") String skuCode,
            @RequestParam(defaultValue = "100") int initialStock,
            @RequestParam(defaultValue = "250") int concurrentThreads) throws Exception {

        Long tenantId = AuthContextHolder.getTenantId();
        int safeThreads = Math.min(Math.max(concurrentThreads, 10), 400);
        int safeStock = Math.min(Math.max(initialStock, 10), 300);

        // 1. 初始化并预热目标海外仓 SKU 的 Redis 共享库存
        overseasStockService.resetStockForTest(warehouseId, skuId, safeStock);
        String batchPrefix = "STRESS-" + System.currentTimeMillis() + "-";

        ExecutorService pool = Executors.newFixedThreadPool(Math.min(safeThreads, 64));
        CountDownLatch startGate = new CountDownLatch(1);
        CountDownLatch doneGate = new CountDownLatch(safeThreads);

        AtomicInteger successLocks = new AtomicInteger();
        AtomicInteger outOfStockRejected = new AtomicInteger();
        AtomicInteger idempotentHits = new AtomicInteger();

        long t0 = System.nanoTime();
        for (int i = 0; i < safeThreads; i++) {
            final String orderNo = batchPrefix + i;
            pool.submit(() -> {
                try {
                    startGate.await();
                    long code = overseasStockService.atomicLockStock(tenantId, orderNo, warehouseId, skuId, skuCode, 1);
                    if (code == 1L) successLocks.incrementAndGet();
                    else if (code == 0L) idempotentHits.incrementAndGet();
                    else outOfStockRejected.incrementAndGet();
                } catch (Exception ignored) {
                    outOfStockRejected.incrementAndGet();
                } finally {
                    doneGate.countDown();
                }
            });
        }
        startGate.countDown();
        doneGate.await(30, TimeUnit.SECONDS);
        long elapsedMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
        pool.shutdownNow();

        // 2. 再次验证同一订单号重复调用被 Lua 幂等键拦截
        long repeatCheck = overseasStockService.atomicLockStock(tenantId, batchPrefix + "0", warehouseId, skuId, skuCode, 1);

        InvOverseasStock afterRow = overseasStockService.getStockRow(warehouseId, skuId);
        double qps = Math.round((safeThreads * 1000.0 / elapsedMs) * 100.0) / 100.0;
        int oversellCount = Math.max(0, successLocks.get() - safeStock);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("warehouseId", warehouseId);
        report.put("skuCode", skuCode);
        report.put("initialStock", safeStock);
        report.put("concurrentRequests", safeThreads);
        report.put("successLockCount", successLocks.get());
        report.put("outOfStockRejectedCount", outOfStockRejected.get());
        report.put("duplicateOrderRepeatCode", repeatCheck);
        report.put("oversellCount", oversellCount);
        report.put("dbRemainingAvailable", afterRow != null ? afterRow.getAvailableStock() : -1);
        report.put("dbLockedStock", afterRow != null ? afterRow.getLockedStock() : -1);
        report.put("elapsedMs", elapsedMs);
        report.put("achievedQps", qps);
        report.put("passed", oversellCount == 0 && successLocks.get() == safeStock && repeatCheck == 0L);
        return Result.ok(report);
    }
}
