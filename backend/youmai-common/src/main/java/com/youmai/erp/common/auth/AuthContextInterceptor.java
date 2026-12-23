package com.youmai.erp.common.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

@Component
@RequiredArgsConstructor
public class AuthContextInterceptor implements HandlerInterceptor {

    private final AuthTokenService authTokenService;
    private final ObjectMapper objectMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        UserContext ctx = null;
        String authHeader = request.getHeader("Authorization");
        if (StringUtils.hasText(authHeader) && authHeader.startsWith("Bearer ")) {
            ctx = authTokenService.resolveFromToken(authHeader.substring(7).trim());
        }
        if (ctx == null) {
            String queryToken = request.getParameter("token");
            if (StringUtils.hasText(queryToken)) {
                ctx = authTokenService.resolveFromToken(queryToken.trim());
            }
        }
        if (ctx == null) {
            String demoUser = request.getHeader("X-Demo-User");
            if (!StringUtils.hasText(demoUser)) {
                demoUser = request.getParameter("demoUser");
            }
            if (StringUtils.hasText(demoUser)) {
                ctx = authTokenService.loadByUsername(demoUser.trim());
            }
        }
        if (ctx == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(objectMapper.writeValueAsString(Result.fail(401, "未登录或登录令牌已失效，请重新登录")));
            return false;
        }
        AuthContextHolder.set(ctx);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AuthContextHolder.clear();
    }
}
