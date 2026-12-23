package com.youmai.erp.ai.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.ai.entity.AiKbChunk;
import com.youmai.erp.ai.entity.AiKbDocument;
import com.youmai.erp.ai.mapper.AiKbChunkMapper;
import com.youmai.erp.ai.mapper.AiKbDocumentMapper;
import com.youmai.erp.common.context.AuthContextHolder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 跨境知识库离线切片与向量入库服务：
 * - 按约 500 字/块、50 字重叠切分（保留语义连贯）
 * - 更新同一 docCode 文档时自动将旧版本与旧切片置 is_active = 0（彻底杜绝旧政策串味）
 * - 优先调用 Spring AI 通义千问 EmbeddingModel，若 Key 未配置/欠费则无缝降级本地归一化哈希稠密向量
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KbIndexService {

    public static final int CHUNK_SIZE = 500;
    public static final int CHUNK_OVERLAP = 50;
    public static final int FALLBACK_DIM = 256;

    private final AiKbDocumentMapper docMapper;
    private final AiKbChunkMapper chunkMapper;
    private final ObjectProvider<EmbeddingModel> embeddingModelProvider;
    private final ObjectMapper objectMapper;
    private volatile long remoteEmbedCircuitOpenUntilMs = 0L;

    @EventListener(ApplicationReadyEvent.class)
    public void ensureSeedDocumentsIndexed() {
        Long count = chunkMapper.selectCount(null);
        if (count != null && count > 0) {
            return;
        }
        List<AiKbDocument> docs = docMapper.selectList(null);
        for (AiKbDocument doc : docs) {
            indexDocumentChunks(doc);
        }
        log.info("[AI-KB] Startup indexed {} seeded cross-border documents into ai_kb_chunk", docs.size());
    }

    @Transactional(rollbackFor = Exception.class)
    public AiKbDocument upsertDocument(String docCode, String title, String docType,
                                       String platform, String site, String version, String content) {
        Long tenantId = AuthContextHolder.getTenantId();
        String normPlat = (platform == null || platform.isBlank()) ? "ALL" : platform.toUpperCase();
        String normSite = (site == null || site.isBlank()) ? "ALL" : site.toUpperCase();

        // 1. 同一 docCode 旧版本全部置为失效 is_active = 0，防旧政策串味
        List<AiKbDocument> oldDocs = docMapper.selectList(
                new LambdaQueryWrapper<AiKbDocument>()
                        .eq(AiKbDocument::getTenantId, tenantId)
                        .eq(AiKbDocument::getDocCode, docCode)
                        .eq(AiKbDocument::getIsActive, 1)
        );
        if (!oldDocs.isEmpty()) {
            docMapper.update(null, new LambdaUpdateWrapper<AiKbDocument>()
                    .eq(AiKbDocument::getTenantId, tenantId)
                    .eq(AiKbDocument::getDocCode, docCode)
                    .set(AiKbDocument::getIsActive, 0));
            List<Long> oldIds = oldDocs.stream().map(AiKbDocument::getId).toList();
            chunkMapper.update(null, new LambdaUpdateWrapper<AiKbChunk>()
                    .in(AiKbChunk::getDocId, oldIds)
                    .set(AiKbChunk::getIsActive, 0));
        }

        // 2. 插入新版本文档并切片向量化入库
        AiKbDocument doc = AiKbDocument.builder()
                .tenantId(tenantId)
                .docCode(docCode)
                .title(title)
                .docType(docType == null ? "POLICY" : docType.toUpperCase())
                .platform(normPlat)
                .site(normSite)
                .version(version == null || version.isBlank() ? "v" + (oldDocs.size() + 1) : version)
                .isActive(1)
                .fileUrl("/minio/kb/" + docCode.toLowerCase() + ".md")
                .content(content)
                .chunkCount(0)
                .build();
        docMapper.insert(doc);
        int chunks = indexDocumentChunks(doc);
        doc.setChunkCount(chunks);
        docMapper.updateById(doc);
        return doc;
    }

    public int indexDocumentChunks(AiKbDocument doc) {
        chunkMapper.delete(new LambdaQueryWrapper<AiKbChunk>().eq(AiKbChunk::getDocId, doc.getId()));
        List<String> pieces = splitWithOverlap(doc.getContent(), CHUNK_SIZE, CHUNK_OVERLAP);
        int idx = 1;
        for (String piece : pieces) {
            float[] vec = embedText(doc.getTitle() + " " + piece);
            String vecJson;
            try {
                vecJson = objectMapper.writeValueAsString(vec);
            } catch (Exception e) {
                vecJson = "[]";
            }
            chunkMapper.insert(AiKbChunk.builder()
                    .tenantId(doc.getTenantId())
                    .docId(doc.getId())
                    .docTitle(doc.getTitle())
                    .chunkNo(idx++)
                    .content(piece)
                    .vectorJson(vecJson)
                    .platform(doc.getPlatform())
                    .site(doc.getSite())
                    .isActive(doc.getIsActive())
                    .build());
        }
        return pieces.size();
    }

    public List<String> splitWithOverlap(String text, int chunkSize, int overlap) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String clean = text.trim();
        if (clean.length() <= chunkSize) {
            return List.of(clean);
        }
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < clean.length()) {
            int end = Math.min(clean.length(), start + chunkSize);
            // Try breaking at natural Chinese/English punctuation near end
            if (end < clean.length()) {
                int bestBreak = Math.max(clean.lastIndexOf('。', end), clean.lastIndexOf('\n', end));
                if (bestBreak > start + chunkSize / 2) {
                    end = bestBreak + 1;
                }
            }
            chunks.add(clean.substring(start, end).trim());
            if (end >= clean.length()) break;
            start = Math.max(start + 1, end - overlap);
        }
        return chunks;
    }

    /**
     * 优先调用通义千问 Embedding，异常时降级至本地确定性语义字符 N-gram 稠密向量（保证混合检索可用）
     */
    public float[] embedText(String text) {
        EmbeddingModel model = embeddingModelProvider.getIfAvailable();
        long now = System.currentTimeMillis();
        if (model != null && now >= remoteEmbedCircuitOpenUntilMs) {
            try {
                float[] remote = model.embed(text);
                if (remote != null && remote.length > 0) {
                    return remote;
                }
            } catch (Exception e) {
                // 熔断降级冷却 5 分钟，避免 DashScope 欠费/异常时每次检索都重复触发远程超时与重试
                remoteEmbedCircuitOpenUntilMs = now + 300_000L;
                log.warn("[AI-KB] Remote Embedding unavailable ({}), circuit open 5min -> using local dense vector", e.getMessage());
            }
        }
        return localDenseEmbedding(text);
    }

    public float[] localDenseEmbedding(String text) {
        float[] v = new float[FALLBACK_DIM];
        if (text == null || text.isBlank()) return v;
        String norm = text.toLowerCase(Locale.ROOT).replaceAll("[\\s\\p{Punct}，。！？、；：（）【】“”‘’]+", " ");
        // Word + Chinese unigram & bigram feature hashing
        for (String token : tokenizeForHybrid(norm)) {
            int h = Math.abs(Arrays.hashCode(token.getBytes(StandardCharsets.UTF_8)));
            v[h % FALLBACK_DIM] += 1.0f;
        }
        double mag = 0.0;
        for (float f : v) mag += f * f;
        float denom = (float) Math.sqrt(mag);
        if (denom > 1e-6f) {
            for (int i = 0; i < v.length; i++) v[i] /= denom;
        }
        return v;
    }

    public List<String> tokenizeForHybrid(String text) {
        if (text == null || text.isBlank()) return List.of();
        String lower = text.toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        // Extract ASCII alphanumeric words (e.g. amazon, sku-a01, usps, vat, cr, lsr, fcc, 2.5%)
        StringBuilder ascii = new StringBuilder();
        List<Character> cjk = new ArrayList<>();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                ascii.append(c);
            } else {
                if (ascii.length() >= 2) {
                    tokens.add(ascii.toString());
                }
                ascii.setLength(0);
                if (c >= 0x4E00 && c <= 0x9FFF) {
                    cjk.add(c);
                } else {
                    flushCjk(cjk, tokens);
                }
            }
        }
        if (ascii.length() >= 2) tokens.add(ascii.toString());
        flushCjk(cjk, tokens);
        return tokens;
    }

    private void flushCjk(List<Character> cjk, List<String> tokens) {
        if (cjk.isEmpty()) return;
        for (int i = 0; i < cjk.size(); i++) {
            if (i + 1 < cjk.size()) {
                tokens.add("" + cjk.get(i) + cjk.get(i + 1));
            }
            if (i + 2 < cjk.size()) {
                tokens.add("" + cjk.get(i) + cjk.get(i + 1) + cjk.get(i + 2));
            }
        }
        cjk.clear();
    }

    public List<AiKbDocument> listDocuments(String platform, String site, Boolean onlyActive) {
        LambdaQueryWrapper<AiKbDocument> qw = new LambdaQueryWrapper<AiKbDocument>()
                .eq(AiKbDocument::getTenantId, AuthContextHolder.getTenantId())
                .orderByDesc(AiKbDocument::getIsActive, AiKbDocument::getId);
        if (platform != null && !platform.isBlank() && !"ALL".equalsIgnoreCase(platform)) {
            qw.in(AiKbDocument::getPlatform, List.of("ALL", platform.toUpperCase()));
        }
        if (site != null && !site.isBlank() && !"ALL".equalsIgnoreCase(site)) {
            qw.in(AiKbDocument::getSite, List.of("ALL", site.toUpperCase()));
        }
        if (Boolean.TRUE.equals(onlyActive)) {
            qw.eq(AiKbDocument::getIsActive, 1);
        }
        return docMapper.selectList(qw);
    }

    public void toggleDocumentActive(Long docId, boolean active) {
        int val = active ? 1 : 0;
        docMapper.update(null, new LambdaUpdateWrapper<AiKbDocument>()
                .eq(AiKbDocument::getId, docId).set(AiKbDocument::getIsActive, val));
        chunkMapper.update(null, new LambdaUpdateWrapper<AiKbChunk>()
                .eq(AiKbChunk::getDocId, docId).set(AiKbChunk::getIsActive, val));
    }
}
