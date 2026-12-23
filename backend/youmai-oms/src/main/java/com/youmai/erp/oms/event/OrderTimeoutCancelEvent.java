package com.youmai.erp.oms.event;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class OrderTimeoutCancelEvent {
    private String orderNo;
}
