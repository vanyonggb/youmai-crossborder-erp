package com.youmai.erp.scm.service;

import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.entity.MdmProductSku;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.scm.entity.ScmPurchaseOrder;
import com.youmai.erp.scm.entity.ScmSupplier;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * 跨境智能补货预测与断货预警引擎：
 * 结合 可用库存 + 头程在途库存 + 加权日均销量(ADS) + 工厂生产周期 + 海/空运头程时效 计算可售天数(DOS)与补货策略
 */
@Service
@RequiredArgsConstructor
public class ReplenishmentService {

    private final OverseasStockService stockService;
    private final ProductCacheService productCacheService;
    private final ScmSupplyChainService scmService;

    public List<Map<String, Object>> computeReplenishmentPlans(String warehouseCode) {
        List<InvOverseasStock> stocks = stockService.listStocks(null, warehouseCode);
        List<MdmProductSku> skus = productCacheService.listAllSkus();
        Map<Long, MdmProductSku> skuMap = new HashMap<>();
        for (MdmProductSku s : skus) skuMap.put(s.getId(), s);

        List<Map<String, Object>> plans = new ArrayList<>();
        for (InvOverseasStock st : stocks) {
            MdmProductSku sku = skuMap.get(st.getSkuId());
            if (sku == null) continue;

            boolean isSg = "SEA_SG".equalsIgnoreCase(st.getWarehouseCode());
            int seaDays = isSg ? 10 : 20;
            int airDays = isSg ? 4 : 7;
            int prodLeadDays = 7;
            int safetyDays = 10;

            BigDecimal baseAds = sku.getAvgDailySales() != null ? sku.getAvgDailySales() : new BigDecimal("3.0");
            // 新加坡仓体量约为美西仓 45%
            BigDecimal ads = isSg ? baseAds.multiply(new BigDecimal("0.45")).setScale(2, RoundingMode.HALF_UP) : baseAds;
            if (ads.compareTo(new BigDecimal("0.5")) < 0) ads = new BigDecimal("0.5");

            int avail = st.getAvailableStock() == null ? 0 : st.getAvailableStock();
            int inTransit = st.getInTransitStock() == null ? 0 : st.getInTransitStock();

            double availDos = avail / ads.doubleValue();
            double totalDos = (avail + inTransit) / ads.doubleValue();

            // 目标备货周期 = 生产周期 + 海运时效 + 安全库存 + 30天销售覆盖
            int targetCoverDays = prodLeadDays + seaDays + safetyDays + 20;
            int neededTotal = (int) Math.ceil(targetCoverDays * ads.doubleValue());
            int suggestedQty = Math.max(0, neededTotal - avail - inTransit);
            // 向上取整至 10 件整箱倍数
            if (suggestedQty > 0) {
                suggestedQty = ((suggestedQty + 9) / 10) * 10;
            }

            String riskLevel;
            String riskLabel;
            String suggestedTransport;
            if (availDos < (airDays + 5)) {
                riskLevel = "RED_AIR";
                riskLabel = "断货红色预警 · 建议空派急补";
                suggestedTransport = "AIR";
                if (suggestedQty == 0) suggestedQty = Math.max(50, (int) Math.ceil(ads.doubleValue() * 25));
            } else if (totalDos < (prodLeadDays + seaDays + safetyDays)) {
                riskLevel = "YELLOW_SEA";
                riskLabel = "预警补货 · 建议海运备货";
                suggestedTransport = "SEA";
            } else if (totalDos > 90) {
                riskLevel = "OVERSTOCK";
                riskLabel = "库存偏高 · 建议促销清库";
                suggestedTransport = "NONE";
                suggestedQty = 0;
            } else {
                riskLevel = "GREEN";
                riskLabel = "库存健康";
                suggestedTransport = "NONE";
            }

            BigDecimal unitWeightKg = BigDecimal.valueOf(sku.getWeightG()).divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP);
            BigDecimal estSeaFreight = unitWeightKg.multiply(BigDecimal.valueOf(suggestedQty))
                    .multiply(isSg ? new BigDecimal("8.5") : new BigDecimal("13.5")).setScale(2, RoundingMode.HALF_UP);
            BigDecimal estAirFreight = unitWeightKg.multiply(BigDecimal.valueOf(suggestedQty))
                    .multiply(isSg ? new BigDecimal("28.0") : new BigDecimal("46.0")).setScale(2, RoundingMode.HALF_UP);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("warehouseId", st.getWarehouseId());
            row.put("warehouseCode", st.getWarehouseCode());
            row.put("skuId", sku.getId());
            row.put("skuCode", sku.getSkuCode());
            row.put("specName", sku.getSpecName());
            row.put("availableStock", avail);
            row.put("inTransitStock", inTransit);
            row.put("defectiveStock", st.getDefectiveStock() == null ? 0 : st.getDefectiveStock());
            row.put("avgDailySales", ads);
            row.put("availableDos", Math.round(availDos * 10.0) / 10.0);
            row.put("totalDos", Math.round(totalDos * 10.0) / 10.0);
            row.put("seaTransitDays", seaDays);
            row.put("airTransitDays", airDays);
            row.put("riskLevel", riskLevel);
            row.put("riskLabel", riskLabel);
            row.put("suggestedTransport", suggestedTransport);
            row.put("suggestedQty", suggestedQty);
            row.put("estSeaFreightCny", estSeaFreight);
            row.put("estAirFreightCny", estAirFreight);
            plans.add(row);
        }

        // 按断货风险优先级排序：RED_AIR -> YELLOW_SEA -> GREEN -> OVERSTOCK
        Map<String, Integer> order = Map.of("RED_AIR", 1, "YELLOW_SEA", 2, "GREEN", 3, "OVERSTOCK", 4);
        plans.sort(Comparator.comparingInt(m -> order.getOrDefault(String.valueOf(m.get("riskLevel")), 9)));
        return plans;
    }

    public ScmPurchaseOrder convertAlertToPo(String warehouseCode, String skuCode, int qty) {
        List<ScmSupplier> suppliers = scmService.listSuppliers();
        Long supplierId = suppliers.isEmpty() ? 1L : suppliers.get(0).getId();
        if (skuCode.startsWith("SKU-B") && suppliers.size() >= 2) supplierId = suppliers.get(1).getId();
        if (skuCode.startsWith("SKU-C") && suppliers.size() >= 3) supplierId = suppliers.get(2).getId();
        return scmService.createPurchaseOrder(supplierId, skuCode, Math.max(qty, 50), null, warehouseCode,
                "由智能补货预警引擎一键生成补货采购单");
    }
}
