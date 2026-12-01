package com.javaee.documentservice.file.config;

import com.javaee.common.utils.UserBucketUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

/**
 * 文件存储通用配置类
 */
@Configuration
public class FileStorageConfig {

    @Value("${file.storage.type}")
    private String storageType;

    @Value("${file.storage.local-path}")
    private String localPath;

    @Value("${file.storage.max-size}")
    private long maxSize;

    @Value("${file.storage.bucket-name:doc-ai}")
    private String bucketName;

    public String getStorageType() {
        return storageType;
    }

    public String getLocalPath() {
        return localPath;
    }

    public long getMaxSize() {
        return maxSize;
    }

    public String getBucketName() {
        return currentUserId()
                .map(UserBucketUtils::bucketNameForUser)
                .orElse(bucketName);
    }

    public String getConfiguredBucketName() {
        return bucketName;
    }

    private Optional<String> currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getPrincipal() != null
                && !"anonymousUser".equalsIgnoreCase(authentication.getPrincipal().toString())) {
            return Optional.of(authentication.getPrincipal().toString());
        }
        return Optional.empty();
    }

}
