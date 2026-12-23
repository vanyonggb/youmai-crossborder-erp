package com.youmai.erp.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.model.StandardOrderDTO;
import com.youmai.erp.channel.service.ChannelGatewayService;
import com.youmai.erp.common.api.Result;
import com.youmai.erp.oms.service.OrderFulfillmentService;
import com.youmai.erp.sandbox.CrossBorderSandboxService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Tag(name = "2. 多平台渠道适配与店铺授权")
@RestController
@RequestMapping("/api/channel")
@RequiredArgsConstructor
public class ChannelController {

    private final ChannelGatewayService channelGatewayService;
    private final OrderFulfillmentService orderFulfillmentService;
    private final CrossBorderSandboxService sandboxService;
    private final ObjectMapper objectMapper;

    @Operation(summary = "查询当前账号有权限的跨境店铺与 OAuth Token 状态")
    @GetMapping("/shops")
    public Result<List<ChShopAuth>> listShops() {
        return Result.ok(channelGatewayService.listAuthorizedShops());
    }

    @Operation(summary = "手动刷新单个店铺 OAuth Access Token（分布式锁防并发重复刷新）")
    @PostMapping("/shops/{shopId}/refresh-token")
    public Result<Map<String, Object>> refreshShopToken(@PathVariable Long shopId) {
        return Result.ok(channelGatewayService.refreshSingleShopToken(shopId));
    }

    @Operation(summary = "触发临期店铺 Token 批量自动续期任务")
    @PostMapping("/tokens/refresh-expiring")
    public Result<List<Map<String, Object>>> refreshExpiring(@RequestParam(defaultValue = "120") int aheadMinutes) {
        return Result.ok(channelGatewayService.refreshExpiringTokens(aheadMinutes));
    }

    @Operation(summary = "接收外部跨境平台原始 Webhook 订单报文（验签 + 适配器标准化 + 幂等落单）")
    @PostMapping("/webhook/{shopId}")
    public Result<Map<String, Object>> receiveWebhook(
            @PathVariable Long shopId,
            @RequestHeader(value = "X-Webhook-Signature", required = false) String signature,
            @RequestBody Map<String, Object> rawPayload) {
        StandardOrderDTO standard = channelGatewayService.parseAndVerifyWebhook(shopId, rawPayload, signature);
        Map<String, Object> ingestRes = orderFulfillmentService.ingestStandardOrder(standard);
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("normalizedOrder", standard);
        resp.put("ingestResult", ingestRes);
        return Result.ok(resp);
    }

    @Operation(summary = "沙箱一键模拟外部平台下发标准 Webhook 订单（支持自定义重复平台单号演示幂等拦截与 PO BOX 审单挂起）")
    @PostMapping("/mock/simulate-order")
    public Result<Map<String, Object>> simulatePlatformOrder(@RequestBody Map<String, Object> req) throws Exception {
        Long shopId = Long.valueOf(String.valueOf(req.getOrDefault("shopId", 101)));
        String skuCode = String.valueOf(req.getOrDefault("skuCode", "SKU-A01"));
        int qty = Integer.parseInt(String.valueOf(req.getOrDefault("qty", 1)));
        boolean paid = Boolean.parseBoolean(String.valueOf(req.getOrDefault("paid", true)));
        boolean poBox = Boolean.parseBoolean(String.valueOf(req.getOrDefault("poBox", false)));
        String customPlatformOrderId = req.get("platformOrderId") == null ? null : String.valueOf(req.get("platformOrderId"));

        ChShopAuth shop = channelGatewayService.getShopById(shopId);
        Map<String, Object> rawPayload = sandboxService.generateMockPlatformPayload(
                shop.getPlatform(), shop.getSite(), skuCode, qty, paid, customPlatformOrderId);
        if (poBox) {
            if ("AMAZON".equalsIgnoreCase(shop.getPlatform())) rawPayload.put("AddressLine", "PO BOX 8821, Austin, TX 78701");
            else if ("TIKTOK".equalsIgnoreCase(shop.getPlatform())) rawPayload.put("full_address", "PO BOX 7742, Miami, FL 33101");
            else rawPayload.put("recipient_address", "PO BOX 331, Singapore 018956");
        }
        String rawJson = objectMapper.writeValueAsString(rawPayload);
        String sig = sandboxService.signPayload(shop.getWebhookSecret(), rawJson);

        StandardOrderDTO standard = channelGatewayService.parseAndVerifyWebhook(shopId, rawPayload, sig);
        Map<String, Object> ingestRes = orderFulfillmentService.ingestStandardOrder(standard);

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("rawPayload", rawPayload);
        resp.put("signature", sig);
        resp.put("normalizedOrder", standard);
        resp.put("ingestResult", ingestRes);
        return Result.ok(resp);
    }

    @Operation(summary = "开启/关闭下一次平台发货回调 HTTP 429 限流模拟（验证指数退避自动恢复）")
    @PostMapping("/mock/toggle-429")
    public Result<Map<String, Object>> toggle429(@RequestParam(defaultValue = "true") boolean enabled) {
        sandboxService.setSimulate429Once(enabled);
        return Result.ok(Map.of("simulate429Once", enabled));
    }
}
