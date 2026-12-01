package com.javaee.gateway.filter;

import com.javaee.common.utils.JwtUtils;
import com.javaee.common.utils.JwtKeyConfiguration;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.core.io.ByteArrayResource;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.Base64;

import com.javaee.gateway.util.RabbitMQUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Adapted from yudao-cloud TokenAuthenticationFilterTest, retaining real filtering. */
class AuthGlobalFilterTest {
    @BeforeAll
    static void configureTestKeys() throws Exception {
        // Reference: jwtk/jjwt JwtsTest#testRsa; Spring RsaKeyConvertersTests.
        KeyPair pair = Keys.keyPairFor(SignatureAlgorithm.RS256);
        new JwtKeyConfiguration(pem("PUBLIC KEY", pair.getPublic().getEncoded()),
                pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
    }

    private static ByteArrayResource pem(String type, byte[] encoded) {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded);
        return new ByteArrayResource(("-----BEGIN " + type + "-----\n" + body
                + "\n-----END " + type + "-----\n").getBytes(StandardCharsets.US_ASCII));
    }

    private AuthGlobalFilter filter;

    @BeforeEach
    void setUp() {
        filter = new AuthGlobalFilter();
        ReflectionTestUtils.setField(filter, "rabbitMQUtil", mock(RabbitMQUtil.class));
    }

    @Test
    void collaborationTransportReachesConnectAuthenticatorWithoutTrustingIdentityHeaders() {
        var exchange=MockServerWebExchange.from(MockServerHttpRequest.get("/ws/collaborate/info")
                .header("X-User-Id","999").build());
        var forwarded=apply(exchange);
        assertNotNull(forwarded.get());
        assertFalse(forwarded.get().getRequest().getHeaders().containsHeader("X-User-Id"));
        assertRejected(MockServerHttpRequest.get("/ws/collaborate-untrusted/info").build());
    }

    @Test
    void publicEndpointsOnlyAllowExactPostAndRemoveForgedHeaders() {
        for (String path : new String[]{"/api/users/login", "/api/users/register", "/api/users/refresh"}) {
            MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post(path)
                    .header("X-User-Id", "999").header("X-Username", "forged")
                    .header("X-Role", "admin").header("X-Custom", "kept").build());
            AtomicReference<ServerWebExchange> forwarded = apply(exchange);
            assertNotNull(forwarded.get());
            HttpHeaders headers = forwarded.get().getRequest().getHeaders();
            assertFalse(headers.containsHeader("X-User-Id"));
            assertFalse(headers.containsHeader("X-Username"));
            assertFalse(headers.containsHeader("X-Role"));
            assertEquals("kept", headers.getFirst("X-Custom"));
            assertRejected(MockServerHttpRequest.get(path).build());
            assertRejected(MockServerHttpRequest.post(path + "/extra").build());
        }
    }

    @Test
    void protectedEndpointRejectsMissingOrInvalidToken() {
        assertRejected(MockServerHttpRequest.get("/api/users/7").build());
        assertRejected(MockServerHttpRequest.get("/api/users/7")
                .header(HttpHeaders.AUTHORIZATION, "Bearer invalid").build());
    }

    @Test
    void verifiedTokenReplacesAllForgedIdentityValues() {
        String token = JwtUtils.generateToken(7L, "reader", "user");
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/users/7")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-User-Id", "999", "888").header("X-Username", "forged")
                .header("X-Role", "admin").build());
        AtomicReference<ServerWebExchange> forwarded = apply(exchange);
        assertNotNull(forwarded.get());
        HttpHeaders headers = forwarded.get().getRequest().getHeaders();
        assertEquals(java.util.List.of("7"), headers.get("X-User-Id"));
        assertEquals(java.util.List.of("reader"), headers.get("X-Username"));
        assertEquals(java.util.List.of("user"), headers.get("X-Role"));
        assertEquals("Bearer " + token, headers.getFirst(HttpHeaders.AUTHORIZATION));
    }

    private void assertRejected(MockServerHttpRequest request) {
        MockServerWebExchange exchange = MockServerWebExchange.from(request);
        assertNull(apply(exchange).get());
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    private AtomicReference<ServerWebExchange> apply(MockServerWebExchange exchange) {
        AtomicReference<ServerWebExchange> forwarded = new AtomicReference<>();
        filter.filter(exchange, next -> {
            forwarded.set(next);
            return Mono.empty();
        }).block();
        return forwarded;
    }
}
