package dev.fknemi.stmswarm.stm_swarm.demo;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class TaskRunnerTest {

	private final SharedEnvironment environment = new SharedEnvironment(
			Map.of("auth/service.java", "class Auth {}", "demo/main.java", "class Main {}"));

	private final AgentTransactionOrchestrator orchestrator = Mockito.mock(AgentTransactionOrchestrator.class);

	@Test
	void submitsTheSuppliedInstructionOverEverySeededFile(@TempDir Path outputDir) throws Exception {
		Mockito.doReturn(CompletableFuture.completedFuture(new TaskResult.Committed("txn", java.util.Set.of())))
			.when(orchestrator)
			.submit(any());
		TaskRunner runner = new TaskRunner(orchestrator, environment, new CodebaseDump(outputDir.toString(), "memory"),
				"rename validateToken to isValidToken", "Agent-X", "", 30, false, "");

		runner.run();

		ArgumentCaptor<AgentTask> submitted = ArgumentCaptor.forClass(AgentTask.class);
		verify(orchestrator).submit(submitted.capture());
		assertThat(submitted.getValue().agentId()).isEqualTo("Agent-X");
		assertThat(submitted.getValue().instruction()).isEqualTo("rename validateToken to isValidToken");
		assertThat(submitted.getValue().keys()).isEmpty();
		assertThat(outputDir.resolve("auth/service.java")).hasContent("class Auth {}");
	}

	@Test
	void honoursAnExplicitKeyList(@TempDir Path outputDir) throws Exception {
		Mockito.doReturn(CompletableFuture.completedFuture(new TaskResult.Committed("txn", java.util.Set.of())))
			.when(orchestrator)
			.submit(any());
		TaskRunner runner = new TaskRunner(orchestrator, environment, new CodebaseDump(outputDir.toString(), "memory"),
				"touch only main", "Agent-X", "demo/main.java", 30, false, "");

		runner.run();

		ArgumentCaptor<AgentTask> submitted = ArgumentCaptor.forClass(AgentTask.class);
		verify(orchestrator).submit(submitted.capture());
		assertThat(submitted.getValue().keys()).containsExactly("demo/main.java");
	}

	@Test
	void aFailingTaskStillDumpsAndReportsTheCause(@TempDir Path outputDir) {
		CompletableFuture<Object> failed = new CompletableFuture<>();
		failed.completeExceptionally(new IllegalStateException("model not found"));
		Mockito.doReturn(failed).when(orchestrator).submit(any());
		TaskRunner runner = new TaskRunner(orchestrator, environment, new CodebaseDump(outputDir.toString(), "memory"),
				"do something", "Agent-X", "", 30, false, "");

		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("task failed: model not found");

		assertThat(outputDir.resolve("auth/service.java")).hasContent("class Auth {}");
	}

	@Test
	void aProposalCountsAsSuccess(@TempDir Path outputDir) throws Exception {
		Mockito.doReturn(CompletableFuture.completedFuture(new TaskResult.Proposed("txn", java.util.Set.of())))
			.when(orchestrator)
			.submit(any());
		TaskRunner runner = new TaskRunner(orchestrator, environment,
				new CodebaseDump(outputDir.toString(), "memory"), "propose only", "Agent-X", "", 30, false, "");

		runner.run();

		verify(orchestrator).submit(any());
	}

	@Test
	void doesNothingWhenNoInstructionIsSupplied(@TempDir Path outputDir) throws Exception {
		TaskRunner runner = new TaskRunner(orchestrator, environment, new CodebaseDump(outputDir.toString(), "memory"), "",
				"Agent-X", "", 30, true, "");

		runner.run();

		verify(orchestrator, never()).submit(any());
	}

}
