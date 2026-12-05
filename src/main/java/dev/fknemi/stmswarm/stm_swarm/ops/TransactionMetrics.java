package dev.fknemi.stmswarm.stm_swarm.ops;

import java.time.Duration;
import java.util.List;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class TransactionMetrics {

	private static final String OUTCOME_TAG = "outcome";

	private static final List<String> OUTCOMES = List.of("committed", "conflicted", "rejected", "abandoned", "cancelled");

	private final MeterRegistry registry;

	public TransactionMetrics(MeterRegistry registry, SharedEnvironment environment) {
		this.registry = registry;
		for (String outcome : OUTCOMES) {
			registry.counter("stmswarm.transactions", OUTCOME_TAG, outcome);
		}
		Gauge.builder("stmswarm.environment.files", environment, current -> current.keys().size())
			.description("Number of files tracked by the shared environment")
			.register(registry);
	}

	public void countOutcome(TransactionOutcome outcome) {
		registry.counter("stmswarm.transactions", OUTCOME_TAG, outcome.name().toLowerCase())
			.increment();
	}

	public void recordDuration(TransactionOutcome outcome, Duration duration) {
		registry.timer("stmswarm.transaction.duration", OUTCOME_TAG, outcome.name().toLowerCase())
			.record(duration);
	}

	public void countVerification(boolean passed) {
		registry.counter("stmswarm.verifications", "result", passed ? "passed" : "failed").increment();
	}

	public void countRetry() {
		registry.counter("stmswarm.retries").increment();
	}

}
