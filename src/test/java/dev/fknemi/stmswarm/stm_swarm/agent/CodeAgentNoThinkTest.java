package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = { "stmswarm.agent.mode=llm", "stmswarm.agent.no-think=true" })
class CodeAgentNoThinkTest {

	@Autowired
	private CodeAgent codeAgent;

	@Autowired
	private CodebaseTools codebaseTools;

	@Autowired
	private ChatStub chatStub;

	@Test
	void appendsTheNoThinkDirectiveToTheInstruction() {
		ChatClient.ChatClientRequestSpec requestSpec = Mockito.mock(ChatClient.ChatClientRequestSpec.class);
		when(chatStub.chatClient.prompt()).thenReturn(requestSpec);
		when(requestSpec.system(anyString())).thenReturn(requestSpec);
		when(requestSpec.user(anyString())).thenReturn(requestSpec);
		when(requestSpec.tools(any(Object[].class))).thenReturn(requestSpec);
		when(requestSpec.call()).thenAnswer(invocation -> {
			codebaseTools.readFile(MockCodebase.AUTH_SERVICE);
			codebaseTools.stageEdit(MockCodebase.AUTH_SERVICE, "staged content");
			ChatClient.CallResponseSpec response = Mockito.mock(ChatClient.CallResponseSpec.class);
			when(response.content()).thenReturn("staged an edit");
			return response;
		});

		codeAgent.run(new AgentTask("Agent-A", "add a guard", Set.of()));

		verify(requestSpec).user(contains("add a guard"));
		verify(requestSpec).user(contains("/no_think"));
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
