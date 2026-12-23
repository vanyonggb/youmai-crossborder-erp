package com.youmai.erp.oms.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.youmai.erp.common.audit.AuditAction;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.oms.entity.OmsOrderMain;
import com.youmai.erp.oms.entity.OmsShipmentInfo;
import com.youmai.erp.oms.entity.OmsShipmentTrack;
import com.youmai.erp.oms.entity.OmsWarehouseRule;
import com.youmai.erp.oms.mapper.OmsShipmentInfoMapper;
import com.youmai.erp.oms.mapper.OmsShipmentTrackMapper;
import com.youmai.erp.oms.mapper.OmsWarehouseRuleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * 动态分仓规则引擎可视化管理（改配置热刷 Redis 不发版） + 尾程承运商轨迹幂等同步与丢件开查(Claim)
 */
@Service
@RequiredArgsConstructor
public class LogisticsRuleAndTrackService {

    private static final String RULE_CACHE_PREFIX = "erp:oms:routing:rules:";

    private final OmsWarehouseRuleMapper ruleMapper;
    private final OmsShipmentInfoMapper shipmentInfoMapper;
    private final OmsShipmentTrackMapper trackMapper;
    private final OrderFulfillmentService orderService;
    private final StringRedisTemplate redisTemplate;

    public List<OmsWarehouseRule> listRoutingRules() {
        return ruleMapper.selectList(
                new LambdaQueryWrapper<OmsWarehouseRule>()
                        .eq(OmsWarehouseRule::getTenantId, AuthContextHolder.getTenantId())
                        .orderByAsc(OmsWarehouseRule::getCountryCode, OmsWarehouseRule::getPriorityNo)
        );
    }

    @AuditAction(module = "OMS", action = "UPSERT_ROUTING_RULE", detail = "新增或热更新动态分仓规则")
    public OmsWarehouseRule saveRoutingRule(OmsWarehouseRule req) {
        Long tenantId = AuthContextHolder.getTenantId();
        req.setTenantId(tenantId);
        if (req.getCountryCode() != null) {
            req.setCountryCode(req.getCountryCode().trim().toUpperCase());
        }
        if (req.getEnabled() == null) req.setEnabled(1);
        if (req.getPriorityNo() == null) req.setPriorityNo(1);
        if (req.getMaxWeightG() == null) req.setMaxWeightG(15000);

        if (req.getId() == null) {
            ruleMapper.insert(req);
        } else {
            ruleMapper.updateById(req);
        }
        // 热刷新 Redis 规则版本缓存（配置即生效，不发版）
        redisTemplate.opsForValue().set(
                RULE_CACHE_PREFIX + tenantId + ":" + req.getCountryCode(),
                String.valueOf(System.currentTimeMillis()),
                Duration.ofHours(6)
        );
        return req;
    }

    @AuditAction(module = "OMS", action = "DELETE_ROUTING_RULE", detail = "删除动态分仓规则")
    public void deleteRoutingRule(Long id) {
        OmsWarehouseRule rule = ruleMapper.selectById(id);
        if (rule != null) {
            ruleMapper.deleteById(id);
            redisTemplate.delete(RULE_CACHE_PREFIX + rule.getTenantId() + ":" + rule.getCountryCode());
        }
    }

    public Map<String, Object> getTrackingTimeline(String orderNo) {
        OmsOrderMain order = orderService.getOrderByNo(orderNo);
        AuthContextHolder.get().requireShopPermission(order.getShopId());
        OmsShipmentInfo ship = orderService.getShipmentByOrderNo(order.getOrderNo());
        List<OmsShipmentTrack> tracks = trackMapper.selectList(
                new LambdaQueryWrapper<OmsShipmentTrack>()
                        .eq(OmsShipmentTrack::getOrderNo, order.getOrderNo())
                        .orderByAsc(OmsShipmentTrack::getEventTimeUtc)
        );
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("orderNo", order.getOrderNo());
        out.put("shipment", ship);
        out.put("tracks", tracks);
        return out;
    }

