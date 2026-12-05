package dev.fknemi.stmswarm.stm_swarm.stm;

public sealed interface CommitResult {

	record Success() implements CommitResult {
	}

	record Conflict(String key, long shadowVersion, long liveVersion) implements CommitResult {
	}

}
