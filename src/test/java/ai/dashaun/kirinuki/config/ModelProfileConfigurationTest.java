package ai.dashaun.kirinuki.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ModelProfileConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer());

    @Test
    void deepseekIsTheDefaultModelProvider() {
        contextRunner.withPropertyValues("DEEPSEEK_API_KEY=test-deepseek-key")
                .run(context -> {
                    var environment = context.getEnvironment();
                    assertThat(environment.getActiveProfiles()).isEmpty();
                    assertThat(environment.getDefaultProfiles()).containsExactly("deepseek");
                    assertThat(environment.getProperty("spring.ai.openai.base-url"))
                            .isEqualTo("https://api.deepseek.com");
                    assertThat(environment.getProperty("spring.ai.openai.api-key"))
                            .isEqualTo("test-deepseek-key");
                    assertThat(environment.getProperty("spring.ai.openai.chat.model")).isEqualTo("deepseek-flash");
                    assertThat(environment.getProperty("kirinuki.pipeline.edit.plan-model")).isEqualTo("deepseek-flash");
                });
    }

    @Test
    void sekishoProfileUsesOnlySekishoModelConfiguration() {
        contextRunner.withPropertyValues("spring.profiles.active=sekisho", "SEKISHO_API_KEY=test-sekisho-key")
                .run(context -> {
                    var environment = context.getEnvironment();
                    assertThat(environment.getActiveProfiles()).containsExactly("sekisho");
                    assertThat(environment.getProperty("spring.ai.openai.base-url"))
                            .isEqualTo("https://sekisho.dashaun.ai/v1");
                    assertThat(environment.getProperty("spring.ai.openai.api-key")).isEqualTo("test-sekisho-key");
                    assertThat(environment.getProperty("spring.ai.openai.chat.model"))
                            .isEqualTo("deepseek-ai/DeepSeek-V4-Flash-Vision-Exp");
                    assertThat(environment.getProperty("kirinuki.pipeline.edit.plan-model"))
                            .isEqualTo("deepseek-ai/DeepSeek-V4-Flash-Vision-Exp");
                    assertThat(environment.getProperty("sekisho.client.token-uri"))
                            .isEqualTo("https://inkan.dashaun.ai/oauth2/token");
                });
    }
}
