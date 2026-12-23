package com.youmai.erp.web;

import com.youmai.erp.ai.service.KbIndexService;
import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.service.ChannelGatewayService;
import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.fms.entity.FmsOrderProfit;
import com.youmai.erp.fms.service.FinanceReconcileService;
import com.youmai.erp.inventory.entity.InvOverseasStock;
import com.youmai.erp.inventory.service.OverseasStockService;
import com.youmai.erp.inventory.service.ProductCacheService;
import com.youmai.erp.oms.entity.OmsOrderMain;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "0. 跨境经营总览看板")
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final ChannelGatewayService channelService;
    private final OverseasStockService stockService;
    private final ProductCacheService productCacheService;
    private final OrderFulfillmentService orderService;
    private final FinanceReconcileService financeService;
    private final KbIndexService kbIndexService;

    @Operation(summary = "获取当前授权视角下的跨境经营核心指标")
    @GetMapping("/summary")
    public Result<Map<String, Object>> summary() {
        List<ChShopAuth> shops = channelService.listAuthorizedShops();
        List<Map<String, Object>> orders = orderService.searchOrders(null, "ALL", "ALL", null);
        List<InvOverseasStock> stocks = stockService.listStocks(null, null);
        List<FmsOrderProfit> profits = financeService.listAuthorizedProfits(null, "ALL");

        long waitAllocateCount = orders.stream()
                .map(m -> (OmsOrderMain) m.get("order"))
                .filter(o -> "WAIT_ALLOCATE".equals(o.getOrderStatus()) || "MANUAL_HOLD".equals(o.getOrderStatus()))
                .count();
        long shippedCount = orders.stream()
                .map(m -> (OmsOrderMain) m.get("order"))
                .filter(o -> "SHIPPED".equals(o.getOrderStatus()) || "COMPLETED".equals(o.getOrderStatus()))
                .count();
        long tokenAlertCount = shops.stream().filter(s -> !"NORMAL".equals(s.getAuthStatus())).count();
        int totalAvailStock = stocks.stream().mapToInt(InvOverseasStock::getAvailableStock).sum();
        int totalLockedStock = stocks.stream().mapToInt(InvOverseasStock::getLockedStock).sum();

        BigDecimal totalRevenueCny = profits.stream()
                .map(FmsOrderProfit::getRevenueCny)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalGrossProfitCny = profits.stream()
                .map(FmsOrderProfit::getGrossProfitCny)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long diffRedCount = profits.stream().filter(p -> "DIFF_RED".equals(p.getReconcileStatus())).count();
        int activeKbDocs = kbIndexService.listDocuments("ALL", "ALL", true).size();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("currentUser", AuthContextHolder.get());
        data.put("shopCount", shops.size());
        data.put("tokenAlertCount", tokenAlertCount);
        data.put("orderCount", orders.size());
        data.put("pendingFulfillmentCount", waitAllocateCount);
        data.put("shippedCount", shippedCount);
        data.put("totalAvailableStock", totalAvailStock);
        data.put("totalLockedStock", totalLockedStock);
        data.put("skuCacheHitRatePct", Math.round(productCacheService.getCacheHitRate() * 100.0) / 100.0);
        data.put("totalRevenueCny", totalRevenueCny);
        data.put("totalGrossProfitCny", totalGrossProfitCny);
        data.put("diffRedCount", diffRedCount);
        data.put("activeKbDocs", activeKbDocs);
        return Result.ok(data);
    }
}
