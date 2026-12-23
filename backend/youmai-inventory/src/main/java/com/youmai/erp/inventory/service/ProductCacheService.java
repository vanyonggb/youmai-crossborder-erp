package com.youmai.erp.inventory.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.redis.RedisDistributedLock;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.entity.MdmProductSpu;
import com.youmai.erp.inventory.mapper.MdmProductSkuMapper;
import com.youmai.erp.inventory.mapper.MdmProductSpuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 商品 SKU Redis + MySQL 二级缓存服务：
 * - 防击穿：Redis 分布式锁重建缓存
 * - 防雪崩：基础 30min + 随机 ±5min TTL
 * - 防穿透：空对象短 TTL 缓存
 * - 缓存一致性：先更新 MySQL，再删除 Redis 缓存
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductCacheService {

    private static final String NULL_MARKER = "__NULL__";
    private final MdmProductSkuMapper skuMapper;
    private final MdmProductSpuMapper spuMapper;
    private final StringRedisTemplate redisTemplate;
    private final RedisDistributedLock distributedLock;
    private final ObjectMapper objectMapper;
    private final Random random = new Random();

    private final AtomicLong cacheHits = new AtomicLong();
    private final AtomicLong cacheMisses = new AtomicLong();

    public MdmProductSku getSkuByCode(Long tenantId, String skuCode) {
        String key = buildSkuKey(tenantId, skuCode);
        String cached = redisTemplate.opsForValue().get(key);
        if (StringUtils.hasText(cached)) {
            cacheHits.incrementAndGet();
            if (NULL_MARKER.equals(cached)) {
                return null;
            }
            try {
                return objectMapper.readValue(cached, MdmProductSku.class);
            } catch (Exception e) {
                log.warn("Deserialize SKU cache failed, reloading from DB: {}", skuCode);
            }
        }

        cacheMisses.incrementAndGet();
        String lockKey = "erp:lock:sku:" + tenantId + ":" + skuCode;
        return distributedLock.executeWithLock(lockKey, 2000, 5000, () -> {
            // Double check after acquiring lock
            String again = redisTemplate.opsForValue().get(key);
            if (StringUtils.hasText(again)) {
                if (NULL_MARKER.equals(again)) return null;
                try {
                    return objectMapper.readValue(again, MdmProductSku.class);
                } catch (Exception ignored) {}
            }
            MdmProductSku sku = skuMapper.selectOne(
                    new LambdaQueryWrapper<MdmProductSku>()
                            .eq(MdmProductSku::getTenantId, tenantId)
                            .eq(MdmProductSku::getSkuCode, skuCode)
                            .eq(MdmProductSku::getDeleted, 0)
            );
            if (sku == null) {
                // Short TTL null marker against cache penetration
                redisTemplate.opsForValue().set(key, NULL_MARKER, Duration.ofSeconds(60));
                return null;
            }
            try {
                long ttlSeconds = 1800L + (random.nextInt(601) - 300); // 30min ± 5min
                redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(sku), Duration.ofSeconds(ttlSeconds));
            } catch (Exception e) {
                log.warn("Write SKU cache failed: {}", skuCode, e);
            }
            return sku;
        });
    }

    public MdmProductSku updateSkuPricing(Long skuId, BigDecimal purchaseCostCny, BigDecimal salePriceUsd) {
        MdmProductSku sku = skuMapper.selectById(skuId);
        if (sku == null) {
            throw new BizException(404, "SKU不存在: " + skuId);
        }
        if (purchaseCostCny != null) {
            sku.setPurchaseCostCny(purchaseCostCny);
        }
        if (salePriceUsd != null) {
            sku.setSalePriceUsd(salePriceUsd);
        }
        // 1. 先更新 MySQL
        skuMapper.updateById(sku);
        // 2. 再删除 Redis 缓存
        redisTemplate.delete(buildSkuKey(sku.getTenantId(), sku.getSkuCode()));
        return sku;
    }

    /**
     * 移动加权平均法更新 SKU 采购成本或头程均摊运费，并失效 Redis 缓存
     */
    public MdmProductSku updateWeightedCost(Long skuId, BigDecimal newPurchaseCostCny, BigDecimal newHeadFreightCny) {
        MdmProductSku sku = skuMapper.selectById(skuId);
        if (sku == null) {
            throw new BizException(404, "SKU不存在: " + skuId);
        }
        if (newPurchaseCostCny != null) {
            sku.setPurchaseCostCny(newPurchaseCostCny);
        }
        if (newHeadFreightCny != null) {
            sku.setHeadFreightCny(newHeadFreightCny);
        }
        skuMapper.updateById(sku);
        redisTemplate.delete(buildSkuKey(sku.getTenantId(), sku.getSkuCode()));
        return sku;
    }

    public MdmProductSku getSkuById(Long skuId) {
        return skuMapper.selectById(skuId);
    }

    public List<MdmProductSku> listAllSkus() {
        return skuMapper.selectList(
                new LambdaQueryWrapper<MdmProductSku>()
                        .eq(MdmProductSku::getTenantId, AuthContextHolder.getTenantId())
                        .eq(MdmProductSku::getDeleted, 0)
                        .orderByAsc(MdmProductSku::getId)
        );
    }

    public List<MdmProductSpu> listAllSpus() {
        return spuMapper.selectList(
                new LambdaQueryWrapper<MdmProductSpu>()
                        .eq(MdmProductSpu::getTenantId, AuthContextHolder.getTenantId())
                        .eq(MdmProductSpu::getDeleted, 0)
                        .orderByAsc(MdmProductSpu::getId)
        );
    }

    public double getCacheHitRate() {
        long hits = cacheHits.get();
        long total = hits + cacheMisses.get();
        return total == 0 ? 0.0 : (hits * 100.0) / total;
    }

    private String buildSkuKey(Long tenantId, String skuCode) {
        return "erp:sku:" + tenantId + ":" + skuCode;
    }
}
