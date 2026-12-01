package com.javaee.documentservice.service;

import com.javaee.documentservice.storage.DocumentStorageOperations;
import com.javaee.documentservice.storage.DocumentStorageWorkflow;
import io.minio.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import static org.assertj.core.api.Assertions.*;

/** transaction-outbox persistence/locking contract; real isolated MySQL and MinIO. */
@EnabledIfEnvironmentVariable(named="DOC_AI_DOCUMENT_STORAGE_INTEGRATION",matches="true")
class DocumentStorageWorkflowIntegrationTest {
    AnnotationConfigApplicationContext context;
    JdbcTemplate jdbc;MinioClient minio;DocumentStorageWorkflow workflow;
    @Configuration @EnableTransactionManagement @Import({DocumentStorageOperations.class,DocumentStorageWorkflow.class})
    static class Database {
        @Bean DataSource dataSource(){return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:23306/docai_document_storage_test?useSSL=false&allowPublicKeyRetrieval=true","root","order-test-only");}
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds);}
        @Bean PlatformTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean MinioClient minioClient(){return MinioClient.builder().endpoint("http://127.0.0.1:19091").credentials("offline-storage","offline-storage-integration-only").build();}
    }
    @BeforeEach void setup() throws Exception {
        context=new AnnotationConfigApplicationContext(Database.class);jdbc=context.getBean(JdbcTemplate.class);
        minio=context.getBean(MinioClient.class);workflow=context.getBean(DocumentStorageWorkflow.class);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V20261130_02__document_storage_operations.sql")).execute(context.getBean(DataSource.class));
        jdbc.execute("CREATE TABLE IF NOT EXISTS document (id VARCHAR(64) PRIMARY KEY,bucket_name VARCHAR(128),object_name VARCHAR(512))");
        jdbc.update("DELETE FROM document_storage_operation");jdbc.update("DELETE FROM document");
        jdbc.update("INSERT INTO document VALUES('offline-doc','offline-documents','original.txt')");
        if(!minio.bucketExists(BucketExistsArgs.builder().bucket("offline-documents").build()))minio.makeBucket(MakeBucketArgs.builder().bucket("offline-documents").build());
        put("original.txt","original");
    }
    void put(String key,String text) throws Exception {byte[] bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);minio.putObject(PutObjectArgs.builder().bucket("offline-documents").object(key).stream(new ByteArrayInputStream(bytes),bytes.length,-1).build());}
    String read(String key) throws Exception {try(var stream=minio.getObject(GetObjectArgs.builder().bucket("offline-documents").object(key).build())){return new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}}
    @AfterEach void close(){context.close();}
    @Test void rolledBackDatabaseWriteRetainsOriginalAndCompensatesOnlyNewObject() throws Exception {
        var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        assertThatThrownBy(()->tx.executeWithoutResult(status->{workflow.write("offline-doc","offline-documents",key->put(key,"uncommitted"));throw new IllegalStateException("metadata failure");})).hasMessageContaining("metadata failure");
        assertThat(workflow.objectName("offline-doc","offline-documents")).isEqualTo("original.txt");
        String intent=jdbc.queryForObject("SELECT id FROM document_storage_operation",String.class);
        String orphan=jdbc.queryForObject("SELECT object_key FROM document_storage_operation",String.class);
        workflow.dispatch(intent);
        assertThat(read("original.txt")).isEqualTo("original");
        assertThatThrownBy(()->read(orphan)).isInstanceOf(Exception.class);
        assertThat(jdbc.queryForObject("SELECT state FROM document_storage_operation",String.class)).isEqualTo("COMPENSATED");
    }
    @Test void committedPointerSurvivesNewWorkflowAndRetiresOnlyPreviousBytes() throws Exception {
        workflow.write("offline-doc","offline-documents",key->put(key,"committed"));
        String key=workflow.objectName("offline-doc","offline-documents");assertThat(read(key)).isEqualTo("committed");
        String intent=jdbc.queryForObject("SELECT id FROM document_storage_operation",String.class);
        context.close();context=new AnnotationConfigApplicationContext(Database.class);
        context.getBean(DocumentStorageWorkflow.class).dispatch(intent);
        assertThat(read(key)).isEqualTo("committed");
        assertThatThrownBy(()->read("original.txt")).isInstanceOf(Exception.class);
    }
    @Test void deleteIntentRollsBackWithMetadataThenSurvivesCommitAndRestart() throws Exception {
        var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        assertThatThrownBy(()->tx.executeWithoutResult(status->{workflow.delete("offline-doc","offline-documents");throw new IllegalStateException("rollback delete");})).hasMessageContaining("rollback delete");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM document_storage_operation",Integer.class)).isZero();
        assertThat(read("original.txt")).isEqualTo("original");
        workflow.delete("offline-doc","offline-documents");
        String id=jdbc.queryForObject("SELECT id FROM document_storage_operation",String.class);
        context.close();context=new AnnotationConfigApplicationContext(Database.class);
        assertThat(context.getBean(DocumentStorageWorkflow.class).dispatch(id)).isTrue();
        assertThatThrownBy(()->read("original.txt")).isInstanceOf(Exception.class);
        assertThat(context.getBean(DocumentStorageWorkflow.class).dispatch(id)).isFalse();
    }
}
