package dev.fknemi.stmswarm.stm_swarm.stm;

import java.util.Map;
import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.workspace.InMemoryStore;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SharedEnvironmentLazyTest {

	private static final String A = "a.java";

	private static final String B = "b.java";

	private final InMemoryStore store = new InMemoryStore(Map.of(A, "a0", B, "b0"));

	private final SharedEnvironment environment = new SharedEnvironment(store);

	@Test
	void snapshotWithoutKeysReadsNothingUntilTheAgentAsks() {
		ShadowContext shadow = environment.snapshot(Set.of());

		assertThat(shadow.getReadEntries()).isEmpty();
		assertThat(shadow.getAllowedKeys()).containsExactlyInAnyOrder(A, B);

		assertThat(shadow.read(A).value()).isEqualTo("a0");
		assertThat(shadow.getReadEntries()).containsOnlyKeys(A);
	}

	@Test
	void aChangeToAFileTheAgentNeverReadDoesNotConflict() {
		ShadowContext shadow = environment.snapshot(Set.of());
		shadow.read(A);
		shadow.stageWrite(A, "a1");

		ShadowContext competitor = environment.snapshot(Set.of(B));
		competitor.stageWrite(B, "b1");
		assertThat(environment.commitIfClean(competitor)).isInstanceOf(CommitResult.Success.class);

		assertThat(environment.commitIfClean(shadow)).isInstanceOf(CommitResult.Success.class);
		assertThat(environment.getValue(A)).isEqualTo("a1");
	}

	@Test
	void aChangeToAFileTheAgentReadDoesConflict() {
		ShadowContext shadow = environment.snapshot(Set.of());
		shadow.read(A);
		shadow.stageWrite(A, "a1");

		ShadowContext competitor = environment.snapshot(Set.of(A));
		competitor.stageWrite(A, "a-by-other");
		assertThat(environment.commitIfClean(competitor)).isInstanceOf(CommitResult.Success.class);

		assertThat(environment.commitIfClean(shadow)).isInstanceOf(CommitResult.Conflict.class);
		assertThat(environment.getValue(A)).isEqualTo("a-by-other");
	}

	@Test
	void anOutOfBandEditIsDetectedByTheContentHash() {
		ShadowContext shadow = environment.snapshot(Set.of());
		shadow.read(A);
		shadow.stageWrite(A, "a1");

		store.apply(Map.of(A, "edited-by-a-human"));

		assertThat(environment.commitIfClean(shadow)).isInstanceOf(CommitResult.Conflict.class);
		assertThat(environment.getValue(A)).isEqualTo("edited-by-a-human");
	}

	@Test
	void stagingAKeyOutsideTheIndexFails() {
		ShadowContext shadow = environment.snapshot(Set.of());

		org.assertj.core.api.Assertions.assertThatThrownBy(() -> shadow.stageWrite("missing.java", "x"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("not part of this snapshot");
	}

}
