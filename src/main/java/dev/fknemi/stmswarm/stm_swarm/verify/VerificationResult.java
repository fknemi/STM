package dev.fknemi.stmswarm.stm_swarm.verify;

public record VerificationResult(boolean passed, String output) {

	public static VerificationResult skipped() {
		return new VerificationResult(true, "verification disabled");
	}

}
