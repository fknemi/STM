package dev.fknemi.stmswarm.stm_swarm.orchestrator;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import dev.fknemi.stmswarm.stm_swarm.agent.Agent;
import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AgentTransactionOrchestrator {

	private static final Logger log = LoggerFactory.getLogger(AgentTransactionOrchestrator.class);

	private final Agent agent;

	private final long timeoutSeconds;

	private final long shutdownGraceSeconds;

	private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

	private final ScheduledExecutorService watchdog = Executors
		.newSingleThreadScheduledExecutor(runnable -> Thread.ofVirtual().name("stm-swarm-watchdog").unstarted(runnable));

	public AgentTransactionOrchestrator(Agent agent,
			@Value("${stmswarm.transaction.timeout-seconds:1800}") long timeoutSeconds,
			@Value("${stmswarm.shutdown.grace-seconds:30}") long shutdownGraceSeconds) {
		if (timeoutSeconds < 1) {
			throw new IllegalArgumentException("stmswarm.transaction.timeout-seconds must be at least 1");
		}
		if (shutdownGraceSeconds < 0) {
			throw new IllegalArgumentException("stmswarm.shutdown.grace-seconds must not be negative");
		}
		this.agent = agent;
		this.timeoutSeconds = timeoutSeconds;
		this.shutdownGraceSeconds = shutdownGraceSeconds;
	}

	public Future<TaskResult> submit(AgentTask task) {
		AtomicReference<ScheduledFuture<?>> guard = new AtomicReference<>();
		AtomicReference<Future<TaskResult>> self = new AtomicReference<>();
		Future<TaskResult> future = executor.submit(() -> {
			try {
				log.info("[{}] START attempt={} {}", task.agentId(), task.attempt(), task.instruction());
				return agent.run(task);
			}
			catch (Exception ex) {
				log.error("[{}] FAILED attempt={}: {}", task.agentId(), task.attempt(), describe(ex));
				throw ex;
			}
			finally {
				ScheduledFuture<?> scheduled = guard.get();
				if (scheduled != null) {
					scheduled.cancel(false);
				}
			}
		});
		self.set(future);
		guard.set(watchdog.schedule(() -> {
			Future<TaskResult> running = self.get();
			if (running != null && !running.isDone()) {
				log.error("[{}] TIMEOUT after {}s on attempt {} - interrupting the agent", task.agentId(),
						timeoutSeconds, task.attempt());
				running.cancel(true);
			}
		}, timeoutSeconds, TimeUnit.SECONDS));
		return future;
	}

	private static String describe(Throwable thrown) {
		String message = thrown.getMessage();
		return (message == null || message.isBlank()) ? thrown.getClass().getSimpleName() : message;
	}

	@PreDestroy
	public void shutdown() {
		executor.shutdown();
		watchdog.shutdown();
		try {
			if (!executor.awaitTermination(shutdownGraceSeconds, TimeUnit.SECONDS)) {
				log.warn("Agents still running after {}s - forcing shutdown, in-flight commits are lost",
						shutdownGraceSeconds);
				executor.shutdownNow();
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			executor.shutdownNow();
		}
	}

}
