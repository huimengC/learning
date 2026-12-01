package com.javaee.documentservice.file.storage;

import com.javaee.documentservice.file.entity.FileMetadata;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.time.LocalDateTime;
import java.util.*;

/** transaction-outbox DefaultPersistor#save/lock, adapted to explicit storage intents. */
@Repository
public class FileStorageOperationStore {
    public record Operation(String id,String kind,String state,String fileId,String bucket,String key,
                            String storageType,String localRoot,String payload) {}
    private final JdbcTemplate jdbc;
    public FileStorageOperationStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    @Transactional(propagation=Propagation.REQUIRES_NEW)
    public String begin(FileMetadata file,String localRoot) { return insert("CREATE",file,localRoot); }

    @Transactional(propagation=Propagation.MANDATORY)
    public String queueDelete(FileMetadata file,String localRoot) {
        if(jdbc.update("UPDATE file_metadata SET status='DELETING' WHERE file_id=? AND bucket_name=? AND status='ACTIVE'",
                file.getFileId(),file.getBucketName())!=1) throw new IllegalStateException("文件已删除或状态已变化");
        return insert("DELETE",file,localRoot);
    }
    private String insert(String kind,FileMetadata file,String localRoot) {
        String id=UUID.randomUUID().toString();
        Map<String,Object> event=new LinkedHashMap<>();
        event.put("eventId",id);event.put("fileId",file.getFileId());event.put("fileName",file.getFileName());
        event.put("fileSize",file.getFileSize());event.put("userId",file.getCreateBy());
        event.put("bucketName",file.getBucketName());event.put("objectKey",file.getObjectKey());
        event.put("timestamp",LocalDateTime.now().toString());
        jdbc.update("INSERT INTO file_storage_operation(id,kind,state,file_id,bucket_name,object_key,storage_type,local_root,payload) " +
                "VALUES(?,?,'PREPARED',?,?,?,?,?,?)",id,kind,file.getFileId(),file.getBucketName(),file.getObjectKey(),
                file.getStorageType(),localRoot,JsonMapper.shared().writeValueAsString(event));
        return id;
    }
    public List<Operation> lock(String id) {
        return jdbc.query("SELECT * FROM file_storage_operation WHERE id=? AND state IN ('PREPARED','COMMITTED') FOR UPDATE SKIP LOCKED",
                (row,index)->new Operation(row.getString("id"),row.getString("kind"),row.getString("state"),row.getString("file_id"),
                        row.getString("bucket_name"),row.getString("object_key"),row.getString("storage_type"),row.getString("local_root"),row.getString("payload")),id);
    }
    public void committed(String id) { jdbc.update("UPDATE file_storage_operation SET state='COMMITTED' WHERE id=?",id); }
    public void finish(String id,String state) { jdbc.update("UPDATE file_storage_operation SET state=?,completed_at=CURRENT_TIMESTAMP(3),last_error=NULL WHERE id=?",state,id); }
    public void deleteMetadata(Operation op) { jdbc.update("DELETE FROM file_metadata WHERE file_id=? AND bucket_name=? AND status='DELETING'",op.fileId(),op.bucket()); }
    public List<String> pendingIds(int limit) {
        return jdbc.queryForList("SELECT id FROM file_storage_operation WHERE next_attempt_at<=CURRENT_TIMESTAMP(3) AND " +
                "(state='COMMITTED' OR (state='PREPARED' AND (kind='DELETE' OR created_at<DATE_SUB(CURRENT_TIMESTAMP(3),INTERVAL 5 MINUTE)))) " +
                "ORDER BY created_at LIMIT ?",String.class,limit);
    }
    public void failed(String id,String error) {
        jdbc.update("UPDATE file_storage_operation SET attempts=attempts+1,next_attempt_at=DATE_ADD(CURRENT_TIMESTAMP(3),INTERVAL 5 SECOND),last_error=? WHERE id=?",
                error.substring(0,Math.min(500,error.length())),id);
    }
}
