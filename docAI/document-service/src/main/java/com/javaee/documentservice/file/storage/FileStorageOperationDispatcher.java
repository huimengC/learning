package com.javaee.documentservice.file.storage;

import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.nio.file.*;

/** transaction-outbox TransactionOutboxImpl#processNowInternal/updateAttemptCount. */
@Slf4j @Component
public class FileStorageOperationDispatcher {
    private final FileStorageOperationStore operations;
    private final FileEventPublisher publisher;
    private final MinioClient minio;
    private final TransactionTemplate transactions;
    public FileStorageOperationDispatcher(FileStorageOperationStore operations,FileEventPublisher publisher,MinioClient minio,PlatformTransactionManager manager) {
        this.operations=operations;this.publisher=publisher;this.minio=minio;this.transactions=new TransactionTemplate(manager);
    }
    public boolean dispatchEvent(String id) {
        return Boolean.TRUE.equals(transactions.execute(status->{
            var rows=operations.lock(id);
            if(rows.isEmpty()) return false;
            var op=rows.getFirst();
            if(op.kind().equals("CREATE") && op.state().equals("COMMITTED")) {
                publisher.publish(op);operations.finish(id,"DELIVERED");return true;
            }
            try {
                if(op.storageType().equals("local")) {
                    Path root=Path.of(op.localRoot()).toAbsolutePath().normalize();
                    Path object=root.resolve(op.key()).normalize();
                    if(!object.startsWith(root) || object.equals(root)) throw new IllegalArgumentException("无效的对象补偿路径");
                    Files.deleteIfExists(object);
                } else if(op.storageType().equals("minio")) {
                    minio.removeObject(RemoveObjectArgs.builder().bucket(op.bucket()).object(op.key()).build());
                } else { throw new IllegalStateException("不支持的存储类型"); }
            } catch(RuntimeException e) { throw e; }
            catch(Exception e) { throw new IllegalStateException("对象存储清理失败",e); }
            if(op.kind().equals("DELETE")) {
                operations.deleteMetadata(op);publisher.publish(op);operations.finish(id,"DELIVERED");
            } else { operations.finish(id,"COMPENSATED"); }
            return true;
        }));
    }
    @Scheduled(fixedDelayString="${file.storage.operations.poll-ms:1000}")
    public void dispatchPending() {
        for(String id:operations.pendingIds(100)) {
            try { dispatchEvent(id); }
            catch(RuntimeException e) { operations.failed(id,e.toString());log.error("File operation retained for retry, operationId={}",id,e); }
        }
    }
}
