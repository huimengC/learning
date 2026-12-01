package com.javaee.aiservice.service;

import com.javaee.aiservice.agent.PromptEngineeringService;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.assertj.core.api.Assertions.*;

/** Characterization of existing text prompts while replacing the template library with Hutool StrFormatter. */
class PromptCompatibilityTest {
    private final PromptEngineeringService service=new PromptEngineeringService();
    @Test void summarizeKeepsContentAndLength() {
        assertThat(service.createSummarizePrompt("verified content",42)).contains("verified content","42");
    }
    @Test void keywordsKeepContentAndCount() {
        assertThat(service.createKeywordExtractPrompt("content",5)).contains("content","5");
    }
    @Test void customPromptKeepsNamedParameters() {
        assertThat(service.createCustomPrompt("Hello {name}",Map.of("name","Alice"))).isEqualTo("Hello Alice");
    }
}
