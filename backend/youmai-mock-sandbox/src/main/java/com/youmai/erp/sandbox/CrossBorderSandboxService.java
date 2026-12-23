package com.youmai.erp.sandbox;

import cn.hutool.crypto.digest.HMac;
import cn.hutool.crypto.digest.HmacAlgorithm;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 跨境外部生态沙箱模拟器：
 * 1) 模拟 Amazon SP-API / TikTok Shop / Shopee 开放接口（OAuth续期、429限流、增量拉单、发货回传、平台结算账单）
 * 2) 模拟第三方海外仓 WMS HTTP API（实时物理库存镜像、出库推单返回运单号、海外仓运费账单）
 */
@Slf4j
@Service
public class CrossBorderSandboxService {

    private final AtomicBoolean simulateRateLimit429 = new AtomicBoolean(false);
    private final AtomicInteger rateLimitCounter = new AtomicInteger(0);
    private final Map<String, Map<String, Integer>> wmsPhysicalStock = new ConcurrentHashMap<>();
    private final Map<String, String> platformShipmentCallbackRecords = new ConcurrentHashMap<>();

    public CrossBorderSandboxService() {
        Map<String, Integer> usWest = new ConcurrentHashMap<>();
        usWest.put("SKU-A01", 150);
        usWest.put("SKU-A02", 80);
        usWest.put("SKU-B01", 120);
        wmsPhysicalStock.put("US_WEST", usWest);

        Map<String, Integer> seaSg = new ConcurrentHashMap<>();
        seaSg.put("SKU-A01", 90);
        seaSg.put("SKU-C01", 60);
        wmsPhysicalStock.put("SEA_SG", seaSg);
    }

    public void setSimulate429Once(boolean enabled) {
        simulateRateLimit429.set(enabled);
        rateLimitCounter.set(0);
    }

    public boolean shouldReturn429() {
        if (!simulateRateLimit429.get()) {
            return false;
        }
        // Fail first attempt with 429, succeed on retry to demonstrate exponential backoff recovery
        if (rateLimitCounter.incrementAndGet() == 1) {
            return true;
        }
        simulateRateLimit429.set(false);
        return false;
    }

    public String signPayload(String secret, String rawBody) {
        HMac hmac = new HMac(HmacAlgorithm.HmacSHA256, secret.getBytes());
        return hmac.digestHex(rawBody);
    }

