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
public class TikTokShopAdapter implements ChannelAdapter {

    private final CrossBorderSandboxService sandboxService;

    @Override
    public String platformCode() {
        return "TIKTOK";
    }

    @Override
    public boolean verifyWebhookSignature(ChShopAuth shop, String rawBody, String signature) {
        String expected = sandboxService.signPayload(shop.getWebhookSecret(), rawBody);
        return expected.equalsIgnoreCase(signature);
    }

    @Override
    @SuppressWarnings("unchecked")
    public StandardOrderDTO normalizeOrder(ChShopAuth shop, Map<String, Object> raw) {
        String status = String.valueOf(raw.getOrDefault("status", "AWAITING_SHIPMENT"));
        boolean paid = !"UNPAID".equalsIgnoreCase(status);
        long epoch = raw.get("create_time_epoch") instanceof Number n ? n.longValue() : Instant.now().getEpochSecond();

        List<StandardOrderDTO.StandardOrderItem> items = new ArrayList<>();
        List<Map<String, Object>> rawItems = (List<Map<String, Object>>) raw.getOrDefault("line_items", List.of());
        for (Map<String, Object> it : rawItems) {
            items.add(StandardOrderDTO.StandardOrderItem.builder()
                    .skuCode(String.valueOf(it.get("seller_sku")))
                    .qty(((Number) it.get("quantity")).intValue())
                    .unitPrice(new BigDecimal(String.valueOf(it.get("sale_price"))))
                    .build());
        }

        return StandardOrderDTO.builder()
                .tenantId(shop.getTenantId())
                .shopId(shop.getId())
                .platform("TIKTOK")
                .site(shop.getSite())
                .platformOrderId(String.valueOf(raw.get("order_id")))
                .paid(paid)
                .buyerName(String.valueOf(raw.getOrDefault("recipient_name", "TikTok Buyer")))
                .countryCode(String.valueOf(raw.getOrDefault("region_code", "US")))
                .addressDetail(String.valueOf(raw.getOrDefault("full_address", "")))
                .currency(String.valueOf(raw.getOrDefault("currency", "USD")))
                .totalAmount(new BigDecimal(String.valueOf(raw.getOrDefault("total_amount", "0"))))
                .payTimeUtc(paid ? LocalDateTime.ofInstant(Instant.ofEpochSecond(epoch), ZoneOffset.UTC) : null)
                .items(items)
                .build();
    }

    @Override
    public boolean pushShipmentTracking(ChShopAuth shop, String platformOrderId, String carrierCode, String trackingNo) {
        return sandboxService.pushTrackingToPlatform("TIKTOK", platformOrderId, carrierCode, trackingNo);
    }
}
