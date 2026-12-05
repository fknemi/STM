package dev.fknemi.stmswarm.stm_swarm.stm;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ShadowContextTest {

	@Test
	void snapshotRecordsValueAndVersionForEachKey() {
		ShadowContext shadow = new ShadowContext();

		shadow.snapshot("auth/service.java", "class Auth {}", 7L);

		assertThat(shadow.readEntry("auth/service.java"))
			.isEqualTo(new ShadowContext.VersionedEntry("class Auth {}", 7L, null));
		assertThat(shadow.getReadEntries()).containsOnlyKeys("auth/service.java");
		assertThat(shadow.getStagedWrites()).isEmpty();
		assertThat(shadow.isEmpty()).isFalse();
	}

	@Test
	void stageWriteOnlyRecordsPendingMutationForReadKey() {
		ShadowContext shadow = new ShadowContext();
		shadow.snapshot("auth/service.java", "old", 1L);

		shadow.stageWrite("auth/service.java", "new");

		assertThat(shadow.getStagedWrites()).containsEntry("auth/service.java", "new");
		assertThat(shadow.readEntry("auth/service.java").value()).isEqualTo("old");
	}

	@Test
	void stageWriteRejectsKeyThatWasNeverRead() {
		ShadowContext shadow = new ShadowContext();

		assertThatThrownBy(() -> shadow.stageWrite("auth/service.java", "new"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("auth/service.java");
	}

	@Test
	void unmodifiableViewsRejectExternalMutation() {
		ShadowContext shadow = new ShadowContext();
		shadow.snapshot("a", "value", 0L);
		shadow.stageWrite("a", "next");

		assertThatThrownBy(() -> shadow.getReadEntries().clear()).isInstanceOf(UnsupportedOperationException.class);
		assertThatThrownBy(() -> shadow.getStagedWrites().clear()).isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void clearEmptiesReadsAndStagedWrites() {
		ShadowContext shadow = new ShadowContext();
		shadow.snapshot("a", "value", 0L);
		shadow.stageWrite("a", "next");

		shadow.clear();

		assertThat(shadow.isEmpty()).isTrue();
	}

}
