package com.javaee.documentservice.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="docai.knowledge.events.enabled",havingValue="true")
    public Queue documentIndexQueue(@org.springframework.beans.factory.annotation.Value("${docai.knowledge.events.queue:docAI.agent.runs.v1}") String name) {
        return org.springframework.amqp.core.QueueBuilder.durable(name).quorum().build();
    }

    public static final String FILE_EXCHANGE = "file.exchange";
    public static final String FILE_UPLOAD_QUEUE = "file.upload.queue";
    public static final String FILE_UPLOAD_ROUTING_KEY = "file.upload";
    public static final String FILE_DOWNLOAD_QUEUE = "file.download.queue";
    public static final String FILE_PROCESS_QUEUE = "file.process.queue";
    public static final String FILE_DELETE_QUEUE = "file.delete.queue";
    public static final String FILE_DOWNLOAD_ROUTING_KEY = "file.download";
    public static final String FILE_PROCESS_ROUTING_KEY = "file.process";
    public static final String FILE_DELETE_ROUTING_KEY = "file.delete";

    public static final String COLLABORATE_EXCHANGE = "collaborate.exchange";
    public static final String COLLABORATE_EDIT_QUEUE = "collaborate.edit.queue";
    public static final String COLLABORATE_EDIT_ROUTING_KEY = "collaborate.edit";

    @Bean
    public Queue fileUploadQueue() {
        return new Queue(FILE_UPLOAD_QUEUE, true);
    }

    @Bean
    public TopicExchange fileExchange() {
        return new TopicExchange(FILE_EXCHANGE, true, false);
    }

    @Bean
    public Binding fileUploadBinding() {
        return BindingBuilder
                .bind(fileUploadQueue())
                .to(fileExchange())
                .with(FILE_UPLOAD_ROUTING_KEY);
    }

    @Bean
    public Queue fileDownloadQueue() {
        return new Queue(FILE_DOWNLOAD_QUEUE, true, false, false);
    }

    @Bean
    public Queue fileProcessQueue() {
        return new Queue(FILE_PROCESS_QUEUE, true, false, false);
    }

    @Bean
    public Queue fileDeleteQueue() {
        return new Queue(FILE_DELETE_QUEUE, true, false, false);
    }

    @Bean
    public Binding bindingFileDownloadQueue() {
        return BindingBuilder.bind(fileDownloadQueue()).to(fileExchange()).with(FILE_DOWNLOAD_ROUTING_KEY);
    }

    @Bean
    public Binding bindingFileProcessQueue() {
        return BindingBuilder.bind(fileProcessQueue()).to(fileExchange()).with(FILE_PROCESS_ROUTING_KEY);
    }

    @Bean
    public Binding bindingFileDeleteQueue() {
        return BindingBuilder.bind(fileDeleteQueue()).to(fileExchange()).with(FILE_DELETE_ROUTING_KEY);
    }

    @Bean
    public Queue collaborateEditQueue() {
        return new Queue(COLLABORATE_EDIT_QUEUE, true);
    }

    @Bean
    public TopicExchange collaborateExchange() {
        return new TopicExchange(COLLABORATE_EXCHANGE, true, false);
    }

    @Bean
    public Binding collaborateEditBinding() {
        return BindingBuilder
                .bind(collaborateEditQueue())
                .to(collaborateExchange())
                .with(COLLABORATE_EDIT_ROUTING_KEY);
    }

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter());
        return template;
    }
}
