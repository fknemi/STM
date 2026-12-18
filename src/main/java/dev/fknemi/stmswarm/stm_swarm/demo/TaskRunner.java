package dev.fknemi.stmswarm.stm_swarm.demo;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.ops.CodebaseDump;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

@Component
public class TaskRunner implements CommandLineRunner {

	private static final Logger log = LoggerFactory.getLogger(TaskRunner.class);

	private final AgentTransactionOrchestrator orchestrator;

	private final SharedEnvironment environment;

	private final CodebaseDump dumper;

	private final String instruction;

	private final String agentId;

	private final Set<String> keys;

	private final long awaitSeconds;

	private final boolean demoEnabled;

	private final String taskFile;

	public TaskRunner(AgentTransactionOrchestrator orchestrator, SharedEnvironment environment, CodebaseDump dumper,
			@Value("${stmswarm.task:}") String instruction,
			@Value("${stmswarm.task.agent-id:Agent-A}") String agentId,
			@Value("${stmswarm.task.keys:}") String keys,
			@Value("${stmswarm.transaction.timeout-seconds:1800}") long transactionTimeoutSeconds,
			@Value("${stmswarm.demo.enabled:true}") boolean demoEnabled,
			@Value("${stmswarm.task.file:}") String taskFile) {
		if (transactionTimeoutSeconds < 1) {
			throw new IllegalArgumentException("stmswarm.transaction.timeout-seconds must be at least 1");
		}
		this.orchestrator = orchestrator;
		this.environment = environment;
		this.dumper = dumper;
		this.instruction = instruction == null ? "" : instruction.strip();
		this.agentId = agentId;
		this.keys = keys == null || keys.isBlank() ? Set.of()
				: new LinkedHashSet<>(Arrays.asList(keys.split(",")));
		this.awaitSeconds = transactionTimeoutSeconds + 30;
		this.demoEnabled = demoEnabled;
		this.taskFile = taskFile == null ? "" : taskFile.strip();
	}

	@Override
	public void run(String... args) throws Exception {
		if (!taskFile.isEmpty()) {
			return;
		}
		if (instruction.isEmpty()) {
			if (!demoEnabled) {
				log.warn("nothing to run: stmswarm.task is empty and stmswarm.demo.enabled=false");
			}
			return;
		}
		if (demoEnabled) {
			log.warn("the canned demo also runs because stmswarm.demo.enabled is not false; add --stmswarm.demo.enabled=false");
		}
		AgentTask task = new AgentTask(agentId, instruction, keys);
		log.info("[{}] running task over {}: {}", agentId, task.keys(), instruction);
		TaskResult result;
		try {
			result = orchestrator.submit(task).get(awaitSeconds, TimeUnit.SECONDS);
		}
		catch (ExecutionException ex) {
			throw new IllegalStateException("task failed: " + rootCauseMessage(ex), ex);
		}
		catch (TimeoutException ex) {
			throw new IllegalStateException("task did not finish within " + awaitSeconds + "s", ex);
		}
		finally {
			dumper.write(environment);
		}
		log.info("outcome: {}", result);
		if (!isSuccess(result)) {
			throw new IllegalStateException("task ended without a committed change: " + result);
		}
		if (dumper.enabled()) {
			log.info("task finished - inspect {}", dumper.directory());
		}
		else {
			log.info("task finished - proposals are under logs/runs/<txn>/");
		}
	}

	private static boolean isSuccess(TaskResult result) {
		return result instanceof TaskResult.Committed || result instanceof TaskResult.Proposed;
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
