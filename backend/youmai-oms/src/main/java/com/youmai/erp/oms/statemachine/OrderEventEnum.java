package com.youmai.erp.oms.statemachine;

public enum OrderEventEnum {
    PAY_CONFIRMED,
    ALLOCATE_AND_PUSH,
    HOLD_FOR_AUDIT,
    MANUAL_APPROVE_PUSH,
    WMS_SHIPPED,
    BUYER_DELIVERED,
    CANCEL_ORDER,
    OPEN_AFTER_SALE
}
