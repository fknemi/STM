package dev.fknemi.stmswarm.stm_swarm.ops;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class ObservabilityTest {

	private static final String AUTH = MockCodebase.AUTH_SERVICE;

	@Autowired
	private AgentTransactionOrchestrator orchestrator;

	@Autowired
	private MeterRegistry registry;

	@Autowired
	private SharedEnvironmentHealthIndicator healthIndicator;

	@Test
	void aThreeAgentConflictRunIsVisibleInMetricsAndHealth() throws Exception {
		List<AgentTask> tasks = List.of(new AgentTask("Agent-A", "first change", Set.of(AUTH)),
				new AgentTask("Agent-B", "second change", Set.of(AUTH)),
				new AgentTask("Agent-C", "third change", Set.of(AUTH)));

		List<Future<TaskResult>> futures = tasks.stream().map(orchestrator::submit).toList();
		for (Future<TaskResult> future : futures) {
			future.get(60, TimeUnit.SECONDS);
		}

		double committed = registry.get("stmswarm.transactions").tag("outcome", "committed").counter().count();
		double conflicted = registry.get("stmswarm.transactions").tag("outcome", "conflicted").counter().count();
		double abandoned = registry.get("stmswarm.transactions").tag("outcome", "abandoned").counter().count();
		double retries = registry.get("stmswarm.retries").counter().count();

		assertThat(committed).isEqualTo(3.0);
		assertThat(conflicted).isGreaterThanOrEqualTo(2.0);
		assertThat(retries).isEqualTo(conflicted);
		assertThat(abandoned).isZero();
		assertThat(registry.get("stmswarm.transaction.duration").tag("outcome", "committed").timer().count())
			.isEqualTo(3L);
		assertThat(registry.get("stmswarm.environment.files").gauge().value()).isEqualTo(11.0);

		assertThat(healthIndicator.health().getStatus()).isEqualTo(Status.UP);
		assertThat(healthIndicator.health().getDetails()).containsEntry("files", 11);
	}

}
