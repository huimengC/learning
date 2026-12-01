package com.javaee.common.utils;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;

import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

/**
 * External configuration: RuoYi-Vue TokenService; auto discovery: yudao security starter.
 * PEM conversion delegates to Spring Security RsaKeyConverters (Apache-2.0).
 */
@AutoConfiguration
public class JwtKeyConfiguration {
    public JwtKeyConfiguration(
            @Value("${DOC_AI_JWT_PUBLIC_KEY}") Resource publicKeyResource,
            @Value("${DOC_AI_JWT_PRIVATE_KEY:#{null}}") Resource privateKeyResource) throws IOException {
        RSAPublicKey publicKey;
        try (InputStream input = publicKeyResource.getInputStream()) {
            publicKey = RsaKeyConverters.x509().convert(input);
        }
        RSAPrivateKey privateKey = null;
        if (privateKeyResource != null) {
            try (InputStream input = privateKeyResource.getInputStream()) {
                privateKey = RsaKeyConverters.pkcs8().convert(input);
            }
            if (!privateKey.getModulus().equals(publicKey.getModulus())) {
                throw new IllegalArgumentException("JWT public and private keys do not match");
            }
        }
        JwtUtils.configureKeys(publicKey, privateKey);
    }
}
