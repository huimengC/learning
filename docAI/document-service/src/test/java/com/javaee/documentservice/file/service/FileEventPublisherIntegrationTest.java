package com.javaee.documentservice.file.service;

import com.javaee.documentservice.config.RabbitMQConfig;
import com.javaee.documentservice.file.storage.FileEventPublisher;
import com.javaee.documentservice.file.storage.FileStorageOperationStore.Operation;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.*;
import static org.assertj.core.api.Assertions.*;

/** yudao IotRabbitMQMessageBus#postConfirmed, actual isolated broker ACK/return behavior. */
@EnabledIfEnvironmentVariable(named="DOC_AI_FILE_BROKER_INTEGRATION",matches="true")
class FileEventPublisherIntegrationTest {
    CachingConnectionFactory factory;
    RabbitTemplate template;
    RabbitAdmin admin;
    Binding binding;
    FileEventPublisher publisher;
    @BeforeEach void setup() {
        factory=new CachingConnectionFactory("127.0.0.1",25679);
        factory.setUsername("offline");factory.setPassword("offline-integration-only");
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);factory.setPublisherReturns(true);
        template=new RabbitTemplate(factory);admin=new RabbitAdmin(template);
        var exchange=new TopicExchange(RabbitMQConfig.FILE_EXCHANGE,true,false);
        var queue=new Queue(RabbitMQConfig.FILE_UPLOAD_QUEUE,true,false,false);
        admin.declareExchange(exchange);admin.declareQueue(queue);admin.purgeQueue(queue.getName());
        binding=BindingBuilder.bind(queue).to(exchange).with(RabbitMQConfig.FILE_UPLOAD_ROUTING_KEY);admin.declareBinding(binding);
        publisher=new FileEventPublisher(template);
    }
    @AfterEach void close(){factory.destroy();}
    Operation operation() {return new Operation("offline-event-1","CREATE","COMMITTED","f-7","user-7","f-7.txt","local","","{\"fileId\":\"f-7\",\"userId\":\"7\"}");}
    @Test void ackAndRoutingDeliverPersistentEventWithStableMessageId() {
        publisher.publish(operation());
        Message delivered=template.receive(RabbitMQConfig.FILE_UPLOAD_QUEUE,5000);
        assertThat(delivered).isNotNull();
        assertThat(delivered.getMessageProperties().getMessageId()).isEqualTo("offline-event-1");
        assertThat(delivered.getMessageProperties().getReceivedDeliveryMode()).isEqualTo(MessageDeliveryMode.PERSISTENT);
    }
    @Test void brokerAckWithoutRouteIsNotACompletedDelivery() {
        admin.removeBinding(binding);
        assertThatThrownBy(()->publisher.publish(operation())).isInstanceOf(IllegalStateException.class).hasMessageContaining("路由确认");
    }
}
