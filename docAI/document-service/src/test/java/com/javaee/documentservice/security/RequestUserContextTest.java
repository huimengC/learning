package com.javaee.documentservice.security;

import com.javaee.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Reference: yudao-cloud SecurityFrameworkUtils and PayWalletRechargeControllerSecurityTest. */
class RequestUserContextTest {
    private final RequestUserContext context = new RequestUserContext();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void forgedIdentityHeaderDoesNotAuthenticateUser() {
        requestHeader("999");
        assertThat(context.getCurrentUserId()).isEmpty();
        assertThatThrownBy(context::getRequiredUserId).isInstanceOf(BusinessException.class);
    }

    @Test
    void verifiedPrincipalIsUsedInsteadOfHeader() {
        requestHeader("999");
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(7L, null, List.of()));
        assertThat(context.getRequiredUserId()).isEqualTo(7L);
    }

    private void requestHeader(String userId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-User-Id", userId);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
