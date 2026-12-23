package com.youmai.erp.oms.service;

import com.alibaba.cola.statemachine.StateMachine;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.xxl.job.core.handler.annotation.XxlJob;
import com.youmai.erp.channel.model.StandardOrderDTO;
import com.youmai.erp.channel.service.ChannelGatewayService;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.mq.DomainEventBus;
import com.youmai.erp.inventory.entity.InvWarehouse;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.oms.entity.*;
import com.youmai.erp.oms.event.OrderTimeoutCancelEvent;
import com.youmai.erp.oms.mapper.*;
import com.youmai.erp.oms.statemachine.OrderEventEnum;
import com.youmai.erp.oms.statemachine.OrderStateMachineConfig;
import com.youmai.erp.oms.statemachine.OrderStatusEnum;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderFulfillmentService {

    public static final String TOPIC_ORDER_TIMEOUT = "youmai-order-timeout-cancel";

    private final OmsOrderMainMapper orderMainMapper;
    private final OmsOrderItemMapper orderItemMapper;
    private final OmsOrderStatusLogMapper statusLogMapper;
    private final OmsWarehouseRuleMapper ruleMapper;
    private final OmsShipmentInfoMapper shipmentInfoMapper;
    private final StateMachine<OrderStatusEnum, OrderEventEnum, OrderStateMachineConfig.OrderTransitionCtx> orderStateMachine;
    private final ProductCacheService productCacheService;
    private final OverseasStockService overseasStockService;
    private final ChannelGatewayService channelGatewayService;
    private final CrossBorderSandboxService sandboxService;
    private final DomainEventBus eventBus;

    /**
     * 接收渠道标准化订单：幂等入库 + 分仓规则匹配 + Redis Lua 原子锁库 + 超时取消延迟消息
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> ingestStandardOrder(StandardOrderDTO dto) {
        // 1. 幂等校验 (platform, platform_order_id)
        OmsOrderMain existing = orderMainMapper.selectOne(
                new LambdaQueryWrapper<OmsOrderMain>()
                        .eq(OmsOrderMain::getPlatform, dto.getPlatform())
                        .eq(OmsOrderMain::getPlatformOrderId, dto.getPlatformOrderId())
        );
        if (existing != null) {
            Map<String, Object> dup = new LinkedHashMap<>();
            dup.put("idempotentHit", true);
            dup.put("orderNo", existing.getOrderNo());
            dup.put("orderStatus", existing.getOrderStatus());
            return dup;
        }

        String orderNo = "YM" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%03d", new Random().nextInt(1000));

        // 2. 查 SKU 并计算总重量
        int totalWeightG = 0;
        List<OmsOrderItem> items = new ArrayList<>();
        for (StandardOrderDTO.StandardOrderItem it : dto.getItems()) {
            MdmProductSku sku = productCacheService.getSkuByCode(dto.getTenantId(), it.getSkuCode());
            if (sku == null) {
                throw new BizException("未知跨境 SKU: " + it.getSkuCode());
            }
            totalWeightG += sku.getWeightG() * it.getQty();
            items.add(OmsOrderItem.builder()
                    .tenantId(dto.getTenantId())
                    .orderNo(orderNo)
                    .skuId(sku.getId())
                    .skuCode(sku.getSkuCode())
                    .qty(it.getQty())
                    .unitPrice(it.getUnitPrice())
                    .subTotal(it.getUnitPrice().multiply(BigDecimal.valueOf(it.getQty())))
                    .build());
        }

        // 3. 轻量化分仓规则匹配（按目的国 + 最大重量 + PO BOX 异常地址检测）
        OmsWarehouseRule matchedRule = ruleMapper.selectOne(
                new LambdaQueryWrapper<OmsWarehouseRule>()
                        .eq(OmsWarehouseRule::getTenantId, dto.getTenantId())
                        .eq(OmsWarehouseRule::getCountryCode, dto.getCountryCode())
                        .eq(OmsWarehouseRule::getEnabled, 1)
                        .orderByAsc(OmsWarehouseRule::getPriorityNo)
                        .last("LIMIT 1")
        );

        String holdReason = "";
        Long targetWarehouseId = null;
        if (dto.getAddressDetail() != null && dto.getAddressDetail().toUpperCase().contains("PO BOX")) {
            holdReason = "PO BOX 邮箱地址需人工审单确认尾程渠道";
        } else if (matchedRule == null) {
            holdReason = "目的国(" + dto.getCountryCode() + ")未配置分仓规则，转人工审单";
        } else if (totalWeightG > matchedRule.getMaxWeightG()) {
            holdReason = "订单超重(" + totalWeightG + "g > " + matchedRule.getMaxWeightG() + "g)，转人工审单";
        } else {
            targetWarehouseId = matchedRule.getPriorityWarehouseId();
        }

        // 4. 若命中海外仓则通过 Redis Lua 原子预占库存（防超卖）
        if (targetWarehouseId != null) {
            for (OmsOrderItem it : items) {
                long lockRes = overseasStockService.atomicLockStock(
                        dto.getTenantId(), orderNo, targetWarehouseId, it.getSkuId(), it.getSkuCode(), it.getQty());
                if (lockRes < 0) {
                    holdReason = "海外仓(" + targetWarehouseId + ") SKU(" + it.getSkuCode() + ")可用库存不足，转人工审单";
                    targetWarehouseId = null;
                    break;
                }
            }
        }

        String initStatus;
        if (!dto.isPaid()) {
            initStatus = OrderStatusEnum.WAIT_PAY.name();
        } else if (StringUtils.hasText(holdReason)) {
            initStatus = OrderStatusEnum.MANUAL_HOLD.name();
        } else {
            initStatus = OrderStatusEnum.WAIT_ALLOCATE.name();
        }

        OmsOrderMain order = new OmsOrderMain();
        order.setTenantId(dto.getTenantId());
        order.setOrderNo(orderNo);
        order.setShopId(dto.getShopId());
        order.setPlatform(dto.getPlatform());
        order.setSite(dto.getSite());
        order.setPlatformOrderId(dto.getPlatformOrderId());
        order.setOrderStatus(initStatus);
        order.setBuyerName(dto.getBuyerName());
        order.setCountryCode(dto.getCountryCode());
        order.setAddressDetail(dto.getAddressDetail());
        order.setCurrency(dto.getCurrency());
        order.setTotalAmount(dto.getTotalAmount());
        order.setTotalWeightG(totalWeightG);
        order.setWarehouseId(targetWarehouseId);
        order.setHoldReason(holdReason);
        order.setPayTimeUtc(dto.getPayTimeUtc());

        try {
            orderMainMapper.insert(order);
        } catch (DuplicateKeyException dup) {
            // 并发极端场景二次唯一键幂等兜底
            OmsOrderMain again = orderMainMapper.selectOne(
                    new LambdaQueryWrapper<OmsOrderMain>()
                            .eq(OmsOrderMain::getPlatform, dto.getPlatform())
                            .eq(OmsOrderMain::getPlatformOrderId, dto.getPlatformOrderId())
            );
            return Map.of("idempotentHit", true, "orderNo", again.getOrderNo(), "orderStatus", again.getOrderStatus());
        }

        for (OmsOrderItem it : items) {
            it.setOrderId(order.getId());
            orderItemMapper.insert(it);
        }
        recordStatusLog(dto.getTenantId(), orderNo, "NEW", initStatus, "ORDER_INGEST",
                AuthContextHolder.get().getUsername(), StringUtils.hasText(holdReason) ? holdReason : "渠道订单标准化入库");

        // 5. 未付款订单发延迟消息（演示设置 15 分钟，支持超时取消释放库存）
        if (OrderStatusEnum.WAIT_PAY.name().equals(initStatus)) {
            eventBus.publishDelayed(TOPIC_ORDER_TIMEOUT, new OrderTimeoutCancelEvent(orderNo), Duration.ofMinutes(15));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("idempotentHit", false);
        result.put("orderNo", orderNo);
        result.put("orderStatus", initStatus);
        result.put("warehouseId", targetWarehouseId);
        result.put("holdReason", holdReason);
        return result;
    }

    /**
     * 统一经由 COLA 状态机校验 + 数据库条件乐观锁执行状态变更
     */
    @Transactional(rollbackFor = Exception.class)
    public OrderStatusEnum fireOrderEvent(String orderNo, OrderEventEnum event, Long warehouseId, String holdReason, String remark) {
        OmsOrderMain order = getOrderByNo(orderNo);
        OrderStatusEnum fromStatus = OrderStatusEnum.valueOf(order.getOrderStatus());
        OrderStateMachineConfig.OrderTransitionCtx ctx =
                new OrderStateMachineConfig.OrderTransitionCtx(orderNo, AuthContextHolder.get().getUsername(), remark);

        OrderStatusEnum targetStatus = orderStateMachine.fireEvent(fromStatus, event, ctx);
        if (targetStatus == null || targetStatus == fromStatus) {
            throw new BizException(409, "非法订单状态流转: 当前状态=" + fromStatus + ", 事件=" + event);
        }

        int updated = orderMainMapper.casUpdateOrderStatus(orderNo, fromStatus.name(), targetStatus.name(), warehouseId, holdReason);
        if (updated != 1) {
            throw new BizException(409, "订单状态已被其他并发请求修改，请刷新重试: " + orderNo);
        }

        recordStatusLog(order.getTenantId(), orderNo, fromStatus.name(), targetStatus.name(),
                event.name(), AuthContextHolder.get().getUsername(), remark);
        return targetStatus;
    }

    /**
     * 推送海外仓出库并模拟回传物流运单号至跨境平台
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> pushToOverseasWarehouseAndShip(String orderNo, Long manualWarehouseId) {
        OmsOrderMain order = getOrderByNo(orderNo);
        AuthContextHolder.get().requireShopPermission(order.getShopId());

        Long whId = manualWarehouseId != null ? manualWarehouseId : order.getWarehouseId();
        if (whId == null) {
            throw new BizException("请先指定发货海外仓");
        }
        InvWarehouse wh = overseasStockService.getWarehouseById(whId);
        if (wh == null) {
            throw new BizException("指定海外仓不存在: " + whId);
        }

        // 若从人工审单放行，先补做 Lua 锁库
        if (OrderStatusEnum.MANUAL_HOLD.name().equals(order.getOrderStatus())) {
            List<OmsOrderItem> items = listOrderItems(orderNo);
            for (OmsOrderItem it : items) {
                long res = overseasStockService.atomicLockStock(
                        order.getTenantId(), orderNo, whId, it.getSkuId(), it.getSkuCode(), it.getQty());
                if (res < 0) {
                    throw new BizException("人工放行失败：所选海外仓 SKU(" + it.getSkuCode() + ")可用库存不足");
                }
            }
            fireOrderEvent(orderNo, OrderEventEnum.MANUAL_APPROVE_PUSH, whId, "", "人工审单指定海外仓[" + wh.getWarehouseCode() + "]推单");
        } else {
            fireOrderEvent(orderNo, OrderEventEnum.ALLOCATE_AND_PUSH, whId, "", "规则自动推单海外仓[" + wh.getWarehouseCode() + "]");
        }

        // 调用第三方海外仓 HTTP API 推单并获得出库单号与尾程运单号
        CrossBorderSandboxService.WmsOutboundReceipt receipt =
                sandboxService.pushOutboundToWms(wh.getWarehouseCode(), orderNo, order.getCountryCode());

        // 回传尾程运单号至外部跨境平台（含 Sentinel + 429 指数退避重试）
        boolean callbackOk = channelGatewayService.pushTrackingWithRetry(
                order.getShopId(), order.getPlatformOrderId(), receipt.getCarrierCode(), receipt.getTrackingNo());

        OmsShipmentInfo ship = OmsShipmentInfo.builder()
                .tenantId(order.getTenantId())
                .orderNo(orderNo)
                .warehouseId(whId)
                .wmsOutboundNo(receipt.getWmsOutboundNo())
                .carrierCode(receipt.getCarrierCode())
                .trackingNo(receipt.getTrackingNo())
                .deliverStatus("IN_TRANSIT")
                .platformCallbackStatus(callbackOk ? "SUCCESS" : "FAILED")
                .shipTimeUtc(LocalDateTime.now(ZoneOffset.UTC))
                .build();
        shipmentInfoMapper.insert(ship);

        // 状态机推进到 SHIPPED + 实扣海外仓库存镜像
        fireOrderEvent(orderNo, OrderEventEnum.WMS_SHIPPED, whId, null,
                "海外仓已出库(" + receipt.getCarrierCode() + ":" + receipt.getTrackingNo() + ")");
        for (OmsOrderItem it : listOrderItems(orderNo)) {
            overseasStockService.confirmShippedDeduct(
                    order.getTenantId(), orderNo, whId, it.getSkuId(), it.getSkuCode(), it.getQty());
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderNo", orderNo);
        out.put("orderStatus", OrderStatusEnum.SHIPPED.name());
        out.put("warehouseCode", wh.getWarehouseCode());
        out.put("wmsOutboundNo", receipt.getWmsOutboundNo());
        out.put("carrierCode", receipt.getCarrierCode());
        out.put("trackingNo", receipt.getTrackingNo());
        out.put("platformCallbackStatus", ship.getPlatformCallbackStatus());
        return out;
    }

    /**
     * 取消订单并释放海外仓预占库存
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancelOrderAndReleaseStock(String orderNo, String reason) {
        OmsOrderMain order = getOrderByNo(orderNo);
        fireOrderEvent(orderNo, OrderEventEnum.CANCEL_ORDER, null, null, reason);
        if (order.getWarehouseId() != null) {
            for (OmsOrderItem it : listOrderItems(orderNo)) {
                overseasStockService.atomicReleaseStock(
                        order.getTenantId(), orderNo, order.getWarehouseId(), it.getSkuId(), it.getSkuCode(), it.getQty(), reason);
            }
        }
    }

    @EventListener
    public void onOrderTimeoutCancel(OrderTimeoutCancelEvent event) {
        OmsOrderMain order = orderMainMapper.selectOne(
                new LambdaQueryWrapper<OmsOrderMain>().eq(OmsOrderMain::getOrderNo, event.getOrderNo())
        );
        if (order != null && OrderStatusEnum.WAIT_PAY.name().equals(order.getOrderStatus())) {
            log.info("[OMS] 延迟消息触发超时未支付自动取消: {}", event.getOrderNo());
            cancelOrderAndReleaseStock(event.getOrderNo(), "15分钟超时未支付自动取消并释放库存");
        }
    }

    @XxlJob("checkOverdueShipmentsJob")
    public List<OmsShipmentInfo> scanOverdueUnDeliveredShipments() {
        LocalDateTime threshold = LocalDateTime.now(ZoneOffset.UTC).minusDays(15);
        List<OmsShipmentInfo> overdue = shipmentInfoMapper.selectList(
                new LambdaQueryWrapper<OmsShipmentInfo>()
                        .eq(OmsShipmentInfo::getDeliverStatus, "IN_TRANSIT")
                        .le(OmsShipmentInfo::getShipTimeUtc, threshold)
        );
        for (OmsShipmentInfo s : overdue) {
            s.setDeliverStatus("OVERDUE_ALERT");
            shipmentInfoMapper.updateById(s);
        }
        return overdue;
    }

    /**
     * 多条件组合订单检索（强制租户 + 店铺权限隔离）
     */
    public List<Map<String, Object>> searchOrders(String keyword, String platform, String status, Long shopId) {
        UserContext ctx = AuthContextHolder.get();
        LambdaQueryWrapper<OmsOrderMain> qw = new LambdaQueryWrapper<OmsOrderMain>()
                .eq(OmsOrderMain::getTenantId, ctx.getTenantId())
                .orderByDesc(OmsOrderMain::getCreateTime)
                .last("LIMIT 100");
        if (!ctx.isAllShops()) {
            if (ctx.getAuthorizedShopIds().isEmpty()) {
                return Collections.emptyList();
            }
            qw.in(OmsOrderMain::getShopId, ctx.getAuthorizedShopIds());
        }
        if (shopId != null) {
            ctx.requireShopPermission(shopId);
            qw.eq(OmsOrderMain::getShopId, shopId);
        }
        if (StringUtils.hasText(platform) && !"ALL".equalsIgnoreCase(platform)) {
            qw.eq(OmsOrderMain::getPlatform, platform.toUpperCase());
        }
        if (StringUtils.hasText(status) && !"ALL".equalsIgnoreCase(status)) {
            qw.eq(OmsOrderMain::getOrderStatus, status.toUpperCase());
        }
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            qw.and(w -> w.like(OmsOrderMain::getOrderNo, k)
                    .or().like(OmsOrderMain::getPlatformOrderId, k)
                    .or().like(OmsOrderMain::getBuyerName, k));
        }

        List<OmsOrderMain> list = orderMainMapper.selectList(qw);
        List<Map<String, Object>> enriched = new ArrayList<>();
        for (OmsOrderMain o : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("order", o);
            m.put("items", listOrderItems(o.getOrderNo()));
            m.put("shipment", shipmentInfoMapper.selectOne(
                    new LambdaQueryWrapper<OmsShipmentInfo>().eq(OmsShipmentInfo::getOrderNo, o.getOrderNo())));
            enriched.add(m);
        }
        return enriched;
    }

    public OmsOrderMain getOrderByNo(String orderNo) {
        OmsOrderMain o = orderMainMapper.selectOne(
                new LambdaQueryWrapper<OmsOrderMain>().eq(OmsOrderMain::getOrderNo, orderNo)
        );
        if (o == null) {
            o = orderMainMapper.selectOne(
                    new LambdaQueryWrapper<OmsOrderMain>().eq(OmsOrderMain::getPlatformOrderId, orderNo)
            );
        }
        if (o == null) {
            throw new BizException(404, "订单不存在: " + orderNo);
        }
        return o;
    }

    public List<OmsOrderItem> listOrderItems(String orderNo) {
        return orderItemMapper.selectList(
                new LambdaQueryWrapper<OmsOrderItem>().eq(OmsOrderItem::getOrderNo, orderNo)
        );
    }

    public List<OmsOrderStatusLog> listOrderLogs(String orderNo) {
        return statusLogMapper.selectList(
                new LambdaQueryWrapper<OmsOrderStatusLog>()
                        .eq(OmsOrderStatusLog::getOrderNo, orderNo)
                        .orderByAsc(OmsOrderStatusLog::getId)
        );
    }

    public OmsShipmentInfo getShipmentByOrderNo(String orderNo) {
        return shipmentInfoMapper.selectOne(
                new LambdaQueryWrapper<OmsShipmentInfo>().eq(OmsShipmentInfo::getOrderNo, orderNo)
        );
    }

    private void recordStatusLog(Long tenantId, String orderNo, String from, String to, String event, String op, String remark) {
        statusLogMapper.insert(OmsOrderStatusLog.builder()
                .tenantId(tenantId)
                .orderNo(orderNo)
                .fromStatus(from)
                .toStatus(to)
                .eventType(event)
                .operator(op)
                .remark(remark)
                .build());
    }
}
