package dev.fknemi.stmswarm.stm_swarm.orchestrator;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.Agent;
import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.demo.DemoRunner;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

class OrchestratorFailureTest {

	private final Agent agent = Mockito.mock(Agent.class);

	private final AgentTransactionOrchestrator orchestrator = new AgentTransactionOrchestrator(agent, 30, 1);

	@AfterEach
	void stopOrchestrator() {
		orchestrator.shutdown();
	}

	@Test
	void aFailingAgentCompletesItsFutureExceptionally() throws Exception {
		doThrow(new IllegalStateException("model 'qwen2.5:14b' not found")).when(agent).run(any());

		Future<?> future = orchestrator.submit(new AgentTask("Agent-A", "do work", Set.of()));

		assertThatThrownBy(() -> future.get(10, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
			.hasMessageContaining("not found");
	}

	@Test
	void theDemoFailsOnceWithACountableSummaryInsteadOfPerTaskStackTraces() throws Exception {
		doThrow(new IllegalStateException("model 'qwen2.5:14b' not found")).when(agent).run(any());
		SharedEnvironment environment = new SharedEnvironment(Map.of(MockCodebase.AUTH_SERVICE, "class Auth {}"));
		DemoRunner runner = new DemoRunner(orchestrator, environment, 0, 30, 3, new CodebaseDump("target/test-demo", "memory"));

		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("3 of 3 agent task(s) failed")
			.hasMessageContaining("check the model name, base URL and API key");
	}

}
