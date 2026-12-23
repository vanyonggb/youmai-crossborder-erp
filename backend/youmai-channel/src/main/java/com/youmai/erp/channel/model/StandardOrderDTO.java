package com.youmai.erp.channel.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 渠道适配器统一输出的中台标准跨境订单模型（已收口时区UTC、币种与字段差异）
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StandardOrderDTO {
    private Long tenantId;
    private Long shopId;
    private String platform;
    private String site;
    private String platformOrderId;
    private boolean paid;
    private String buyerName;
    private String countryCode;
    private String addressDetail;
    private String currency;
    private BigDecimal totalAmount;
    private LocalDateTime payTimeUtc;
    private List<StandardOrderItem> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class StandardOrderItem {
        private String skuCode;
        private Integer qty;
        private BigDecimal unitPrice;
    }
}
