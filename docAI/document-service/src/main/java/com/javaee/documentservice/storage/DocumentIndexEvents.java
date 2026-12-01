package com.javaee.documentservice.storage;

import com.javaee.documentservice.entity.Document;
import com.macasaet.fernet.Key;
import com.macasaet.fernet.Token;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.*;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.*;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** transaction-outbox durable delivery + yudao postConfirmed + official Fernet Token API. */
@Slf4j @Service
public class DocumentIndexEvents {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final RabbitTemplate rabbit;
    private final boolean enabled;
    private final Key key;
    private final String queue;
    public DocumentIndexEvents(JdbcTemplate jdbc,PlatformTransactionManager manager,ConnectionFactory factory,
            @Value("${docai.knowledge.events.enabled:false}") boolean enabled,
            @Value("${DOC_AI_AGENT_TOKEN_VAULT_KEY:}") String key,
            @Value("${docai.knowledge.events.queue:docAI.agent.runs.v1}") String queue) {
        this.jdbc=jdbc;this.transactions=new TransactionTemplate(manager);this.enabled=enabled;
        if(enabled&&Base64.getUrlDecoder().decode(key).length!=32)throw new IllegalArgumentException("Fernet vault key must decode to 32 bytes");
        this.key=enabled?new Key(key):null;this.queue=queue;
        rabbit=new RabbitTemplate(factory);rabbit.setMandatory(true);rabbit.setUsePublisherConnection(true);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public String enqueue(Document document) {
        if(!enabled)return null;
        var attributes=(ServletRequestAttributes)RequestContextHolder.currentRequestAttributes();
        String authorization=attributes.getRequest().getHeader("Authorization");
        if(authorization==null||!authorization.startsWith("Bearer "))throw new IllegalStateException("Document indexing event requires delegated access token");
        String id=UUID.randomUUID().toString();
        Map<String,Object> event=new LinkedHashMap<>();event.put("eventId",id);
        event.put("userId",SecurityContextHolder.getContext().getAuthentication().getName());
        event.put("documentId",document.getId());event.put("version",document.getVersion());
        event.put("knowledgeBaseId","default");event.put("bearer",authorization.substring(7));
        String encrypted=Token.generate(key,JsonMapper.shared().writeValueAsString(event)).serialise();
        String envelope=JsonMapper.shared().writeValueAsString(Map.of("type","document.changed.v1","eventId",id,"encryptedPayload",encrypted));
        jdbc.update("INSERT INTO document_index_event(id,payload) VALUES(?,?)",id,envelope);
        return id;
    }
    public boolean dispatch(String id) {
        return Boolean.TRUE.equals(transactions.execute(status->{
            var rows=jdbc.queryForList("SELECT payload FROM document_index_event WHERE id=? AND delivered=0 FOR UPDATE SKIP LOCKED",String.class,id);
            if(rows.isEmpty())return false;
            var properties=new MessageProperties();properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
            properties.setDeliveryMode(MessageDeliveryMode.PERSISTENT);properties.setMessageId(id);
            var correlation=new CorrelationData(id);
            rabbit.send("",queue,new Message(rows.getFirst().getBytes(StandardCharsets.UTF_8),properties),correlation);
            try {
                var confirm=correlation.getFuture().get(5,TimeUnit.SECONDS);
                if(!confirm.ack()||correlation.getReturned()!=null)throw new IllegalStateException("Document event broker routing confirmation failed");
            } catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException("Document event confirmation interrupted",e);}
            catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException e){throw new IllegalStateException("Document event confirmation failed",e);}
            jdbc.update("UPDATE document_index_event SET delivered=1,delivered_at=CURRENT_TIMESTAMP(3),last_error=NULL WHERE id=?",id);
            return true;
        }));
    }
    @Scheduled(fixedDelayString="${docai.knowledge.events.poll-ms:1000}")
    public void dispatchPending() {
        if(!enabled)return;
        for(String id:jdbc.queryForList("SELECT id FROM document_index_event WHERE delivered=0 AND next_attempt_at<=CURRENT_TIMESTAMP(3) ORDER BY created_at LIMIT 100",String.class)) {
            try{dispatch(id);}catch(RuntimeException e){
                String error=e.toString();
                jdbc.update("UPDATE document_index_event SET attempts=attempts+1,last_error=?,next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP(3),INTERVAL 5 SECOND) WHERE id=?",error.substring(0,Math.min(500,error.length())),id);
                log.error("Document indexing event retained for retry, eventId={}",id,e);
            }
        }
    }
}
