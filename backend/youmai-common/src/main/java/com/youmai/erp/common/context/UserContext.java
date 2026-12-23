package com.youmai.erp.common.context;

import com.youmai.erp.common.exception.BizException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserContext {
    private Long tenantId;
    private Long userId;
    private String username;
    private String nickname;
    private String roleCode;
    private String roleName;
    private boolean allShops;
    @Builder.Default
    private Set<Long> authorizedShopIds = Collections.emptySet();
    @Builder.Default
    private Set<String> permissions = Collections.emptySet();

    public boolean hasShopPermission(Long shopId) {
        if (allShops || "ADMIN".equalsIgnoreCase(roleCode)) {
            return true;
        }
        return shopId != null && authorizedShopIds != null && authorizedShopIds.contains(shopId);
    }

    public void requireShopPermission(Long shopId) {
        if (!hasShopPermission(shopId)) {
            throw new BizException(403, "越权拦截：当前账号无权访问店铺(shopId=" + shopId + ")的业务与毛利数据");
        }
    }

    public boolean hasPermission(String perm) {
        if ("ADMIN".equalsIgnoreCase(roleCode)) {
            return true;
        }
        return permissions != null && permissions.contains(perm);
    }

    public void requirePermission(String perm, String actionDesc) {
        if (!hasPermission(perm)) {
            throw new BizException(403, "角色权限拦截：当前角色[" + roleName + "]无权执行【" + actionDesc + "】操作");
        }
    }
}
