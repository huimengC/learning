package com.javaee.documentservice.file.service;

import com.javaee.documentservice.file.config.FileStorageConfig;
import com.javaee.documentservice.file.entity.FileMetadata;
import com.javaee.documentservice.file.storage.*;
import io.minio.MinioClient;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import javax.sql.DataSource;
import java.nio.file.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** transaction-outbox persistence/locking tests; real isolated MySQL and actual local bytes. */
@EnabledIfEnvironmentVariable(named="DOC_AI_FILE_INTEGRATION",matches="true")
class FileStorageWorkflowIntegrationTest {
    @TempDir Path root;
    AnnotationConfigApplicationContext context;
    JdbcTemplate jdbc;
    FileMetadataService metadata;
    FileStorageWorkflow workflow;
    FileStorageOperationStore operations;
    FileEventPublisher publisher;
    FileStorageOperationDispatcher dispatcher;
    @Configuration @EnableTransactionManagement @Import(FileStorageOperationStore.class)
    static class DatabaseConfiguration {
        @Bean DataSource dataSource() { return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:23306/docai_file_operations_test?useSSL=false&allowPublicKeyRetrieval=true","root","order-test-only"); }
        @Bean JdbcTemplate jdbcTemplate(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean PlatformTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
    }
    @BeforeEach void setup() {
        context=new AnnotationConfigApplicationContext(DatabaseConfiguration.class);
        jdbc=context.getBean(JdbcTemplate.class);
        jdbc.execute("CREATE TABLE IF NOT EXISTS file_metadata(id VARCHAR(64) PRIMARY KEY,file_id VARCHAR(64) UNIQUE,bucket_name VARCHAR(128),status VARCHAR(20))");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V20261130_01__file_storage_operations.sql")).execute(context.getBean(DataSource.class));
        jdbc.update("DELETE FROM file_storage_operation");jdbc.update("DELETE FROM file_metadata");
        metadata=mock(FileMetadataService.class);operations=context.getBean(FileStorageOperationStore.class);
        FileStorageConfig config=mock(FileStorageConfig.class);when(config.getLocalPath()).thenReturn(root.toString());
        workflow=new FileStorageWorkflow(operations,metadata,config,context.getBean(PlatformTransactionManager.class));
        publisher=mock(FileEventPublisher.class);
        dispatcher=new FileStorageOperationDispatcher(operations,publisher,mock(MinioClient.class),context.getBean(PlatformTransactionManager.class));
    }
    @AfterEach void close(){context.close();}
    FileMetadata file(){var m=new FileMetadata();m.setFileId("f-7");m.setFileName("note.txt");m.setBucketName("user-7");m.setObjectKey("f-7.txt");m.setStorageType("local");m.setCreateBy("7");return m;}
    @Test void failedMetadataRollsBackAndOrphanIsCompensated() throws Exception {
        doThrow(new IllegalStateException("database write rejected")).when(metadata).saveMetadata(any());
        assertThatThrownBy(()->workflow.create(file(),()->Files.writeString(root.resolve("f-7.txt"),"hello"))).isInstanceOf(RuntimeException.class);
        assertThat(Files.exists(root.resolve("f-7.txt"))).isTrue();
        assertThat(jdbc.queryForObject("SELECT state FROM file_storage_operation",String.class)).isEqualTo("PREPARED");
        jdbc.update("UPDATE file_storage_operation SET created_at=DATE_SUB(CURRENT_TIMESTAMP(3),INTERVAL 30 MINUTE)");
        dispatcher.dispatchPending();
        assertThat(Files.exists(root.resolve("f-7.txt"))).isFalse();
        assertThat(jdbc.queryForObject("SELECT state FROM file_storage_operation",String.class)).isEqualTo("COMPENSATED");
        verifyNoInteractions(publisher);
    }
    @Test void failedBrokerKeepsCommittedEventForRetry() throws Exception {
        doAnswer(call->{FileMetadata m=call.getArgument(0);jdbc.update("INSERT INTO file_metadata VALUES(?,?,?,'ACTIVE')",m.getFileId(),m.getFileId(),m.getBucketName());return null;}).when(metadata).saveMetadata(any());
        workflow.create(file(),()->Files.writeString(root.resolve("f-7.txt"),"hello"));
        doThrow(new IllegalStateException("broker down")).doNothing().when(publisher).publish(any());
        dispatcher.dispatchPending();
        assertThat(jdbc.queryForObject("SELECT state FROM file_storage_operation",String.class)).isEqualTo("COMMITTED");
        assertThat(jdbc.queryForObject("SELECT attempts FROM file_storage_operation",Integer.class)).isEqualTo(1);
        jdbc.update("UPDATE file_storage_operation SET next_attempt_at=CURRENT_TIMESTAMP(3)");dispatcher.dispatchPending();
        assertThat(jdbc.queryForObject("SELECT state FROM file_storage_operation",String.class)).isEqualTo("DELIVERED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM file_metadata",Integer.class)).isEqualTo(1);
    }
    @Test void logicalDeleteAndCleanupSurviveDispatcherRestart() throws Exception {
        Files.writeString(root.resolve("f-7.txt"),"hello");jdbc.update("INSERT INTO file_metadata VALUES('m','f-7','user-7','ACTIVE')");
        workflow.delete(file());
        assertThat(jdbc.queryForObject("SELECT status FROM file_metadata",String.class)).isEqualTo("DELETING");
        var restarted=new FileStorageOperationDispatcher(operations,publisher,mock(MinioClient.class),context.getBean(PlatformTransactionManager.class));
        restarted.dispatchPending();restarted.dispatchPending();
        assertThat(Files.exists(root.resolve("f-7.txt"))).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM file_metadata",Integer.class)).isZero();
        verify(publisher,times(1)).publish(any());
    }
}
