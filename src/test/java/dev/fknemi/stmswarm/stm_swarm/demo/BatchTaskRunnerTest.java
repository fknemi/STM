package dev.fknemi.stmswarm.stm_swarm.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.ops.RunReport;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class BatchTaskRunnerTest {

	private final SharedEnvironment environment = new SharedEnvironment(Map.of("src/A.java", "class A {}"));

	private final AgentTransactionOrchestrator orchestrator = Mockito.mock(AgentTransactionOrchestrator.class);

	@Test
	void runsEveryTaskAndWritesTheReport(@TempDir Path dir) throws Exception {
		Path tasks = dir.resolve("tasks.json");
		Files.writeString(tasks, """
				[
				  {"agentId": "Agent-A", "instruction": "one", "keys": ["src/A.java"]},
				  {"agentId": "Agent-B", "instruction": "two", "keys": ["src/A.java"]}
				]
				""");
		when(orchestrator.submit(any()))
			.thenReturn(CompletableFuture.completedFuture(new TaskResult.Committed("txn", Set.of("src/A.java"))));
		RunReport report = new RunReport(dir.resolve("report.json").toString());
		BatchTaskRunner runner = new BatchTaskRunner(orchestrator, environment,
				new CodebaseDump(dir.resolve("dump").toString(), "memory"), report, tasks.toString(), 2, 30, false);

		runner.run();

		assertThat(report.file()).content()
			.contains("\"agentId\" : \"Agent-A\"")
			.contains("\"agentId\" : \"Agent-B\"")
			.contains("\"outcome\" : \"Committed\"");
		Mockito.verify(orchestrator, Mockito.times(2)).submit(any());
	}

	@Test
	void aTaskThatDoesNotCommitFailsTheRun(@TempDir Path dir) throws Exception {
		Path tasks = dir.resolve("tasks.json");
		Files.writeString(tasks, "[{\"agentId\": \"Agent-A\", \"instruction\": \"one\"}]");
		when(orchestrator.submit(any()))
			.thenReturn(CompletableFuture.completedFuture(new TaskResult.Abandoned(3, "conflict")));
		RunReport report = new RunReport(dir.resolve("report.json").toString());
		BatchTaskRunner runner = new BatchTaskRunner(orchestrator, environment,
				new CodebaseDump(dir.resolve("dump").toString(), "memory"), report, tasks.toString(), 1, 30, false);

		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("did not commit");

		assertThat(report.file()).content().contains("\"outcome\" : \"Abandoned\"");
	}

	@Test
	void aTaskThatThrowsIsReportedAsFailed(@TempDir Path dir) throws Exception {
		Path tasks = dir.resolve("tasks.json");
		Files.writeString(tasks, "[{\"agentId\": \"Agent-A\", \"instruction\": \"one\"}]");
		CompletableFuture<TaskResult> failed = new CompletableFuture<>();
		failed.completeExceptionally(new IllegalStateException("provider rejected the tool call"));
		Mockito.doReturn(failed).when(orchestrator).submit(any());
		RunReport report = new RunReport(dir.resolve("report.json").toString());
		BatchTaskRunner runner = new BatchTaskRunner(orchestrator, environment,
				new CodebaseDump(dir.resolve("dump").toString(), "memory"), report, tasks.toString(), 1, 30, false);

		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("did not commit");

		assertThat(report.file()).content().contains("\"outcome\" : \"Failed\"");
	}

	@Test
	void doesNothingWithoutATaskFile(@TempDir Path dir) throws Exception {
		BatchTaskRunner runner = new BatchTaskRunner(orchestrator, environment,
				new CodebaseDump(dir.resolve("dump").toString(), "memory"),
				new RunReport(dir.resolve("report.json").toString()), "", 1, 30, false);

		runner.run();

		Mockito.verifyNoInteractions(orchestrator);
	}

}
