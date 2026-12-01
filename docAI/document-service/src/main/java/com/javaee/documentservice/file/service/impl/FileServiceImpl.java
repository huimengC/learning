package com.javaee.documentservice.file.service.impl;

import com.javaee.documentservice.file.config.FileStorageConfig;
import com.javaee.common.security.StorageBucketPermissionService;
import com.javaee.documentservice.file.service.FileMetadataService;
import com.javaee.documentservice.file.service.FileService;
import com.javaee.documentservice.file.util.FileUtils;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.GetObjectArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.CopyObjectArgs;
import io.minio.CopySource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 文件服务实现类
 */
@Service
public class FileServiceImpl implements FileService {

    @Autowired
    private FileStorageConfig fileStorageConfig;

    @Autowired
    private FileMetadataService fileMetadataService;

    @Autowired
    private MinioClient minioClient;

    @Autowired
    private StorageBucketPermissionService bucketPermissionService;

    @Autowired
    private com.javaee.documentservice.file.storage.FileStorageWorkflow storageWorkflow;

    // 用于存储分片上传的临时文件
    private final ConcurrentMap<String, ChunkUpload> chunkMap = new ConcurrentHashMap<>();

    @Override
    public String upload(MultipartFile file) {
        validateFileName(file.getOriginalFilename());
        validateSize(file.getSize());
        bucketPermissionService.assertCanAccess(fileStorageConfig.getBucketName());
        try (InputStream input = file.getInputStream()) {
            return store(input, file.getSize(), file.getOriginalFilename(), file.getContentType());
        } catch (RuntimeException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException("文件上传失败", e); }
    }

    /** Dify FileService#upload_file and yudao FileServiceImpl stream upload/metadata boundary. */
    private String store(InputStream input, long size, String name, String contentType) throws Exception {
        String id = UUID.randomUUID().toString();
        String extension = FileUtils.getFileExtension(name);
        String key = id + (extension == null ? "" : "." + extension);
        var metadata = new com.javaee.documentservice.file.entity.FileMetadata();
        metadata.setFileId(id); metadata.setFileName(name); metadata.setOriginalFileName(name);
        metadata.setFilePath(""); metadata.setFileType(contentType); metadata.setFileSize(size);
        metadata.setStorageType(fileStorageConfig.getStorageType()); metadata.setBucketName(fileStorageConfig.getBucketName());
        metadata.setObjectKey(key); metadata.setCreateBy(currentUserId());
        storageWorkflow.create(metadata,()->{
            if ("local".equals(metadata.getStorageType())) {
                Path object=localObject(key);Files.createDirectories(object.getParent());Files.copy(input,object);
            } else if ("minio".equals(metadata.getStorageType())) {
                ensureBucketExists(metadata.getBucketName());
                minioClient.putObject(PutObjectArgs.builder().bucket(metadata.getBucketName())
                        .object(key).stream(input,size,-1).contentType(contentType).build());
            } else { throw new IllegalStateException("不支持的存储类型"); }
        });
        return id;
    }
    private void validateSize(long size) {
        if (size <= 0 || size > fileStorageConfig.getMaxSize()) throw new IllegalArgumentException("文件大小不符合配置限制");
    }
    @Override
    public String[] uploadMultiple(MultipartFile[] files) {
        String[] ids = new String[files.length];
        for (int i = 0; i < files.length; i++) ids[i] = upload(files[i]);
        return ids;
    }

