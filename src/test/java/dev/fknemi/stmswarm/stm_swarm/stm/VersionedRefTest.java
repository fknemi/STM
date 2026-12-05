package dev.fknemi.stmswarm.stm_swarm.stm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VersionedRefTest {

	@Test
	void startsAtZeroVersionWithGivenValue() {
		VersionedRef<String> ref = new VersionedRef<>("initial");

		assertThat(ref.getValue()).isEqualTo("initial");
		assertThat(ref.getVersion()).isZero();
	}

	@Test
	void commitIfVersionAdvancesVersionAndReplacesValue() {
		VersionedRef<String> ref = new VersionedRef<>("v0");

		assertThat(ref.commitIfVersion("v1", 0L)).isTrue();

		assertThat(ref.getValue()).isEqualTo("v1");
		assertThat(ref.getVersion()).isEqualTo(1L);
	}

	@Test
	void commitIfVersionRejectsStaleExpectedVersionAndLeavesValueUntouched() {
		VersionedRef<String> ref = new VersionedRef<>("v0", 7L);

		assertThat(ref.commitIfVersion("stale", 6L)).isFalse();

		assertThat(ref.getValue()).isEqualTo("v0");
		assertThat(ref.getVersion()).isEqualTo(7L);
	}

}
