package com.youmai.erp.scm.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.youmai.erp.common.audit.AuditAction;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.redis.RedisDistributedLock;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.entity.InvWarehouse;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.scm.entity.ScmHeadShipment;
import com.youmai.erp.scm.entity.ScmHeadShipmentItem;
import com.youmai.erp.scm.entity.ScmPurchaseOrder;
import com.youmai.erp.scm.entity.ScmSupplier;
import com.youmai.erp.scm.mapper.ScmHeadShipmentItemMapper;
import com.youmai.erp.scm.mapper.ScmHeadShipmentMapper;
import com.youmai.erp.scm.mapper.ScmPurchaseOrderMapper;
import com.youmai.erp.scm.mapper.ScmSupplierMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 跨境供应链采购与头程物流入库核心服务：
 * 1) 供应商管理与国内采购单(PO)：收货自动按移动加权平均法更新 SKU 采购成本并清理 Redis 缓存
 * 2) 头程备货发货单：自动计算箱规体积重(L*W*H/6000*箱数)与实重取大计费，追踪一次性头程清关节点
 * 3) 海外仓签收入库：分布式锁防重复签收 -> 核销在途库存 -> 原子递增海外仓可用库存并刷新 Redis 库存池
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ScmSupplyChainService {

    private static final BigDecimal VOL_DIVISOR = new BigDecimal("6000");

    private final ScmSupplierMapper supplierMapper;
    private final ScmPurchaseOrderMapper poMapper;
    private final ScmHeadShipmentMapper shipmentMapper;
    private final ScmHeadShipmentItemMapper shipmentItemMapper;
    private final ProductCacheService productCacheService;
    private final OverseasStockService overseasStockService;
    private final RedisDistributedLock distributedLock;

    public List<ScmSupplier> listSuppliers() {
        return supplierMapper.selectList(
                new LambdaQueryWrapper<ScmSupplier>()
                        .eq(ScmSupplier::getTenantId, AuthContextHolder.getTenantId())
                        .orderByAsc(ScmSupplier::getId)
        );
    }

    public List<ScmPurchaseOrder> listPurchaseOrders(String status) {
        LambdaQueryWrapper<ScmPurchaseOrder> qw = new LambdaQueryWrapper<ScmPurchaseOrder>()
                .eq(ScmPurchaseOrder::getTenantId, AuthContextHolder.getTenantId())
                .orderByDesc(ScmPurchaseOrder::getId);
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            qw.eq(ScmPurchaseOrder::getPoStatus, status.toUpperCase());
        }
        return poMapper.selectList(qw);
    }

    @AuditAction(module = "SCM", action = "CREATE_PO", detail = "创建跨境供应链采购单")
    public ScmPurchaseOrder createPurchaseOrder(Long supplierId, String skuCode, int qty,
                                                BigDecimal unitCostCny, String targetWarehouseCode, String remark) {
        if (qty <= 0) throw new BizException(400, "采购数量必须大于0");
        ScmSupplier sup = supplierMapper.selectById(supplierId);
        if (sup == null) throw new BizException(404, "供应商不存在: " + supplierId);

        Long tenantId = AuthContextHolder.getTenantId();
        MdmProductSku sku = productCacheService.getSkuByCode(tenantId, skuCode);
        if (sku == null) throw new BizException(404, "SKU不存在: " + skuCode);

        BigDecimal cost = (unitCostCny != null && unitCostCny.compareTo(BigDecimal.ZERO) > 0)
                ? unitCostCny : sku.getPurchaseCostCny();
        BigDecimal total = cost.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
        String poNo = "PO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%02d", new Random().nextInt(100));

        ScmPurchaseOrder po = ScmPurchaseOrder.builder()
                .tenantId(tenantId)
                .poNo(poNo)
                .supplierId(sup.getId())
                .supplierName(sup.getSupplierName())
                .skuId(sku.getId())
                .skuCode(sku.getSkuCode())
                .qty(qty)
                .unitCostCny(cost)
                .totalAmountCny(total)
                .poStatus("DRAFT")
                .targetWarehouseCode(targetWarehouseCode == null || targetWarehouseCode.isBlank() ? "US_WEST" : targetWarehouseCode)
                .creator(AuthContextHolder.get().getUsername())
                .remark(remark == null ? "" : remark)
                .build();
        poMapper.insert(po);
        return po;
    }

    @AuditAction(module = "SCM", action = "APPROVE_PO", detail = "审批采购单")
    public ScmPurchaseOrder approvePurchaseOrder(Long poId) {
        ScmPurchaseOrder po = poMapper.selectById(poId);
        if (po == null) throw new BizException(404, "采购单不存在");
        if (!"DRAFT".equals(po.getPoStatus())) {
            throw new BizException(409, "仅 DRAFT 草稿采购单可审批，当前状态: " + po.getPoStatus());
        }
        po.setPoStatus("APPROVED");
        poMapper.updateById(po);
        return po;
    }

    /**
     * 国内质检收货入中转仓：按移动加权平均法重算 SKU 采购成本并清理 Redis 二级缓存
     */
    @Transactional(rollbackFor = Exception.class)
    @AuditAction(module = "SCM", action = "RECEIVE_PO", detail = "国内采购收货并更新移动加权成本")
    public Map<String, Object> receivePurchaseOrder(Long poId) {
        ScmPurchaseOrder po = poMapper.selectById(poId);
        if (po == null) throw new BizException(404, "采购单不存在");
        if (!"APPROVED".equals(po.getPoStatus())) {
            throw new BizException(409, "仅已审批(APPROVED)采购单可执行质检收货");
        }
        MdmProductSku sku = productCacheService.getSkuById(po.getSkuId());
        if (sku == null) throw new BizException(404, "关联SKU不存在");

        // 计算现有全海外仓总实物量，用于移动加权平均成本计算
        int existingQty = overseasStockService.listStocks(sku.getSkuCode(), null).stream()
                .mapToInt(s -> s.getPhysicalStock() == null ? 0 : s.getPhysicalStock())
                .sum();
        BigDecimal oldCost = sku.getPurchaseCostCny();
        BigDecimal weightedCost;
        if (existingQty <= 0) {
            weightedCost = po.getUnitCostCny();
        } else {
            BigDecimal oldVal = oldCost.multiply(BigDecimal.valueOf(existingQty));
            BigDecimal newVal = po.getUnitCostCny().multiply(BigDecimal.valueOf(po.getQty()));
            weightedCost = oldVal.add(newVal)
                    .divide(BigDecimal.valueOf(existingQty + po.getQty()), 2, RoundingMode.HALF_UP);
        }

        productCacheService.updateWeightedCost(sku.getId(), weightedCost, null);
        po.setPoStatus("RECEIVED");
        po.setReceivedTime(LocalDateTime.now());
        poMapper.updateById(po);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("poNo", po.getPoNo());
        res.put("skuCode", po.getSkuCode());
        res.put("receivedQty", po.getQty());
        res.put("oldUnitCostCny", oldCost);
        res.put("newWeightedCostCny", weightedCost);
        return res;
    }

    // ==================== 头程国际物流备货管理 ====================

    public List<Map<String, Object>> listHeadShipments() {
        List<ScmHeadShipment> list = shipmentMapper.selectList(
                new LambdaQueryWrapper<ScmHeadShipment>()
                        .eq(ScmHeadShipment::getTenantId, AuthContextHolder.getTenantId())
                        .orderByDesc(ScmHeadShipment::getId)
        );
        List<Map<String, Object>> out = new ArrayList<>();
        for (ScmHeadShipment s : list) {
            List<ScmHeadShipmentItem> items = shipmentItemMapper.selectList(
                    new LambdaQueryWrapper<ScmHeadShipmentItem>().eq(ScmHeadShipmentItem::getShipmentId, s.getId())
            );
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("shipment", s);
            m.put("items", items);
            out.add(m);
        }
        return out;
    }

    /**
     * 创建头程备货发货单：自动计算实重 vs 体积重(L*W*H/6000*箱数)取大计费，计入海外仓在途库存
     */
    @Transactional(rollbackFor = Exception.class)
    @AuditAction(module = "SCM", action = "CREATE_HEAD_SHIPMENT", detail = "创建头程海空运备货单")
    public Map<String, Object> createHeadShipment(Long warehouseId, String transportMode, String hsCode,
                                                  String skuCode, int qty, int boxCount,
                                                  BigDecimal lenCm, BigDecimal widCm, BigDecimal heiCm,
                                                  BigDecimal actualWeightKg) {
        Long tenantId = AuthContextHolder.getTenantId();
        InvWarehouse wh = overseasStockService.getWarehouseById(warehouseId);
        if (wh == null) throw new BizException(404, "目标海外仓不存在: " + warehouseId);
        MdmProductSku sku = productCacheService.getSkuByCode(tenantId, skuCode);
        if (sku == null) throw new BizException(404, "SKU不存在: " + skuCode);
        if (qty <= 0 || boxCount <= 0) throw new BizException(400, "发货数量与箱数必须大于0");

        String mode = "AIR".equalsIgnoreCase(transportMode) ? "AIR" : "SEA";
        BigDecimal L = lenCm != null ? lenCm : new BigDecimal("50");
        BigDecimal W = widCm != null ? widCm : new BigDecimal("40");
        BigDecimal H = heiCm != null ? heiCm : new BigDecimal("35");

        // 体积重 = L * W * H / 6000 * boxCount
        BigDecimal volWeight = L.multiply(W).multiply(H)
                .divide(VOL_DIVISOR, 4, RoundingMode.HALF_UP)
                .multiply(BigDecimal.valueOf(boxCount))
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal actWeight = (actualWeightKg != null && actualWeightKg.compareTo(BigDecimal.ZERO) > 0)
                ? actualWeightKg.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(sku.getWeightG() * (long) qty).divide(BigDecimal.valueOf(1000), 2, RoundingMode.HALF_UP);
        BigDecimal chargeable = actWeight.max(volWeight);

        BigDecimal rate = "AIR".equals(mode)
                ? ("SG".equals(wh.getCountryCode()) ? new BigDecimal("28.00") : new BigDecimal("46.00"))
                : ("SG".equals(wh.getCountryCode()) ? new BigDecimal("8.50") : new BigDecimal("13.50"));
        BigDecimal totalFreight = chargeable.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        BigDecimal unitFreight = totalFreight.divide(BigDecimal.valueOf(qty), 2, RoundingMode.HALF_UP);
        int eta = "AIR".equals(mode)
                ? ("SG".equals(wh.getCountryCode()) ? 4 : 7)
                : ("SG".equals(wh.getCountryCode()) ? 10 : 20);
        String carrier = "AIR".equals(mode) ? "顺丰国际/DHL 空派专线" : ("SG".equals(wh.getCountryCode()) ? "中远海运东南亚快线" : "美森快船正班 CLX");
        String shipNo = "HMS" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%02d", new Random().nextInt(100));

        ScmHeadShipment ship = ScmHeadShipment.builder()
                .tenantId(tenantId)
                .shipmentNo(shipNo)
                .targetWarehouseId(wh.getId())
                .targetWarehouseCode(wh.getWarehouseCode())
                .transportMode(mode)
                .carrierName(carrier)
                .hsCode(hsCode == null || hsCode.isBlank() ? "8504.40.99" : hsCode)
                .customsStatus("PENDING")
                .shipmentStatus("PACKING")
                .boxCount(boxCount)
                .boxLengthCm(L)
                .boxWidthCm(W)
                .boxHeightCm(H)
                .actualWeightKg(actWeight)
                .volumetricWeightKg(volWeight)
                .chargeableWeightKg(chargeable)
                .freightRateCnyKg(rate)
                .totalFreightCny(totalFreight)
                .etaDays(eta)
                .creator(AuthContextHolder.get().getUsername())
                .build();
        shipmentMapper.insert(ship);

        ScmHeadShipmentItem item = ScmHeadShipmentItem.builder()
                .shipmentId(ship.getId())
                .shipmentNo(shipNo)
                .skuId(sku.getId())
                .skuCode(sku.getSkuCode())
                .qty(qty)
                .allocatedFreightPerUnitCny(unitFreight)
                .build();
        shipmentItemMapper.insert(item);

        // 实时增加目标海外仓在途库存（用于智能补货预测扣减补货需求）
        overseasStockService.addInTransitStock(tenantId, wh.getId(), wh.getWarehouseCode(), sku.getId(), sku.getSkuCode(), qty);

        return Map.of("shipment", ship, "items", List.of(item));
    }

    /**
     * 推进头程节点：PACKING -> CUSTOMS_CLEARANCE(一次性头程报关清关) -> IN_TRANSIT(海空运干线在途)
     */
    @AuditAction(module = "SCM", action = "ADVANCE_HEAD_SHIPMENT", detail = "推进头程报关与干线运输节点")
    public ScmHeadShipment advanceHeadShipment(Long shipmentId) {
        ScmHeadShipment ship = shipmentMapper.selectById(shipmentId);
        if (ship == null) throw new BizException(404, "头程发货单不存在");
        switch (ship.getShipmentStatus()) {
            case "PACKING" -> {
                ship.setShipmentStatus("CUSTOMS_CLEARANCE");
                ship.setCustomsStatus("CLEARING");
            }
            case "CUSTOMS_CLEARANCE" -> {
                ship.setShipmentStatus("IN_TRANSIT");
                ship.setCustomsStatus("CLEARED");
            }
            default -> throw new BizException(409, "当前状态[" + ship.getShipmentStatus() + "]请直接执行海外仓签收入库");
        }
        shipmentMapper.updateById(ship);
        return ship;
    }

    /**
     * 海外仓签收入库：分布式锁防重复签收 -> 核销在途库存 -> 原子递增海外仓可用库存 & 刷新 Redis + 更新单件头程落地成本
     */
    @Transactional(rollbackFor = Exception.class)
    @AuditAction(module = "SCM", action = "RECEIVE_HEAD_SHIPMENT", detail = "头程海外仓签收入库并刷新Redis库存池")
    public Map<String, Object> receiveHeadShipment(Long shipmentId) {
        String lockKey = "erp:lock:scm:head:receive:" + shipmentId;
        return distributedLock.executeWithLock(lockKey, 2000, 10000, () -> {
            ScmHeadShipment ship = shipmentMapper.selectById(shipmentId);
            if (ship == null) throw new BizException(404, "头程发货单不存在");
            if ("RECEIVED".equals(ship.getShipmentStatus())) {
                throw new BizException(409, "该头程发货单已签收入库，禁止重复加库存: " + ship.getShipmentNo());
            }
            List<ScmHeadShipmentItem> items = shipmentItemMapper.selectList(
                    new LambdaQueryWrapper<ScmHeadShipmentItem>().eq(ScmHeadShipmentItem::getShipmentId, ship.getId())
            );
            for (ScmHeadShipmentItem it : items) {
                overseasStockService.receiveInboundOrRestock(
                        ship.getTenantId(),
                        ship.getShipmentNo(),
                        ship.getTargetWarehouseId(),
                        ship.getTargetWarehouseCode(),
                        it.getSkuId(),
                        it.getSkuCode(),
                        it.getQty(),
                        "INBOUND",
                        true,
                        "头程(" + ship.getTransportMode() + ")海外仓签收入库，单件均摊头程¥" + it.getAllocatedFreightPerUnitCny()
                );
                productCacheService.updateWeightedCost(it.getSkuId(), null, it.getAllocatedFreightPerUnitCny());
            }
            ship.setCustomsStatus("CLEARED");
            ship.setShipmentStatus("RECEIVED");
            ship.setReceivedTime(LocalDateTime.now());
            shipmentMapper.updateById(ship);

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("shipmentNo", ship.getShipmentNo());
            res.put("warehouseCode", ship.getTargetWarehouseCode());
            res.put("status", "RECEIVED");
            res.put("itemsReceived", items.size());
            return res;
        });
    }
}
