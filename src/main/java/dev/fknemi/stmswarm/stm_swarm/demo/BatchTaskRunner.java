package dev.fknemi.stmswarm.stm_swarm.demo;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.ops.RunReport;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class BatchTaskRunner implements CommandLineRunner {

	private static final Logger log = LoggerFactory.getLogger(BatchTaskRunner.class);

	private final AgentTransactionOrchestrator orchestrator;

	private final SharedEnvironment environment;

	private final CodebaseDump dumper;

	private final RunReport report;

	private final String taskFile;

	private final int maxConcurrency;

	private final long awaitSeconds;

	private final boolean demoEnabled;

	public BatchTaskRunner(AgentTransactionOrchestrator orchestrator, SharedEnvironment environment,
			CodebaseDump dumper, RunReport report, @Value("${stmswarm.task.file:}") String taskFile,
			@Value("${stmswarm.max-concurrency:1}") int maxConcurrency,
			@Value("${stmswarm.transaction.timeout-seconds:1800}") long transactionTimeoutSeconds,
			@Value("${stmswarm.demo.enabled:true}") boolean demoEnabled) {
		this.orchestrator = orchestrator;
		this.environment = environment;
		this.dumper = dumper;
		this.report = report;
		this.taskFile = taskFile == null ? "" : taskFile.strip();
		this.maxConcurrency = Math.max(1, maxConcurrency);
		this.awaitSeconds = transactionTimeoutSeconds + 30;
		this.demoEnabled = demoEnabled;
	}

	@Override
	public void run(String... args) throws Exception {
		if (taskFile.isEmpty()) {
			return;
		}
		if (demoEnabled) {
			log.warn("the canned demo also runs because stmswarm.demo.enabled is not false");
		}
		List<AgentTask> tasks = TaskFile.read(Path.of(taskFile));
		log.info("running {} task(s) from {} with concurrency {}", tasks.size(), taskFile, maxConcurrency);
		Semaphore permits = new Semaphore(maxConcurrency);
		List<RunReport.Entry> entries = new ArrayList<>();
		List<Future<TaskResult>> futures = new ArrayList<>();
		try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
			for (AgentTask task : tasks) {
				futures.add(pool.submit(() -> {
					permits.acquire();
					try {
						return orchestrator.submit(task).get(awaitSeconds, TimeUnit.SECONDS);
					}
					finally {
						permits.release();
					}
				}));
			}
			for (int i = 0; i < tasks.size(); i++) {
				AgentTask task = tasks.get(i);
				TaskResult result;
				try {
					result = futures.get(i).get(awaitSeconds, TimeUnit.SECONDS);
				}
				catch (Exception ex) {
					result = null;
					log.error("[{}] failed: {}", task.agentId(), ex.getMessage());
				}
				entries.add(entry(task, result));
			}
		}
		finally {
			dumper.write(environment);
		}
		report.write(entries);
		long failed = entries.stream().filter(entry -> !isSuccess(entry.outcome())).count();
		if (failed > 0) {
			throw new IllegalStateException(failed + " of " + entries.size() + " task(s) did not commit");
		}
	}

	private RunReport.Entry entry(AgentTask task, TaskResult result) {
		if (result == null) {
			return new RunReport.Entry(task.agentId(), task.instruction(), "Failed", List.of(), "");
		}
		String outcome = result.getClass().getSimpleName();
		List<String> files = switch (result) {
			case TaskResult.Committed committed -> List.copyOf(committed.files());
			case TaskResult.Proposed proposed -> List.copyOf(proposed.files());
			default -> List.of();
		};
		String transactionId = switch (result) {
			case TaskResult.Committed committed -> committed.transactionId();
			case TaskResult.Proposed proposed -> proposed.transactionId();
			case TaskResult.NoChanges none -> none.transactionId();
			default -> "";
		};
		return new RunReport.Entry(task.agentId(), task.instruction(), outcome, files, transactionId);
	}

	private static boolean isSuccess(String outcome) {
		return "Committed".equals(outcome) || "Proposed".equals(outcome);
	}

}
