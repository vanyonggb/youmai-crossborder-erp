package com.youmai.erp.common.auth;

import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.jwt.JWT;
import cn.hutool.jwt.JWTUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.youmai.erp.common.context.UserContext;
import com.youmai.erp.common.entity.SysUser;
import com.youmai.erp.common.exception.BizException;
import com.youmai.erp.common.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AuthTokenService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{3,32}$");
    private static final Set<String> SUPPORTED_ROLES = Set.of("ADMIN", "OPS", "CS", "FINANCE");

    private final SysUserMapper sysUserMapper;

    @Value("${youmai.jwt.secret:youmai-crossborder-erp-jwt-secret-2026}")
    private String jwtSecret;

    public Map<String, Object> login(String username, String password) {
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            throw new BizException(400, "请输入用户名和密码");
        }
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getUsername, username.trim())
                        .eq(SysUser::getDeleted, 0)
        );
        if (user == null) {
            throw new BizException(401, "账号不存在");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(403, "账号已被禁用，请联系管理员");
        }
        String hash = DigestUtil.sha256Hex(password);
        if (!hash.equalsIgnoreCase(user.getPasswordHash())) {
            throw new BizException(401, "账号或密码错误");
        }
        return buildAuthResponse(user);
    }

    /**
     * 自助注册新账号并分配跨境 ERP 角色与授权店铺范围
     */
    public Map<String, Object> register(String username, String password, String nickname, String roleCode, List<Long> shopIds) {
        String cleanUser = username == null ? "" : username.trim();
        if (!USERNAME_PATTERN.matcher(cleanUser).matches()) {
            throw new BizException(400, "用户名需为 3~32 位字母、数字或下划线");
        }
        if (password == null || password.length() < 6) {
            throw new BizException(400, "密码长度不能少于 6 位");
        }
        String cleanNick = StringUtils.hasText(nickname) ? nickname.trim() : cleanUser;
        String normRole = StringUtils.hasText(roleCode) ? roleCode.trim().toUpperCase() : "OPS";
        if (!SUPPORTED_ROLES.contains(normRole)) {
            throw new BizException(400, "不支持的角色类型: " + normRole);
        }

        Long exists = sysUserMapper.selectCount(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getUsername, cleanUser)
                        .eq(SysUser::getDeleted, 0)
        );
        if (exists != null && exists > 0) {
            throw new BizException(400, "用户名 [" + cleanUser + "] 已被注册，请直接登录或更换用户名");
        }

        String shopScope;
        if ("ADMIN".equals(normRole)) {
            shopScope = "ALL";
        } else if (shopIds != null && !shopIds.isEmpty()) {
            shopScope = shopIds.stream().distinct().sorted().map(String::valueOf).collect(Collectors.joining(","));
        } else {
            shopScope = switch (normRole) {
                case "CS" -> "103";
                case "FINANCE" -> "101,102,103";
                default -> "101,102";
            };
        }

        SysUser entity = new SysUser();
        entity.setTenantId(1L);
        entity.setUsername(cleanUser);
        entity.setPasswordHash(DigestUtil.sha256Hex(password));
        entity.setNickname(cleanNick);
        entity.setRoleCode(normRole);
        entity.setAuthorizedShopIds(shopScope);
        entity.setStatus(1);
        entity.setDeleted(0);
        try {
            sysUserMapper.insert(entity);
        } catch (DuplicateKeyException dup) {
            throw new BizException(400, "用户名 [" + cleanUser + "] 已被注册，请直接登录或更换用户名");
        }

        return buildAuthResponse(entity);
    }

    private Map<String, Object> buildAuthResponse(SysUser user) {
        UserContext ctx = toUserContext(user);
        Map<String, Object> payload = new HashMap<>();
        payload.put("uid", user.getId());
        payload.put("tid", user.getTenantId());
        payload.put("uname", user.getUsername());
        payload.put("role", user.getRoleCode());
        payload.put("exp", System.currentTimeMillis() + 24L * 3600 * 1000);
        String token = JWTUtil.createToken(payload, jwtSecret.getBytes(StandardCharsets.UTF_8));

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("token", token);
        resp.put("user", ctx);
        return resp;
    }

    public UserContext resolveFromToken(String token) {
        if (!StringUtils.hasText(token)) {
            return null;
        }
        try {
            if (!JWTUtil.verify(token, jwtSecret.getBytes(StandardCharsets.UTF_8))) {
                return null;
            }
            JWT jwt = JWTUtil.parseToken(token);
            Object expObj = jwt.getPayload("exp");
            if (expObj instanceof Number n && n.longValue() < System.currentTimeMillis()) {
                return null;
            }
            Object uname = jwt.getPayload("uname");
            return uname == null ? null : loadByUsername(uname.toString());
        } catch (Exception e) {
            return null;
        }
    }

    public UserContext loadByUsername(String username) {
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getUsername, username)
                        .eq(SysUser::getDeleted, 0)
        );
        return user == null ? null : toUserContext(user);
    }

    public List<UserContext> listDemoUsers() {
        return sysUserMapper.selectList(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getDeleted, 0)
                        .in(SysUser::getUsername, List.of("admin", "ops_us", "ops_sea"))
                        .orderByAsc(SysUser::getId)
        ).stream().map(this::toUserContext).toList();
    }

    public UserContext toUserContext(SysUser user) {
        String role = user.getRoleCode() == null ? "OPS" : user.getRoleCode().toUpperCase();
        boolean all = "ALL".equalsIgnoreCase(user.getAuthorizedShopIds()) || "ADMIN".equals(role);
        Set<Long> shopIds = Collections.emptySet();
        if (!all && StringUtils.hasText(user.getAuthorizedShopIds())) {
            shopIds = Arrays.stream(user.getAuthorizedShopIds().split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .map(Long::valueOf)
                    .collect(Collectors.toCollection(LinkedHashSet::new));
        }
        return UserContext.builder()
                .tenantId(user.getTenantId())
                .userId(user.getId())
                .username(user.getUsername())
                .nickname(user.getNickname())
                .roleCode(role)
                .roleName(resolveRoleName(role))
                .allShops(all)
                .authorizedShopIds(shopIds)
                .permissions(resolvePermissions(role))
                .build();
    }

    public String resolveRoleName(String roleCode) {
        return switch (roleCode) {
            case "ADMIN" -> "超级管理员";
            case "OPS" -> "跨境运营专员";
            case "CS" -> "跨境售后客服";
            case "FINANCE" -> "跨境财务专员";
            default -> "业务成员";
        };
    }

    public Set<String> resolvePermissions(String roleCode) {
        return switch (roleCode) {
            case "ADMIN" -> Set.of(
                    "dashboard:view", "bi:view", "audit:view",
                    "channel:view", "channel:manage",
                    "inventory:view", "inventory:write", "stress:run",
                    "scm:view", "scm:manage",
                    "oms:view", "oms:fulfill", "rma:manage",
                    "fms:view", "fms:reconcile",
                    "ai:chat", "ai:kb:manage", "ai:eval"
            );
            case "OPS" -> Set.of(
                    "dashboard:view", "bi:view",
                    "channel:view", "channel:manage",
                    "inventory:view", "inventory:write", "stress:run",
                    "scm:view", "scm:manage",
                    "oms:view", "oms:fulfill", "rma:manage",
                    "fms:view",
                    "ai:chat", "ai:eval"
            );
            case "CS" -> Set.of(
                    "dashboard:view", "channel:view",
                    "inventory:view", "scm:view",
                    "oms:view", "rma:manage",
                    "ai:chat"
            );
            case "FINANCE" -> Set.of(
                    "dashboard:view", "bi:view", "audit:view",
                    "channel:view", "inventory:view", "scm:view",
                    "oms:view",
                    "fms:view", "fms:reconcile",
                    "ai:chat"
            );
            default -> Set.of("dashboard:view", "ai:chat");
        };
    }
}
