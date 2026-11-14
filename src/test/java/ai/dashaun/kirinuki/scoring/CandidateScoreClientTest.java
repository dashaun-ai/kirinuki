package ai.dashaun.kirinuki.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import ai.dashaun.kirinuki.candidate.Candidate;
import ai.dashaun.kirinuki.config.KirinukiPipelineProperties;

class CandidateScoreClientTest {

    @Test
    void should_include_candidate_features_in_the_user_prompt() {
        ChatClient chatClient = mock(ChatClient.class);
        ChatClient.Builder builder = mock(ChatClient.Builder.class);
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec response = mock(ChatClient.CallResponseSpec.class);
        when(builder.defaultSystem(anyString())).thenReturn(builder);
        when(builder.defaultOptions(any(ChatOptions.Builder.class))).thenReturn(builder);
        when(builder.defaultAdvisors(any(Advisor[].class))).thenReturn(builder);
        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(response);
        CandidateScore expected = new CandidateScore(7, 8, 6, 7, List.of("Shorts"), "reason");
        when(response.entity(CandidateScore.class)).thenReturn(expected);
        CandidateScoreClient client = new CandidateScoreClient(builder, properties());
        Candidate candidate = new Candidate(1, 10.0, 20.0, 0, 10, "A useful explanation");
        CandidateFeatures features = new CandidateFeatures(2, 0.35, true, 4, 0.15, 2);

        CandidateScore result = client.score(candidate, features, "Spring Boot tips");

        assertThat(result).isEqualTo(expected);
        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(request).user(user.capture());
        assertThat(user.getValue()).contains(
                "Video title: Spring Boot tips",
                "A useful explanation",
                "\"faceCount\": 2",
                "\"motion\": 0.35",
                "\"codeOnScreen\": true",
                "\"sceneChanges\": 4",
                "\"silenceRatio\": 0.15",
                "\"speakerCount\": 2");
    }

    private KirinukiPipelineProperties properties() {
        return new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("kirinuki.pipeline", KirinukiPipelineProperties.class);
    }
}
