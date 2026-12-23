package com.youmai.erp.oms.statemachine;

public enum OrderStatusEnum {
    WAIT_PAY,
    WAIT_ALLOCATE,
    MANUAL_HOLD,
    PUSHED_WMS,
    SHIPPED,
    COMPLETED,
    CANCELLED,
    AFTER_SALE
}
