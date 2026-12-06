package dev.fknemi.stmswarm.stm_swarm.rollback;

import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.ops.AuditEntry;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionAuditLog;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionMetrics;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionOutcome;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.CommitResult;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.verify.VerificationGate;
import dev.fknemi.stmswarm.stm_swarm.verify.VerificationResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class RollbackInjectorService {

	private static final Logger log = LoggerFactory.getLogger(RollbackInjectorService.class);

	private final SharedEnvironment environment;

	private final AgentTransactionOrchestrator orchestrator;

	private final TransactionMetrics metrics;

	private final TransactionAuditLog auditLog;

	private final DiffBuilder diffBuilder = new DiffBuilder();

	private final int maxAttempts;

	private final long awaitSeconds;

	private final VerificationGate verificationGate;

	public RollbackInjectorService(SharedEnvironment environment, AgentTransactionOrchestrator orchestrator,
			TransactionMetrics metrics, TransactionAuditLog auditLog, VerificationGate verificationGate,
			@Value("${stmswarm.retry.max-attempts:3}") int maxAttempts,
			@Value("${stmswarm.retry.await-seconds:2400}") long awaitSeconds) {
		if (maxAttempts < 1) {
			throw new IllegalArgumentException("stmswarm.retry.max-attempts must be at least 1");
		}
		if (awaitSeconds < 1) {
			throw new IllegalArgumentException("stmswarm.retry.await-seconds must be at least 1");
		}
		this.environment = environment;
		this.orchestrator = orchestrator;
		this.metrics = metrics;
		this.auditLog = auditLog;
		this.verificationGate = verificationGate;
		this.maxAttempts = maxAttempts;
		this.awaitSeconds = awaitSeconds;
	}

	public TaskResult onRejected(VerificationResult verification, ShadowContext abortedShadow, AgentTask task) {
		if (task.attempt() >= maxAttempts) {
			return abandon(task, "verification failed", null);
		}
		String retryInstruction = task.instruction() + "\n\nYour edit was rejected by `" + verificationGate.command()
				+ "`:\n" + verification.output()
				+ "\nFix the problem and call stageEdit again with the complete new content.";
		AgentTask retry = task.nextAttempt(retryInstruction);
		metrics.countRetry();
		log.warn("[{}] RE-PROMPTED after verification failure, attempt {}/{}", task.agentId(), retry.attempt(),
				maxAttempts);
		return awaitRetry(retry, task);
	}

	public TaskResult onConflict(CommitResult.Conflict conflict, ShadowContext abortedShadow, AgentTask task) {
		if (task.attempt() >= maxAttempts) {
			return abandon(task, "conflict on " + conflict.key(), conflict.key());
		}
		String before = abortedShadow.readEntry(conflict.key()).value();
		String after = environment.getValue(conflict.key());
		AgentTask retry = task.nextAttempt(rePrompt(task.instruction(), conflict, before, after));
		metrics.countRetry();
		log.warn("[{}] CONFLICT {} (v{} -> v{}) | RE-PROMPTED attempt {}/{}", task.agentId(), conflict.key(),
				conflict.shadowVersion(), conflict.liveVersion(), retry.attempt(), maxAttempts);
		return awaitRetry(retry, task);
	}

	private TaskResult awaitRetry(AgentTask retry, AgentTask original) {
		try {
			return orchestrator.submit(retry).get(awaitSeconds, TimeUnit.SECONDS);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while waiting for the re-prompted agent " + original.agentId(),
					ex);
		}
		catch (ExecutionException | TimeoutException ex) {
			throw new IllegalStateException(
					"Re-prompted agent " + original.agentId() + " failed after " + retry.attempt() + " attempts", ex);
		}
	}

	private TaskResult abandon(AgentTask task, String reason, String conflictKey) {
		metrics.countOutcome(TransactionOutcome.ABANDONED);
		auditLog.record(new AuditEntry(Instant.now().toString(), null, task.agentId(), task.attempt(),
				TransactionOutcome.ABANDONED.name().toLowerCase(), task.keys(), conflictKey, 0L, 0L, 0L, reason));
		log.error("[{}] ABANDONED after {} attempt(s): {} - staged writes discarded, max-attempts={}", task.agentId(),
				task.attempt(), reason, maxAttempts);
		return new TaskResult.Abandoned(task.attempt(), reason);
	}

	String rePrompt(String instruction, CommitResult.Conflict conflict, String before, String after) {
		return instruction + "\n\n" + "While you were reasoning, another agent modified " + conflict.key() + " (version "
				+ conflict.shadowVersion() + " -> " + conflict.liveVersion() + ").\n"
				+ "Diff of what changed (- removed, + added, two leading spaces = unchanged):\n"
				+ diffBuilder.diff(before, after) + "\n"
				+ "Your previous plan assumed the old content, so all of your staged writes were discarded. "
				+ "Re-read the file and recalculate your approach for the updated version.";
	}

}
