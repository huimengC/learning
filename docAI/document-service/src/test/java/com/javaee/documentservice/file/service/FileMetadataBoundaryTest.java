package com.javaee.documentservice.file.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.javaee.documentservice.file.config.FileStorageConfig;
import com.javaee.documentservice.file.entity.FileMetadata;
import com.javaee.documentservice.file.mapper.FileMetadataMapper;
import com.javaee.documentservice.file.service.impl.FileMetadataServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** yudao FileServiceImplTest and security tests: real service, explicit failure and resource scope. */
class FileMetadataBoundaryTest {
    private final FileMetadataMapper mapper = mock(FileMetadataMapper.class);
    private final FileStorageConfig config = mock(FileStorageConfig.class);
    private final FileMetadataServiceImpl service = new FileMetadataServiceImpl();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(service, "fileMetadataMapper", mapper);
        ReflectionTestUtils.setField(service, "fileStorageConfig", config);
        when(config.getBucketName()).thenReturn("user-7");
        when(config.getStorageType()).thenReturn("local");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("7", null, List.of()));
    }
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }

    @Test void metadataReadFailureIsNotReportedAsMissing() {
        when(mapper.selectByFileId("id")).thenThrow(new IllegalStateException("database unavailable"));
        assertThatThrownBy(() -> service.getMetadata("id")).isInstanceOf(IllegalStateException.class);
    }
    @Test void metadataWriteFailureCannotReturnSuccess() {
        when(mapper.insert(any(FileMetadata.class))).thenThrow(new IllegalStateException("database unavailable"));
        assertThatThrownBy(() -> service.saveMetadata(new FileMetadata())).isInstanceOf(RuntimeException.class);
    }
    @Test void localStorageCannotExposeAnotherBucketsMetadata() {
        FileMetadata other = new FileMetadata(); other.setBucketName("user-8"); other.setCreateBy("8");
        when(mapper.selectByFileId("id")).thenReturn(other);
        assertThatThrownBy(() -> service.getMetadata("id")).isInstanceOf(SecurityException.class);
    }
    @Test void rawSqlCannotBePassedAsASortColumn() {
        when(mapper.selectPage(any(), any())).thenReturn(new Page<FileMetadata>());
        assertThatThrownBy(() -> service.getFileList(1,10,"file_name; DROP TABLE file_metadata","asc"))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void emptyMetadataDoesNotInventExampleDirectories() {
        when(mapper.selectList(any())).thenReturn(List.of());
        Map<?,?> directory = (Map<?,?>) service.getDirectoryStructure("/");
        assertThat((List<?>) directory.get("directories")).isEmpty();
        assertThat((List<?>) directory.get("files")).isEmpty();
    }
    @Test void pendingObjectCleanupCannotBeReadAsAnActiveFile() {
        FileMetadata deleting=new FileMetadata();deleting.setBucketName("user-7");deleting.setStatus("DELETING");
        when(mapper.selectByFileId("id")).thenReturn(deleting);
        assertThat(service.getMetadata("id")).isNull();
    }
}
