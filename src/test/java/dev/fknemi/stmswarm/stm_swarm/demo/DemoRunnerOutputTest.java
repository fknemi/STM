package dev.fknemi.stmswarm.stm_swarm.demo;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;

class DemoRunnerOutputTest {

	private static final String AUTH = MockCodebase.AUTH_SERVICE;

	@Test
	void theCommittedCodebaseIsWrittenToTheOutputDirectory(@TempDir Path outputDir) throws Exception {
		SharedEnvironment environment = new SharedEnvironment(
				Map.of(AUTH, "class Auth { /* committed */ }", MockCodebase.ORDER_SERVICE, "class OrderService {}"));
		DemoRunner runner = runner(environment, outputDir, CompletableFuture.completedFuture(null));

		runner.run();

		assertThat(outputDir.resolve(AUTH)).hasContent("class Auth { /* committed */ }");
		assertThat(outputDir.resolve(MockCodebase.ORDER_SERVICE)).hasContent("class OrderService {}");
	}

	@Test
	void theDumpHappensEvenWhenAnAgentFails(@TempDir Path outputDir) {
		SharedEnvironment environment = new SharedEnvironment(Map.of(AUTH, "class Auth {}"));
		CompletableFuture<Object> failed = new CompletableFuture<>();
		failed.completeExceptionally(new IllegalStateException("model unavailable"));
		DemoRunner runner = runner(environment, outputDir, failed);

		assertThatThrownBy(runner::run).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("agent task(s) failed");

		assertThat(outputDir.resolve(AUTH)).hasContent("class Auth {}");
	}

	@Test
	void keysThatEscapeTheOutputDirectoryAreSkipped(@TempDir Path outputDir) throws Exception {
		SharedEnvironment environment = new SharedEnvironment(
				Map.of("../../escape.java", "should not be written", AUTH, "class Auth {}"));
		DemoRunner runner = runner(environment, outputDir, CompletableFuture.completedFuture(null));

		runner.run();

		Path escaped = outputDir.resolve("../../escape.java").normalize();
		assertThat(outputDir.resolve(AUTH)).exists();
		assertThat(escaped).doesNotExist();
	}

	private DemoRunner runner(SharedEnvironment environment, Path outputDir, CompletableFuture<Object> outcome) {
		AgentTransactionOrchestrator orchestrator = Mockito.mock(AgentTransactionOrchestrator.class);
		Mockito.doReturn(outcome).when(orchestrator).submit(any());
		return new DemoRunner(orchestrator, environment, 0, 30, 1, new CodebaseDump(outputDir.toString(), "memory"));
	}

}
