package com.youmai.erp.web;

import com.youmai.erp.ai.entity.AiChatMessage;
import com.youmai.erp.ai.entity.AiKbDocument;
import com.youmai.erp.ai.entity.AiToolCallLog;
import com.youmai.erp.ai.service.CrossBorderAiChatService;
import com.youmai.erp.ai.service.KbIndexService;
import com.youmai.erp.ai.service.RagOfflineEvalService;
import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Map;

@Tag(name = "6. AI 跨境智能助手（Spring AI + 双路混合 RAG + 安全只读 Tool Calling）")
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiController {

    private final CrossBorderAiChatService chatService;
    private final KbIndexService kbIndexService;
    private final RagOfflineEvalService evalService;

    @Operation(summary = "WebFlux SSE 流式对话（支持多轮 Redis ChatMemory、双路混合 RAG 溯源与实时业务只读 Tool Calling）")
    @GetMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> streamChat(
            @RequestParam(required = false) String sessionId,
            @RequestParam String query,
            @RequestParam(defaultValue = "ALL") String platform,
            @RequestParam(defaultValue = "ALL") String site) {
        return chatService.streamChat(sessionId, query, platform, site);
    }

    @Operation(summary = "查询指定会话的历史消息记录")
    @GetMapping("/chat/sessions/{sessionId}/messages")
    public Result<List<AiChatMessage>> sessionMessages(@PathVariable String sessionId) {
        return Result.ok(chatService.listSessionMessages(sessionId));
    }

    @Operation(summary = "查询跨境知识库文档列表（含生效版本与历史失效版本）")
    @GetMapping("/kb/docs")
    public Result<List<AiKbDocument>> listKbDocs(
            @RequestParam(defaultValue = "ALL") String platform,
            @RequestParam(defaultValue = "ALL") String site,
            @RequestParam(required = false) Boolean onlyActive) {
        return Result.ok(kbIndexService.listDocuments(platform, site, onlyActive));
    }

    @Operation(summary = "上传或更新跨境政策/SOP 知识库新版本（自动失效旧版本切片防政策串味）")
    @PostMapping("/kb/docs")
    public Result<AiKbDocument> upsertKbDoc(@RequestBody Map<String, String> body) {
        AuthContextHolder.get().requirePermission("ai:kb:manage", "上传/更新跨境知识库版本");
        return Result.ok(kbIndexService.upsertDocument(
                body.getOrDefault("docCode", "CUSTOM_" + System.currentTimeMillis()),
                body.getOrDefault("title", "未命名跨境规范"),
                body.getOrDefault("docType", "POLICY"),
                body.getOrDefault("platform", "ALL"),
                body.getOrDefault("site", "ALL"),
                body.getOrDefault("version", "v1"),
                body.getOrDefault("content", "")
        ));
    }

    @Operation(summary = "启用或停用指定知识库文档（同步控制底层切片 is_active）")
    @PostMapping("/kb/docs/{docId}/toggle")
    public Result<Map<String, Object>> toggleKbDoc(@PathVariable Long docId, @RequestParam boolean active) {
        AuthContextHolder.get().requirePermission("ai:kb:manage", "启停跨境知识库文档");
        kbIndexService.toggleDocumentActive(docId, active);
        return Result.ok(Map.of("docId", docId, "active", active));
    }

    @Operation(summary = "查看 AI 只读 Tool Calling 调用与越权拦截审计日志")
    @GetMapping("/tools/audit-logs")
    public Result<List<AiToolCallLog>> listToolAuditLogs() {
        return Result.ok(chatService.listRecentToolAuditLogs());
    }

    @Operation(summary = "一键运行 160 条跨境业务离线评测集（验证 Top-5 召回率、防幻觉拒答率、旧版本 0 串味）")
    @PostMapping("/eval/run-160")
    public Result<Map<String, Object>> run160Eval() {
        return Result.ok(evalService.runOfflineEvaluation());
    }
}
