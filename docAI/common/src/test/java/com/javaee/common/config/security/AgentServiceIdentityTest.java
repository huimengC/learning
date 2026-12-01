package com.javaee.common.config.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

/** Dify inner_api_only's separate service credential, tested with yudao's mock HTTP pattern. */
class AgentServiceIdentityTest {
    @Test void validServiceIdentityDoesNotCreateAUserAuthentication() throws Exception {
        var filter=new JwtAuthenticationFilter();
        String fixture="a".repeat(32);
        org.springframework.test.util.ReflectionTestUtils.setField(filter,"agentServiceToken",fixture);
        var request=new MockHttpServletRequest("GET","/api/internal/agent/documents");
        request.addHeader("X-Service-Token",fixture);
        var invoked=new AtomicInteger();
        filter.doFilter(request,new MockHttpServletResponse(),(req,res)->{
            invoked.incrementAndGet();
            assertThat(org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication()).isNull();
        });
        assertThat(invoked.get()).isEqualTo(1);
    }
    @Test void unknownServiceCannotCallUserRoutesWithForgedServiceHeader() throws Exception {
        var filter=new JwtAuthenticationFilter();
        var request=new MockHttpServletRequest("GET","/api/documents");
        request.addHeader("X-Service-Token","forged");
        var response=new MockHttpServletResponse();
        var invoked=new AtomicInteger();
        filter.doFilter(request,response,(req,res)->invoked.incrementAndGet());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(invoked.get()).isZero();
    }
    @Test void internalRouteCannotOmitServiceIdentity() throws Exception {
        var response=new MockHttpServletResponse();
        var invoked=new AtomicInteger();
        new JwtAuthenticationFilter().doFilter(new MockHttpServletRequest("GET","/api/internal/agent/documents"),
                response,(req,res)->invoked.incrementAndGet());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(invoked.get()).isZero();
    }
}
