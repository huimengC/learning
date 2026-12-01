package com.javaee.aiservice.config;

import com.alibaba.csp.sentinel.Tracer;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.*;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.HttpClientErrorException;
import com.javaee.common.exception.BusinessException;
import java.util.List;

/** SCA SentinelRulesConfiguration + Sentinel Tracer exception classification. */
@Configuration
public class DocumentCircuitConfig {
    @PostConstruct public void load(){
        Tracer.setExceptionsToIgnore(HttpClientErrorException.class,feign.FeignException.FeignClientException.class,
                BusinessException.class,IllegalArgumentException.class);
        var rule=new DegradeRule("document-service-client");
        rule.setGrade(RuleConstant.DEGRADE_GRADE_EXCEPTION_COUNT);rule.setCount(1);
        rule.setMinRequestAmount(1);rule.setTimeWindow(15);rule.setStatIntervalMs(1000);
        DegradeRuleManager.loadRules(List.of(rule));
    }
}
