package com.hmdp.agent;

import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.servlet.config.annotation.*;

/** Same interceptor registration pattern as existing MvcConfig; internal API never trusts identity headers. */
@Configuration
@ConditionalOnProperty(name="hmdp.agent.enabled",havingValue="true")
public class AgentBridgeConfiguration implements WebMvcConfigurer {
 private final AgentInternalInterceptor interceptor;
 public AgentBridgeConfiguration(AgentInternalInterceptor interceptor){this.interceptor=interceptor;}
 @Override public void addInterceptors(InterceptorRegistry registry){registry.addInterceptor(interceptor).addPathPatterns("/internal/agent/**").order(2);}
}
