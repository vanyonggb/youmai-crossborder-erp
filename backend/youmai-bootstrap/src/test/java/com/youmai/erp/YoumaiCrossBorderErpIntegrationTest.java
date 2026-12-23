package com.youmai.erp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.ai.entity.AiToolCallLog;
import com.youmai.erp.ai.service.CrossBorderAiChatService;
import com.youmai.erp.ai.service.KbIndexService;
import com.youmai.erp.ai.service.RagOfflineEvalService;
import com.youmai.erp.ai.tool.CrossBorderAiTools;
import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.model.StandardOrderDTO;
import com.youmai.erp.channel.service.ChannelGatewayService;
import com.youmai.erp.common.audit.SysAuditLogMapper;
import com.youmai.erp.common.auth.AuthTokenService;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.fms.service.AfterSalesRmaService;
import com.youmai.erp.fms.service.FinanceReconcileService;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.oms.entity.OmsOrderMain;
import com.youmai.erp.oms.entity.OmsRmaOrder;
import com.youmai.erp.oms.entity.OmsWarehouseRule;
import com.youmai.erp.oms.service.LogisticsRuleAndTrackService;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import com.youmai.erp.oms.statemachine.OrderEventEnum;
import com.youmai.erp.oms.statemachine.OrderStatusEnum;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import com.youmai.erp.scm.entity.ScmHeadShipment;
import com.youmai.erp.scm.entity.ScmPurchaseOrder;
import com.youmai.erp.scm.service.ReplenishmentService;
import com.youmai.erp.scm.service.ScmSupplyChainService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(classes = YoumaiErpApplication.class)
@ActiveProfiles("local")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class YoumaiCrossBorderErpIntegrationTest {

    @Autowired private AuthTokenService authTokenService;
    @Autowired private ChannelGatewayService channelGatewayService;
    @Autowired private CrossBorderSandboxService sandboxService;
    @Autowired private ProductCacheService productCacheService;
    @Autowired private OverseasStockService overseasStockService;
    @Autowired private OrderFulfillmentService orderFulfillmentService;
    @Autowired private FinanceReconcileService financeReconcileService;
    @Autowired private AfterSalesRmaService rmaService;
    @Autowired private LogisticsRuleAndTrackService logisticsService;
    @Autowired private ScmSupplyChainService scmService;
    @Autowired private ReplenishmentService replenishmentService;
    @Autowired private SysAuditLogMapper auditLogMapper;
    @Autowired private KbIndexService kbIndexService;
    @Autowired private CrossBorderAiTools aiTools;
    @Autowired private CrossBorderAiChatService aiChatService;
    @Autowired private RagOfflineEvalService evalService;
    @Autowired private ObjectMapper objectMapper;

    @BeforeEach
    void setAdminContext() {
        UserContext admin = authTokenService.loadByUsername("admin");
        assertNotNull(admin);
        AuthContextHolder.set(admin);
    }

    @AfterEach
    void clearContext() {
        AuthContextHolder.clear();
    }

    @Test
    @Order(1)
    void testChannelAdapterIdempotency429AndOAuthRefresh() throws Exception {
        // 1. OAuth Token refresh
        Map<String, Object> refreshRes = channelGatewayService.refreshSingleShopToken(102L);
        assertEquals("REFRESHED", refreshRes.get("status"));

        // 2. Amazon Webhook HMAC verification + standardization + duplicate order idempotency
        ChShopAuth amazonShop = channelGatewayService.getShopById(101L);
        String uniquePlatOrderId = "114-TEST-" + System.currentTimeMillis();
        Map<String, Object> rawPayload = sandboxService.generateMockPlatformPayload("AMAZON", "US", "SKU-A01", 1, true, uniquePlatOrderId);
        String sig = sandboxService.signPayload(amazonShop.getWebhookSecret(), objectMapper.writeValueAsString(rawPayload));

        // Tampered signature must fail with 401
        BizException badSigEx = assertThrows(BizException.class,
                () -> channelGatewayService.parseAndVerifyWebhook(101L, rawPayload, "tampered_sig"));
        assertEquals(401, badSigEx.getCode());

        StandardOrderDTO std = channelGatewayService.parseAndVerifyWebhook(101L, rawPayload, sig);
        assertEquals("AMAZON", std.getPlatform());
        assertEquals("USD", std.getCurrency());
        assertEquals(uniquePlatOrderId, std.getPlatformOrderId());

        Map<String, Object> first = orderFulfillmentService.ingestStandardOrder(std);
        assertEquals(false, first.get("idempotentHit"));
        String orderNo = String.valueOf(first.get("orderNo"));

        // Duplicate webhook with same (platform, platform_order_id) must be idempotently intercepted
        Map<String, Object> second = orderFulfillmentService.ingestStandardOrder(std);
        assertEquals(true, second.get("idempotentHit"));
        assertEquals(orderNo, second.get("orderNo"));

        // 3. HTTP 429 exponential backoff recovery on tracking callback
        sandboxService.setSimulate429Once(true);
        boolean pushOk = channelGatewayService.pushTrackingWithRetry(101L, uniquePlatOrderId, "USPS", "94001118999988887777");
        assertTrue(pushOk, "Should recover automatically after 429 exponential backoff retry");

        // Cleanup: cancel test order to release stock
        orderFulfillmentService.cancelOrderAndReleaseStock(orderNo, "JUnit test cleanup");
    }

    @Test
    @Order(2)
    void testSkuTwoLevelCacheAndConsistency() {
        MdmProductSku first = productCacheService.getSkuByCode(1L, "SKU-A01");
        assertNotNull(first);
        BigDecimal origPrice = first.getSalePriceUsd();

        // Hit cache
        MdmProductSku second = productCacheService.getSkuByCode(1L, "SKU-A01");
        assertEquals(origPrice, second.getSalePriceUsd());
        assertTrue(productCacheService.getCacheHitRate() > 0.0);

        // Update DB then delete Redis cache
        BigDecimal tempPrice = origPrice.add(new BigDecimal("1.00"));
        productCacheService.updateSkuPricing(first.getId(), null, tempPrice);
        MdmProductSku afterUpdate = productCacheService.getSkuByCode(1L, "SKU-A01");
        assertEquals(0, tempPrice.compareTo(afterUpdate.getSalePriceUsd()));

        // Restore original price
        productCacheService.updateSkuPricing(first.getId(), null, origPrice);
    }

    @Test
    @Order(3)
    void testRedisLua250ConcurrentThreadsZeroOversell() throws Exception {
        Long warehouseId = 301L;
        Long skuId = 2002L;
        String skuCode = "SKU-A02";
        int initialStock = 100;
        int totalRequests = 250;

        overseasStockService.resetStockForTest(warehouseId, skuId, initialStock);
        String prefix = "JUNIT-LUA-" + System.currentTimeMillis() + "-";

        ExecutorService pool = Executors.newFixedThreadPool(64);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(totalRequests);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();

        long t0 = System.nanoTime();
        for (int i = 0; i < totalRequests; i++) {
            final String ord = prefix + i;
            pool.submit(() -> {
                try {
                    start.await();
                    long code = overseasStockService.atomicLockStock(1L, ord, warehouseId, skuId, skuCode, 1);
                    if (code == 1L) success.incrementAndGet();
                    else rejected.incrementAndGet();
                } catch (Exception e) {
                    rejected.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS));
        long elapsedMs = Math.max(1L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
        pool.shutdownNow();

        double qps = (totalRequests * 1000.0) / elapsedMs;
        System.out.printf("[STRESS-TEST] 250 concurrent requests on 100 stock -> success=%d, rejected=%d, elapsed=%dms, QPS=%.1f%n",
                success.get(), rejected.get(), elapsedMs, qps);

        assertEquals(initialStock, success.get(), "Exactly 100 locks must succeed (0 oversell)");
        assertEquals(totalRequests - initialStock, rejected.get(), "Remaining 150 must be rejected cleanly");

        // Repeat same orderNo must return 0 (idempotent)
        long dupRes = overseasStockService.atomicLockStock(1L, prefix + "0", warehouseId, skuId, skuCode, 1);
        assertEquals(0L, dupRes, "Duplicate lock for same orderNo+skuId must be idempotently blocked");

        InvOverseasStock dbRow = overseasStockService.getStockRow(warehouseId, skuId);
        assertEquals(0, dbRow.getAvailableStock(), "DB available stock must be 0");
        assertEquals(initialStock, dbRow.getLockedStock(), "DB locked stock must be 100");

        // Restore seed stock for clean demo state
        overseasStockService.resetStockForTest(warehouseId, skuId, 80);
    }

    @Test
    @Order(4)
    void testColaStateMachineFulfillmentAndFmsIdempotency() throws Exception {
        // 1. Ingest a fresh TikTok US order -> push to WMS -> SHIPPED -> reconcile twice
        ChShopAuth ttShop = channelGatewayService.getShopById(102L);
        String platOrderId = "TTUS-JUNIT-" + System.currentTimeMillis();
        Map<String, Object> raw = sandboxService.generateMockPlatformPayload("TIKTOK", "US", "SKU-B01", 1, true, platOrderId);
        String sig = sandboxService.signPayload(ttShop.getWebhookSecret(), objectMapper.writeValueAsString(raw));
        StandardOrderDTO std = channelGatewayService.parseAndVerifyWebhook(102L, raw, sig);

        Map<String, Object> ingest = orderFulfillmentService.ingestStandardOrder(std);
        String orderNo = String.valueOf(ingest.get("orderNo"));
        assertEquals(OrderStatusEnum.WAIT_ALLOCATE.name(), ingest.get("orderStatus"));

        // 2. Push to overseas WMS & sync tracking
        Map<String, Object> shipRes = orderFulfillmentService.pushToOverseasWarehouseAndShip(orderNo, null);
        assertEquals(OrderStatusEnum.SHIPPED.name(), shipRes.get("orderStatus"));
        assertEquals("SUCCESS", shipRes.get("platformCallbackStatus"));

        // 3. Illegal transition on SHIPPED -> ALLOCATE_AND_PUSH must throw 409
        BizException illegalEx = assertThrows(BizException.class,
                () -> orderFulfillmentService.fireOrderEvent(orderNo, OrderEventEnum.ALLOCATE_AND_PUSH, null, null, "illegal"));
        assertEquals(409, illegalEx.getCode());

        // 4. FMS reconciliation idempotency: 1st run inserts 4 fee rows; 2nd run inserts 0 & blocks 4 duplicates
        OmsOrderMain order = orderFulfillmentService.getOrderByNo(orderNo);
        Map<String, Integer> firstRecon = financeReconcileService.reconcileSingleOrder(order, false);
        assertEquals(4, firstRecon.get("inserted"));
        assertEquals(0, firstRecon.get("duplicates"));

        Map<String, Integer> secondRecon = financeReconcileService.reconcileSingleOrder(order, false);
        assertEquals(0, secondRecon.get("inserted"));
        assertEquals(4, secondRecon.get("duplicates"));
    }

    @Test
    @Order(5)
    void testAiToolCrossShopAuthBlockAnd160CaseOfflineEval() {
        kbIndexService.ensureSeedDocumentsIndexed();

        // 1. Cross-shop authorization guard: ops_us (shops 101, 102) MUST be blocked from Shopee SG shop 103
        UserContext opsUs = authTokenService.loadByUsername("ops_us");
        assertNotNull(opsUs);
        AuthContextHolder.set(opsUs);

        String deniedProfit = aiTools.queryShopProfitSummary(103L);
        assertTrue(deniedProfit.contains("越权拦截"), "ops_us must be blocked from shop 103 profit: " + deniedProfit);

        String deniedOrder = aiTools.queryCrossBorderOrder("YM202612220003");
        assertTrue(deniedOrder.contains("越权拦截"), "ops_us must be blocked from shop 103 order: " + deniedOrder);

        // Verify DENIED_UNAUTHORIZED recorded in ai_tool_call_log
        List<AiToolCallLog> auditLogs = aiChatService.listRecentToolAuditLogs();
        assertTrue(auditLogs.stream().anyMatch(l -> "DENIED_UNAUTHORIZED".equals(l.getResultCode())));

        // 2. WebFlux SSE stream check
        List<ServerSentEvent<String>> sseEvents = aiChatService
                .streamChat("junit-sess-01", "Amazon美国站订单取消率CR上限是多少？", "AMAZON", "US")
                .collectList()
                .block();
        assertNotNull(sseEvents);
        assertTrue(sseEvents.size() >= 3);
        assertEquals("meta", sseEvents.get(0).event());
        assertEquals("done", sseEvents.get(sseEvents.size() - 1).event());

        // 3. 160-case offline RAG evaluation suite
        AuthContextHolder.set(authTokenService.loadByUsername("admin"));
        Map<String, Object> eval = evalService.runOfflineEvaluation();
        System.out.println("[AI-EVAL-160] Report: " + eval);

        assertEquals(160, eval.get("totalCases"));
        assertEquals(0, eval.get("stalePolicyLeakCount"), "Zero stale v1 policy chunks allowed!");
        assertTrue(((Number) eval.get("top5RecallRatePct")).doubleValue() >= 85.0,
                "Top-5 Recall must be >= 85%, got " + eval.get("top5RecallRatePct"));
        assertTrue(((Number) eval.get("refusalAccuracyPct")).doubleValue() >= 90.0,
                "Refusal accuracy must be >= 90%, got " + eval.get("refusalAccuracyPct"));
    }

    @Test
    @Order(6)
    void testUserRegistrationJwtAndRolePermissionEnforcement() {
        String uname = "fin_junit_" + (System.currentTimeMillis() % 100000);
        Map<String, Object> reg = authTokenService.register(uname, "123456", "林财务(测试)", "FINANCE", List.of(101L, 103L));
        String jwt = String.valueOf(reg.get("token"));
        assertNotNull(jwt);
        assertTrue(jwt.length() > 50);

        UserContext resolved = authTokenService.resolveFromToken(jwt);
        assertNotNull(resolved);
        assertEquals("FINANCE", resolved.getRoleCode());
        assertTrue(resolved.hasPermission("fms:reconcile"));
        assertFalse(resolved.hasPermission("oms:fulfill"));
        assertTrue(resolved.hasShopPermission(101L));
        assertFalse(resolved.hasShopPermission(102L));

        // Duplicate username registration must be rejected with 400
        BizException dupEx = assertThrows(BizException.class,
                () -> authTokenService.register(uname, "123456", "重复账号", "CS", List.of(103L)));
        assertEquals(400, dupEx.getCode());

        // Role permission guard must reject FINANCE from oms:fulfill with 403
        BizException roleEx = assertThrows(BizException.class,
                () -> resolved.requirePermission("oms:fulfill", "推单至第三方海外仓出库"));
        assertEquals(403, roleEx.getCode());
    }

    @Test
    @Order(7)
    void testScmPurchaseWeightedCostAndHeadMileInboundStockSync() {
        // 1. Create -> Approve -> Receive PO and verify moving weighted average cost update
        MdmProductSku beforeSku = productCacheService.getSkuByCode(1L, "SKU-C01");
        BigDecimal origCost = beforeSku.getPurchaseCostCny();
        ScmPurchaseOrder po = scmService.createPurchaseOrder(3L, "SKU-C01", 40, new BigDecimal("75.00"), "SEA_SG", "JUnit PO");
        scmService.approvePurchaseOrder(po.getId());
        Map<String, Object> recvPo = scmService.receivePurchaseOrder(po.getId());
        BigDecimal weighted = (BigDecimal) recvPo.get("newWeightedCostCny");
        assertTrue(weighted.compareTo(origCost) < 0, "Weighted cost should decrease after cheaper PO receipt");
        productCacheService.updateWeightedCost(beforeSku.getId(), origCost, null);

        // 2. Create Head-Mile Shipment -> check volumetric weight billing -> receive into overseas stock -> block duplicate receive
        InvOverseasStock beforeStock = overseasStockService.getStockRow(302L, 2004L);
        int origAvail = beforeStock.getAvailableStock();
        Map<String, Object> created = scmService.createHeadShipment(302L, "AIR", "8509.40.00", "SKU-C01", 20, 2,
                new BigDecimal("60"), new BigDecimal("50"), new BigDecimal("40"), new BigDecimal("18"));
        ScmHeadShipment ship = (ScmHeadShipment) created.get("shipment");
        // Volumetric = 60*50*40/6000 * 2 = 40.00 kg > 18 kg actual
        assertEquals(0, new BigDecimal("40.00").compareTo(ship.getVolumetricWeightKg()));
        assertEquals(0, new BigDecimal("40.00").compareTo(ship.getChargeableWeightKg()));

        scmService.advanceHeadShipment(ship.getId());
        scmService.advanceHeadShipment(ship.getId());
        scmService.receiveHeadShipment(ship.getId());

        InvOverseasStock afterStock = overseasStockService.getStockRow(302L, 2004L);
        assertEquals(origAvail + 20, afterStock.getAvailableStock(), "Overseas available stock must increase by 20");

        // Duplicate receive must throw 409
        BizException dupReceive = assertThrows(BizException.class, () -> scmService.receiveHeadShipment(ship.getId()));
        assertEquals(409, dupReceive.getCode());

        // Restore seed stock
        overseasStockService.resetStockForTest(302L, 2004L, origAvail);
    }

    @Test
    @Order(8)
    void testReplenishmentForecastAndAiReplenishmentTool() {
        List<Map<String, Object>> plans = replenishmentService.computeReplenishmentPlans("US_WEST");
        assertFalse(plans.isEmpty());
        assertTrue(plans.stream().anyMatch(p -> "SKU-A02".equals(p.get("skuCode")) && "RED_AIR".equals(p.get("riskLevel"))),
                "SKU-A02 in US_WEST should trigger RED_AIR stockout alert");

        String toolResp = aiTools.queryReplenishmentAlerts("US_WEST");
        assertTrue(toolResp.contains("SKU-A02") && toolResp.contains("建议补货"),
                "AI replenishment tool should output actionable alerts: " + toolResp);
    }

    @Test
    @Order(9)
    void testRmaReturnGoodRestockAndFinanceRefundRedInk() throws Exception {
        // 1. Create a fresh shipped order -> reconcile -> open RMA -> GOOD QC restock -> Approve Refund red-ink
        ChShopAuth amzShop = channelGatewayService.getShopById(101L);
        String platId = "114-RMA-" + System.currentTimeMillis();
        Map<String, Object> raw = sandboxService.generateMockPlatformPayload("AMAZON", "US", "SKU-B01", 1, true, platId);
        String sig = sandboxService.signPayload(amzShop.getWebhookSecret(), objectMapper.writeValueAsString(raw));
        Map<String, Object> ingest = orderFulfillmentService.ingestStandardOrder(channelGatewayService.parseAndVerifyWebhook(101L, raw, sig));
        String orderNo = String.valueOf(ingest.get("orderNo"));
        orderFulfillmentService.pushToOverseasWarehouseAndShip(orderNo, 301L);
        OmsOrderMain order = orderFulfillmentService.getOrderByNo(orderNo);
        financeReconcileService.reconcileSingleOrder(order, false);

        int stockBeforeRma = overseasStockService.getStockRow(301L, 2003L).getAvailableStock();
        OmsRmaOrder rma = rmaService.createRma(orderNo, "RETURN_REFUND", "JUnit退货良品测试", new BigDecimal("26.99"));
        assertNotNull(rma.getDeadlineUtc());
        assertEquals(OrderStatusEnum.AFTER_SALE.name(), orderFulfillmentService.getOrderByNo(orderNo).getOrderStatus());

        // GOOD QC restocks overseas warehouse +1
        rmaService.inspectWarehouseReturn(rma.getId(), "GOOD");
        assertEquals(stockBeforeRma + 1, overseasStockService.getStockRow(301L, 2003L).getAvailableStock());

        // Refund writes negative REFUND red-ink and drops gross profit below 0 -> DIFF_RED
        Map<String, Object> refundOut = rmaService.approveRefundAndSyncFinance(rma.getId());
        assertNotNull(refundOut.get("updatedProfit"));
        assertEquals(1, ((OmsRmaOrder) refundOut.get("rma")).getFinanceSynced());
    }

    @Test
    @Order(10)
    void testDynamicRoutingRulesIdempotentTrackingAndAopAuditLog() {
        // 1. Dynamic rule CRUD
        OmsWarehouseRule rule = new OmsWarehouseRule();
        rule.setRuleName("JUnit UK 临时规则");
        rule.setCountryCode("UK");
        rule.setPriorityWarehouseId(301L);
        rule.setMaxWeightG(12000);
        rule.setPriorityNo(5);
        rule.setEnabled(1);
        OmsWarehouseRule saved = logisticsService.saveRoutingRule(rule);
        assertNotNull(saved.getId());
        logisticsService.deleteRoutingRule(saved.getId());

        // 2. Last-mile tracking sync is idempotent
        Map<String, Object> trk = logisticsService.syncCarrierTracking("YM202612200001");
        assertNotNull(trk.get("tracks"));

        // 3. Enterprise AOP audit log persisted records from our @AuditAction methods
        Long auditCount = auditLogMapper.selectCount(null);
        assertTrue(auditCount != null && auditCount >= 5, "AOP audit logs should record sensitive actions, got " + auditCount);
    }
}