    public Map<String, Object> refreshOAuthToken(String platform, String refreshToken) {
        if (refreshToken == null || refreshToken.contains("REVOKED")) {
            throw new IllegalStateException("OAuth refresh_token invalid or revoked by seller");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("platform", platform);
        res.put("access_token", platform.toLowerCase() + "_atk_" + UUID.randomUUID().toString().substring(0, 12));
        res.put("refresh_token", refreshToken);
        res.put("expires_in_seconds", 21600);
        return res;
    }

    public Map<String, Object> generateMockPlatformPayload(String platform, String site, String skuCode, int qty, boolean paid, String customPlatformOrderId) {
        String pOrderId = (customPlatformOrderId != null && !customPlatformOrderId.isBlank())
                ? customPlatformOrderId
                : switch (platform.toUpperCase()) {
            case "AMAZON" -> "114-" + (1000000 + new Random().nextInt(8999999)) + "-" + (100000 + new Random().nextInt(899999));
            case "TIKTOK" -> "TTUS-" + System.currentTimeMillis() % 100000000;
            default -> "SHPSG" + System.currentTimeMillis() % 100000000;
        };
        Map<String, Object> payload = new LinkedHashMap<>();
        if ("AMAZON".equalsIgnoreCase(platform)) {
            payload.put("AmazonOrderId", pOrderId);
            payload.put("PurchaseDate", Instant.now().toString());
            payload.put("OrderStatus", paid ? "Unshipped" : "Pending");
            payload.put("CurrencyCode", "USD");
            payload.put("OrderTotal", BigDecimal.valueOf(34.99).multiply(BigDecimal.valueOf(qty)));
            payload.put("BuyerName", "David Wilson");
            payload.put("CountryCode", "US");
            payload.put("AddressLine", "450 Sutter St, San Francisco, CA 94108");
            payload.put("Items", List.of(Map.of("SellerSKU", skuCode, "QuantityOrdered", qty, "ItemPrice", BigDecimal.valueOf(34.99))));
        } else if ("TIKTOK".equalsIgnoreCase(platform)) {
            payload.put("order_id", pOrderId);
            payload.put("create_time_epoch", Instant.now().getEpochSecond());
            payload.put("status", paid ? "AWAITING_SHIPMENT" : "UNPAID");
            payload.put("currency", "USD");
            payload.put("total_amount", BigDecimal.valueOf(29.99).multiply(BigDecimal.valueOf(qty)));
            payload.put("recipient_name", "Sophia Chen");
            payload.put("region_code", "US");
            payload.put("full_address", "200 Park Ave, New York, NY 10166");
            payload.put("line_items", List.of(Map.of("seller_sku", skuCode, "quantity", qty, "sale_price", BigDecimal.valueOf(29.99))));
        } else {
            payload.put("order_sn", pOrderId);
            payload.put("create_time", Instant.now().getEpochSecond());
            payload.put("order_status", paid ? "READY_TO_SHIP" : "UNPAID");
            payload.put("currency", "SGD");
            payload.put("total_amount", BigDecimal.valueOf(48.00).multiply(BigDecimal.valueOf(qty)));
            payload.put("buyer_username", "Lim Jia Wei");
            payload.put("recipient_country", "SG");
            payload.put("recipient_address", "10 Bayfront Ave, Singapore 018956");
            payload.put("item_list", List.of(Map.of("item_sku", skuCode, "model_quantity_purchased", qty, "model_discounted_price", BigDecimal.valueOf(48.00))));
        }
        return payload;
    }

    public boolean pushTrackingToPlatform(String platform, String platformOrderId, String carrier, String trackingNo) {
        if (shouldReturn429()) {
            throw new RateLimit429Exception("HTTP 429 Too Many Requests from " + platform + " Open API");
        }
        platformShipmentCallbackRecords.put(platform + ":" + platformOrderId, carrier + ":" + trackingNo);
        log.info("[MockPlatform] tracking synced platform={} order={} carrier={} tracking={}", platform, platformOrderId, carrier, trackingNo);
        return true;
    }

    public Map<String, Integer> queryWmsPhysicalStock(String warehouseCode) {
        return new LinkedHashMap<>(wmsPhysicalStock.getOrDefault(warehouseCode, Collections.emptyMap()));
    }

    public void adjustWmsPhysicalStockForDemo(String warehouseCode, String skuCode, int newPhysicalStock) {
        wmsPhysicalStock.computeIfAbsent(warehouseCode, k -> new ConcurrentHashMap<>()).put(skuCode, newPhysicalStock);
    }

    public WmsOutboundReceipt pushOutboundToWms(String warehouseCode, String orderNo, String countryCode) {
        String carrier = "SG".equalsIgnoreCase(countryCode) ? "NINJAVAN" : "USPS";
        String outboundNo = "WMS-OUT-" + warehouseCode + "-" + (10000 + new Random().nextInt(89999));
        String trackingNo = "SG".equalsIgnoreCase(countryCode)
                ? "NVSG" + System.currentTimeMillis() % 1000000000L
                : "94001118" + (100000000000L + Math.abs(new Random().nextLong() % 899999999999L));
        log.info("[MockWMS] outbound accepted wh={} order={} outboundNo={} tracking={}", warehouseCode, orderNo, outboundNo, trackingNo);
        return WmsOutboundReceipt.builder()
                .warehouseCode(warehouseCode)
                .wmsOutboundNo(outboundNo)
                .carrierCode(carrier)
                .trackingNo(trackingNo)
                .build();
    }

    public List<MockBillItem> pullDailyBillsForOrder(String orderNo, String platform, String currency, BigDecimal orderAmount, boolean abnormalFreight) {
        BigDecimal commissionRate = "SHOPEE".equalsIgnoreCase(platform) ? new BigDecimal("0.09") : new BigDecimal("0.15");
        BigDecimal commission = orderAmount.multiply(commissionRate).setScale(2, java.math.RoundingMode.HALF_UP);
        BigDecimal wmsFreight = abnormalFreight
                ? new BigDecimal("28.50")
                : ("SGD".equalsIgnoreCase(currency) ? new BigDecimal("5.50") : new BigDecimal("7.20"));
        BigDecimal wmsOp = new BigDecimal("1.50");
        return List.of(
                new MockBillItem(orderNo, "PAYOUT", currency, orderAmount, platform + "-PAY-" + orderNo),
                new MockBillItem(orderNo, "COMMISSION", currency, commission, platform + "-COM-" + orderNo),
                new MockBillItem(orderNo, "WMS_OP", currency, wmsOp, "WMS-OP-" + orderNo),
                new MockBillItem(orderNo, "WMS_FREIGHT", currency, wmsFreight, "WMS-FRT-" + orderNo)
        );
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class WmsOutboundReceipt {
        private String warehouseCode;
        private String wmsOutboundNo;
        private String carrierCode;
        private String trackingNo;
    }

    @Data
    @AllArgsConstructor
    @NoArgsConstructor
    public static class MockBillItem {
        private String orderNo;
        private String feeType;
        private String currency;
        private BigDecimal amount;
        private String refNo;
    }

    public static class RateLimit429Exception extends RuntimeException {
        public RateLimit429Exception(String message) {
            super(message);
        }
    }
}
