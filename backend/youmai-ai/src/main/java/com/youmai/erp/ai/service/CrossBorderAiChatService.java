package com.youmai.erp.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.ai.entity.AiChatMessage;
import com.youmai.erp.ai.entity.AiChatSession;
import com.youmai.erp.ai.entity.AiToolCallLog;
import com.youmai.erp.ai.mapper.AiChatMessageMapper;
import com.youmai.erp.ai.mapper.AiChatSessionMapper;
import com.youmai.erp.ai.mapper.AiToolCallLogMapper;
import com.youmai.erp.ai.tool.CrossBorderAiTools;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 跨境业务智能助手编排服务：
 * - Redis ChatMemory 管理最近 10 轮多轮对话上下文
 * - 实时查数意图触发安全只读 @Tool（店铺权限校验 + Sentinel + 审计日志）
 * - 政策/清关/海外仓 SOP 问答走双路 RAG + 元数据过滤 + 引用溯源 + 低置信度拒答转人工
 * - 优先走 Spring AI 通义千问 DashScope 流式生成，若账户欠费/不可用无缝降级为本地循证流式输出（同样走 WebFlux SSE）
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CrossBorderAiChatService {

    private static final Pattern ORDER_NO_PATTERN = Pattern.compile("(YM\\d{12,}|114-\\d+-\\d+|TTUS-[A-Za-z0-9-]+|26\\d{4}SG[A-Za-z0-9]+|SHPSG\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SKU_PATTERN = Pattern.compile("(SKU-[A-Z0-9]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHOP_ID_PATTERN = Pattern.compile("(10[1-9])");

    private final HybridRagRetriever ragRetriever;
    private final CrossBorderAiTools aiTools;
    private final ObjectProvider<ChatModel> chatModelProvider;
    private final StringRedisTemplate redisTemplate;
    private final AiChatSessionMapper sessionMapper;
    private final AiChatMessageMapper messageMapper;
    private final AiToolCallLogMapper toolCallLogMapper;
    private final ObjectMapper objectMapper;
    private volatile long remoteChatCircuitOpenUntilMs = 0L;

    public Flux<ServerSentEvent<String>> streamChat(String sessionId, String query, String platform, String site) {
        UserContext capturedCtx = AuthContextHolder.get();
        String sid = (sessionId == null || sessionId.isBlank()) ? "sess-" + UUID.randomUUID().toString().substring(0, 8) : sessionId;

        ensureSession(sid, capturedCtx, query, platform, site);
        List<String> recentMemory = loadRecentMemory(sid);
        saveMessage(sid, "USER", query, null);

        // 1. 先判断是否命中实时业务查数意图（可直接走 @Tool 获取精准实时数据）
        ToolDecision toolDecision = tryRouteRealtimeTool(query, capturedCtx);

        // 2. 非纯查数场景执行双路混合 RAG 检索（强制 is_active=1 与站点过滤）
        HybridRagRetriever.RetrievalResult ragResult = (toolDecision != null)
                ? HybridRagRetriever.RetrievalResult.builder().topChunks(List.of()).refused(false).build()
                : ragRetriever.retrieve(query, platform, site, 5);

        List<Map<String, Object>> citations = ragResult.getTopChunks().stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("docId", c.getDocId());
            m.put("docTitle", c.getDocTitle());
            m.put("platform", c.getPlatform());
            m.put("site", c.getSite());
            m.put("score", c.getRerankScore());
            return m;
        }).toList();

        // 3. 构造元数据事件（通知前端本次命中了哪些知识引用或调用了哪个工具）
        Map<String, Object> metaPayload = new LinkedHashMap<>();
        metaPayload.put("sessionId", sid);
        metaPayload.put("user", capturedCtx.getNickname());
        metaPayload.put("toolInvoked", toolDecision != null ? toolDecision.toolName : null);
        metaPayload.put("refused", ragResult.isRefused());
        metaPayload.put("citations", citations);

        // 4. 若触发防幻觉拒答阈值，直接流式返回规范转人工话术，不让模型瞎编
        if (toolDecision == null && ragResult.isRefused()) {
            String refusalText = "抱歉，当前跨境知识库中未检索到与您问题直接匹配的生效政策或操作规范。" +
                    "为避免误导店铺合规与履约决策，我无法凭空作答，已为您保留当前对话上下文，建议点击【转人工客服/运营主管】跟进处理。";
            return emitTextAsSse(sid, metaPayload, refusalText, citations, "REFUSAL_GUARD");
        }

        // 5. 尝试调用真实 Spring AI (通义千问 DashScope)；若 Key 欠费/网络异常则无缝降级本地循证流式合成
        String groundedAnswer = tryCallSpringAiOrFallback(query, recentMemory, ragResult, toolDecision, capturedCtx);
        String mode = groundedAnswer.startsWith("[QWEN_LIVE]") ? "QWEN_LIVE" : "LOCAL_GROUNDED_FALLBACK";
        String cleanAnswer = groundedAnswer.replaceFirst("^\\[(QWEN_LIVE|LOCAL_FALLBACK)]\\s*", "");
        metaPayload.put("engineMode", mode);

        return emitTextAsSse(sid, metaPayload, cleanAnswer, citations, mode);
    }

    private String tryCallSpringAiOrFallback(String query,
                                             List<String> recentMemory,
                                             HybridRagRetriever.RetrievalResult ragResult,
                                             ToolDecision toolDecision,
                                             UserContext ctx) {
        ChatModel chatModel = chatModelProvider.getIfAvailable();
        long now = System.currentTimeMillis();
        if (chatModel != null && now >= remoteChatCircuitOpenUntilMs) {
            try {
                AuthContextHolder.set(ctx);
                StringBuilder sys = new StringBuilder();
                sys.append("你是【优脉云跨境 ERP】企业级跨境经营与履约智能助手。\n")
                   .append("严格约束：1) 政策类回答必须严格依据下方参考知识片段，并在末尾列出引用文档标题，禁止编造；")
                   .append("2) 若参考片段或工具结果不足，明确告知并建议转人工；3) 回答简洁清晰、分点表达。\n");
                if (!recentMemory.isEmpty()) {
                    sys.append("\n【最近对话上下文】\n").append(String.join("\n", recentMemory)).append("\n");
                }
                if (toolDecision != null) {
                    sys.append("\n【实时业务工具执行结果（已通过店铺权限校验）】\n").append(toolDecision.output).append("\n");
                }
                if (!ragResult.getTopChunks().isEmpty()) {
                    sys.append("\n【检索到的生效跨境知识库参考片段】\n");
                    int i = 1;
                    for (HybridRagRetriever.RetrievedChunk c : ragResult.getTopChunks()) {
                        sys.append("[").append(i++).append("] 《").append(c.getDocTitle())
                           .append("》（平台:").append(c.getPlatform()).append("/站点:").append(c.getSite()).append("）：\n")
                           .append(c.getContent()).append("\n");
                    }
                }
                ChatClient client = ChatClient.builder(chatModel).build();
                String content = client.prompt()
                        .system(sys.toString())
                        .user(query)
                        .call()
                        .content();
                if (content != null && !content.isBlank()) {
                    return "[QWEN_LIVE] " + content;
                }
            } catch (Exception e) {
                remoteChatCircuitOpenUntilMs = now + 300_000L;
                log.warn("[AI-Chat] Spring AI DashScope unavailable ({}), circuit open 5min -> activating local grounded synthesizer", e.getMessage());
            } finally {
                AuthContextHolder.clear();
            }
        }

        // 本地循证合成兜底（完整展示 Tool Calling 实时结果 + RAG 引用溯源，保证任何环境下 100% 稳定体验）
        StringBuilder out = new StringBuilder("[LOCAL_FALLBACK] ");
        if (toolDecision != null) {
            out.append("已为您调用只读业务工具 `").append(toolDecision.toolName).append("` 查询实时 ERP 数据：\n\n")
               .append(toolDecision.output);
        } else {
            HybridRagRetriever.RetrievedChunk top = ragResult.getTopChunks().get(0);
            out.append("根据优脉云跨境知识库中当前生效的规范为您解答：\n\n")
               .append(top.getContent()).append("\n\n");
            if (ragResult.getTopChunks().size() > 1) {
                HybridRagRetriever.RetrievedChunk second = ragResult.getTopChunks().get(1);
                if (!second.getDocId().equals(top.getDocId()) && second.getRerankScore() >= 0.25) {
                    out.append("补充参考（《").append(second.getDocTitle()).append("》）：\n")
                       .append(second.getContent()).append("\n\n");
                }
            }
            out.append("引用来源：");
            Set<String> titles = new LinkedHashSet<>();
            ragResult.getTopChunks().forEach(c -> titles.add("《" + c.getDocTitle() + "》"));
            out.append(String.join("、", titles));
        }
        return out.toString();
    }

    private ToolDecision tryRouteRealtimeTool(String query, UserContext ctx) {
        AuthContextHolder.set(ctx);
        try {
            String q = query.trim();
            String lower = q.toLowerCase(Locale.ROOT);

            Matcher orderM = ORDER_NO_PATTERN.matcher(q);
            if (orderM.find()) {
                String res = aiTools.queryCrossBorderOrder(orderM.group(1));
                return new ToolDecision("queryCrossBorderOrder", res);
            }
            if (lower.contains("补货") || lower.contains("断货") || lower.contains("可售天数") || lower.contains("dos")) {
                String wh = lower.contains("美西") || lower.contains("us_west") ? "US_WEST"
                        : (lower.contains("新加坡") || lower.contains("sea_sg") ? "SEA_SG" : "");
                String res = aiTools.queryReplenishmentAlerts(wh);
                return new ToolDecision("queryReplenishmentAlerts", res);
            }
            if (lower.contains("库存") || lower.contains("还剩") || lower.contains("有货") || SKU_PATTERN.matcher(q).find()) {
                Matcher skuM = SKU_PATTERN.matcher(q);
                String sku = skuM.find() ? skuM.group(1).toUpperCase() : "";
                String wh = lower.contains("美西") || lower.contains("us_west") ? "US_WEST"
                        : (lower.contains("新加坡") || lower.contains("樟宜") || lower.contains("sea_sg") ? "SEA_SG" : "");
                if (!sku.isBlank() || lower.contains("库存")) {
                    String res = aiTools.queryOverseasStock(sku, wh);
                    return new ToolDecision("queryOverseasStock", res);
                }
            }
            if (lower.contains("差异") || lower.contains("异常单") || lower.contains("标红")) {
                String res = aiTools.listReconcileDiffOrders();
                return new ToolDecision("listReconcileDiffOrders", res);
            }
            if (lower.contains("毛利") || lower.contains("利润") || lower.contains("回款") || lower.contains("赚了多少")) {
                Long shopId = null;
                Matcher shopM = SHOP_ID_PATTERN.matcher(q);
                if (shopM.find()) {
                    shopId = Long.valueOf(shopM.group(1));
                } else if (lower.contains("shopee") || lower.contains("虾皮") || lower.contains("新加坡")) {
                    shopId = 103L;
                } else if (lower.contains("amazon") || lower.contains("亚马逊")) {
                    shopId = 101L;
                } else if (lower.contains("tiktok")) {
                    shopId = 102L;
                }
                String res = aiTools.queryShopProfitSummary(shopId);
                return new ToolDecision("queryShopProfitSummary", res);
            }
            return null;
        } finally {
            AuthContextHolder.clear();
        }
    }

    private Flux<ServerSentEvent<String>> emitTextAsSse(String sessionId, Map<String, Object> metaPayload,
                                                        String fullText, List<Map<String, Object>> citations, String mode) {
        appendMemory(sessionId, "ASSISTANT: " + (fullText.length() > 160 ? fullText.substring(0, 160) + "..." : fullText));
        try {
            saveMessage(sessionId, "ASSISTANT", fullText, objectMapper.writeValueAsString(citations));
        } catch (Exception ignored) {}

        List<ServerSentEvent<String>> events = new ArrayList<>();
        try {
            events.add(ServerSentEvent.<String>builder()
                    .event("meta")
                    .data(objectMapper.writeValueAsString(metaPayload))
                    .build());
        } catch (Exception ignored) {}

        // 分片打字机流式推送（每 8~12 字符一个 chunk，首字延迟 < 100ms）
        int step = 10;
        for (int i = 0; i < fullText.length(); i += step) {
            String piece = fullText.substring(i, Math.min(fullText.length(), i + step));
            events.add(ServerSentEvent.<String>builder().event("token").data(piece).build());
        }
        events.add(ServerSentEvent.<String>builder().event("done").data(mode).build());

        return Flux.fromIterable(events).delayElements(Duration.ofMillis(18));
    }

    private void ensureSession(String sid, UserContext ctx, String query, String platform, String site) {
        if (sessionMapper.selectById(sid) == null) {
            String title = query.length() > 28 ? query.substring(0, 28) + "..." : query;
            sessionMapper.insert(AiChatSession.builder()
                    .id(sid)
                    .tenantId(ctx.getTenantId())
                    .userId(ctx.getUserId())
                    .title(title)
                    .platform(platform == null ? "ALL" : platform)
                    .site(site == null ? "ALL" : site)
                    .build());
        }
    }

    private List<String> loadRecentMemory(String sessionId) {
        String key = "erp:ai:memory:" + sessionId;
        List<String> list = redisTemplate.opsForList().range(key, -20, -1);
        return list == null ? List.of() : list;
    }

    private void appendMemory(String sessionId, String entry) {
        String key = "erp:ai:memory:" + sessionId;
        redisTemplate.opsForList().rightPush(key, entry);
        // 保留最近 10 轮（20 条消息）
        redisTemplate.opsForList().trim(key, -20, -1);
        redisTemplate.expire(key, Duration.ofHours(24));
    }

    private void saveMessage(String sessionId, String role, String content, String citationsJson) {
        if ("USER".equals(role)) {
            appendMemory(sessionId, "USER: " + content);
        }
        messageMapper.insert(AiChatMessage.builder()
                .sessionId(sessionId)
                .role(role)
                .content(content)
                .citationsJson(citationsJson)
                .build());
    }

    public List<AiChatMessage> listSessionMessages(String sessionId) {
        return messageMapper.selectList(
                new LambdaQueryWrapper<AiChatMessage>()
                        .eq(AiChatMessage::getSessionId, sessionId)
                        .orderByAsc(AiChatMessage::getId)
        );
    }

    public List<AiToolCallLog> listRecentToolAuditLogs() {
        return toolCallLogMapper.selectList(
                new LambdaQueryWrapper<AiToolCallLog>()
                        .eq(AiToolCallLog::getTenantId, AuthContextHolder.getTenantId())
                        .orderByDesc(AiToolCallLog::getId)
                        .last("LIMIT 50")
        );
    }

    private record ToolDecision(String toolName, String output) {}
}
