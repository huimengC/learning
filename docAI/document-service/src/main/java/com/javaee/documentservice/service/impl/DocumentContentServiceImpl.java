package com.javaee.documentservice.service.impl;

import com.javaee.common.exception.BusinessException;
import com.javaee.common.utils.UserBucketUtils;
import com.javaee.common.security.StorageBucketPermissionService;
import com.javaee.documentservice.service.DocumentContentService;
import io.minio.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 文档内容服务实现类
 * 将文档内容存储到MinIO
 */
@Service
public class DocumentContentServiceImpl implements DocumentContentService {

    private static final Logger logger = LoggerFactory.getLogger(DocumentContentServiceImpl.class);

    @Autowired
    private MinioClient minioClient;

    @Autowired
    private StorageBucketPermissionService bucketPermissionService;

    @Autowired
    private com.javaee.documentservice.storage.DocumentStorageWorkflow storageWorkflow;

    /**
     * 获取文档内容在MinIO中的存储键
     */
    @Override
    public String getObjectName(String documentId) {
        return "document-content/" + documentId + ".txt";
    }

    @Override
    public String getBucketName(Long userId) {
        return UserBucketUtils.bucketNameForUser(userId);
    }

    @Override
    public boolean saveContent(String documentId, Long userId, String content) {
        String bucketName = getBucketName(userId);
        bucketPermissionService.assertCanAccess(bucketName);
        return saveContent(documentId, bucketName, content);
    }

    @Override
    public boolean saveContent(String documentId, String bucketName, String content) {
        try {
            validateBucketName(bucketName);
            byte[] contentBytes = content.getBytes(StandardCharsets.UTF_8);
            storageWorkflow.write(documentId,bucketName,contentKey->{
                ensureBucketExists(bucketName);
                minioClient.putObject(PutObjectArgs.builder().bucket(bucketName).object(contentKey)
                        .stream(new java.io.ByteArrayInputStream(contentBytes),contentBytes.length,-1)
                        .contentType("text/plain; charset=UTF-8").build());
            });
            return true;
        } catch (Exception e) {
            logger.error("Failed to save document content to MinIO, documentId: {}", documentId, e);
            throw new BusinessException("文档内容保存失败: " + e.getMessage());
        }
    }

    @Override
    public String getContent(String documentId, Long userId) {
        String bucketName = getBucketName(userId);
        bucketPermissionService.assertCanAccess(bucketName);
        return getContent(documentId, bucketName);
    }

    @Override
    public String getContent(String documentId, String bucketName) {
        try {
            validateBucketName(bucketName);
            String contentKey = storageWorkflow.objectName(documentId,bucketName);
            logger.info("Getting document content from MinIO, bucket: {}, key: {}", bucketName, contentKey);
            
            try (InputStream inputStream = minioClient.getObject(
                    GetObjectArgs.builder()
                            .bucket(bucketName)
                            .object(contentKey)
                            .build()
            )) {
                String content = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
                logger.info("Document content retrieved successfully, documentId: {}, size: {} bytes", 
                        documentId, content.length());
                return content;
            }
        } catch (Exception e) {
            throw new BusinessException("文档内容读取失败: " + e.getMessage());
        }
    }

    @Override
    public boolean deleteContent(String documentId, Long userId) {
        String bucketName = getBucketName(userId);
        bucketPermissionService.assertCanAccess(bucketName);
        return deleteContent(documentId, bucketName);
    }

    @Override
    public boolean deleteContent(String documentId, String bucketName) {
        try {
            validateBucketName(bucketName);
            storageWorkflow.delete(documentId,bucketName);
            return true;
        } catch (Exception e) {
            logger.error("Failed to delete document content from MinIO, documentId: {}", documentId, e);
            throw new BusinessException("文档内容删除失败: " + e.getMessage());
        }
    }

    @Override
    public boolean updateContent(String documentId, Long userId, String content) {
        return saveContent(documentId, userId, content);
    }

    @Override
    public boolean updateContent(String documentId, String bucketName, String content) {
        return saveContent(documentId, bucketName, content);
    }

    /**
     * 确保存储桶存在
     */
    private void ensureBucketExists(String bucketName) throws Exception {
        boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!exists) {
            logger.info("Bucket {} does not exist, creating...", bucketName);
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
            logger.info("Bucket {} created successfully", bucketName);
        }
    }

    @Override
    public String resolveObjectName(String documentId,String bucketName) { return storageWorkflow.objectName(documentId,bucketName); }

    private void validateBucketName(String bucketName) {
        if (bucketName == null || bucketName.isBlank()) {
            throw new BusinessException("存储桶名称不能为空");
        }
    }
}
