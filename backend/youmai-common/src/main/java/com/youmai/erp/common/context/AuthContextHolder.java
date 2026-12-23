package com.youmai.erp.common.context;

import java.util.Collections;

public final class AuthContextHolder {
    private static final ThreadLocal<UserContext> HOLDER = new ThreadLocal<>();

    private AuthContextHolder() {}

    public static void set(UserContext ctx) {
        HOLDER.set(ctx);
    }

    public static UserContext get() {
        UserContext ctx = HOLDER.get();
        if (ctx != null) {
            return ctx;
        }
        // Fallback default tenant context for background jobs / non-auth sandbox calls
        return UserContext.builder()
                .tenantId(1L)
                .userId(1L)
                .username("system")
                .nickname("系统任务")
                .roleCode("ADMIN")
                .allShops(true)
                .authorizedShopIds(Collections.emptySet())
                .build();
    }

    public static Long getTenantId() {
        return get().getTenantId();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
