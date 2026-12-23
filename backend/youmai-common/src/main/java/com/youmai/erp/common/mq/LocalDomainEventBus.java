package com.youmai.erp.common.mq;

import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@ConditionalOnMissingBean(name = "rocketMqDomainEventBus")
@RequiredArgsConstructor
public class LocalDomainEventBus implements DomainEventBus {

    private final ApplicationEventPublisher eventPublisher;
    private final ScheduledExecutorService delayScheduler = Executors.newScheduledThreadPool(2);

    @Override
    public void publish(String topic, Object event) {
        log.debug("[LocalEventBus] publish topic={} event={}", topic, event.getClass().getSimpleName());
        eventPublisher.publishEvent(event);
    }

    @Override
    public void publishDelayed(String topic, Object event, Duration delay) {
        long ms = Math.max(delay.toMillis(), 100);
        log.debug("[LocalEventBus] schedule delayed topic={} delayMs={}", topic, ms);
        delayScheduler.schedule(() -> {
            try {
                eventPublisher.publishEvent(event);
            } catch (Exception e) {
                log.error("[LocalEventBus] delayed event failed topic={}", topic, e);
            }
        }, ms, TimeUnit.MILLISECONDS);
    }

    @PreDestroy
    public void shutdown() {
        delayScheduler.shutdownNow();
    }
}
