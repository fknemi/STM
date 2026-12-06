package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Set;

public sealed interface TaskResult {

	record Committed(String transactionId, Set<String> files) implements TaskResult {
	}

	record Proposed(String transactionId, Set<String> files) implements TaskResult {
	}

	record NoChanges(String transactionId) implements TaskResult {
	}

	record Conflict(String key, long shadowVersion, long liveVersion) implements TaskResult {
	}

	record Rejected(String output) implements TaskResult {
	}

	record Abandoned(int attempts, String reason) implements TaskResult {
	}

	record Cancelled() implements TaskResult {
	}

}