    private static class ChunkUpload {
        final int total;
        final java.util.Map<Integer, File> parts = new java.util.HashMap<>();
        ChunkUpload(int total) { this.total = total; }
    }
    private String chunkKey(String sessionId) {
        validateFileName(sessionId);
        return currentUserId() + ":" + sessionId;
    }
    private String currentUserId() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
            throw new SecurityException("用户未认证");
        return auth.getName();
    }
    @Override
    public void uploadChunk(MultipartFile chunk, String fileId, int chunkIndex, int totalChunks) {
        String key = chunkKey(fileId);
        validateSize(chunk.getSize());
        if (totalChunks < 1 || totalChunks > 10000 || chunkIndex < 0 || chunkIndex >= totalChunks)
            throw new IllegalArgumentException("分片序号或数量无效");
        ChunkUpload upload = chunkMap.computeIfAbsent(key, ignored -> new ChunkUpload(totalChunks));
        synchronized (upload) {
            if (upload.total != totalChunks) throw new IllegalArgumentException("分片总数不一致");
            try {
                File part = File.createTempFile("docai-part-", ".tmp");
                chunk.transferTo(part);
                File previous = upload.parts.put(chunkIndex, part);
                if (previous != null) Files.deleteIfExists(previous.toPath());
            } catch (java.io.IOException e) { throw new IllegalStateException("分片保存失败", e); }
        }
    }
    @Override
    public String mergeChunk(String fileId, String fileName) {
        String key = chunkKey(fileId);
        validateFileName(fileName);
        bucketPermissionService.assertCanAccess(fileStorageConfig.getBucketName());
        ChunkUpload upload = chunkMap.get(key);
        if (upload == null) throw new IllegalArgumentException("没有找到本人的分片会话");
        synchronized (upload) {
            if (upload.parts.size() != upload.total) throw new IllegalStateException("分片不完整");
            long size = upload.parts.values().stream().mapToLong(File::length).sum();
            validateSize(size);
            java.util.Enumeration<InputStream> inputs = new java.util.Enumeration<>() {
                private int index;
                public boolean hasMoreElements() { return index < upload.total; }
                public InputStream nextElement() {
                    try { return Files.newInputStream(upload.parts.get(index++).toPath()); }
                    catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
                }
            };
            try {
                String id;
                try (InputStream input = new java.io.SequenceInputStream(inputs)) {
                    id = store(input, size, fileName, FileUtils.getContentType(fileName));
                }
                for (File part : upload.parts.values()) Files.deleteIfExists(part.toPath());
                chunkMap.remove(key, upload);
                return id;
            } catch (RuntimeException e) { throw e; }
            catch (Exception e) { throw new IllegalStateException("分片合并失败", e); }
        }
    }

    @Override
    public byte[] download(String fileId) {
        com.javaee.documentservice.file.entity.FileMetadata metadata = fileMetadataService.getMetadata(fileId);
        if (metadata == null) throw new IllegalArgumentException("文件不存在: " + fileId);
        bucketPermissionService.assertCanAccess(metadata.getBucketName());
        try {
            if ("local".equals(fileStorageConfig.getStorageType())) {
                Path base = Path.of(fileStorageConfig.getLocalPath()).toAbsolutePath().normalize();
                Path object = base.resolve(metadata.getObjectKey()).normalize();
                if (!object.startsWith(base)) throw new SecurityException("无效文件路径");
                return Files.readAllBytes(object);
            }
            if ("minio".equals(fileStorageConfig.getStorageType())) {
                try (InputStream input = minioClient.getObject(GetObjectArgs.builder()
                        .bucket(metadata.getBucketName()).object(metadata.getObjectKey()).build())) {
                    return FileUtils.toByteArray(input);
                }
            }
            throw new IllegalStateException("不支持的存储类型: " + fileStorageConfig.getStorageType());
        } catch (java.io.IOException e) {
            throw new IllegalStateException("文件读取失败", e);
        } catch (io.minio.errors.MinioException | java.security.InvalidKeyException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("对象存储读取失败", e);
        }
    }

    @Override
    public void delete(String fileId) {
        var metadata = requireMetadataAccess(fileId);
        storageWorkflow.delete(metadata);
    }

    @Override
    public void rename(String fileId, String newName) {
        var metadata = requireMetadataAccess(fileId);
        validateFileName(newName);
        // Display names and storage object identifiers have separate lifecycles (yudao FileDO).
        metadata.setFileName(newName);
        metadata.setOriginalFileName(newName);
        fileMetadataService.updateMetadata(metadata);
    }

    @Override
    public void move(String fileId, String targetPath) {
        var metadata = requireMetadataAccess(fileId);
        validateDirectory(targetPath);
        metadata.setFilePath(targetPath);
        fileMetadataService.updateMetadata(metadata);
    }

    @Override
    public String copy(String fileId, String targetPath) {
        var source = requireMetadataAccess(fileId);
        validateDirectory(targetPath);
        String newId = UUID.randomUUID().toString();
        String extension = FileUtils.getFileExtension(source.getFileName());
        String objectKey = newId + (extension == null ? "" : "." + extension);
        try {
            var metadata = new com.javaee.documentservice.file.entity.FileMetadata();
            metadata.setFileId(newId); metadata.setFileName(source.getFileName());
            metadata.setOriginalFileName(source.getOriginalFileName()); metadata.setFilePath(targetPath);
            metadata.setFileType(source.getFileType()); metadata.setFileSize(source.getFileSize());
            metadata.setStorageType(fileStorageConfig.getStorageType()); metadata.setBucketName(source.getBucketName());
            metadata.setObjectKey(objectKey);metadata.setCreateBy(currentUserId());
            storageWorkflow.create(metadata,()->{
                if ("local".equals(metadata.getStorageType())) {
                    Files.copy(localObject(source.getObjectKey()),localObject(objectKey));
                } else if ("minio".equals(metadata.getStorageType())) {
                    minioClient.copyObject(CopyObjectArgs.builder().bucket(source.getBucketName()).object(objectKey)
                            .source(CopySource.builder().bucket(source.getBucketName()).object(source.getObjectKey()).build()).build());
                } else { throw new IllegalStateException("不支持的存储类型"); }
            });
            return newId;
        } catch (RuntimeException e) { throw e; }
        catch (Exception e) { throw new IllegalStateException("文件复制失败", e); }
    }

    /** Adapted from yudao LocalFileClient#getFilePath and FilePathUtils. */
    private Path localObject(String key) {
        validateDirectory(key);
        if (key == null || key.isEmpty()) throw new IllegalArgumentException("文件对象路径不能为空");
        Path base = Path.of(fileStorageConfig.getLocalPath()).toAbsolutePath().normalize();
        Path object = base.resolve(key).normalize();
        if (!object.startsWith(base)) throw new SecurityException("无效文件路径");
        return object;
    }
    private void validateFileName(String name) {
        validateDirectory(name);
        if (name == null || name.isBlank() || name.contains("/")) throw new IllegalArgumentException("文件名无效");
    }
    private void validateDirectory(String path) {
        if (path == null || path.isEmpty()) return;
        if (path.startsWith("/") || path.contains("\\") || path.indexOf('\0') >= 0
                || (path.length() >= 2 && path.charAt(1) == ':')) throw new IllegalArgumentException("目录无效");
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) throw new IllegalArgumentException("目录无效");
        }
    }

    private void ensureBucketExists(String bucketName) throws Exception {
        boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucketName).build());
        if (!exists) {
            minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucketName).build());
        }
    }

    private com.javaee.documentservice.file.entity.FileMetadata requireMetadataAccess(String fileId) {
        var metadata = fileMetadataService.getMetadata(fileId);
        if (metadata == null) throw new IllegalArgumentException("文件不存在: " + fileId);
        bucketPermissionService.assertCanAccess(metadata.getBucketName());
        return metadata;
    }

}
