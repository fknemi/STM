package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Set;

public record AgentTask(String agentId, String instruction, Set<String> keys, int attempt) {

	public AgentTask {
		keys = Set.copyOf(keys);
		if (attempt < 1) {
			throw new IllegalArgumentException("attempt starts at 1: " + attempt);
		}
	}

	public AgentTask(String agentId, String instruction, Set<String> keys) {
		this(agentId, instruction, keys, 1);
	}

	public AgentTask nextAttempt(String nextInstruction) {
		return new AgentTask(agentId, nextInstruction, keys, attempt + 1);
	}

}
