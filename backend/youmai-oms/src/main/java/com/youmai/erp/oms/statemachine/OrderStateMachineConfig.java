package com.youmai.erp.oms.statemachine;

import com.alibaba.cola.statemachine.StateMachine;
import com.alibaba.cola.statemachine.StateMachineFactory;
import com.alibaba.cola.statemachine.builder.StateMachineBuilder;
import com.alibaba.cola.statemachine.builder.StateMachineBuilderFactory;
import lombok.AllArgsConstructor;
import lombok.Data;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 基于阿里开源 COLA 状态机组件（cola-component-statemachine）统一定义跨境订单合法流转矩阵
 */
@Configuration
public class OrderStateMachineConfig {

    public static final String MACHINE_ID = "youmaiCrossBorderOrderSM";

    @Data
    @AllArgsConstructor
    public static class OrderTransitionCtx {
        private String orderNo;
        private String operator;
        private String remark;
    }

    @Bean
    public StateMachine<OrderStatusEnum, OrderEventEnum, OrderTransitionCtx> crossBorderOrderStateMachine() {
        try {
            StateMachine<OrderStatusEnum, OrderEventEnum, OrderTransitionCtx> existing = StateMachineFactory.get(MACHINE_ID);
            if (existing != null) {
                return existing;
            }
        } catch (Exception ignored) {
            // Not registered yet
        }
        StateMachineBuilder<OrderStatusEnum, OrderEventEnum, OrderTransitionCtx> builder =
                StateMachineBuilderFactory.create();

        // WAIT_PAY -> WAIT_ALLOCATE / CANCELLED
        builder.externalTransition()
                .from(OrderStatusEnum.WAIT_PAY).to(OrderStatusEnum.WAIT_ALLOCATE)
                .on(OrderEventEnum.PAY_CONFIRMED);
        builder.externalTransition()
                .from(OrderStatusEnum.WAIT_PAY).to(OrderStatusEnum.CANCELLED)
                .on(OrderEventEnum.CANCEL_ORDER);

        // WAIT_ALLOCATE -> PUSHED_WMS / MANUAL_HOLD / CANCELLED
        builder.externalTransition()
                .from(OrderStatusEnum.WAIT_ALLOCATE).to(OrderStatusEnum.PUSHED_WMS)
                .on(OrderEventEnum.ALLOCATE_AND_PUSH);
        builder.externalTransition()
                .from(OrderStatusEnum.WAIT_ALLOCATE).to(OrderStatusEnum.MANUAL_HOLD)
                .on(OrderEventEnum.HOLD_FOR_AUDIT);
        builder.externalTransition()
                .from(OrderStatusEnum.WAIT_ALLOCATE).to(OrderStatusEnum.CANCELLED)
                .on(OrderEventEnum.CANCEL_ORDER);

        // MANUAL_HOLD -> PUSHED_WMS / CANCELLED
        builder.externalTransition()
                .from(OrderStatusEnum.MANUAL_HOLD).to(OrderStatusEnum.PUSHED_WMS)
                .on(OrderEventEnum.MANUAL_APPROVE_PUSH);
        builder.externalTransition()
                .from(OrderStatusEnum.MANUAL_HOLD).to(OrderStatusEnum.CANCELLED)
                .on(OrderEventEnum.CANCEL_ORDER);

        // PUSHED_WMS -> SHIPPED
        builder.externalTransition()
                .from(OrderStatusEnum.PUSHED_WMS).to(OrderStatusEnum.SHIPPED)
                .on(OrderEventEnum.WMS_SHIPPED);

        // SHIPPED -> COMPLETED / AFTER_SALE
        builder.externalTransition()
                .from(OrderStatusEnum.SHIPPED).to(OrderStatusEnum.COMPLETED)
                .on(OrderEventEnum.BUYER_DELIVERED);
        builder.externalTransition()
                .from(OrderStatusEnum.SHIPPED).to(OrderStatusEnum.AFTER_SALE)
                .on(OrderEventEnum.OPEN_AFTER_SALE);

        return builder.build(MACHINE_ID);
    }
}
