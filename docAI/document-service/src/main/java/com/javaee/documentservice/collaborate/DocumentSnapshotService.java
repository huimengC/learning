package com.javaee.documentservice.collaborate;

import com.javaee.common.utils.UserBucketUtils;
import com.javaee.documentservice.entity.Document;
import com.javaee.documentservice.mapper.DocumentMapper;
import com.javaee.documentservice.service.DocumentContentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class DocumentSnapshotService {

    private static final Logger log = LoggerFactory.getLogger(DocumentSnapshotService.class);

    // 达到此操作数才写快照，避免每次键入都触发对象存储写入。
    private static final int SNAPSHOT_INTERVAL_OPS = 50;

    @Autowired
    private DocumentContentService documentContentService;

    @Autowired
    private DocumentMapper documentMapper;

    @Autowired
    private EditOperationHandler editOperationHandler;

    @Async
    public void tryCreateSnapshot(String documentId, String currentContent) {
        List<EditOperation> recentOps = editOperationHandler.getRecentOperations(documentId);
        if (recentOps.size() >= SNAPSHOT_INTERVAL_OPS) {
            createSnapshot(documentId, currentContent);
        }
    }

    /** 复用统一正文存储工作流；失败向调用者传播，不能把存储故障当成成功快照。 */
    public void createSnapshot(String documentId, String content) {
        documentContentService.updateContent(documentId, bucketNameFor(documentId), content);
        log.info("文档快照已创建: documentId={}, contentLength={}", documentId, content.length());
    }

    public String rebuildContent(String documentId) {
        String snapshotContent = documentContentService.getContent(documentId, bucketNameFor(documentId));

        List<EditOperation> operations = editOperationHandler.getRecentOperations(documentId);
        StringBuilder content = new StringBuilder(snapshotContent);

        for (EditOperation op : operations) {
            applyOperation(content, op);
        }

        return content.toString();
    }

    private String bucketNameFor(String documentId) {
        Document document = documentMapper.selectById(documentId);
        if (document == null) {
            throw new IllegalArgumentException("文档不存在: " + documentId);
        }
        if (document.getBucketName() != null && !document.getBucketName().isBlank()) {
            return document.getBucketName();
        }
        return UserBucketUtils.bucketNameForUser(document.getUserId());
    }

    private void applyOperation(StringBuilder content, EditOperation op) {
        if (op.getType() == EditOperation.OpType.INSERT) {
            if (op.getFrom() >= 0 && op.getFrom() <= content.length()) {
                content.insert(op.getFrom(), op.getText());
            }
        } else if (op.getType() == EditOperation.OpType.DELETE) {
            if (op.getFrom() >= 0 && op.getTo() <= content.length() && op.getFrom() < op.getTo()) {
                content.delete(op.getFrom(), op.getTo());
            }
        }
    }
}
