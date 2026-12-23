package com.youmai.erp.channel.adapter;

import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.model.StandardOrderDTO;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class AmazonSpApiAdapter implements ChannelAdapter {

    private final CrossBorderSandboxService sandboxService;

    @Override
    public String platformCode() {
        return "AMAZON";
    }

    @Override
    public boolean verifyWebhookSignature(ChShopAuth shop, String rawBody, String signature) {
        String expected = sandboxService.signPayload(shop.getWebhookSecret(), rawBody);
        return expected.equalsIgnoreCase(signature);
    }

    @Override
    @SuppressWarnings("unchecked")
    public StandardOrderDTO normalizeOrder(ChShopAuth shop, Map<String, Object> raw) {
        String status = String.valueOf(raw.getOrDefault("OrderStatus", "Unshipped"));
        boolean paid = !"Pending".equalsIgnoreCase(status);
        Instant purchaseInstant = raw.get("PurchaseDate") != null
                ? Instant.parse(String.valueOf(raw.get("PurchaseDate")))
                : Instant.now();

        List<StandardOrderDTO.StandardOrderItem> items = new ArrayList<>();
        List<Map<String, Object>> rawItems = (List<Map<String, Object>>) raw.getOrDefault("Items", List.of());
        for (Map<String, Object> it : rawItems) {
            items.add(StandardOrderDTO.StandardOrderItem.builder()
                    .skuCode(String.valueOf(it.get("SellerSKU")))
                    .qty(((Number) it.get("QuantityOrdered")).intValue())
                    .unitPrice(new BigDecimal(String.valueOf(it.get("ItemPrice"))))
                    .build());
        }

        return StandardOrderDTO.builder()
                .tenantId(shop.getTenantId())
                .shopId(shop.getId())
                .platform("AMAZON")
                .site(shop.getSite())
                .platformOrderId(String.valueOf(raw.get("AmazonOrderId")))
                .paid(paid)
                .buyerName(String.valueOf(raw.getOrDefault("BuyerName", "Amazon Buyer")))
                .countryCode(String.valueOf(raw.getOrDefault("CountryCode", "US")))
                .addressDetail(String.valueOf(raw.getOrDefault("AddressLine", "")))
                .currency(String.valueOf(raw.getOrDefault("CurrencyCode", "USD")))
                .totalAmount(new BigDecimal(String.valueOf(raw.getOrDefault("OrderTotal", "0"))))
                .payTimeUtc(paid ? LocalDateTime.ofInstant(purchaseInstant, ZoneOffset.UTC) : null)
                .items(items)
                .build();
    }

    @Override
    public boolean pushShipmentTracking(ChShopAuth shop, String platformOrderId, String carrierCode, String trackingNo) {
        return sandboxService.pushTrackingToPlatform("AMAZON", platformOrderId, carrierCode, trackingNo);
    }
}
