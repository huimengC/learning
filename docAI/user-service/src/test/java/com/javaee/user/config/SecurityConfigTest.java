package com.javaee.user.config;

import com.javaee.common.config.security.JwtAuthenticationFilter;
import com.javaee.common.utils.JwtUtils;
import com.javaee.common.utils.JwtKeyConfiguration;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.core.io.ByteArrayResource;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.Base64;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Reference: yudao-cloud GlobalExceptionContentTypeResolverTest (MVC context)
 * and PayWalletRechargeControllerSecurityTest (real security interception).
 * Uses this module's real SecurityConfig, without database or messaging services.
 */
class SecurityConfigTest {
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

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(TestConfiguration.class);
        context.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean(FilterChainProxy.class)).build();
    }

    @AfterEach
    void tearDown() {
        context.close();
    }

    @Test
    void protectedEndpointRejectsAnonymousRequest() throws Exception {
        mockMvc.perform(get("/api/users/private")).andExpect(status().isForbidden());
    }

    @Test
    void protectedEndpointRejectsInvalidToken() throws Exception {
        mockMvc.perform(get("/api/users/private").header("Authorization", "Bearer invalid"))
                .andExpect(status().isForbidden());
    }

    @Test
    void protectedEndpointAcceptsVerifiedToken() throws Exception {
        String token = JwtUtils.generateToken(7L, "reader", "user");
        mockMvc.perform(get("/api/users/private").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void publicAuthenticationEndpointsOnlyAllowPost() throws Exception {
        for (String path : new String[]{"/api/users/login", "/api/users/register", "/api/users/refresh"}) {
            mockMvc.perform(post(path)).andExpect(status().isOk());
            mockMvc.perform(get(path)).andExpect(status().isForbidden());
            mockMvc.perform(post(path + "/extra")).andExpect(status().isForbidden());
        }
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, TestController.class})
    static class TestConfiguration {
        @Bean
        JwtAuthenticationFilter jwtAuthenticationFilter() {
            return new JwtAuthenticationFilter();
        }

    }

    @RestController
    static class TestController {
        @RequestMapping({"/api/users/private", "/api/users/login", "/api/users/register", "/api/users/refresh",
                "/api/users/login/extra", "/api/users/register/extra", "/api/users/refresh/extra"})
        String endpoint() {
            return "ok";
        }
    }
}
