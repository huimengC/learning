package com.javaee.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关路由配置
 * 支持服务发现模式（lb://）和直连模式（http://）
 */
@Configuration
public class GatewayConfig {

    @Value("${gateway.route.user-uri:lb://user}")
    private String userServiceUri;

    @Value("${gateway.route.ai-uri:lb://ai}")
    private String aiServiceUri;

    @Value("${gateway.route.document-uri:lb://document}")
    private String documentServiceUri;

    @Value("${gateway.route.agent-uri:http://agent-service:8090}")
    private String agentServiceUri;

    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder) {
        return builder.routes()
                // Compatibility paths must precede the broad Java AI predicate.
                .route("python-agent", r -> r.path("/api/v1/agent/**", "/api/v1/knowledge/**",
                                "/api/ai/agent/**", "/api/ai/rag/**", "/api/ai/async/agent/**",
                                "/api/ai/async/jobs/agent-*")
                        .uri(agentServiceUri))
                // 用户服务路由
                .route("user", r -> r.path("/api/users/**")
                        .uri(userServiceUri))
                // AI服务路由
                .route("ai", r -> r.path("/api/ai/**")
                        .uri(aiServiceUri))
                // Agent/Skill 独立接口路由
                .route("ai-skills", r -> r.path("/api/skills/**")
                        .uri(aiServiceUri))
                // 文件与文档统一路由
                .route("document", r -> r.path("/api/documents/**", "/api/files/**")
                        .uri(documentServiceUri))
                .route("document-ws", r -> r.path("/ws/collaborate", "/ws/collaborate/**")
                        .uri(documentServiceUri))
                .build();
    }

}
