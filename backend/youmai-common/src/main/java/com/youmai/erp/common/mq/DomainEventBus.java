package com.youmai.erp.common.mq;

import java.time.Duration;

/**
 * 领域事件与异步消息 SPI：
 * - local profile: Spring ApplicationEvent + 延迟调度器（免 Docker 本机直接跑通）
 * - cloud profile: RocketMQ 事务消息 / 延迟消息 / 削峰队列
 */
public interface DomainEventBus {

    void publish(String topic, Object event);

    void publishDelayed(String topic, Object event, Duration delay);
}
