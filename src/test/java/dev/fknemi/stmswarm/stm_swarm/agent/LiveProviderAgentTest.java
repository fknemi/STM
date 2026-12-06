package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("live")
@EnabledIfEnvironmentVariable(named = "OPENAI_API_KEY", matches = ".+")
@SpringBootTest(properties = { "stmswarm.agent.mode=llm", "spring.ai.model.chat=openai",
		"stmswarm.demo.enabled=false", "stmswarm.transaction.timeout-seconds=900" })
class LiveProviderAgentTest {

	@DynamicPropertySource
	static void providerCredentials(DynamicPropertyRegistry registry) {
		registry.add("spring.ai.openai.api-key", () -> System.getenv().getOrDefault("OPENAI_API_KEY", "ollama"));
		registry.add("spring.ai.openai.base-url",
				() -> System.getenv().getOrDefault("OPENAI_BASE_URL", "http://localhost:11434"));
		registry.add("spring.ai.openai.chat.options.model",
				() -> System.getenv().getOrDefault("OPENAI_MODEL", "qwen3:8b"));
	}

	@Autowired
	private AgentTransactionOrchestrator orchestrator;

	@Autowired
	private SharedEnvironment environment;

	@Test
	void realModelStagesAnEditThroughTheShadowAndCommits() throws Exception {
		String agentId = "live-" + UUID.randomUUID();

		orchestrator
			.submit(new AgentTask(agentId,
					"Read auth/service.java and add a null-token guard to validateToken using stageEdit.",
					Set.of(MockCodebase.AUTH_SERVICE)))
			.get(900, TimeUnit.SECONDS);

		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).contains("validateToken");
	}

}
