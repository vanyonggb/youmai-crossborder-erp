package com.youmai.erp.common.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 生产 cloud 模式下的 RocketMQ 消息总线（支持普通异步削峰、事务与延迟投递）
 */
@Slf4j
@Primary
@Component("rocketMqDomainEventBus")
@ConditionalOnProperty(prefix = "youmai.rocketmq", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
public class RocketMqDomainEventBus implements DomainEventBus {

    private final RocketMQTemplate rocketMQTemplate;

    @Override
    public void publish(String topic, Object event) {
        log.info("[RocketMQ] syncSend topic={}", topic);
        rocketMQTemplate.syncSend(topic, MessageBuilder.withPayload(event).build());
    }

    @Override
    public void publishDelayed(String topic, Object event, Duration delay) {
        // RocketMQ delayLevel: 3=10s, 14=10m, 16=30m
        int delayLevel = delay.toMinutes() >= 15 ? 16 : (delay.toMinutes() >= 5 ? 14 : 3);
        log.info("[RocketMQ] syncSendDelay topic={} delayLevel={}", topic, delayLevel);
        rocketMQTemplate.syncSend(topic, MessageBuilder.withPayload(event).build(), 3000, delayLevel);
    }
}
