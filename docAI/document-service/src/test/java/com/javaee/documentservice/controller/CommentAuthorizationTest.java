package com.javaee.documentservice.controller;

import com.javaee.common.exception.BusinessException;
import com.javaee.documentservice.dto.CommentCreateDTO;
import com.javaee.documentservice.entity.Document;
import com.javaee.documentservice.mapper.DocumentAccessMapper;
import com.javaee.documentservice.mapper.DocumentMapper;
import com.javaee.documentservice.security.RequestUserContext;
import com.javaee.documentservice.service.CommentService;
import com.javaee.documentservice.service.DocumentAccessService;
import com.javaee.documentservice.vo.CommentVO;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** yudao PMS comment actor/parent resource tests; actual local security principal. */
@ExtendWith(MockitoExtension.class)
class CommentAuthorizationTest {
    @Mock CommentService comments;
    @Mock DocumentMapper documents;
    @Mock DocumentAccessMapper access;
    @Spy RequestUserContext user=new RequestUserContext();
    @Spy DocumentAccessService permissions=new DocumentAccessService();
    @InjectMocks CommentController controller;
    private Document document;
    @BeforeEach void fixture() {
        ReflectionTestUtils.setField(permissions,"documentAccessMapper",access);
        document=new Document();document.setId("doc-7");document.setUserId(7L);
        lenient().when(documents.selectById("doc-7")).thenReturn(document);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(7L,null,List.of()));
    }
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void createUsesAuthenticatedActorAndPathDocument() {
        var dto=new CommentCreateDTO();dto.setDocumentId("forged");dto.setContent("review");
        controller.createComment("doc-7",dto);
        verify(comments).createComment(dto,7L);
        assertThat(dto.getDocumentId()).isEqualTo("doc-7");
    }
    @Test void inaccessibleDocumentCannotListComments() {
        document.setUserId(8L);
        assertThatThrownBy(()->controller.getComments("doc-7")).isInstanceOf(BusinessException.class);
        verifyNoInteractions(comments);
    }
    @Test void anonymousCallCannotCreateACommentAsAnotherUser() {
        SecurityContextHolder.clearContext();
        assertThatThrownBy(()->controller.createComment("doc-7",new CommentCreateDTO())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(comments);
    }
    @ParameterizedTest @ValueSource(strings={"get","delete","replies"})
    void commentFromAnotherDocumentCannotBeAddressedThroughThisDocument(String operation) {
        var comment=new CommentVO();comment.setId("comment-8");comment.setDocumentId("doc-8");
        lenient().when(comments.getCommentById("comment-8")).thenReturn(comment);
        assertThatThrownBy(()->{
            switch(operation){
                case "get" -> controller.getComment("doc-7","comment-8");
                case "delete" -> controller.deleteComment("doc-7","comment-8");
                default -> controller.getReplies("doc-7","comment-8");
            }
        }).isInstanceOf(BusinessException.class);
        verify(comments,never()).deleteComment(anyString(),anyLong());
        verify(comments,never()).getReplies(anyString());
    }
    @Test void validDeletionUsesAuthenticatedActor() {
        var comment=new CommentVO();comment.setDocumentId("doc-7");
        lenient().when(comments.getCommentById("comment-7")).thenReturn(comment);
        controller.deleteComment("doc-7","comment-7");
        verify(comments).deleteComment("comment-7",7L);
    }
}
