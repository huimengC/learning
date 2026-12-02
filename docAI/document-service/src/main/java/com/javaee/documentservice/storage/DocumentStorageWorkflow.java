package com.javaee.documentservice.storage;

import io.minio.MinioClient;
import io.minio.RemoveObjectArgs;

import lombok.extern.slf4j.Slf4j;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/**
 * transaction-outbox processNowInternal: durable intent, row lock, execute, retire or compensate.
 */
@Slf4j
@Service
public class DocumentStorageWorkflow {
    @FunctionalInterface
    public interface Write {
        void execute(String objectKey) throws Exception;
    }

    private final DocumentStorageOperations operations;
    private final MinioClient minio;
    private final TransactionTemplate transactions;

    public DocumentStorageWorkflow(
            DocumentStorageOperations operations,
            MinioClient minio,
            PlatformTransactionManager manager) {
        this.operations = operations;
        this.minio = minio;
        transactions = new TransactionTemplate(manager);
    }

    public String objectName(String documentId, String bucket) {
        return operations.objectName(documentId, bucket, false);
    }

    /** 先持久化写意图，再写不可变对象并切换数据库引用；旧对象由调度器清理。 */
    public void write(String documentId, String bucket, Write write) {
        String key = "document-content/" + documentId + "/" + UUID.randomUUID() + ".txt";
        String id = operations.begin(documentId, bucket, key);
        transactions.executeWithoutResult(
                status -> {
                    var rows = operations.lock(id);
                    if (rows.isEmpty()) throw new IllegalStateException("文档存储操作不再可执行");
                    String previous = operations.objectName(documentId, bucket, true);
                    try {
                        write.execute(key);
                    } catch (RuntimeException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new IllegalStateException("文档内容保存失败", e);
                    }
                    operations.committed(rows.getFirst(), previous);
                });
    }

    public void delete(String documentId, String bucket) {
        transactions.executeWithoutResult(
                status ->
                        operations.delete(
                                documentId,
                                bucket,
                                operations.objectName(documentId, bucket, true)));
    }

    /** COMMITTED 清理旧 key；超时 PREPARED 只补偿未提交的新 key，绝不删当前正文。 */
    public boolean dispatch(String id) {
        return Boolean.TRUE.equals(
                transactions.execute(
                        status -> {
                            var rows = operations.lock(id);
                            if (rows.isEmpty()) return false;
                            var operation = rows.getFirst();
                            String key =
                                    operation.state().equals("COMMITTED")
                                            ? operation.previousKey()
                                            : operation.key();
                            try {
                                minio.removeObject(
                                        RemoveObjectArgs.builder()
                                                .bucket(operation.bucket())
                                                .object(key)
                                                .build());
                            } catch (RuntimeException e) {
                                throw e;
                            } catch (Exception e) {
                                throw new IllegalStateException("文档对象清理失败", e);
                            }
                            operations.finish(
                                    id,
                                    operation.kind().equals("WRITE")
                                                    && operation.state().equals("PREPARED")
                                            ? "COMPENSATED"
                                            : "DELIVERED");
                            return true;
                        }));
    }

    @Scheduled(fixedDelayString = "${document.storage.operations.poll-ms:1000}")
    public void dispatchPending() {
        for (String id : operations.pending()) {
            try {
                dispatch(id);
            } catch (RuntimeException e) {
                operations.failed(id, e);
                log.error("Document storage operation retained, operationId={}", id, e);
            }
        }
    }
}
