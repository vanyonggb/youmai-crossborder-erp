package com.youmai.erp.common.sentinel;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Sentinel 流量防护与熔断守卫：保护外部跨境平台 API 防 429 频控 & AI Tool Calling 过载保护
 */
@Slf4j
@Component
public class SentinelRateGuard {

    public static final String RES_CHANNEL_OUTBOUND = "channel:outbound:api";
    public static final String RES_AI_TOOL_CALL = "ai:tool:call";

    @PostConstruct
    public void initRules() {
        List<FlowRule> rules = new ArrayList<>();

        FlowRule channelRule = new FlowRule(RES_CHANNEL_OUTBOUND);
        channelRule.setGrade(RuleConstant.FLOW_GRADE_QPS);
        channelRule.setCount(30);
        rules.add(channelRule);

        FlowRule aiToolRule = new FlowRule(RES_AI_TOOL_CALL);
        aiToolRule.setGrade(RuleConstant.FLOW_GRADE_QPS);
        aiToolRule.setCount(50);
        rules.add(aiToolRule);

        FlowRuleManager.loadRules(rules);
        log.info("Sentinel FlowRules initialized: {}", rules.size());
    }

    public <T> T execute(String resourceName, Supplier<T> action, Supplier<T> fallback) {
        try (Entry ignored = SphU.entry(resourceName)) {
            return action.get();
        } catch (BlockException e) {
            log.warn("Sentinel blocked resource={}, executing fallback", resourceName);
            return fallback.get();
        }
    }
}
