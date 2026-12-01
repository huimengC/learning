package com.javaee.aiservice.async;

import com.javaee.aiservice.dto.TextAnalyzeDTO;
import com.javaee.aiservice.service.AIService;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Existing async listener contract, updated for the Python execution boundary. */
class AsyncAIJobListenerTest {
    @Test void staleJavaAgentMessageFailsExplicitlyWithoutForgingAUser() {
        AsyncAIJobListener listener = new AsyncAIJobListener();
        AsyncAIJobService jobs = mock(AsyncAIJobService.class);
        ReflectionTestUtils.setField(listener, "asyncAIJobService", jobs);
        AsyncAIJobMessage message = new AsyncAIJobMessage();
        message.setJobId("stale-job"); message.setType("agent"); message.setUserId("7");
        listener.handleModelJob(message);
        verify(jobs).markFailed("stale-job", "Agent jobs have migrated to Python; resubmit through the gateway");
        verify(jobs, never()).markSuccess(anyString(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
    @Test void ordinaryTextJobsStillExecute() {
        AsyncAIJobListener listener = new AsyncAIJobListener();
        AsyncAIJobService jobs = mock(AsyncAIJobService.class);
        AIService text = mock(AIService.class);
        ReflectionTestUtils.setField(listener, "asyncAIJobService", jobs);
        ReflectionTestUtils.setField(listener, "aiService", text);
        var result = new com.javaee.aiservice.vo.TextAnalyzeVO();
        when(text.analyze(any(TextAnalyzeDTO.class))).thenReturn(result);
        AsyncAIJobMessage message = new AsyncAIJobMessage();
        message.setJobId("text-job"); message.setType("analyze"); message.setPayload(Map.of("content", "hello"));
        listener.handleModelJob(message);
        verify(jobs).markSuccess("text-job", result);
    }
}
