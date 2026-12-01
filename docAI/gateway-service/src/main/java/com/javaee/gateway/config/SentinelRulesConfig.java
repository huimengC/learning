package com.javaee.gateway.config;

import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayFlowRule;
import com.alibaba.csp.sentinel.adapter.gateway.common.rule.GatewayRuleManager;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Alibaba Sentinel demo GatewayConfiguration#initGatewayRules; per-route QPS. */
@Configuration
@ConditionalOnProperty(name="spring.cloud.sentinel.enabled",havingValue="true",matchIfMissing=true)
public class SentinelRulesConfig {
    @Value("${custom.rate-limit.default-rate:100}") private double qps;
    @PostConstruct public void load(){
        Set<GatewayFlowRule> rules=Stream.of("user","file","ai","ai-skills","document","python-agent")
            .map(route->new GatewayFlowRule(route).setCount(qps).setIntervalSec(1)).collect(Collectors.toSet());
        GatewayRuleManager.loadRules(rules);
    }
}
