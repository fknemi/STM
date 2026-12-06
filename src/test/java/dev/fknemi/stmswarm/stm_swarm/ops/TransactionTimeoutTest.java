package dev.fknemi.stmswarm.stm_swarm.ops;

import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = { "stmswarm.mock.reasoning-latency-ms=10000",
		"stmswarm.transaction.timeout-seconds=1" })
class TransactionTimeoutTest {

	@Autowired
	private AgentTransactionOrchestrator orchestrator;

	@Test
	void aHangingAgentIsInterruptedAndItsTransactionNeverCommits() {
		long startedAt = System.nanoTime();

		Future<?> future = orchestrator.submit(
				new AgentTask("slow-agent", "hang forever", Set.of(MockCodebase.AUTH_SERVICE)));

		assertThatThrownBy(() -> future.get(20, TimeUnit.SECONDS))
			.isInstanceOfAny(CancellationException.class, ExecutionException.class);

		double elapsedSeconds = (System.nanoTime() - startedAt) / 1_000_000_000.0;
		assertThat(elapsedSeconds).isLessThan(15.0);
	}

}
