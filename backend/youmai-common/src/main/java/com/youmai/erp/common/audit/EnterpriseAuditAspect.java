package com.youmai.erp.common.audit;

import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * 企业级 Spring AOP 全局敏感操作审计切面
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class EnterpriseAuditAspect {

    private final SysAuditLogMapper auditLogMapper;

    @Around("@annotation(auditAction)")
    public Object around(ProceedingJoinPoint pjp, AuditAction auditAction) throws Throwable {
        long start = System.currentTimeMillis();
        UserContext ctx = AuthContextHolder.get();
        String status = "SUCCESS";
        String detail = auditAction.detail();
        String target = extractTarget(pjp.getArgs());
        try {
            return pjp.proceed();
        } catch (BizException ex) {
            status = ex.getCode() == 403 ? "DENIED" : "FAILED";
            detail = ex.getMessage();
            throw ex;
        } catch (Throwable ex) {
            status = "ERROR";
            detail = ex.getMessage();
            throw ex;
        } finally {
            long cost = System.currentTimeMillis() - start;
            try {
                auditLogMapper.insert(SysAuditLog.builder()
                        .tenantId(ctx.getTenantId())
                        .userId(ctx.getUserId())
                        .username(ctx.getUsername() == null ? "system" : ctx.getUsername())
                        .roleCode(ctx.getRoleCode() == null ? "SYSTEM" : ctx.getRoleCode())
                        .module(auditAction.module())
                        .action(auditAction.action())
                        .targetRef(target.length() > 120 ? target.substring(0, 120) : target)
                        .status(status)
                        .detail(detail != null && detail.length() > 500 ? detail.substring(0, 500) : detail)
                        .durationMs(cost)
                        .build());
            } catch (Exception e) {
                log.warn("[AuditAOP] write sys_audit_log failed: {}", e.getMessage());
            }
        }
    }

    private String extractTarget(Object[] args) {
        if (args == null || args.length == 0) return "-";
        return Arrays.stream(args)
                .filter(a -> a != null && (a instanceof String || a instanceof Number || a instanceof Boolean))
                .map(String::valueOf)
                .limit(3)
                .collect(Collectors.joining(", "));
    }
}
