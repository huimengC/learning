package com.javaee.documentservice.file.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.javaee.documentservice.file.config.FileStorageConfig;
import com.javaee.documentservice.file.entity.FileMetadata;
import com.javaee.documentservice.file.mapper.FileMetadataMapper;
import com.javaee.documentservice.file.service.FileMetadataService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import java.time.LocalDateTime;
import java.util.*;

/** yudao FileServiceImpl: explicit persistence errors and scoped queries, no synthetic storage results. */
@Service
public class FileMetadataServiceImpl implements FileMetadataService {
    @Autowired private FileMetadataMapper fileMetadataMapper;
    @Autowired private FileStorageConfig fileStorageConfig;
    private static final Set<String> SORT_COLUMNS = Set.of("file_name", "file_size", "file_type", "create_time", "update_time");

    @Override public FileMetadata getMetadata(String fileId) {
        FileMetadata metadata = fileMetadataMapper.selectByFileId(fileId);
        if (metadata != null && !fileStorageConfig.getBucketName().equals(metadata.getBucketName())) {
            throw new SecurityException("无权访问此文件");
        }
        if (metadata != null && "DELETING".equals(metadata.getStatus())) return null;
        return metadata;
    }
    @Override public void saveMetadata(FileMetadata metadata) {
        metadata.setBucketName(fileStorageConfig.getBucketName());
        metadata.setCreateBy(currentUserId());
        metadata.setCreateTime(LocalDateTime.now());
        metadata.setUpdateTime(metadata.getCreateTime());
        metadata.setStatus("ACTIVE");
        fileMetadataMapper.insert(metadata);
    }
    @Override public void updateMetadata(FileMetadata metadata) {
        metadata.setUpdateTime(LocalDateTime.now());
        if (fileMetadataMapper.update(metadata, scope().eq("file_id", metadata.getFileId())) != 1) {
            throw new IllegalStateException("文件元数据更新失败");
        }
    }
    @Override public void deleteMetadata(String fileId) {
        if (fileMetadataMapper.delete(scope().eq("file_id", fileId)) != 1) {
            throw new IllegalStateException("文件元数据删除失败");
        }
    }
    @Override public List<FileMetadata> getFileList(int page, int size, String sortBy, String direction) {
        validatePage(page, size);
        String column = sortBy == null || sortBy.isEmpty() ? "create_time" : sortBy.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
        if (!SORT_COLUMNS.contains(column)) throw new IllegalArgumentException("不支持的排序字段");
        QueryWrapper<FileMetadata> query = scope();
        query.orderBy(true, "asc".equalsIgnoreCase(direction), column);
        return fileMetadataMapper.selectPage(new Page<FileMetadata>(page, size), query).getRecords();
    }
    @Override public List<FileMetadata> searchFiles(String keyword, int page, int size) {
        validatePage(page, size);
        QueryWrapper<FileMetadata> query = scope();
        query.and(q -> q.like("file_name", keyword).or().like("original_file_name", keyword)).orderByDesc("create_time");
        return fileMetadataMapper.selectPage(new Page<FileMetadata>(page, size), query).getRecords();
    }
    private QueryWrapper<FileMetadata> scope() {
        currentUserId();
        return new QueryWrapper<FileMetadata>().eq("bucket_name", fileStorageConfig.getBucketName()).eq("status","ACTIVE");
    }
    private String currentUserId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new SecurityException("用户未认证");
        }
        return auth.getName();
    }
    private void validatePage(int page, int size) {
        if (page < 1 || size < 1 || size > 200) throw new IllegalArgumentException("分页参数无效");
    }
    @Override public Object getDirectoryStructure(String path) {
        String prefix = path == null || "/".equals(path) ? "" : path.replaceAll("^/+|/+$", "");
        if (prefix.contains("..") || prefix.contains("\\")) throw new IllegalArgumentException("目录无效");
        List<Map<String, Object>> files = new ArrayList<>();
        Map<String, Map<String, Object>> directories = new LinkedHashMap<>();
        for (FileMetadata metadata : fileMetadataMapper.selectList(scope())) {
            String folder = metadata.getFilePath() == null ? "" : metadata.getFilePath().replace('\\', '/');
            String root = fileStorageConfig.getLocalPath();
            if (root != null && folder.startsWith(root.replace('\\', '/'))) folder = folder.substring(root.length());
            folder = folder.replaceAll("^/+|/+$", "");
            if (folder.equals(prefix)) {
                Map<String, Object> file = new LinkedHashMap<>();
                file.put("fileId", metadata.getFileId()); file.put("name", metadata.getFileName());
                file.put("type", "file"); file.put("size", metadata.getFileSize()); files.add(file);
            } else if (prefix.isEmpty() || folder.startsWith(prefix + "/")) {
                String remaining = prefix.isEmpty() ? folder : folder.substring(prefix.length() + 1);
                String name = remaining.split("/", 2)[0];
                directories.putIfAbsent(name, Map.of("name", name, "type", "directory", "path", (prefix.isEmpty() ? "" : prefix + "/") + name));
            }
        }
        return Map.of("directories", new ArrayList<>(directories.values()), "files", files, "currentPath", path == null ? "/" : path);
    }
}
