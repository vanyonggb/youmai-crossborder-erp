package com.youmai.erp.inventory.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.mq.DomainEventBus;
import com.youmai.erp.common.redis.RedisDistributedLock;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.entity.InvStockFlow;
import com.youmai.erp.inventory.entity.InvWarehouse;
import com.youmai.erp.inventory.event.StockChangedEvent;
import com.youmai.erp.inventory.mapper.InvOverseasStockMapper;
import com.youmai.erp.inventory.mapper.InvStockFlowMapper;
import com.youmai.erp.inventory.mapper.InvWarehouseMapper;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 海外仓共享库存核心服务：
 * 1) Redis Lua 脚本原子预占库存（防并发超卖 + 按 orderNo+skuId 幂等防重扣）
 * 2) 异步落库 MySQL 与 inv_stock_flow 幂等流水
 * 3) XXL-Job 每日与第三方海外仓 HTTP API 核对实物镜像差异
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OverseasStockService {

    /**
     * KEYS[1] = erp:stock:{warehouseId}:{skuId} (Hash: available, locked)
     * KEYS[2] = erp:stock:idem:{orderNo}:{skuId} (String 幂等防重键)
     * ARGV[1] = qty
     * 返回值: 1=预占成功, 0=幂等重复请求已放行, -1=可用库存不足, -2=缓存尚未预热
     */
    private static final DefaultRedisScript<Long> LOCK_STOCK_LUA = new DefaultRedisScript<>(
            "if redis.call('exists', KEYS[2]) == 1 then return 0 end " +
            "local avail = redis.call('hget', KEYS[1], 'available') " +
            "if not avail then return -2 end " +
            "local qty = tonumber(ARGV[1]) " +
            "if tonumber(avail) < qty then return -1 end " +
            "redis.call('hincrby', KEYS[1], 'available', -qty) " +
            "redis.call('hincrby', KEYS[1], 'locked', qty) " +
            "redis.call('setex', KEYS[2], 86400, tostring(qty)) " +
            "return 1",
            Long.class
    );

    /**
     * KEYS[1] = erp:stock:{warehouseId}:{skuId}
     * KEYS[2] = erp:stock:idem:{orderNo}:{skuId}
     * KEYS[3] = erp:stock:rel:{orderNo}:{skuId}
     * ARGV[1] = qty
     */
    private static final DefaultRedisScript<Long> RELEASE_STOCK_LUA = new DefaultRedisScript<>(
            "if redis.call('exists', KEYS[3]) == 1 then return 0 end " +
            "local qty = tonumber(ARGV[1]) " +
            "if redis.call('hexists', KEYS[1], 'available') == 1 then " +
            "  redis.call('hincrby', KEYS[1], 'available', qty) " +
            "  local curLocked = tonumber(redis.call('hget', KEYS[1], 'locked') or '0') " +
            "  local dec = math.min(curLocked, qty) " +
            "  redis.call('hincrby', KEYS[1], 'locked', -dec) " +
            "end " +
            "redis.call('del', KEYS[2]) " +
            "redis.call('setex', KEYS[3], 86400, '1') " +
            "return 1",
            Long.class
    );

    public static final String TOPIC_STOCK_CHANGED = "youmai-stock-changed";

    private final InvOverseasStockMapper stockMapper;
    private final InvStockFlowMapper flowMapper;
    private final InvWarehouseMapper warehouseMapper;
    private final StringRedisTemplate redisTemplate;
    private final RedisDistributedLock distributedLock;
    private final DomainEventBus eventBus;
    private final CrossBorderSandboxService sandboxService;

    public void preheatStockToRedis(Long warehouseId, Long skuId) {
        String lockKey = "erp:lock:stock:preheat:" + warehouseId + ":" + skuId;
        distributedLock.executeWithLock(lockKey, 2000, 5000, () -> {
            InvOverseasStock row = stockMapper.selectOne(
                    new LambdaQueryWrapper<InvOverseasStock>()
                            .eq(InvOverseasStock::getWarehouseId, warehouseId)
                            .eq(InvOverseasStock::getSkuId, skuId)
            );
            if (row == null) {
                throw new BizException(404, "海外仓库存记录不存在: wh=" + warehouseId + ", sku=" + skuId);
            }
            String stockKey = stockKey(warehouseId, skuId);
            Map<String, String> map = new HashMap<>();
            map.put("available", String.valueOf(row.getAvailableStock()));
            map.put("locked", String.valueOf(row.getLockedStock()));
            redisTemplate.opsForHash().putAll(stockKey, map);
            return null;
        });
    }

    /**
     * 原子预占海外仓共享库存（防并发超卖）
     * @return 1=新预占成功, 0=幂等重复请求, -1=可用库存不足
     */
    public long atomicLockStock(Long tenantId, String orderNo, Long warehouseId, Long skuId, String skuCode, int qty) {
        String sKey = stockKey(warehouseId, skuId);
        String idemKey = idemKey(orderNo, skuId);

        Long res = redisTemplate.execute(LOCK_STOCK_LUA, List.of(sKey, idemKey), String.valueOf(qty));
        if (res != null && res == -2L) {
            preheatStockToRedis(warehouseId, skuId);
            res = redisTemplate.execute(LOCK_STOCK_LUA, List.of(sKey, idemKey), String.valueOf(qty));
        }
        long code = res == null ? -1L : res;
        if (code == 1L) {
            // 预占成功，异步通知落库 MySQL 与幂等流水表
            eventBus.publish(TOPIC_STOCK_CHANGED, StockChangedEvent.builder()
                    .tenantId(tenantId)
                    .orderNo(orderNo)
                    .warehouseId(warehouseId)
                    .skuId(skuId)
                    .skuCode(skuCode)
                    .bizType("LOCK")
                    .qty(qty)
                    .remark("多渠道订单Redis Lua原子预占")
                    .build());
        }
        return code;
    }

    /**
     * 超时关单 / 取消单释放预占库存
     */
    public long atomicReleaseStock(Long tenantId, String orderNo, Long warehouseId, Long skuId, String skuCode, int qty, String reason) {
        String sKey = stockKey(warehouseId, skuId);
        String iKey = idemKey(orderNo, skuId);
        String rKey = "erp:stock:rel:" + orderNo + ":" + skuId;
        Long res = redisTemplate.execute(RELEASE_STOCK_LUA, List.of(sKey, iKey, rKey), String.valueOf(qty));
        long code = res == null ? 0L : res;
        if (code == 1L) {
            eventBus.publish(TOPIC_STOCK_CHANGED, StockChangedEvent.builder()
                    .tenantId(tenantId)
                    .orderNo(orderNo)
                    .warehouseId(warehouseId)
                    .skuId(skuId)
                    .skuCode(skuCode)
                    .bizType("RELEASE")
                    .qty(qty)
                    .remark(reason)
                    .build());
        }
        return code;
    }

    /**
     * 海外仓出库后实扣物理镜像与预占库存
     */
    public void confirmShippedDeduct(Long tenantId, String orderNo, Long warehouseId, Long skuId, String skuCode, int qty) {
        String sKey = stockKey(warehouseId, skuId);
        if (Boolean.TRUE.equals(redisTemplate.opsForHash().hasKey(sKey, "locked"))) {
            redisTemplate.opsForHash().increment(sKey, "locked", -qty);
        }
        eventBus.publish(TOPIC_STOCK_CHANGED, StockChangedEvent.builder()
                .tenantId(tenantId)
                .orderNo(orderNo)
                .warehouseId(warehouseId)
                .skuId(skuId)
                .skuCode(skuCode)
                .bizType("DEDUCT")
                .qty(qty)
                .remark("海外仓出库确认实扣库存")
                .build());
    }

    /**
     * 监听库存变更事件：幂等写入 MySQL inv_overseas_stock & inv_stock_flow
     */
    @EventListener
    public void onStockChanged(StockChangedEvent event) {
        try {
            // 先写幂等流水前置校验，利用 uk_order_sku_biz 防重复落库
            InvOverseasStock current = stockMapper.selectOne(
                    new LambdaQueryWrapper<InvOverseasStock>()
                            .eq(InvOverseasStock::getWarehouseId, event.getWarehouseId())
                            .eq(InvOverseasStock::getSkuId, event.getSkuId())
            );
            if (current == null) return;

            int afterAvail = current.getAvailableStock();
            int afterLocked = current.getLockedStock();

            if ("LOCK".equals(event.getBizType())) {
                afterAvail = Math.max(0, afterAvail - event.getQty());
                afterLocked = afterLocked + event.getQty();
            } else if ("RELEASE".equals(event.getBizType())) {
                afterAvail = afterAvail + event.getQty();
                afterLocked = Math.max(0, afterLocked - event.getQty());
            } else if ("DEDUCT".equals(event.getBizType())) {
                afterLocked = Math.max(0, afterLocked - event.getQty());
            }

            InvStockFlow flow = InvStockFlow.builder()
                    .tenantId(event.getTenantId())
                    .flowNo("FL-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase())
                    .orderNo(event.getOrderNo())
                    .warehouseId(event.getWarehouseId())
                    .skuId(event.getSkuId())
                    .skuCode(event.getSkuCode())
                    .bizType(event.getBizType())
                    .changeQty("RELEASE".equals(event.getBizType()) ? event.getQty() : -event.getQty())
                    .afterAvailable(afterAvail)
                    .afterLocked(afterLocked)
                    .remark(event.getRemark())
                    .build();
            flowMapper.insert(flow);

            if ("LOCK".equals(event.getBizType())) {
                stockMapper.lockStockInDb(event.getWarehouseId(), event.getSkuId(), event.getQty());
            } else if ("RELEASE".equals(event.getBizType())) {
                stockMapper.releaseStockInDb(event.getWarehouseId(), event.getSkuId(), event.getQty());
            } else if ("DEDUCT".equals(event.getBizType())) {
                stockMapper.deductShippedStockInDb(event.getWarehouseId(), event.getSkuId(), event.getQty());
            }
        } catch (DuplicateKeyException dup) {
            log.info("[Inventory] 幂等跳过重复库存流水 order={} sku={} biz={}", event.getOrderNo(), event.getSkuCode(), event.getBizType());
        }
    }

    /**
     * 每日海外仓实物库存镜像对账（XXL-Job + 手动演示入口）
     */
    @XxlJob("reconcileOverseasStockJob")
    public List<Map<String, Object>> reconcileWithOverseasWms() {
        Long tenantId = AuthContextHolder.getTenantId();
        List<InvWarehouse> warehouses = warehouseMapper.selectList(
                new LambdaQueryWrapper<InvWarehouse>().eq(InvWarehouse::getTenantId, tenantId).eq(InvWarehouse::getDeleted, 0)
        );
        List<Map<String, Object>> diffs = new ArrayList<>();
        String batchNo = "RECON-" + System.currentTimeMillis();

        for (InvWarehouse wh : warehouses) {
            Map<String, Integer> wmsStocks = sandboxService.queryWmsPhysicalStock(wh.getWarehouseCode());
            List<InvOverseasStock> erpRows = stockMapper.selectList(
                    new LambdaQueryWrapper<InvOverseasStock>().eq(InvOverseasStock::getWarehouseId, wh.getId())
            );
            for (InvOverseasStock row : erpRows) {
                Integer wmsPhysical = wmsStocks.get(row.getSkuCode());
                if (wmsPhysical == null) continue;
                int diff = wmsPhysical - row.getPhysicalStock();
                row.setReconcileDiff(diff);
                row.setLastReconcileTime(LocalDateTime.now());
                if (diff != 0) {
                    row.setPhysicalStock(wmsPhysical);
                    int newAvail = Math.max(0, wmsPhysical - row.getLockedStock());
                    row.setAvailableStock(newAvail);
                    stockMapper.updateById(row);
                    preheatStockToRedis(wh.getId(), row.getSkuId());
                    flowMapper.insert(InvStockFlow.builder()
                            .tenantId(tenantId)
                            .flowNo("FL-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase())
                            .orderNo(batchNo)
                            .warehouseId(wh.getId())
                            .skuId(row.getSkuId())
                            .skuCode(row.getSkuCode())
                            .bizType("RECONCILE")
                            .changeQty(diff)
                            .afterAvailable(newAvail)
                            .afterLocked(row.getLockedStock())
                            .remark("海外仓日终对账平账(WMS实物=" + wmsPhysical + ")")
                            .build());
                } else {
                    stockMapper.updateById(row);
                }
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("warehouseCode", wh.getWarehouseCode());
                item.put("skuCode", row.getSkuCode());
                item.put("wmsPhysical", wmsPhysical);
                item.put("erpAvailable", row.getAvailableStock());
                item.put("diff", diff);
                item.put("alert", Math.abs(diff) >= 3 ? "盘差告警(>=3件)" : (diff == 0 ? "一致" : "已自动平账"));
                diffs.add(item);
            }
        }
        return diffs;
    }

    public List<InvOverseasStock> listStocks(String skuCode, String warehouseCode) {
        LambdaQueryWrapper<InvOverseasStock> qw = new LambdaQueryWrapper<InvOverseasStock>()
                .eq(InvOverseasStock::getTenantId, AuthContextHolder.getTenantId())
                .orderByAsc(InvOverseasStock::getWarehouseId, InvOverseasStock::getSkuId);
        if (skuCode != null && !skuCode.isBlank()) {
            qw.like(InvOverseasStock::getSkuCode, skuCode.trim());
        }
        if (warehouseCode != null && !warehouseCode.isBlank()) {
            qw.eq(InvOverseasStock::getWarehouseCode, warehouseCode.trim());
        }
        return stockMapper.selectList(qw);
    }

    public List<InvStockFlow> listRecentFlows(String skuCode) {
        LambdaQueryWrapper<InvStockFlow> qw = new LambdaQueryWrapper<InvStockFlow>()
                .eq(InvStockFlow::getTenantId, AuthContextHolder.getTenantId())
                .orderByDesc(InvStockFlow::getId)
                .last("LIMIT 50");
        if (skuCode != null && !skuCode.isBlank()) {
            qw.eq(InvStockFlow::getSkuCode, skuCode.trim());
        }
        return flowMapper.selectList(qw);
    }

    public List<InvWarehouse> listWarehouses() {
        return warehouseMapper.selectList(
                new LambdaQueryWrapper<InvWarehouse>()
                        .eq(InvWarehouse::getTenantId, AuthContextHolder.getTenantId())
                        .eq(InvWarehouse::getDeleted, 0)
        );
    }

    public InvWarehouse getWarehouseById(Long warehouseId) {
        return warehouseMapper.selectById(warehouseId);
    }

    public InvOverseasStock getStockRow(Long warehouseId, Long skuId) {
        return stockMapper.selectOne(
                new LambdaQueryWrapper<InvOverseasStock>()
                        .eq(InvOverseasStock::getWarehouseId, warehouseId)
                        .eq(InvOverseasStock::getSkuId, skuId)
        );
    }

    /**
     * 重置指定仓 SKU 库存（用于前端演练与并发压测初始化）
     */
    public void resetStockForTest(Long warehouseId, Long skuId, int stockQty) {
        InvOverseasStock row = getStockRow(warehouseId, skuId);
        if (row == null) throw new BizException(404, "库存记录不存在");
        row.setPhysicalStock(stockQty);
        row.setLockedStock(0);
        row.setAvailableStock(stockQty);
        stockMapper.updateById(row);
        preheatStockToRedis(warehouseId, skuId);
    }

    /**
     * 增加头程在途库存（创建头程备货发货单时触发）
     */
    public void addInTransitStock(Long tenantId, Long warehouseId, String warehouseCode, Long skuId, String skuCode, int qty) {
        InvOverseasStock row = getStockRow(warehouseId, skuId);
        if (row == null) {
            row = new InvOverseasStock();
            row.setTenantId(tenantId);
            row.setWarehouseId(warehouseId);
            row.setWarehouseCode(warehouseCode);
            row.setSkuId(skuId);
            row.setSkuCode(skuCode);
            row.setPhysicalStock(0);
            row.setLockedStock(0);
            row.setAvailableStock(0);
            row.setInTransitStock(qty);
            row.setDefectiveStock(0);
            row.setReconcileDiff(0);
            stockMapper.insert(row);
        } else {
            int cur = row.getInTransitStock() == null ? 0 : row.getInTransitStock();
            row.setInTransitStock(cur + qty);
            stockMapper.updateById(row);
        }
    }

    /**
     * 头程签收入库或售后良品重上架：原子递增实物镜像与可用库存 + 刷新 Redis 库存池 + 幂等流水
     */
    public void receiveInboundOrRestock(Long tenantId, String refNo, Long warehouseId, String warehouseCode,
                                        Long skuId, String skuCode, int qty, String bizType, boolean consumeInTransit, String remark) {
        String lockKey = "erp:lock:inbound:" + warehouseId + ":" + skuId;
        distributedLock.executeWithLock(lockKey, 3000, 8000, () -> {
            InvOverseasStock row = getStockRow(warehouseId, skuId);
            if (row == null) {
                row = new InvOverseasStock();
                row.setTenantId(tenantId);
                row.setWarehouseId(warehouseId);
                row.setWarehouseCode(warehouseCode);
                row.setSkuId(skuId);
                row.setSkuCode(skuCode);
                row.setPhysicalStock(qty);
                row.setLockedStock(0);
                row.setAvailableStock(qty);
                row.setInTransitStock(0);
                row.setDefectiveStock(0);
                row.setReconcileDiff(0);
                stockMapper.insert(row);
            } else {
                row.setPhysicalStock(row.getPhysicalStock() + qty);
                row.setAvailableStock(row.getAvailableStock() + qty);
                if (consumeInTransit) {
                    int curTransit = row.getInTransitStock() == null ? 0 : row.getInTransitStock();
                    row.setInTransitStock(Math.max(0, curTransit - qty));
                }
                stockMapper.updateById(row);
            }
            try {
                flowMapper.insert(InvStockFlow.builder()
                        .tenantId(tenantId)
                        .flowNo("FL-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase())
                        .orderNo(refNo)
                        .warehouseId(warehouseId)
                        .skuId(skuId)
                        .skuCode(skuCode)
                        .bizType(bizType)
                        .changeQty(qty)
                        .afterAvailable(row.getAvailableStock())
                        .afterLocked(row.getLockedStock())
                        .remark(remark)
                        .build());
            } catch (DuplicateKeyException ignored) {}
            preheatStockToRedis(warehouseId, skuId);
            return null;
        });
    }

    /**
     * 售后退货海外仓质检判定残次品：只记入 defective_stock，绝不回流可售库存池
     */
    public void recordDefectiveReturn(Long tenantId, String rmaNo, Long warehouseId, Long skuId, String skuCode, int qty, String remark) {
        InvOverseasStock row = getStockRow(warehouseId, skuId);
        if (row != null) {
            int curDef = row.getDefectiveStock() == null ? 0 : row.getDefectiveStock();
            row.setDefectiveStock(curDef + qty);
            stockMapper.updateById(row);
            try {
                flowMapper.insert(InvStockFlow.builder()
                        .tenantId(tenantId)
                        .flowNo("FL-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase())
                        .orderNo(rmaNo)
                        .warehouseId(warehouseId)
                        .skuId(skuId)
                        .skuCode(skuCode)
                        .bizType("RMA_DEFECTIVE")
                        .changeQty(0)
                        .afterAvailable(row.getAvailableStock())
                        .afterLocked(row.getLockedStock())
                        .remark(remark)
                        .build());
            } catch (DuplicateKeyException ignored) {}
        }
    }

    public String stockKey(Long warehouseId, Long skuId) {
        return "erp:stock:" + warehouseId + ":" + skuId;
    }

    private String idemKey(String orderNo, Long skuId) {
        return "erp:stock:idem:" + orderNo + ":" + skuId;
    }
}
