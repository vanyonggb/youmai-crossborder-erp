package com.youmai.erp.web;

import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.fms.service.AfterSalesRmaService;
import com.youmai.erp.oms.entity.OmsRmaOrder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Tag(name = "8. 跨境售后退货 RMA 与海外仓质检中心")
@RestController
@RequestMapping("/api/rma")
@RequiredArgsConstructor
public class RmaController {

    private final AfterSalesRmaService rmaService;

    @Operation(summary = "查询授权店铺的跨境售后退货单列表")
    @GetMapping("/orders")
    public Result<List<OmsRmaOrder>> listRmas(@RequestParam(defaultValue = "ALL") String status) {
        return Result.ok(rmaService.listAuthorizedRmas(status));
    }

    @Operation(summary = "发起跨境售后退货申请（自动触发 COLA 状态机 AFTER_SALE 及 Amazon 48h 倒计时）")
    @PostMapping("/orders")
    public Result<OmsRmaOrder> createRma(@RequestBody Map<String, Object> body) {
        AuthContextHolder.get().requirePermission("rma:manage", "发起跨境售后退货RMA");
        String orderNo = String.valueOf(body.getOrDefault("orderNo", ""));
        String rmaType = String.valueOf(body.getOrDefault("rmaType", "RETURN_REFUND"));
        String reason = String.valueOf(body.getOrDefault("reason", "买家申请退货"));
        BigDecimal amt = body.get("refundOrigAmount") != null && !String.valueOf(body.get("refundOrigAmount")).isBlank()
                ? new BigDecimal(String.valueOf(body.get("refundOrigAmount"))) : null;
        return Result.ok(rmaService.createRma(orderNo, rmaType, reason, amt));
    }

    @Operation(summary = "海外仓收货质检回调（GOOD 良品自动重新上架并刷新 Redis / DEFECTIVE 残次品隔离报废）")
    @PostMapping("/orders/{rmaId}/inspect")
    public Result<OmsRmaOrder> inspectReturn(
            @PathVariable Long rmaId,
            @RequestParam(defaultValue = "GOOD") String qcResult) {
        AuthContextHolder.get().requirePermission("rma:manage", "海外仓退货质检判定");
        return Result.ok(rmaService.inspectWarehouseReturn(rmaId, qcResult));
    }

    @Operation(summary = "审批退款并执行财务红冲（写入负向 REFUND 明细并重算单笔净毛利）")
    @PostMapping("/orders/{rmaId}/refund")
    public Result<Map<String, Object>> approveRefund(@PathVariable Long rmaId) {
        AuthContextHolder.get().requirePermission("rma:manage", "审批售后退款红冲");
        return Result.ok(rmaService.approveRefundAndSyncFinance(rmaId));
    }
}
