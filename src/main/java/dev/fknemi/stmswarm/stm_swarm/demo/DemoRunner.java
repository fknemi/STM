package dev.fknemi.stmswarm.stm_swarm.demo;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "stmswarm.demo.enabled", havingValue = "true", matchIfMissing = true)
public class DemoRunner implements CommandLineRunner {

	private static final Logger log = LoggerFactory.getLogger(DemoRunner.class);

	private final AgentTransactionOrchestrator orchestrator;

	private final SharedEnvironment environment;

	private final long staggerMillis;

	private final long awaitSeconds;

	private final int agentCount;

	private final CodebaseDump dumper;

	public DemoRunner(AgentTransactionOrchestrator orchestrator, SharedEnvironment environment,
			@Value("${stmswarm.demo.stagger-ms:0}") long staggerMillis,
			@Value("${stmswarm.transaction.timeout-seconds:1800}") long transactionTimeoutSeconds,
			@Value("${stmswarm.demo.agents:3}") int agentCount, CodebaseDump dumper) {
		this.orchestrator = orchestrator;
		this.environment = environment;
		this.staggerMillis = staggerMillis;
		this.awaitSeconds = transactionTimeoutSeconds + 30;
		this.agentCount = Math.max(1, Math.min(3, agentCount));
		this.dumper = dumper;
	}

	@Override
	public void run(String... args) throws Exception {
		List<AgentTask> tasks = List.of(
				new AgentTask("Agent-A", "add a null-token guard to AuthService.validateToken", Set.of(MockCodebase.AUTH_SERVICE)),
				new AgentTask("Agent-B", "make token validation in AuthService reject blank payloads", Set.of(MockCodebase.AUTH_SERVICE)),
				new AgentTask("Agent-C", "extract the token shape check in AuthService into a helper", Set.of(MockCodebase.AUTH_SERVICE)))
			.subList(0, agentCount);
		log.info("submitting {} agents against {} (version {})", tasks.size(), MockCodebase.AUTH_SERVICE,
				environment.getVersion(MockCodebase.AUTH_SERVICE));
		List<Future<TaskResult>> futures = new ArrayList<>();
		for (AgentTask task : tasks) {
			futures.add(orchestrator.submit(task));
			if (staggerMillis > 0) {
				Thread.sleep(staggerMillis);
			}
		}
		int failures = 0;
		for (Future<TaskResult> future : futures) {
			try {
				TaskResult result = future.get(awaitSeconds, TimeUnit.SECONDS);
				if (result != null && !(result instanceof TaskResult.Committed)
						&& !(result instanceof TaskResult.Proposed)) {
					failures++;
					log.error("agent task ended as {}", result);
				}
			}
			catch (ExecutionException ex) {
				failures++;
				log.error("agent task failed: {}", rootCauseMessage(ex));
			}
			catch (TimeoutException ex) {
				failures++;
				log.error("agent task did not finish within {}s", awaitSeconds);
			}
			catch (CancellationException ex) {
				failures++;
				log.error("agent task was cancelled - the transaction timeout fired or the app shut down");
			}
		}
		log.info("final {} version={} - staged writes of aborted agents were discarded", MockCodebase.AUTH_SERVICE,
				environment.getVersion(MockCodebase.AUTH_SERVICE));
		dumper.write(environment);
		if (failures > 0) {
			throw new IllegalStateException(failures + " of " + tasks.size()
					+ " agent task(s) failed - check the model name, base URL and API key");
		}
	}

	private static String rootCauseMessage(Throwable thrown) {
		Throwable current = thrown;
		while (current.getCause() != null) {
			current = current.getCause();
		}
		String message = current.getMessage();
		return (message == null || message.isBlank()) ? current.getClass().getSimpleName() : message;
	}

}
