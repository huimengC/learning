package com.javaee.documentservice.file.service;

import com.javaee.documentservice.file.config.FileStorageConfig;
import com.javaee.documentservice.file.entity.FileMetadata;
import com.javaee.common.security.StorageBucketPermissionService;
import com.javaee.documentservice.file.service.impl.FileServiceImpl;
import io.minio.MinioClient;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.nio.file.*;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.assertj.core.api.Assertions.*;

/** yudao LocalFileClient/FileServiceImplTest: actual temporary bytes, no guessed metadata. */
class FileStorageBoundaryTest {
    @TempDir Path root;
    FileServiceImpl service; FileStorageConfig config; FileMetadataService metadata; StorageBucketPermissionService permissions;
    com.javaee.documentservice.file.storage.FileStorageOperationStore operations;
    @BeforeEach void setup() {
        service=new FileServiceImpl();config=mock(FileStorageConfig.class);metadata=mock(FileMetadataService.class);
        permissions=mock(StorageBucketPermissionService.class);
        ReflectionTestUtils.setField(service,"fileStorageConfig",config);
        ReflectionTestUtils.setField(service,"fileMetadataService",metadata);
        ReflectionTestUtils.setField(service,"bucketPermissionService",permissions);
        ReflectionTestUtils.setField(service,"minioClient",mock(MinioClient.class));
        when(config.getStorageType()).thenReturn("local");when(config.getLocalPath()).thenReturn(root.toString());
        when(config.getBucketName()).thenReturn("user-7");when(config.getMaxSize()).thenReturn(100000L);
        operations=mock(com.javaee.documentservice.file.storage.FileStorageOperationStore.class);
        when(operations.begin(any(),any())).thenReturn("operation-1");
        when(operations.lock("operation-1")).thenReturn(List.of(new com.javaee.documentservice.file.storage.FileStorageOperationStore.Operation(
                "operation-1","CREATE","PREPARED","file-7","user-7","source.txt","local",root.toString(),"{}")));
        var manager=mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new org.springframework.transaction.support.SimpleTransactionStatus());
        ReflectionTestUtils.setField(service,"storageWorkflow",new com.javaee.documentservice.file.storage.FileStorageWorkflow(operations,metadata,config,manager));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("7",null,List.of()));
    }
    @AfterEach void cleanup(){SecurityContextHolder.clearContext();}
    @Test void databaseFailureCannotReportSuccessfulUpload() {
        when(config.getStorageType()).thenReturn("minio");
        doThrow(new IllegalStateException("database down")).when(metadata).saveMetadata(any());
        assertThatThrownBy(()->service.upload(new MockMultipartFile("file","note.txt","text/plain","hello".getBytes())))
                .isInstanceOf(RuntimeException.class);
    }
    @Test void localUploadOpensAndClosesInputExactlyOnce() throws Exception {
        var file=new MockMultipartFile("file","note.txt","text/plain","hello".getBytes()) {
            int opens;
            @Override public java.io.InputStream getInputStream() throws java.io.IOException {
                if(++opens>1) throw new java.io.IOException("multipart stream opened repeatedly");
                return super.getInputStream();
            }
        };
        String id=service.upload(file);
        assertThat(Files.readString(root.resolve(id+".txt"))).isEqualTo("hello");
        verify(metadata).saveMetadata(any());
    }
    @Test void foreignBucketCannotReadLocalBytes() throws Exception {
        Files.writeString(root.resolve("private.txt"),"secret");
        FileMetadata value=new FileMetadata();value.setBucketName("user-8");value.setObjectKey("private.txt");
        when(metadata.getMetadata("file-8")).thenReturn(value);
        doThrow(new SecurityException("foreign bucket")).when(permissions).assertCanAccess("user-8");
        assertThatThrownBy(()->service.download("file-8")).isInstanceOf(RuntimeException.class);
    }
    @Test void absentMetadataCannotReadAnUntrackedFile() throws Exception {
        Files.writeString(root.resolve("untracked"),"secret");
        assertThatThrownBy(()->service.download("untracked")).isInstanceOf(RuntimeException.class);
    }
    @Test void foreignBucketCannotDeleteLocalBytes() throws Exception {
        Files.writeString(root.resolve("private.txt"),"secret");
        FileMetadata value=new FileMetadata();value.setBucketName("user-8");value.setObjectKey("private.txt");
        when(metadata.getMetadata("file-8")).thenReturn(value);
        doThrow(new SecurityException("foreign bucket")).when(permissions).assertCanAccess("user-8");
        assertThatThrownBy(()->service.delete("file-8")).isInstanceOf(RuntimeException.class);
        assertThat(Files.readString(root.resolve("private.txt"))).isEqualTo("secret");
    }
    @Test void metadataCannotEscapeStorageRoot() throws Exception {
        FileMetadata value=new FileMetadata();value.setBucketName("user-7");value.setObjectKey("../outside.txt");
        when(metadata.getMetadata("file-7")).thenReturn(value);
        assertThatThrownBy(()->service.download("file-7")).isInstanceOf(RuntimeException.class);
    }
    FileMetadata ownFile() throws Exception {
        Files.writeString(root.resolve("source.txt"),"hello");
        FileMetadata value=new FileMetadata();value.setFileId("file-7");value.setFileName("note.txt");
        value.setBucketName("user-7");value.setObjectKey("source.txt");value.setStorageType("local");
        when(metadata.getMetadata("file-7")).thenReturn(value);
        return value;
    }
    @Test void deleteMustPropagateOutboxPersistenceFailure() throws Exception {
        ownFile(); doThrow(new IllegalStateException("database down")).when(operations).queueDelete(any(),any());
        assertThatThrownBy(()->service.delete("file-7")).isInstanceOf(RuntimeException.class);
        assertThat(Files.exists(root.resolve("source.txt"))).isTrue();
    }
    @Test void renameRejectsPathInDisplayNameBeforeChangingBytes() throws Exception {
        ownFile();
        assertThatThrownBy(()->service.rename("file-7","../escape.txt")).isInstanceOf(RuntimeException.class);
        assertThat(Files.readString(root.resolve("source.txt"))).isEqualTo("hello");
    }
    @Test void copyCannotSucceedWithoutMetadata() throws Exception {
        ownFile(); doThrow(new IllegalStateException("database down")).when(metadata).saveMetadata(any());
        assertThatThrownBy(()->service.copy("file-7","copies")).isInstanceOf(IllegalStateException.class).hasMessage("database down");
    }
    @Test void moveRejectsTraversalBeforeChangingStorage() throws Exception {
        ownFile();
        assertThatThrownBy(()->service.move("file-7","../escape")).isInstanceOf(RuntimeException.class);
        assertThat(Files.readString(root.resolve("source.txt"))).isEqualTo("hello");
    }
    @Test void anotherUserCannotMergeAChunkSession() {
        service.uploadChunk(new MockMultipartFile("chunk","hello".getBytes()),"shared-session",0,1);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("8",null,List.of()));
        when(config.getBucketName()).thenReturn("user-8");
        assertThatThrownBy(()->service.mergeChunk("shared-session","note.txt")).isInstanceOf(RuntimeException.class);
        verify(metadata,never()).saveMetadata(any());
    }
    @Test void incompleteChunksCannotProduceAFile() {
        service.uploadChunk(new MockMultipartFile("chunk","second".getBytes()),"incomplete-session",1,2);
        assertThatThrownBy(()->service.mergeChunk("incomplete-session","note.txt")).isInstanceOf(RuntimeException.class);
        verify(metadata,never()).saveMetadata(any());
    }
    @Test void mergeMustPropagateMetadataFailure() {
        service.uploadChunk(new MockMultipartFile("chunk","hello".getBytes()),"failed-session",0,1);
        doThrow(new IllegalStateException("database down")).when(metadata).saveMetadata(any());
        assertThatThrownBy(()->service.mergeChunk("failed-session","note.txt")).isInstanceOf(RuntimeException.class);
    }
    @Test void unsupportedStorageCannotReportSuccessfulUpload() {
        when(config.getStorageType()).thenReturn("invalid");
        assertThatThrownBy(()->service.upload(new MockMultipartFile("file","note.txt","text/plain","hello".getBytes()))).isInstanceOf(RuntimeException.class);
        verify(metadata,never()).saveMetadata(any());
    }
    @Test void orderedMergeWritesExactlyTheUploadedPartsAndClosesSession() throws Exception {
        service.uploadChunk(new MockMultipartFile("chunk","world".getBytes()),"ordered-session",1,2);
        service.uploadChunk(new MockMultipartFile("chunk","hello ".getBytes()),"ordered-session",0,2);
        String id=service.mergeChunk("ordered-session","note.txt");
        assertThat(Files.readString(root.resolve(id+".txt"))).isEqualTo("hello world");
        verify(metadata).saveMetadata(argThat(value->value.getFileId().equals(id) && value.getFileSize()==11));
        assertThatThrownBy(()->service.mergeChunk("ordered-session","note.txt")).isInstanceOf(RuntimeException.class);
    }
}
