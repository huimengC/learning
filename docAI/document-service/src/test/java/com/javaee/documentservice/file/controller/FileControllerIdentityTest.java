package com.javaee.documentservice.file.controller;

import com.javaee.documentservice.file.service.FileMetadataService;
import com.javaee.documentservice.file.service.FileService;
import com.javaee.documentservice.file.util.RabbitMQUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Reference: yudao-cloud PayWalletRechargeControllerSecurityTest (verified principal)
 * and the project's existing DocumentServiceImplTest (service injection/captured effects).
 */
class FileControllerIdentityTest {
    private final FileService service = mock(FileService.class);
    private final RabbitMQUtil mq = mock(RabbitMQUtil.class);
    private final FileController controller = new FileController();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "fileService", service);
        ReflectionTestUtils.setField(controller, "fileMetadataService", mock(FileMetadataService.class));
        ReflectionTestUtils.setField(controller, "rabbitMQUtil", mq);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(7L, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void uploadLeavesEventPublicationToCommittedStorageWorkflow() {
        MockMultipartFile file = new MockMultipartFile("file", "note.txt", "text/plain", new byte[]{1});
        when(service.upload(file)).thenReturn("file-1");
        controller.upload(file, "999");
        verify(service).upload(file);
        verifyNoInteractions(mq);
    }

    @Test
    void downloadEventUsesVerifiedPrincipal() {
        when(service.download("file-1")).thenReturn(new byte[]{1});
        controller.download("file-1", "999");
        assertEventUser();
    }

    @Test
    void deleteReportsDurableCleanupAndDoesNotPublishASecondEvent() {
        var result=controller.delete("file-1", "999");
        assertThat(result.getStatusCode().value()).isEqualTo(202);
        verify(service).delete("file-1");
        verifyNoInteractions(mq);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void assertEventUser() {
        ArgumentCaptor<Map> event = ArgumentCaptor.forClass(Map.class);
        verify(mq).send(anyString(), anyString(), event.capture());
        assertThat(event.getValue().get("userId")).isEqualTo("7");
    }
}
