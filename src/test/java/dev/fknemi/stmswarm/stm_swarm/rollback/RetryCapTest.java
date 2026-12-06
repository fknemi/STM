package dev.fknemi.stmswarm.stm_swarm.rollback;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionAuditLog;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionMetrics;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionOutcome;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.CommitResult;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.verify.VerificationGate;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RetryCapTest {

	private static final String AUTH = MockCodebase.AUTH_SERVICE;

	private final SharedEnvironment environment = new SharedEnvironment(Map.of(AUTH, "live content"));

	private final AgentTransactionOrchestrator orchestrator = Mockito.mock(AgentTransactionOrchestrator.class);

	private final TransactionMetrics metrics = Mockito.mock(TransactionMetrics.class);

	private final TransactionAuditLog auditLog = Mockito.mock(TransactionAuditLog.class);

	private final VerificationGate verificationGate = Mockito.mock(VerificationGate.class);

	private final RollbackInjectorService service = new RollbackInjectorService(environment, orchestrator, metrics,
			auditLog, verificationGate, 2, 10);

	@Test
	void abandonsTheAgentOnceAttemptsAreExhausted() {
		ShadowContext aborted = environment.snapshot(Set.of(AUTH));

		TaskResult result = service.onConflict(new CommitResult.Conflict(AUTH, 0L, 1L), aborted,
				new AgentTask("Agent-X", "keep touching the same file", Set.of(AUTH), 2));

		assertThat(result).isInstanceOf(TaskResult.Abandoned.class);
		verifyNoInteractions(orchestrator);
		verify(metrics).countOutcome(TransactionOutcome.ABANDONED);
		ArgumentCaptor<dev.fknemi.stmswarm.stm_swarm.ops.AuditEntry> entry = ArgumentCaptor
			.forClass(dev.fknemi.stmswarm.stm_swarm.ops.AuditEntry.class);
		verify(auditLog).record(entry.capture());
		assertThat(entry.getValue().outcome()).isEqualTo("abandoned");
		assertThat(entry.getValue().agentId()).isEqualTo("Agent-X");
		assertThat(entry.getValue().attempt()).isEqualTo(2);
		assertThat(entry.getValue().conflictKey()).isEqualTo(AUTH);
	}

	@Test
	void resubmitsWithAnIncrementedAttemptAndTheDiffPrompt() {
		when(orchestrator.submit(any())).thenReturn(CompletableFuture.completedFuture(null));
		ShadowContext aborted = environment.snapshot(Set.of(AUTH));
		ShadowContext competitor = environment.snapshot(Set.of(AUTH));
		competitor.stageWrite(AUTH, "changed by another agent");
		environment.commitIfClean(competitor);

		service.onConflict(new CommitResult.Conflict(AUTH, 0L, 1L), aborted,
				new AgentTask("Agent-Y", "original instruction", Set.of(AUTH), 1));

		ArgumentCaptor<AgentTask> retried = ArgumentCaptor.forClass(AgentTask.class);
		verify(orchestrator).submit(retried.capture());
		assertThat(retried.getValue().agentId()).isEqualTo("Agent-Y");
		assertThat(retried.getValue().attempt()).isEqualTo(2);
		assertThat(retried.getValue().instruction()).startsWith("original instruction")
			.contains("While you were reasoning")
			.contains("changed by another agent");
		verify(metrics).countRetry();
	}

	@Test
	void rejectsInvalidRetryConfiguration() {
		assertThat(catchThrowableFor(0, 10)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("max-attempts");
		assertThat(catchThrowableFor(2, 0)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("await-seconds");
	}

	private Throwable catchThrowableFor(int maxAttempts, long awaitSeconds) {
		try {
			new RollbackInjectorService(environment, orchestrator, metrics, auditLog, verificationGate, maxAttempts, awaitSeconds);
			return null;
		}
		catch (Throwable thrown) {
			return thrown;
		}
	}

}
