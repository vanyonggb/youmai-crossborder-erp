package com.youmai.erp.channel.adapter;

import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.model.StandardOrderDTO;

import java.util.Map;

/**
 * 跨境电商平台渠道适配器策略接口（新增平台只需实现该接口，零侵入中台核心）
 */
public interface ChannelAdapter {

    String platformCode();

    boolean verifyWebhookSignature(ChShopAuth shop, String rawBody, String signature);

    StandardOrderDTO normalizeOrder(ChShopAuth shop, Map<String, Object> rawPayload);

    boolean pushShipmentTracking(ChShopAuth shop, String platformOrderId, String carrierCode, String trackingNo);
}
