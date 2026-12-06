package dev.fknemi.stmswarm.stm_swarm.agent;

import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import dev.fknemi.stmswarm.stm_swarm.stm.annotation.AgentTransactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "stmswarm.agent.mode", havingValue = "mock", matchIfMissing = true)
public class MockAgent implements Agent {

	private static final Logger log = LoggerFactory.getLogger(MockAgent.class);

	private final long reasoningLatencyMillis;

	private volatile Thread lastReasoningThread;

	public MockAgent(@Value("${stmswarm.mock.reasoning-latency-ms:2000}") long reasoningLatencyMillis) {
		this.reasoningLatencyMillis = reasoningLatencyMillis;
	}

	@AgentTransactional(keys = { MockCodebase.AUTH_SERVICE })
	@Override
	public TaskResult run(AgentTask task) throws InterruptedException {
		lastReasoningThread = Thread.currentThread();
		log.info("[{}] reasoning over {} ({} ms)", task.agentId(), task.keys(), reasoningLatencyMillis);
		Thread.sleep(reasoningLatencyMillis);
		ShadowContext shadow = ShadowContextHolder.get();
		String current = shadow.readEntry(MockCodebase.AUTH_SERVICE).value();
		shadow.stageWrite(MockCodebase.AUTH_SERVICE, current + "\n// " + task.instruction() + " (" + task.agentId()
				+ ")\n");
		return null;
	}

	public Thread lastReasoningThread() {
		return lastReasoningThread;
	}

}
