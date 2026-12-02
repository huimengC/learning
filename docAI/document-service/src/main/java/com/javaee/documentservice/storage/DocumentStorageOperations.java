package com.javaee.documentservice.storage;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;

import java.util.*;

/** transaction-outbox DefaultPersistor#save/lock; explicit immutable content intent. */
@Repository
public class DocumentStorageOperations {
    public record Operation(
            String id,
            String kind,
            String state,
            String documentId,
            String bucket,
            String key,
            String previousKey) {}

    private final JdbcTemplate jdbc;

    public DocumentStorageOperations(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // 独立提交意图：即使外层文档事务回滚，调度器仍能发现并清理孤立的新对象。
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public String begin(String documentId, String bucket, String key) {
        return insert("WRITE", documentId, bucket, key);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void delete(String documentId, String bucket, String key) {
        insert("DELETE", documentId, bucket, key);
    }

    private String insert(String kind, String documentId, String bucket, String key) {
        String id = UUID.randomUUID().toString();
        jdbc.update(
                "INSERT INTO"
                    + " document_storage_operation(id,kind,state,document_id,bucket_name,object_key)"
                    + " VALUES(?,?,'PREPARED',?,?,?)",
                id,
                kind,
                documentId,
                bucket,
                key);
        return id;
    }

    /** SKIP LOCKED 让并行调度器跳过其他事务正在处理的记录。 */
    public List<Operation> lock(String id) {
        return jdbc.query(
                "SELECT * FROM document_storage_operation WHERE id=? AND state IN"
                    + " ('PREPARED','COMMITTED') FOR UPDATE SKIP LOCKED",
                (row, i) ->
                        new Operation(
                                row.getString("id"),
                                row.getString("kind"),
                                row.getString("state"),
                                row.getString("document_id"),
                                row.getString("bucket_name"),
                                row.getString("object_key"),
                                row.getString("previous_key")),
                id);
    }

    public String objectName(String documentId, String bucket, boolean lock) {
        var keys =
                jdbc.queryForList(
                        "SELECT object_name FROM document WHERE id=? AND bucket_name=?"
                                + (lock ? " FOR UPDATE" : ""),
                        String.class,
                        documentId,
                        bucket);
        if (keys.size() != 1) throw new IllegalStateException("文档存储引用不存在");
        String key = keys.getFirst();
        return key == null || key.isBlank() ? "document-content/" + documentId + ".txt" : key;
    }

    /** 在同一业务事务内切换正文指针并标记提交，保留前一 key 供后续清理。 */
    public void committed(Operation operation, String previousKey) {
        if (jdbc.update(
                        "UPDATE document SET object_name=? WHERE id=? AND bucket_name=?",
                        operation.key(),
                        operation.documentId(),
                        operation.bucket())
                != 1) throw new IllegalStateException("文档存储引用已变化");
        jdbc.update(
                "UPDATE document_storage_operation SET state='COMMITTED',previous_key=? WHERE id=?",
                previousKey,
                operation.id());
    }

    public void finish(String id, String state) {
        jdbc.update(
                "UPDATE document_storage_operation SET"
                    + " state=?,last_error=NULL,completed_at=CURRENT_TIMESTAMP(3) WHERE id=?",
                state,
                id);
    }

    public List<String> pending() {
        return jdbc.queryForList(
                "SELECT id FROM document_storage_operation WHERE"
                    + " next_attempt_at<=CURRENT_TIMESTAMP(3) AND (state='COMMITTED' OR"
                    + " (state='PREPARED' AND (kind='DELETE' OR"
                    + " created_at<DATE_SUB(CURRENT_TIMESTAMP(3),INTERVAL 5 MINUTE)))) ORDER BY"
                    + " created_at LIMIT 100",
                String.class);
    }

    public void failed(String id, Exception error) {
        String message = error.toString();
        jdbc.update(
                "UPDATE document_storage_operation SET"
                    + " attempts=attempts+1,last_error=?,next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP(3),INTERVAL"
                    + " 5 SECOND) WHERE id=?",
                message.substring(0, Math.min(500, message.length())),
                id);
    }
}
