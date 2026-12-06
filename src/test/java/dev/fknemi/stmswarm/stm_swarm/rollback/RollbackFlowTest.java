package dev.fknemi.stmswarm.stm_swarm.rollback;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.CommitResult;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class RollbackFlowTest {

	private static final String AUTH = MockCodebase.AUTH_SERVICE;

	@Autowired
	private SharedEnvironment environment;

	@Autowired
	private RollbackInjectorService rollbackInjector;

	@Autowired
	private AgentTransactionOrchestrator orchestrator;

	@Test
	void conflictRebuildsThePromptWithADiffAndCommitsOnRetry() {
		ShadowContext aborted = environment.snapshot(Set.of(AUTH));
		ShadowContext competitor = environment.snapshot(Set.of(AUTH));
		competitor.stageWrite(AUTH, "content committed by the other agent");
		assertThat(environment.commitIfClean(competitor)).isInstanceOf(CommitResult.Success.class);

		rollbackInjector.onConflict(new CommitResult.Conflict(AUTH, 0L, 1L), aborted,
				new AgentTask("Agent-B", "add locale-aware validation", Set.of(AUTH)));

		assertThat(environment.getVersion(AUTH)).isEqualTo(2L);
		assertThat(environment.getValue(AUTH)).contains("add locale-aware validation")
			.contains("While you were reasoning, another agent modified " + AUTH)
			.contains("- \tpublic boolean validateToken(String token) {")
			.contains("+ content committed by the other agent")
			.contains("Re-read the file and recalculate your approach");
		assertThat(ShadowContextHolder.get()).isNull();
	}

	@Test
	void everyConflictingAgentEventuallyCommitsAfterRePlanning() throws Exception {
		List<AgentTask> tasks = List.of(new AgentTask("Agent-A", "add null-token error handling", Set.of(AUTH)),
				new AgentTask("Agent-B", "add locale-aware token validation", Set.of(AUTH)),
				new AgentTask("Agent-C", "extract a helper for token parsing", Set.of(AUTH)));

		List<Future<TaskResult>> futures = tasks.stream().map(orchestrator::submit).toList();
		for (Future<TaskResult> future : futures) {
			future.get(60, TimeUnit.SECONDS);
		}

		assertThat(environment.getVersion(AUTH)).isEqualTo(3L);
		assertThat(environment.getValue(AUTH)).contains("Agent-A", "Agent-B", "Agent-C");
		assertThat(ShadowContextHolder.get()).isNull();
	}

}
