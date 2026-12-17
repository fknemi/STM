package dev.fknemi.stmswarm.stm_swarm.stm.aspect;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.git.GitCommitter;
import dev.fknemi.stmswarm.stm_swarm.ops.AuditEntry;
import dev.fknemi.stmswarm.stm_swarm.ops.StagedDump;
import dev.fknemi.stmswarm.stm_swarm.publish.PatchPublisher;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionAuditLog;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionMetrics;
import dev.fknemi.stmswarm.stm_swarm.ops.TransactionOutcome;
import dev.fknemi.stmswarm.stm_swarm.rollback.RollbackInjectorService;
import dev.fknemi.stmswarm.stm_swarm.stm.CommitResult;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import dev.fknemi.stmswarm.stm_swarm.stm.annotation.AgentTransactional;
import dev.fknemi.stmswarm.stm_swarm.verify.VerificationGate;
import dev.fknemi.stmswarm.stm_swarm.verify.VerificationResult;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Aspect
@Component
public class AgentTransactionAspect {

	private static final Logger log = LoggerFactory.getLogger(AgentTransactionAspect.class);

	private final SharedEnvironment environment;

	private final RollbackInjectorService rollbackInjector;

	private final TransactionMetrics metrics;

	private final TransactionAuditLog auditLog;

	private final VerificationGate verificationGate;

	private final GitCommitter gitCommitter;

	private final StagedDump stagedDump;

	private final PatchPublisher patchPublisher;

	private final boolean dryRun;

	public AgentTransactionAspect(SharedEnvironment environment, RollbackInjectorService rollbackInjector,
			TransactionMetrics metrics, TransactionAuditLog auditLog, VerificationGate verificationGate,
			GitCommitter gitCommitter, StagedDump stagedDump, PatchPublisher patchPublisher,
			@Value("${stmswarm.dry-run:false}") boolean dryRun) {
		this.environment = environment;
		this.rollbackInjector = rollbackInjector;
		this.metrics = metrics;
		this.auditLog = auditLog;
		this.verificationGate = verificationGate;
		this.gitCommitter = gitCommitter;
		this.stagedDump = stagedDump;
		this.patchPublisher = patchPublisher;
		this.dryRun = dryRun;
	}

	@Around("@annotation(agentTransactional)")
	public Object around(ProceedingJoinPoint joinPoint, AgentTransactional agentTransactional) throws Throwable {
		AgentTask task = agentTask(joinPoint);
		Set<String> keys = keys(agentTransactional, task);
		String transactionId = UUID.randomUUID().toString();
		MDC.put("txn", transactionId);
		if (task != null) {
			MDC.put("agent", task.agentId());
			MDC.put("attempt", String.valueOf(task.attempt()));
		}
		ShadowContext shadow = environment.snapshot(keys);
		ShadowContextHolder.set(shadow);
		long startedAt = System.nanoTime();
		try {
			joinPoint.proceed();
			Duration duration = Duration.ofNanos(System.nanoTime() - startedAt);
			if (Thread.currentThread().isInterrupted()) {
				return cancelled(transactionId, task, keys, duration);
			}
			if (dryRun && !shadow.getStagedWrites().isEmpty()) {
				stagedDump.write(shadow.getStagedWrites());
				log.info("DRY-RUN {} | txn={} | {} - nothing was committed", keys, transactionId, format(duration));
				return new TaskResult.Proposed(transactionId, shadow.getStagedWrites().keySet());
			}
			boolean verified = false;
			if (!shadow.getStagedWrites().isEmpty() && verificationGate.applicable()) {
				VerificationResult verification = verificationGate.verify(shadow.getStagedWrites());
				metrics.countVerification(verification.passed());
				verified = verification.passed();
				if (!verification.passed()) {
					auditLog.record(verificationEntry(transactionId, task, keys, verification, duration));
					metrics.countOutcome(TransactionOutcome.REJECTED);
					log.warn("REJECTED {} | txn={} | {} | {}", keys, transactionId, format(duration),
							verification.output().lines().findFirst().orElse("verification failed"));
					if (task == null) {
						log.warn("ABORTED - no AgentTask argument, so there is nothing to re-prompt");
						return new TaskResult.Rejected(verification.output());
					}
					return rollbackInjector.onRejected(verification, shadow, task);
				}
			}
			if (Thread.currentThread().isInterrupted()) {
				return cancelled(transactionId, task, keys, duration);
			}
			CommitResult outcome = environment.commitIfClean(shadow);
			if (outcome instanceof CommitResult.Success) {
				metrics.countOutcome(TransactionOutcome.COMMITTED);
				metrics.recordDuration(TransactionOutcome.COMMITTED, duration);
				auditLog.record(committedEntry(transactionId, task, keys, duration, verified ? "passed" : null));
				log.info("COMMITTED {} | txn={} | {}", keys, transactionId, format(duration));
				if (task != null && !shadow.getStagedWrites().isEmpty()) {
					patchPublisher.publish(transactionId, task, shadow.getStagedWrites(), beforeValues(shadow));
					if (environment.appliesWrites()) {
						gitCommitter.commit(task, transactionId, shadow.getStagedWrites().keySet());
					}
				}
				if (shadow.getStagedWrites().isEmpty()) {
					return new TaskResult.NoChanges(transactionId);
				}
				return environment.appliesWrites()
						? new TaskResult.Committed(transactionId, shadow.getStagedWrites().keySet())
						: new TaskResult.Proposed(transactionId, shadow.getStagedWrites().keySet());
			}
			else {
				CommitResult.Conflict conflict = (CommitResult.Conflict) outcome;
				metrics.countOutcome(TransactionOutcome.CONFLICTED);
				metrics.recordDuration(TransactionOutcome.CONFLICTED, duration);
				auditLog.record(conflictedEntry(transactionId, task, keys, conflict, duration));
				log.warn("CONFLICT {} (v{} -> v{}) | txn={} | {}", conflict.key(), conflict.shadowVersion(),
						conflict.liveVersion(), transactionId, format(duration));
				if (task == null) {
					log.warn("ABORTED {} - no AgentTask argument on {}, so there is nothing to re-prompt",
							conflict.key(), joinPoint.getSignature().toShortString());
					return new TaskResult.Conflict(conflict.key(), conflict.shadowVersion(),
							conflict.liveVersion());
				}
				return rollbackInjector.onConflict(conflict, shadow, task);
			}
		}
		finally {
			ShadowContextHolder.clear();
			MDC.remove("txn");
			MDC.remove("agent");
			MDC.remove("attempt");
		}
	}

