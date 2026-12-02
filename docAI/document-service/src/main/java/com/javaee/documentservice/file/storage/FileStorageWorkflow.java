package com.javaee.documentservice.file.storage;

import com.javaee.documentservice.file.config.FileStorageConfig;
import com.javaee.documentservice.file.entity.FileMetadata;
import com.javaee.documentservice.file.service.FileMetadataService;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** transaction-outbox transaction/lock pattern plus durable pre-write compensation intent. */
@Service
public class FileStorageWorkflow {
    @FunctionalInterface
    public interface StorageAction {
        void execute() throws Exception;
    }

    private final FileStorageOperationStore operations;
    private final FileMetadataService metadata;
    private final FileStorageConfig config;
    private final TransactionTemplate transactions;

    public FileStorageWorkflow(
            FileStorageOperationStore operations,
            FileMetadataService metadata,
            FileStorageConfig config,
            PlatformTransactionManager manager) {
        this.operations = operations;
        this.metadata = metadata;
        this.config = config;
        this.transactions = new TransactionTemplate(manager);
    }

    /** 写入对象前留下独立意图，写成功后在业务事务内保存元数据并提交事件。 */
    public void create(FileMetadata file, StorageAction write) {
        String id = operations.begin(file, config.getLocalPath());
        transactions.executeWithoutResult(
                status -> {
                    var rows = operations.lock(id);
                    if (rows.isEmpty() || !rows.getFirst().state().equals("PREPARED"))
                        throw new IllegalStateException("文件存储操作不再可执行");
                    try {
                        write.execute();
                    } catch (RuntimeException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new IllegalStateException("对象存储写入失败", e);
                    }
                    metadata.saveMetadata(file);
                    operations.committed(id);
                });
    }

    /** 只提交删除意图；物理清理和事件确认由持久调度器完成。 */
    public void delete(FileMetadata file) {
        transactions.executeWithoutResult(
                status -> operations.queueDelete(file, config.getLocalPath()));
    }
}
