package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = "stmswarm.agent.mode=llm")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class CodeAgentTest {

	@Autowired
	private SharedEnvironment environment;

	@Autowired
	private CodeAgent codeAgent;

	@Autowired
	private CodebaseTools codebaseTools;

	@Autowired
	private ChatStub chatStub;

	private ChatClient.ChatClientRequestSpec requestSpec;

	@BeforeEach
	void stubChatClient() {
		requestSpec = Mockito.mock(ChatClient.ChatClientRequestSpec.class);
		when(chatStub.chatClient.prompt()).thenReturn(requestSpec);
		when(requestSpec.system(anyString())).thenReturn(requestSpec);
		when(requestSpec.user(anyString())).thenReturn(requestSpec);
		when(requestSpec.tools(any(Object[].class))).thenReturn(requestSpec);
	}

	@Test
	void agentSendsTheInstructionAndItsToolsToTheModel() {
		stageOnCall("content staged by the model");

		codeAgent.run(new AgentTask("Agent-A", "add null-token error handling", Set.of()));

		verify(requestSpec).user("add null-token error handling");
		verify(requestSpec).system(contains("private snapshot"));
		verify(requestSpec).tools(codebaseTools);
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
	}

	@Test
	void toolCallsMadeDuringReasoningLandOnTheSharedEnvironmentAtCommit() {
		stageOnCall("content produced by the model");

		codeAgent.run(new AgentTask("Agent-A", "add null-token error handling", Set.of()));

		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).isEqualTo("content produced by the model");
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
		assertThat(ShadowContextHolder.get()).isNull();
	}

	@Test
	void aToolFailureAbortsTheTransaction() {
		when(requestSpec.call()).thenAnswer(invocation -> {
			codebaseTools.readFile(MockCodebase.AUTH_SERVICE);
			codebaseTools.stageEdit(MockCodebase.AUTH_SERVICE, "partial edit");
			codebaseTools.readFile("not/in/snapshot.java");
			return Mockito.mock(ChatClient.CallResponseSpec.class);
		});

		assertThatThrownBy(() -> codeAgent.run(new AgentTask("Agent-A", "break the snapshot contract", Set.of())))
			.isInstanceOf(IllegalArgumentException.class);

		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).contains("validateToken");
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isZero();
		assertThat(ShadowContextHolder.get()).isNull();
	}

	@Test
	void asksAgainWhenTheModelStagesNothingAndCommitsTheSecondAnswer() {
		ChatClient.CallResponseSpec noEdit = response("I would add a guard, but did nothing");
		when(requestSpec.call()).thenReturn(noEdit).thenAnswer(invocation -> {
			codebaseTools.readFile(MockCodebase.AUTH_SERVICE);
			codebaseTools.stageEdit(MockCodebase.AUTH_SERVICE, "content from the second answer");
			return response("staged on the second try");
		});

		codeAgent.run(new AgentTask("Agent-A", "add null-token error handling", Set.of()));

		verify(requestSpec, times(2)).call();
		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).isEqualTo("content from the second answer");
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
	}

	@Test
	void failsInsteadOfCommittingWhenBothAnswersStageNothing() {
		ChatClient.CallResponseSpec first = response("nothing staged");
		ChatClient.CallResponseSpec second = response("still nothing staged");
		when(requestSpec.call()).thenReturn(first, second);

		assertThatThrownBy(() -> codeAgent.run(new AgentTask("Agent-A", "add error handling", Set.of())))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("without staging an edit");

		verify(requestSpec, times(2)).call();
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isZero();
		assertThat(ShadowContextHolder.get()).isNull();
	}

	@Test
	void aMalformedToolCallIsRetriedOnce() {
		when(requestSpec.call()).thenThrow(new org.springframework.ai.retry.NonTransientAiException(
				"HTTP 400 - {\"error\":{\"message\":\"tool call validation failed\"}}"))
			.thenAnswer(invocation -> {
				codebaseTools.readFile(MockCodebase.AUTH_SERVICE);
				codebaseTools.stageEdit(MockCodebase.AUTH_SERVICE, "content after the retry");
				return response("staged after the retry");
			});

		codeAgent.run(new AgentTask("Agent-A", "add a guard", Set.of()));

		verify(requestSpec, times(2)).call();
		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).isEqualTo("content after the retry");
	}

	@Test
	void aSuccessfulRunNeverIssuesTheRetryPrompt() {
		stageOnCall("content staged by the model");

		codeAgent.run(new AgentTask("Agent-A", "single answer", Set.of()));

		verify(requestSpec, times(1)).call();
		verify(requestSpec, never()).user(contains("You did not call stageEdit"));
	}

	private void stageOnCall(String content) {
		when(requestSpec.call()).thenAnswer(invocation -> {
			codebaseTools.readFile(MockCodebase.AUTH_SERVICE);
			codebaseTools.stageEdit(MockCodebase.AUTH_SERVICE, content);
			return response("staged an edit");
		});
	}

	private ChatClient.CallResponseSpec response(String content) {
		ChatClient.CallResponseSpec responseSpec = Mockito.mock(ChatClient.CallResponseSpec.class);
		when(responseSpec.content()).thenReturn(content);
		return responseSpec;
	}

	@TestConfiguration
	static class MockChatConfiguration {

		@Bean
		ChatStub chatStub() {
			return new ChatStub();
		}

		@Bean
		ChatClient.Builder chatClientBuilder(ChatStub chatStub) {
			return chatStub.builder;
		}

	}

	static class ChatStub {

		final ChatClient chatClient = Mockito.mock(ChatClient.class);

		final ChatClient.Builder builder = Mockito.mock(ChatClient.Builder.class);

		ChatStub() {
			when(builder.build()).thenReturn(chatClient);
		}

	}

}