	private TaskResult cancelled(String transactionId, AgentTask task, Set<String> keys, Duration duration) {
		metrics.countOutcome(TransactionOutcome.CANCELLED);
		auditLog.record(new AuditEntry(Instant.now().toString(), transactionId, task == null ? null : task.agentId(),
				task == null ? 1 : task.attempt(), TransactionOutcome.CANCELLED.name().toLowerCase(), keys, null, 0L, 0L,
				duration.toMillis(), null));
		log.warn("CANCELLED {} | txn={} | {} - nothing was committed", keys, transactionId, format(duration));
		Thread.currentThread().interrupt();
		return new TaskResult.Cancelled();
	}

	private Map<String, String> beforeValues(ShadowContext shadow) {
		Map<String, String> before = new LinkedHashMap<>();
		shadow.getStagedWrites().keySet().forEach(key -> {
			ShadowContext.VersionedEntry entry = shadow.readEntry(key);
			if (entry != null) {
				before.put(key, entry.value());
			}
		});
		return before;
	}

	private AuditEntry committedEntry(String transactionId, AgentTask task, Set<String> keys, Duration duration,
			String verification) {
		return new AuditEntry(Instant.now().toString(), transactionId, task == null ? null : task.agentId(),
				task == null ? 1 : task.attempt(), TransactionOutcome.COMMITTED.name().toLowerCase(), keys, null, 0L, 0L,
				duration.toMillis(), verification);
	}

	private AuditEntry verificationEntry(String transactionId, AgentTask task, Set<String> keys,
			VerificationResult verification, Duration duration) {
		return new AuditEntry(Instant.now().toString(), transactionId, task == null ? null : task.agentId(),
				task == null ? 1 : task.attempt(), TransactionOutcome.REJECTED.name().toLowerCase(), keys, null, 0L, 0L,
				duration.toMillis(), verification.output());
	}

	private AuditEntry conflictedEntry(String transactionId, AgentTask task, Set<String> keys,
			CommitResult.Conflict conflict, Duration duration) {
		return new AuditEntry(Instant.now().toString(), transactionId, task == null ? null : task.agentId(),
				task == null ? 1 : task.attempt(), TransactionOutcome.CONFLICTED.name().toLowerCase(), keys,
				conflict.key(), conflict.shadowVersion(), conflict.liveVersion(), duration.toMillis(), null);
	}

	private Set<String> keys(AgentTransactional agentTransactional, AgentTask task) {
		if (agentTransactional.keys().length > 0) {
			return new LinkedHashSet<>(List.of(agentTransactional.keys()));
		}
		if (task != null && !task.keys().isEmpty()) {
			return new LinkedHashSet<>(task.keys());
		}
		return new LinkedHashSet<>(environment.keys());
	}

	private AgentTask agentTask(ProceedingJoinPoint joinPoint) {
		for (Object argument : joinPoint.getArgs()) {
			if (argument instanceof AgentTask task) {
				return task;
			}
		}
		return null;
	}

	private String format(Duration duration) {
		return String.format("%.2fs", duration.toNanos() / 1_000_000_000.0);
	}

}
