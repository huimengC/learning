package com.javaee.documentservice.service;

import com.javaee.documentservice.entity.Document;
import com.javaee.documentservice.storage.DocumentIndexEvents;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.context.annotation.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.*;
import javax.sql.DataSource;
import java.nio.file.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

/** transaction-outbox persistence + yudao postConfirmed; actual isolated MySQL/RabbitMQ. */
@EnabledIfEnvironmentVariable(named="DOC_AI_DOCUMENT_STORAGE_INTEGRATION",matches="true")
class DocumentIndexEventIntegrationTest {
    static final String KEY="MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="; // Public test-only 32-byte Fernet fixture.
    static final String QUEUE="docai.document-events.integration.v1";
    AnnotationConfigApplicationContext context;
    JdbcTemplate jdbc;DocumentIndexEvents events;RabbitAdmin admin;RabbitTemplate rabbit;
    @Configuration @EnableTransactionManagement
    static class Database {
        @Bean DataSource dataSource(){return new DriverManagerDataSource("jdbc:mysql://127.0.0.1:23306/docai_document_storage_test?useSSL=false&allowPublicKeyRetrieval=true","root","order-test-only");}
        @Bean JdbcTemplate jdbcTemplate(DataSource ds){return new JdbcTemplate(ds);}
        @Bean PlatformTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
        @Bean CachingConnectionFactory connectionFactory(){var f=new CachingConnectionFactory("127.0.0.1",25679);f.setUsername("offline");f.setPassword("offline-integration-only");f.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);f.setPublisherReturns(true);return f;}
        @Bean DocumentIndexEvents events(JdbcTemplate jdbc,PlatformTransactionManager tx,CachingConnectionFactory cf){return new DocumentIndexEvents(jdbc,tx,cf,true,KEY,QUEUE);}
    }
    @BeforeEach void setup(){
        context=new AnnotationConfigApplicationContext(Database.class);jdbc=context.getBean(JdbcTemplate.class);events=context.getBean(DocumentIndexEvents.class);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V20261130_03__document_index_events.sql")).execute(context.getBean(DataSource.class));
        jdbc.update("DELETE FROM document_index_event");rabbit=new RabbitTemplate(context.getBean(CachingConnectionFactory.class));admin=new RabbitAdmin(rabbit);
        admin.declareQueue(QueueBuilder.durable(QUEUE).quorum().build());admin.purgeQueue(QUEUE);
        var request=new MockHttpServletRequest();request.addHeader("Authorization","Bearer offline-user-access");RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("7",null,List.of()));
    }
    @AfterEach void close(){SecurityContextHolder.clearContext();RequestContextHolder.resetRequestAttributes();context.close();}
    Document document(){var d=new Document();d.setId("doc-7");d.setVersion(2);d.setUserId(1L);return d;}
    String enqueue(){return new TransactionTemplate(context.getBean(PlatformTransactionManager.class)).execute(status->events.enqueue(document()));}
    @Test void invalidFernetKeyCannotEnableEvents(){
        String shortKey=Base64.getUrlEncoder().encodeToString("0123456789abcdef".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertThatThrownBy(()->new DocumentIndexEvents(jdbc,context.getBean(PlatformTransactionManager.class),
                context.getBean(CachingConnectionFactory.class),true,shortKey,QUEUE)).hasMessageContaining("32");
    }
    @Test void rollbackCannotPublishAndDelegationIsNeverStoredAsPlaintext(){
        var tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        assertThatThrownBy(()->tx.executeWithoutResult(status->{events.enqueue(document());throw new IllegalStateException("rollback");})).hasMessage("rollback");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM document_index_event",Integer.class)).isZero();
        enqueue();String payload=jdbc.queryForObject("SELECT payload FROM document_index_event",String.class);
        assertThat(payload).contains("encryptedPayload").doesNotContain("offline-user-access").doesNotContain("documentId");
    }
    @Test void brokerConfirmationHasStableIdentityAndReplayDoesNotPublishAgain() throws Exception {
        String id=enqueue();assertThat(events.dispatch(id)).isTrue();
        Message message=rabbit.receive(QUEUE,5000);assertThat(message).isNotNull();
        assertThat(message.getMessageProperties().getMessageId()).isEqualTo(id);
        assertThat(message.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
        String export=System.getenv("DOC_AI_EVENT_TEST_ENVELOPE_FILE");if(export!=null)Files.write(Path.of(export),message.getBody());
        assertThat(events.dispatch(id)).isFalse();assertThat(rabbit.receive(QUEUE)).isNull();
    }
    @Test void missingRouteRetainsDurableRetryInsteadOfFalseDelivery(){
        String id=enqueue();admin.deleteQueue(QUEUE);events.dispatchPending();
        assertThat(jdbc.queryForObject("SELECT delivered FROM document_index_event",Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT attempts FROM document_index_event",Integer.class)).isEqualTo(1);
        admin.declareQueue(QueueBuilder.durable(QUEUE).quorum().build());assertThat(events.dispatch(id)).isTrue();
    }
}
