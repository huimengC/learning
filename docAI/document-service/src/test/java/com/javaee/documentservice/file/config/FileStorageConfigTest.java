package com.javaee.documentservice.file.config;

import com.javaee.common.utils.UserBucketUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Reference: yudao-cloud SecurityFrameworkUtils and PayWalletRechargeControllerSecurityTest. */
class FileStorageConfigTest {
    private final FileStorageConfig config = new FileStorageConfig();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(config, "bucketName", "shared-bucket");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-User-Id", "999");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void forgedIdentityHeaderCannotSelectUserBucket() {
        assertThat(config.getBucketName()).isEqualTo("shared-bucket");
    }

    @Test
    void verifiedPrincipalSelectsUserBucket() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(7L, null, List.of()));
        assertThat(config.getBucketName()).isEqualTo(UserBucketUtils.bucketNameForUser("7"));
    }

    @Test
    void fileStorageUsesTheUnifiedMinioBucketConfiguration() {
        new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                .withUserConfiguration(FileStorageConfig.class)
                .withPropertyValues("minio.bucket-name=unified-documents", "file.storage.type=minio",
                        "file.storage.local-path=/tmp/docai", "file.storage.max-size=1024")
                .run(context -> {
                    FileStorageConfig storage=context.getBean(FileStorageConfig.class);
                    assertThat(storage.getConfiguredBucketName()).isEqualTo("unified-documents");
                    assertThat(storage.getBucketName()).isEqualTo("unified-documents");
                    SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(7L,null,List.of()));
                    assertThat(storage.getBucketName()).isEqualTo(
                            new com.javaee.documentservice.service.impl.DocumentContentServiceImpl().getBucketName(7L));
                });
    }
}
