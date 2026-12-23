package com.youmai.erp.common.redis;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * 基于 Redis SET NX PX + Lua CAS 释放的轻量分布式锁（兼容 Redis 3.0 ~ 7.x）
 */
@Component
@RequiredArgsConstructor
public class RedisDistributedLock {

    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;

    public String tryLock(String lockKey, long leaseMillis) {
        String token = UUID.randomUUID().toString();
        Boolean ok = redisTemplate.opsForValue().setIfAbsent(lockKey, token, Duration.ofMillis(leaseMillis));
        return Boolean.TRUE.equals(ok) ? token : null;
    }

    public void unlock(String lockKey, String token) {
        if (token == null) {
            return;
        }
        redisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(lockKey), token);
    }

    public <T> T executeWithLock(String lockKey, long waitMillis, long leaseMillis, Supplier<T> action) {
        long deadline = System.currentTimeMillis() + waitMillis;
        String token = null;
        while (System.currentTimeMillis() <= deadline) {
            token = tryLock(lockKey, leaseMillis);
            if (token != null) {
                break;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("获取分布式锁被中断: " + lockKey, e);
            }
        }
        if (token == null) {
            throw new IllegalStateException("获取分布式锁超时: " + lockKey);
        }
        try {
            return action.get();
        } finally {
            unlock(lockKey, token);
        }
    }
}
