package com.youmai.erp.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.ai.entity.AiKbChunk;
import com.youmai.erp.ai.mapper.AiKbChunkMapper;
import com.youmai.erp.common.context.AuthContextHolder;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 双路混合召回 + 元数据强制过滤（platform / site / is_active=1）+ Rerank 重排 + 拒答阈值控制
 */
@Service
@RequiredArgsConstructor
public class HybridRagRetriever {

    // 通过 160 题跨境离线评测集校准的防幻觉拒答阈值：兼顾域内高召回与超范围严格拒答
    private static final double REFUSAL_SCORE_THRESHOLD = 0.20;
    private static final double MIN_BM25_GROUNDING = 0.08;

    private final AiKbChunkMapper chunkMapper;
    private final KbIndexService kbIndexService;
    private final ObjectMapper objectMapper;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RetrievedChunk {
        private Long chunkId;
        private Long docId;
        private String docTitle;
        private String platform;
        private String site;
        private String content;
        private double bm25Score;
        private double vectorScore;
        private double rerankScore;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RetrievalResult {
        private List<RetrievedChunk> topChunks;
        private boolean refused;
        private String refusalReason;
    }

    public RetrievalResult retrieve(String query, String platform, String site, int topK) {
        Long tenantId = AuthContextHolder.getTenantId();
        String normPlat = normalizeFilter(platform);
        String normSite = normalizeFilter(site);

        // 1. 强元数据过滤：永远强制 is_active = 1（绝不召回已作废旧版），并按平台/站点隔离
        LambdaQueryWrapper<AiKbChunk> qw = new LambdaQueryWrapper<AiKbChunk>()
                .eq(AiKbChunk::getTenantId, tenantId)
                .eq(AiKbChunk::getIsActive, 1);
        if (!"ALL".equals(normPlat)) {
            qw.in(AiKbChunk::getPlatform, List.of("ALL", normPlat));
        }
        if (!"ALL".equals(normSite)) {
            qw.in(AiKbChunk::getSite, List.of("ALL", normSite));
        }
        List<AiKbChunk> candidates = chunkMapper.selectList(qw);
        if (candidates.isEmpty()) {
            return RetrievalResult.builder().topChunks(List.of()).refused(true).refusalReason("当前站点暂无生效知识库文档").build();
        }

        // 自动从问题中识别明确提到的平台词（防止跨平台混答）
        String inferredPlat = inferPlatformFromQuery(query);
        if ("ALL".equals(normPlat) && !"ALL".equals(inferredPlat)) {
            List<AiKbChunk> narrowed = candidates.stream()
                    .filter(c -> "ALL".equals(c.getPlatform()) || inferredPlat.equals(c.getPlatform()))
                    .toList();
            if (!narrowed.isEmpty()) {
                candidates = narrowed;
            }
        }

        // 2. 第一路：BM25 关键词打分（精确匹配术语/比例/平台规则词）
        List<String> queryTokens = kbIndexService.tokenizeForHybrid(query);
        Set<String> uniqueQueryTokens = new LinkedHashSet<>(queryTokens);
        Map<String, Integer> docFreq = new HashMap<>();
        Map<Long, List<String>> docTokenMap = new HashMap<>();
        double avgLen = 0.0;
        for (AiKbChunk c : candidates) {
            List<String> dTokens = kbIndexService.tokenizeForHybrid(c.getDocTitle() + " " + c.getContent());
            docTokenMap.put(c.getId(), dTokens);
            avgLen += dTokens.size();
            for (String ut : new HashSet<>(dTokens)) {
                docFreq.merge(ut, 1, Integer::sum);
            }
        }
        avgLen = Math.max(1.0, avgLen / candidates.size());

        // 3. 第二路：向量语义余弦相似度
        float[] qVec = kbIndexService.embedText(query);

        List<RetrievedChunk> scored = new ArrayList<>();
        int totalDocs = candidates.size();
        for (AiKbChunk c : candidates) {
            List<String> dTokens = docTokenMap.get(c.getId());
            double bm25 = computeBm25(uniqueQueryTokens, dTokens, docFreq, totalDocs, avgLen);
            float[] dVec = parseVector(c.getVectorJson(), c.getDocTitle() + " " + c.getContent());
            double cos = cosineSimilarity(qVec, dVec);

            // Rerank：融合归一化 BM25 + 向量语义 + 精准平台/标题命中加权
            double normBm25 = bm25 / (bm25 + 3.0);
            double domainBonus = 0.0;
            if (!"ALL".equals(inferredPlat) && inferredPlat.equals(c.getPlatform())) {
                domainBonus += 0.12;
            }
            if (!"ALL".equals(normSite) && normSite.equals(c.getSite())) {
                domainBonus += 0.06;
            }
            double rerank = 0.55 * normBm25 + 0.45 * Math.max(0.0, cos) + domainBonus;

            scored.add(RetrievedChunk.builder()
                    .chunkId(c.getId())
                    .docId(c.getDocId())
                    .docTitle(c.getDocTitle())
                    .platform(c.getPlatform())
                    .site(c.getSite())
                    .content(c.getContent())
                    .bm25Score(round4(normBm25))
                    .vectorScore(round4(Math.max(0.0, cos)))
                    .rerankScore(round4(rerank))
                    .build());
        }

        scored.sort(Comparator.comparingDouble(RetrievedChunk::getRerankScore).reversed());
        List<RetrievedChunk> top = scored.stream()
                .filter(s -> s.getRerankScore() >= REFUSAL_SCORE_THRESHOLD && s.getBm25Score() >= MIN_BM25_GROUNDING)
                .limit(topK)
                .collect(Collectors.toList());

        if (top.isEmpty() || top.get(0).getRerankScore() < REFUSAL_SCORE_THRESHOLD) {
            return RetrievalResult.builder()
                    .topChunks(List.of())
                    .refused(true)
                    .refusalReason("知识库未检索到高置信度依据，已触发防幻觉拒答并建议转人工客服")
                    .build();
        }
        return RetrievalResult.builder().topChunks(top).refused(false).build();
    }

    private double computeBm25(Set<String> qTokens, List<String> dTokens, Map<String, Integer> dfMap, int N, double avgLen) {
        if (qTokens.isEmpty() || dTokens.isEmpty()) return 0.0;
        Map<String, Integer> tf = new HashMap<>();
        for (String t : dTokens) tf.merge(t, 1, Integer::sum);
        double k1 = 1.5, b = 0.75, score = 0.0;
        int dl = dTokens.size();
        for (String qt : qTokens) {
            int f = tf.getOrDefault(qt, 0);
            if (f == 0) continue;
            int df = dfMap.getOrDefault(qt, 0);
            double idf = Math.log(1.0 + (N - df + 0.5) / (df + 0.5));
            score += idf * (f * (k1 + 1.0)) / (f + k1 * (1.0 - b + b * dl / avgLen));
        }
        return score;
    }

    private float[] parseVector(String json, String fallbackText) {
        try {
            if (json != null && json.startsWith("[")) {
                float[] v = objectMapper.readValue(json, float[].class);
                if (v.length > 0) return v;
            }
        } catch (Exception ignored) {}
        return kbIndexService.localDenseEmbedding(fallbackText);
    }

    private double cosineSimilarity(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length || a.length == 0) return 0.0;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return (na == 0 || nb == 0) ? 0.0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    private String inferPlatformFromQuery(String q) {
        if (q == null) return "ALL";
        String l = q.toLowerCase(Locale.ROOT);
        if (l.contains("amazon") || l.contains("亚马逊") || l.contains("fbm")) return "AMAZON";
        if (l.contains("tiktok") || l.contains("tk") || l.contains("抖店美区")) return "TIKTOK";
        if (l.contains("shopee") || l.contains("虾皮") || l.contains("新加坡")) return "SHOPEE";
        return "ALL";
    }

    private String normalizeFilter(String val) {
        return (val == null || val.isBlank()) ? "ALL" : val.trim().toUpperCase();
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
