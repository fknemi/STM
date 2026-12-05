package dev.fknemi.stmswarm.stm_swarm.ops;

import java.util.Set;

public record AuditEntry(String at, String transactionId, String agentId, int attempt, String outcome, Set<String> keys,
		String conflictKey, long shadowVersion, long liveVersion, long durationMillis, String verificationOutput) {
}
