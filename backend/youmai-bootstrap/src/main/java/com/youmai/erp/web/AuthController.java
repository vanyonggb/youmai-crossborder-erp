package com.youmai.erp.web;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.youmai.erp.channel.entity.ChShopAuth;
import com.youmai.erp.channel.mapper.ChShopAuthMapper;
import com.youmai.erp.common.api.Result;
import com.youmai.erp.common.auth.AuthTokenService;
import com.youmai.erp.common.context.AuthContextHolder;
import com.youmai.erp.common.context.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@Tag(name = "1. 认证、注册与多租户角色权限")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthTokenService authTokenService;
    private final ChShopAuthMapper shopAuthMapper;

    @Operation(summary = "账号密码登录获取 JWT")
    @PostMapping("/login")
    public Result<Map<String, Object>> login(@RequestBody Map<String, String> body) {
        String username = body.getOrDefault("username", "");
        String password = body.getOrDefault("password", "");
        return Result.ok(authTokenService.login(username, password));
    }

    @Operation(summary = "自助注册新角色账号（支持选择 ADMIN / OPS / CS / FINANCE 及授权店铺范围）")
    @PostMapping("/register")
    public Result<Map<String, Object>> register(@RequestBody Map<String, Object> body) {
        String username = body.get("username") == null ? "" : String.valueOf(body.get("username"));
        String password = body.get("password") == null ? "" : String.valueOf(body.get("password"));
        String nickname = body.get("nickname") == null ? "" : String.valueOf(body.get("nickname"));
        String roleCode = body.get("roleCode") == null ? "OPS" : String.valueOf(body.get("roleCode"));
        List<Long> shopIds = new ArrayList<>();
        Object rawShops = body.get("shopIds");
        if (rawShops instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) {
                    shopIds.add(Long.valueOf(String.valueOf(item)));
                }
            }
        }
        return Result.ok(authTokenService.register(username, password, nickname, roleCode, shopIds));
    }

    @Operation(summary = "获取注册页可选角色说明与跨境店铺清单（公开接口）")
    @GetMapping("/register-options")
    public Result<Map<String, Object>> registerOptions() {
        List<Map<String, Object>> roles = List.of(
                Map.of("code", "ADMIN", "name", "超级管理员", "badge", "全店全权", "desc", "管理全部跨境店铺、履约、财务对账、AI 知识库版本与并发压测"),
                Map.of("code", "OPS", "name", "跨境运营专员", "badge", "运营履约", "desc", "仅管理授权店铺接单、海外仓推单与调价；禁止跨店查数与财务结算"),
                Map.of("code", "CS", "name", "跨境售后客服", "badge", "只读咨询", "desc", "聚焦授权店铺订单追踪与 AI 政策问答；禁止改价、推单与财务动账"),
                Map.of("code", "FINANCE", "name", "跨境财务专员", "badge", "对账毛利", "desc", "专注多币种财务对账、毛利核算与异常运费核查；禁止推单与改库存")
        );
        List<Map<String, Object>> shops = shopAuthMapper.selectList(
                new LambdaQueryWrapper<ChShopAuth>()
                        .eq(ChShopAuth::getTenantId, 1L)
                        .eq(ChShopAuth::getDeleted, 0)
                        .orderByAsc(ChShopAuth::getId)
        ).stream().map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("shopName", s.getShopName());
            m.put("platform", s.getPlatform());
            m.put("site", s.getSite());
            m.put("currency", s.getCurrency());
            return m;
        }).toList();

        return Result.ok(Map.of("roles", roles, "shops", shops));
    }

    @Operation(summary = "获取当前登录人上下文、角色权限点与授权店铺列表")
    @GetMapping("/me")
    public Result<UserContext> me() {
        return Result.ok(AuthContextHolder.get());
    }

    @Operation(summary = "列出预置演示角色账号（便于登录页一键体验不同权限视角）")
    @GetMapping("/demo-users")
    public Result<List<UserContext>> demoUsers() {
        return Result.ok(authTokenService.listDemoUsers());
    }
}
