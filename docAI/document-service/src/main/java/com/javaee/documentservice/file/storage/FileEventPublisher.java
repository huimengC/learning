package com.javaee.documentservice.file.storage;

import com.javaee.documentservice.config.RabbitMQConfig;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import lombok.extern.slf4j.Slf4j;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** yudao IotRabbitMQMessageBus#postConfirmed: ACK and no mandatory return. */
@Slf4j @Component
public class FileEventPublisher {
    private final RabbitTemplate confirmed;
    public FileEventPublisher(RabbitTemplate rabbit) {
        this.confirmed=new RabbitTemplate(rabbit.getConnectionFactory());
        this.confirmed.setMandatory(true);
        this.confirmed.setReturnsCallback(returned->log.warn("File event returned: exchange={}, code={}, reason={}",
                returned.getExchange(),returned.getReplyCode(),returned.getReplyText()));
    }
    public void publish(FileStorageOperationStore.Operation op) {
        if(!confirmed.getConnectionFactory().isPublisherConfirms() || !confirmed.getConnectionFactory().isPublisherReturns())
            throw new IllegalStateException("RabbitMQ publisher-confirm-type=correlated and publisher-returns=true are required");
        CorrelationData correlation=new CorrelationData(op.id());
        confirmed.send(RabbitMQConfig.FILE_EXCHANGE,op.kind().equals("CREATE")?RabbitMQConfig.FILE_UPLOAD_ROUTING_KEY:RabbitMQConfig.FILE_DELETE_ROUTING_KEY,
                MessageBuilder.withBody(op.payload().getBytes(StandardCharsets.UTF_8)).setContentType("application/json")
                        .setMessageId(op.id()).setDeliveryMode(MessageDeliveryMode.PERSISTENT).build(),correlation);
        try {
            var confirmation=correlation.getFuture().get(5,TimeUnit.SECONDS);
            if(!confirmation.isAck() || correlation.getReturned()!=null) throw new IllegalStateException("文件事件未获 RabbitMQ 路由确认");
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();throw new IllegalStateException("文件事件确认被中断",e);
        } catch(java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException("文件事件确认失败",e);
        }
    }
}
