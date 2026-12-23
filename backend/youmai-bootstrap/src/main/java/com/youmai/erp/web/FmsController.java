package com.youmai.erp.web;

import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.audit.AuditAction;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.fms.entity.FmsFeeDetail;
import com.youmai.erp.fms.entity.FmsOrderProfit;
import com.youmai.erp.fms.service.FinanceReconcileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "5. 跨境财务对账与单笔毛利核算")
@RestController
@RequestMapping("/api/fms")
@RequiredArgsConstructor
public class FmsController {

    private final FinanceReconcileService financeService;

    @Operation(summary = "查询当前授权店铺的单笔订单毛利核算表（支持筛选 DIFF_RED 标红异常单）")
    @GetMapping("/profits")
    public Result<List<FmsOrderProfit>> listProfits(
            @RequestParam(required = false) Long shopId,
            @RequestParam(defaultValue = "ALL") String reconcileStatus) {
        return Result.ok(financeService.listAuthorizedProfits(shopId, reconcileStatus));
    }

    @Operation(summary = "查询指定订单的多币种费用明细（平台回款/佣金/海外仓操作费/尾程运费）")
    @GetMapping("/orders/{orderNo}/fees")
    public Result<List<FmsFeeDetail>> listOrderFees(@PathVariable String orderNo) {
        return Result.ok(financeService.listFeesByOrder(orderNo));
    }

    @AuditAction(module = "FMS", action = "DAILY_RECONCILE", detail = "执行跨境多币种每日财务对账与毛利重算")
    @Operation(summary = "触发每日财务对账与单笔毛利重算（重复触发验证 (order_no, fee_type) 唯一键幂等防重入账）")
    @PostMapping("/reconcile")
    public Result<Map<String, Object>> reconcile(
            @RequestParam(defaultValue = "false") boolean simulateAbnormalFreight) {
        AuthContextHolder.get().requirePermission("fms:reconcile", "执行跨境财务对账与重算");
        return Result.ok(financeService.reconcileShippedOrders(simulateAbnormalFreight));
    }
}
