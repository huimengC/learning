package com.javaee.aiservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import static org.assertj.core.api.Assertions.assertThat;

/** Dify service-boundary migration; checks actual Spring component registration. */
class LegacyAgentRetirementTest {
    @Test void retiredExecutionKnowledgeAndGlobalWebsocketAreNotSpringComponents() {
        var scanner = new ClassPathScanningCandidateComponentProvider(true);
        var names = scanner.findCandidateComponents("com.javaee.aiservice").stream()
                .map(bean -> bean.getBeanClassName()).toList();
        assertThat(names).noneMatch(name -> name.contains(".agent.execution.") || name.contains(".rag.")
                || name.contains(".conversation.") || name.endsWith("KnowledgeIndexAgent")
                || name.endsWith("AgentController") || name.endsWith("RagController")
                || name.endsWith("AgentWebSocketConfig") || name.endsWith("SegmentConfig"));
        assertThat(names).contains("com.javaee.aiservice.agent.ChatService");
    }
}
