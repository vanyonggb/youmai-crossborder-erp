package com.youmai.erp.inventory.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StockChangedEvent {
    private Long tenantId;
    private String orderNo;
    private Long warehouseId;
    private Long skuId;
    private String skuCode;
    private String bizType; // LOCK / RELEASE / DEDUCT
    private int qty;
    private String remark;
}
