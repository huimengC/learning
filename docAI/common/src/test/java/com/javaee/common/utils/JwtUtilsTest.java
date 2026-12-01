package com.javaee.common.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.core.io.ByteArrayResource;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import com.javaee.common.exception.TokenException;
import java.security.KeyPair;
import java.util.Date;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Adapted from jwtk/jjwt 0.11.5 JwtsTest#testRS256 and #testRsa. */
class JwtUtilsTest {
    private KeyPair keyPair;

    @BeforeEach
    void configureExternalKeys() throws Exception {
        keyPair = Keys.keyPairFor(SignatureAlgorithm.RS256);
        new JwtKeyConfiguration(pem("PUBLIC KEY", keyPair.getPublic().getEncoded()),
                pem("PRIVATE KEY", keyPair.getPrivate().getEncoded()));
    }

    private ByteArrayResource pem(String type, byte[] encoded) {
        String content = "-----BEGIN " + type + "-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(encoded)
                + "\n-----END " + type + "-----\n";
        return new ByteArrayResource(content.getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void accessTokenUsesRsaSignature() {
        String token = JwtUtils.generateToken(7L, "alice", "user");
        String header = new String(Base64.getUrlDecoder().decode(token.split("\\.")[0]), StandardCharsets.UTF_8);
        assertThat(header).contains("RS256");
        assertThat(JwtUtils.getUserId(token)).isEqualTo(7L);
        assertThat(JwtUtils.getUsername(token)).isEqualTo("alice");
        assertThat(JwtUtils.getRole(token)).isEqualTo("user");
        assertThat(JwtUtils.parseToken(token).getSubject()).isEqualTo("7");
        assertThat(JwtUtils.parseToken(token).getId()).isNotBlank();
        assertThat(JwtUtils.parseToken(token).get("scope", String.class))
                .contains("agent:run", "document:read", "knowledge:read");
    }

    @Test
    void refreshTokenCannotAuthenticateBusinessRequest() {
        assertThat(JwtUtils.validateToken(JwtUtils.generateRefreshToken(7L))).isFalse();
    }

    @Test
    void refreshRequiresRefreshToken() {
        assertThat(JwtUtils.getRefreshUserId(JwtUtils.generateRefreshToken(7L))).isEqualTo(7L);
        assertThatThrownBy(() -> JwtUtils.getRefreshUserId(JwtUtils.generateToken(7L, "alice")))
                .isInstanceOf(TokenException.class);
    }

    @Test
    void verificationOnlyServiceDoesNotNeedPrivateKey() throws Exception {
        String token = JwtUtils.generateToken(7L, "alice");
        new JwtKeyConfiguration(pem("PUBLIC KEY", keyPair.getPublic().getEncoded()), null);
        assertThat(JwtUtils.validateToken(token)).isTrue();
        assertThatThrownBy(() -> JwtUtils.generateToken(7L, "alice"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PRIVATE_KEY");
    }

    @Test
    void differentSigningKeyIsRejected() {
        String token = claims().signWith(Keys.keyPairFor(SignatureAlgorithm.RS256).getPrivate(), SignatureAlgorithm.RS256).compact();
        assertThat(JwtUtils.validateToken(token)).isFalse();
    }

    @Test
    void wrongIssuerIsRejected() {
        String token = claims().setIssuer("other-service").signWith(keyPair.getPrivate(), SignatureAlgorithm.RS256).compact();
        assertThat(JwtUtils.validateToken(token)).isFalse();
    }

    @Test
    void wrongAudienceIsRejected() {
        String token = claims().setAudience("other-api").signWith(keyPair.getPrivate(), SignatureAlgorithm.RS256).compact();
        assertThat(JwtUtils.validateToken(token)).isFalse();
    }

    @Test
    void expiredTokenIsRejected() {
        String token = claims().setExpiration(new Date(System.currentTimeMillis() - 1000))
                .signWith(keyPair.getPrivate(), SignatureAlgorithm.RS256).compact();
        assertThat(JwtUtils.validateToken(token)).isFalse();
    }

    @Test
    void symmetricSignatureIsRejected() {
        String token = claims().signWith(Keys.secretKeyFor(SignatureAlgorithm.HS384)).compact();
        assertThat(JwtUtils.validateToken(token)).isFalse();
    }

    @Test
    void differentRsaAlgorithmIsRejected() {
        String token = claims().signWith(keyPair.getPrivate(), SignatureAlgorithm.RS512).compact();
        assertThat(JwtUtils.validateToken(token)).isFalse();
    }

    @Test
    void invalidOrMismatchedPemFailsConfiguration() {
        assertThatThrownBy(() -> new JwtKeyConfiguration(new ByteArrayResource(new byte[0]), null))
                .isInstanceOf(IllegalArgumentException.class);
        KeyPair other = Keys.keyPairFor(SignatureAlgorithm.RS256);
        assertThatThrownBy(() -> new JwtKeyConfiguration(pem("PUBLIC KEY", keyPair.getPublic().getEncoded()),
                pem("PRIVATE KEY", other.getPrivate().getEncoded())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("do not match");
    }

    private io.jsonwebtoken.JwtBuilder claims() {
        return Jwts.builder().setIssuer("docAI").setAudience("docAI-api")
                .setExpiration(new Date(System.currentTimeMillis() + 60000)).claim("token_use", "access");
    }
}
