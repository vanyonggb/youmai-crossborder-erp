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
public class ShopeeOpenApiAdapter implements ChannelAdapter {

    private final CrossBorderSandboxService sandboxService;

    @Override
    public String platformCode() {
        return "SHOPEE";
    }

    @Override
    public boolean verifyWebhookSignature(ChShopAuth shop, String rawBody, String signature) {
        String expected = sandboxService.signPayload(shop.getWebhookSecret(), rawBody);
        return expected.equalsIgnoreCase(signature);
    }

    @Override
    @SuppressWarnings("unchecked")
    public StandardOrderDTO normalizeOrder(ChShopAuth shop, Map<String, Object> raw) {
        String status = String.valueOf(raw.getOrDefault("order_status", "READY_TO_SHIP"));
        boolean paid = !"UNPAID".equalsIgnoreCase(status);
        long epoch = raw.get("create_time") instanceof Number n ? n.longValue() : Instant.now().getEpochSecond();

        List<StandardOrderDTO.StandardOrderItem> items = new ArrayList<>();
        List<Map<String, Object>> rawItems = (List<Map<String, Object>>) raw.getOrDefault("item_list", List.of());
        for (Map<String, Object> it : rawItems) {
            items.add(StandardOrderDTO.StandardOrderItem.builder()
                    .skuCode(String.valueOf(it.get("item_sku")))
                    .qty(((Number) it.get("model_quantity_purchased")).intValue())
                    .unitPrice(new BigDecimal(String.valueOf(it.get("model_discounted_price"))))
                    .build());
        }

        return StandardOrderDTO.builder()
                .tenantId(shop.getTenantId())
                .shopId(shop.getId())
                .platform("SHOPEE")
                .site(shop.getSite())
                .platformOrderId(String.valueOf(raw.get("order_sn")))
                .paid(paid)
                .buyerName(String.valueOf(raw.getOrDefault("buyer_username", "Shopee Buyer")))
                .countryCode(String.valueOf(raw.getOrDefault("recipient_country", "SG")))
                .addressDetail(String.valueOf(raw.getOrDefault("recipient_address", "")))
                .currency(String.valueOf(raw.getOrDefault("currency", "SGD")))
                .totalAmount(new BigDecimal(String.valueOf(raw.getOrDefault("total_amount", "0"))))
                .payTimeUtc(paid ? LocalDateTime.ofInstant(Instant.ofEpochSecond(epoch), ZoneOffset.UTC) : null)
                .items(items)
                .build();
    }

    @Override
    public boolean pushShipmentTracking(ChShopAuth shop, String platformOrderId, String carrierCode, String trackingNo) {
        return sandboxService.pushTrackingToPlatform("SHOPEE", platformOrderId, carrierCode, trackingNo);
    }
}