    /**
     * 模拟拉取尾程承运商 (USPS / NinjaVan) 最新轨迹节点，按 (tracking_no, node_code) 幂等入库
     */
    @AuditAction(module = "OMS", action = "SYNC_LAST_MILE_TRACK", detail = "幂等同步尾程物流轨迹节点")
    public Map<String, Object> syncCarrierTracking(String orderNo) {
        OmsOrderMain order = orderService.getOrderByNo(orderNo);
        AuthContextHolder.get().requireShopPermission(order.getShopId());
        OmsShipmentInfo ship = orderService.getShipmentByOrderNo(order.getOrderNo());
        if (ship == null) {
            throw new BizException(400, "该订单尚未推海外仓出库，暂无尾程运单号");
        }

        boolean isSg = "SG".equalsIgnoreCase(order.getCountryCode());
        List<String[]> standardNodes = isSg ? List.of(
                new String[]{"LABEL_CREATED", "新加坡樟宜仓已完成分拣贴标", "Changi Logistics Hub, SG"},
                new String[]{"PICKED_UP", "NinjaVan 新加坡干线仓已揽收扫描", "Yio Chu Kang Hub, SG"},
                new String[]{"IN_TRANSIT", "快件已抵达新加坡中部派送站点", "Central Sorting Depot, SG"},
                new String[]{"OUT_FOR_DELIVERY", "NinjaVan 派送员正在前往收件地址派送", "Orchard District, SG"},
                new String[]{"DELIVERED", "买家本人已签收妥投（已拍照留底）", "Singapore 238851"}
        ) : List.of(
                new String[]{"LABEL_CREATED", "美西洛杉矶海外仓已打印 USPS 面单", "City of Industry, CA, USA"},
                new String[]{"PICKED_UP", "USPS 洛杉矶分拨中心已揽收扫描 (RTS 达标)", "Los Angeles Distribution Center, CA"},
                new String[]{"IN_TRANSIT", "快件离开干线中心，正在发往目的邮局", "Destination Regional Facility, USA"},
                new String[]{"OUT_FOR_DELIVERY", "当地邮局 USPS 邮递员正在派送中", order.getAddressDetail()},
                new String[]{"DELIVERED", "快件已安全投递至买家门廊/信箱 (Delivered)", order.getAddressDetail()}
        );

        List<OmsShipmentTrack> existing = trackMapper.selectList(
                new LambdaQueryWrapper<OmsShipmentTrack>().eq(OmsShipmentTrack::getTrackingNo, ship.getTrackingNo())
        );
        Set<String> existingCodes = new HashSet<>();
        for (OmsShipmentTrack t : existing) existingCodes.add(t.getNodeCode());

        int added = 0;
        for (String[] node : standardNodes) {
            if (existingCodes.contains(node[0])) continue;
            try {
                trackMapper.insert(OmsShipmentTrack.builder()
                        .tenantId(order.getTenantId())
                        .orderNo(order.getOrderNo())
                        .trackingNo(ship.getTrackingNo())
                        .carrierCode(ship.getCarrierCode())
                        .nodeCode(node[0])
                        .nodeTitle(node[1])
                        .location(node[2])
                        .eventTimeUtc(LocalDateTime.now(ZoneOffset.UTC))
                        .build());
                added++;
                if ("DELIVERED".equals(node[0])) {
                    ship.setDeliverStatus("DELIVERED");
                    ship.setDeliverTimeUtc(LocalDateTime.now(ZoneOffset.UTC));
                    shipmentInfoMapper.updateById(ship);
                }
                // 每次同步推进 1 个最新节点，便于前端交互观察进度推进
                break;
            } catch (DuplicateKeyException ignored) {}
        }

        Map<String, Object> res = getTrackingTimeline(orderNo);
        res.put("newlyAddedNodes", added);
        return res;
    }

    /**
     * 对超期未妥投 / 疑似丢件运单发起海外仓 Claim 开查索赔
     */
    @AuditAction(module = "OMS", action = "OPEN_WMS_CLAIM", detail = "发起海外仓尾程丢件开查Claim")
    public OmsShipmentInfo openCarrierClaim(String orderNo, String claimRemark) {
        OmsOrderMain order = orderService.getOrderByNo(orderNo);
        AuthContextHolder.get().requireShopPermission(order.getShopId());
        OmsShipmentInfo ship = orderService.getShipmentByOrderNo(order.getOrderNo());
        if (ship == null) {
            throw new BizException(404, "未找到该订单的物流运单信息");
        }
        ship.setDeliverStatus("OVERDUE_ALERT");
        ship.setClaimStatus("CLAIM_OPEN");
        ship.setClaimRemark(claimRemark == null || claimRemark.isBlank()
                ? "超过15天未妥投，已向海外仓及承运商发起丢件开查(Claim)" : claimRemark);
        shipmentInfoMapper.updateById(ship);
        return ship;
    }
}
