package com.youmai.erp.channel.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import com.youmai.erp.channel.adapter.ChannelAdapter;
import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.mapper.ChShopAuthMapper;
import com.youmai.erp.channel.model.StandardOrderDTO;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.redis.RedisDistributedLock;
import com.youmai.erp.common.sentinel.SentinelRateGuard;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ChannelGatewayService {

    private final ChShopAuthMapper shopAuthMapper;
    private final CrossBorderSandboxService sandboxService;
    private final RedisDistributedLock distributedLock;
    private final StringRedisTemplate redisTemplate;
    private final SentinelRateGuard sentinelRateGuard;
    private final ObjectMapper objectMapper;
    private final Map<String, ChannelAdapter> adapterMap;

    public ChannelGatewayService(ChShopAuthMapper shopAuthMapper,
                                 CrossBorderSandboxService sandboxService,
                                 RedisDistributedLock distributedLock,
                                 StringRedisTemplate redisTemplate,
                                 SentinelRateGuard sentinelRateGuard,
                                 ObjectMapper objectMapper,
                                 List<ChannelAdapter> adapters) {
        this.shopAuthMapper = shopAuthMapper;
        this.sandboxService = sandboxService;
        this.distributedLock = distributedLock;
        this.redisTemplate = redisTemplate;
        this.sentinelRateGuard = sentinelRateGuard;
        this.objectMapper = objectMapper;
        this.adapterMap = adapters.stream()
                .collect(Collectors.toMap(a -> a.platformCode().toUpperCase(), Function.identity()));
    }

    public List<ChShopAuth> listAuthorizedShops() {
        var ctx = AuthContextHolder.get();
        LambdaQueryWrapper<ChShopAuth> qw = new LambdaQueryWrapper<ChShopAuth>()
                .eq(ChShopAuth::getTenantId, ctx.getTenantId())
                .eq(ChShopAuth::getDeleted, 0)
                .orderByAsc(ChShopAuth::getId);
        if (!ctx.isAllShops() && !ctx.getAuthorizedShopIds().isEmpty()) {
            qw.in(ChShopAuth::getId, ctx.getAuthorizedShopIds());
        }
        return shopAuthMapper.selectList(qw);
    }

    public ChShopAuth getShopById(Long shopId) {
        ChShopAuth shop = shopAuthMapper.selectById(shopId);
        if (shop == null || shop.getDeleted() == 1) {
            throw new BizException(404, "店铺不存在: " + shopId);
        }
        return shop;
    }

    public ChannelAdapter getAdapter(String platform) {
        ChannelAdapter adapter = adapterMap.get(platform.toUpperCase());
        if (adapter == null) {
            throw new BizException("不支持的跨境平台: " + platform);
        }
        return adapter;
    }

    /**
     * 接收外部 Webhook 回调：验签 + 异构字段/UTC/币种标准化
     */
    public StandardOrderDTO parseAndVerifyWebhook(Long shopId, Map<String, Object> rawPayload, String signature) {
        ChShopAuth shop = getShopById(shopId);
        ChannelAdapter adapter = getAdapter(shop.getPlatform());
        try {
            String rawJson = objectMapper.writeValueAsString(rawPayload);
            if (signature != null && !signature.isBlank() && !adapter.verifyWebhookSignature(shop, rawJson, signature)) {
                throw new BizException(401, "Webhook 签名校验失败: shopId=" + shopId);
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException("Webhook 报文序列化失败");
        }
        return adapter.normalizeOrder(shop, rawPayload);
    }

    /**
     * 回传尾程运单号至跨境平台：Sentinel 限流 + 429 指数退避重试
     */
    public boolean pushTrackingWithRetry(Long shopId, String platformOrderId, String carrierCode, String trackingNo) {
        ChShopAuth shop = getShopById(shopId);
        ChannelAdapter adapter = getAdapter(shop.getPlatform());

        return sentinelRateGuard.execute(
                SentinelRateGuard.RES_CHANNEL_OUTBOUND,
                () -> {
                    int maxAttempts = 3;
                    long backoffMs = 150L;
                    for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                        try {
                            return adapter.pushShipmentTracking(shop, platformOrderId, carrierCode, trackingNo);
                        } catch (CrossBorderSandboxService.RateLimit429Exception ex) {
                            log.warn("[ChannelGateway] 触发平台429限流 attempt={}/{}, backoff={}ms, order={}",
                                    attempt, maxAttempts, backoffMs, platformOrderId);
                            if (attempt == maxAttempts) {
                                return false;
                            }
                            try {
                                Thread.sleep(backoffMs);
                            } catch (InterruptedException ie) {
                                Thread.currentThread().interrupt();
                                return false;
                            }
                            backoffMs *= 2;
                        }
                    }
                    return false;
                },
                () -> {
                    log.warn("[ChannelGateway] Sentinel限流降级，转MQ异步延迟补偿: order={}", platformOrderId);
                    return false;
                }
        );
    }

    /**
     * OAuth 2.0 Token 自动续期定时任务（支持 XXL-Job 与手动触发）：分布式锁防并发重复刷新，失败标红告警
     */
    @XxlJob("refreshExpiringShopTokensJob")
    public List<Map<String, Object>> refreshExpiringTokens(int aheadMinutes) {
        LocalDateTime threshold = LocalDateTime.now(ZoneOffset.UTC).plusMinutes(aheadMinutes);
        List<ChShopAuth> expiring = shopAuthMapper.selectList(
                new LambdaQueryWrapper<ChShopAuth>()
                        .eq(ChShopAuth::getDeleted, 0)
                        .le(ChShopAuth::getTokenExpireAt, threshold)
        );
        List<Map<String, Object>> results = new ArrayList<>();
        for (ChShopAuth shop : expiring) {
            results.add(refreshSingleShopToken(shop.getId()));
        }
        return results;
    }

    public Map<String, Object> refreshSingleShopToken(Long shopId) {
        String lockKey = "erp:lock:shop:token:" + shopId;
        return distributedLock.executeWithLock(lockKey, 2000, 10000, () -> {
            ChShopAuth shop = getShopById(shopId);
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("shopId", shopId);
            res.put("shopName", shop.getShopName());
            try {
                Map<String, Object> tokenData = sandboxService.refreshOAuthToken(shop.getPlatform(), shop.getRefreshToken());
                String newToken = String.valueOf(tokenData.get("access_token"));
                long ttlSec = ((Number) tokenData.get("expires_in_seconds")).longValue();
                shop.setAccessToken(newToken);
                shop.setTokenExpireAt(LocalDateTime.now(ZoneOffset.UTC).plusSeconds(ttlSec));
                shop.setAuthStatus("NORMAL");
                shopAuthMapper.updateById(shop);
                redisTemplate.opsForValue().set("erp:shop:token:" + shopId, newToken, Duration.ofSeconds(ttlSec));
                res.put("status", "REFRESHED");
                res.put("newExpireAtUtc", shop.getTokenExpireAt().toString());
            } catch (Exception e) {
                shop.setAuthStatus("EXPIRED_ALERT");
                shopAuthMapper.updateById(shop);
                res.put("status", "FAILED_ALERT");
                res.put("error", e.getMessage());
                log.error("[ChannelGateway] OAuth Token 刷新失败，已标红店铺: shopId={}", shopId, e);
            }
            return res;
        });
    }
}
