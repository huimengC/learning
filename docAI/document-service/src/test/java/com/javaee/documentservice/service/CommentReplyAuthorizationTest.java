package com.javaee.documentservice.service;

import com.javaee.common.exception.BusinessException;
import com.javaee.documentservice.dto.CommentCreateDTO;
import com.javaee.documentservice.entity.Document;
import com.javaee.documentservice.entity.DocumentComment;
import com.javaee.documentservice.mapper.DocumentCommentMapper;
import com.javaee.documentservice.mapper.DocumentMapper;
import com.javaee.documentservice.service.impl.CommentServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** yudao PMS PmsKnowledgeDocumentCommentServiceImplTest#testCreateComment_replyDifferentDocument. */
@ExtendWith(MockitoExtension.class)
class CommentReplyAuthorizationTest {
    @Mock DocumentMapper documentMapper;
    @Mock DocumentCommentMapper commentMapper;
    @Mock DocumentAccessService documentAccessService;
    @InjectMocks CommentServiceImpl service;
    @Test void replyCannotAttachToACommentFromAnotherDocument() {
        var document=new Document();document.setId("doc-7");
        when(documentMapper.selectById("doc-7")).thenReturn(document);
        var parent=new DocumentComment();parent.setDocumentId("doc-8");parent.setStatus("active");
        when(commentMapper.selectById("parent")).thenReturn(parent);
        var dto=new CommentCreateDTO();dto.setDocumentId("doc-7");dto.setParentId("parent");dto.setContent("reply");
        assertThatThrownBy(()->service.createComment(dto,7L)).isInstanceOf(BusinessException.class);
        verify(commentMapper,never()).insert(any(DocumentComment.class));
    }
    @Test void writePermissionIsRequiredBeforeInsertingComment() {
        var document=new Document();document.setId("doc-7");
        when(documentMapper.selectById("doc-7")).thenReturn(document);
        doThrow(new BusinessException("denied")).when(documentAccessService).assertCanWrite(document,7L);
        var dto=new CommentCreateDTO();dto.setDocumentId("doc-7");dto.setContent("comment");
        assertThatThrownBy(()->service.createComment(dto,7L)).isInstanceOf(BusinessException.class);
        verify(commentMapper,never()).insert(any(DocumentComment.class));
    }
}
