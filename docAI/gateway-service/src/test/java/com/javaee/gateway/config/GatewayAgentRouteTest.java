package com.javaee.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;
import static org.assertj.core.api.Assertions.*;

/** yudao Gateway TokenAuthenticationFilterTest's actual MockServerWebExchange pattern. */
class GatewayAgentRouteTest {
    @Test void agentCompatibilityPrecedesGenericAiRoute() {
        GatewayConfig config = new GatewayConfig();
        for(String field:new String[]{"userServiceUri","aiServiceUri","documentServiceUri"}) {
            ReflectionTestUtils.setField(config,field,"http://java-service:8080");
        }
        ReflectionTestUtils.setField(config,"agentServiceUri","http://agent-service:8090");
        var context=new StaticApplicationContext();
        context.getDefaultListableBeanFactory().registerSingleton("pathRoutePredicateFactory",
                new org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory(
                        new org.springframework.boot.webflux.autoconfigure.WebFluxProperties()));
        var routes = config.customRouteLocator(new RouteLocatorBuilder(context));
        for(String path:new String[]{"/api/ai/agent/execute","/api/ai/async/agent/execute",
                "/api/ai/async/jobs/agent-123","/api/v1/agent/runs","/api/v1/knowledge/query"}) {
            var exchange=MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
            var matched=routes.getRoutes().filterWhen(route->Flux.from(route.getPredicate().apply(exchange)).next()).next().block();
            assertThat(matched).as(path).isNotNull();
            assertThat(matched.getId()).isEqualTo("python-agent");
        }
        var socket=MockServerWebExchange.from(MockServerHttpRequest.get("/ws/collaborate/info").build());
        var socketRoute=routes.getRoutes().filterWhen(route->Flux.from(route.getPredicate().apply(socket)).next()).next().block();
        assertThat(socketRoute).isNotNull();
        assertThat(socketRoute.getId()).isEqualTo("document-ws");
        assertThat(socketRoute.getUri().getScheme()).isEqualTo("http");
        for(String path:new String[]{"/api/files/upload","/api/documents/doc-1"}) {
            var exchange=MockServerWebExchange.from(MockServerHttpRequest.get(path).build());
            var matched=routes.getRoutes().filterWhen(route->Flux.from(route.getPredicate().apply(exchange)).next()).next().block();
            assertThat(matched).isNotNull();
            assertThat(matched.getId()).isEqualTo("document");
        }
        assertThat(routes.getRoutes().map(route -> route.getId()).collectList().block()).doesNotContain("ai-agent-ws");
    }
}
