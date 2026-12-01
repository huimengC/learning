package com.javaee.documentservice.controller;

import com.javaee.documentservice.dto.AnnotationCreateDTO;
import com.javaee.documentservice.entity.Document;
import com.javaee.documentservice.mapper.DocumentMapper;
import com.javaee.documentservice.security.RequestUserContext;
import com.javaee.documentservice.service.AnnotationService;
import com.javaee.documentservice.service.DocumentAccessService;
import com.javaee.documentservice.vo.AnnotationVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;

/** yudao PMS document-comment user propagation and existing DocumentAccessService authorization boundary. */
@ExtendWith(MockitoExtension.class)
class AnnotationAuthorizationTest {
    @Mock AnnotationService annotations;
    @Mock RequestUserContext user;
    @Mock DocumentMapper documents;
    @Mock DocumentAccessService permissions;
    @InjectMocks AnnotationController controller;
    private Document document;
    @BeforeEach void fixture() {
        document=new Document(); document.setId("doc-1");
        lenient().when(user.getRequiredUserId()).thenReturn(7L);
        lenient().when(documents.selectById("doc-1")).thenReturn(document);
    }
    @Test void createUsesVerifiedActorAndPathDocument() {
        AnnotationCreateDTO dto=new AnnotationCreateDTO();dto.setDocumentId("forged");
        controller.createAnnotation("doc-1",dto);
        verify(annotations).createAnnotation(dto,7L);
        assertThat(dto.getDocumentId()).isEqualTo("doc-1");
    }
    @Test void inaccessibleDocumentStopsListBeforeQuery() {
        doThrow(new SecurityException("denied")).when(permissions).assertCanRead(document,7L);
        assertThatThrownBy(()->controller.getAnnotations("doc-1")).isInstanceOf(SecurityException.class);
        verifyNoInteractions(annotations);
    }
    @Test void annotationFromDifferentDocumentCannotBeReadThroughThisPath() {
        AnnotationVO vo=new AnnotationVO();vo.setDocumentId("doc-other");
        when(annotations.getAnnotationById("a-1")).thenReturn(vo);
        assertThatThrownBy(()->controller.getAnnotation("doc-1","a-1")).isInstanceOf(RuntimeException.class);
    }
    @Test void editingChecksDocumentAndActualAnnotationActor() {
        AnnotationVO vo=new AnnotationVO();vo.setDocumentId("doc-1");
        when(annotations.getAnnotationById("a-1")).thenReturn(vo);
        AnnotationCreateDTO dto=new AnnotationCreateDTO();
        controller.updateAnnotation("doc-1","a-1",dto);
        verify(permissions).assertCanWrite(document,7L);
        verify(annotations).updateAnnotation("a-1",dto,7L);
    }
}
