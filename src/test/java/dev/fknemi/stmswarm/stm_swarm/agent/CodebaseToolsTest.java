package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Map;
import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.stm.CommitResult;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodebaseToolsTest {

	private static final String AUTH = MockCodebase.AUTH_SERVICE;

	private static final String USER = MockCodebase.USER_REPOSITORY;

	private final SharedEnvironment environment = new SharedEnvironment(Map.of(AUTH, "global v0", USER, "user v0"));

	private final CodebaseTools tools = new CodebaseTools(0.8, 40);

	@AfterEach
	void clearShadow() {
		ShadowContextHolder.clear();
	}

	@Test
	void readFileReturnsTheSnapshotValueEvenAfterAnotherAgentCommits() {
		ShadowContextHolder.set(environment.snapshot(Set.of(AUTH)));

		ShadowContext competitor = environment.snapshot(Set.of(AUTH));
		competitor.stageWrite(AUTH, "global v1 by another agent");
		assertThat(environment.commitIfClean(competitor)).isInstanceOf(CommitResult.Success.class);

		assertThat(tools.readFile(AUTH)).isEqualTo("global v0");
		assertThat(environment.getValue(AUTH)).isEqualTo("global v1 by another agent");
	}

	@Test
	void stageEditWritesOnlyIntoTheShadow() {
		ShadowContext shadow = environment.snapshot(Set.of(AUTH));
		ShadowContextHolder.set(shadow);

		assertThat(tools.stageEdit(AUTH, "rewritten content")).isEqualTo("staged " + AUTH);

		assertThat(shadow.getStagedWrites()).containsEntry(AUTH, "rewritten content");
		assertThat(environment.getValue(AUTH)).isEqualTo("global v0");
		assertThat(environment.getVersion(AUTH)).isZero();
	}

	@Test
	void listFilesReturnsOnlySnapshotKeys() {
		ShadowContextHolder.set(environment.snapshot(Set.of(AUTH)));

		assertThat(tools.listFiles()).containsExactly(AUTH);
	}

	@Test
	void readFileRejectsKeysOutsideTheSnapshot() {
		ShadowContextHolder.set(environment.snapshot(Set.of(AUTH)));

		assertThatThrownBy(() -> tools.readFile(USER)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining(USER);
	}

	@Test
	void everyToolFailsFastWhenNoShadowIsInstalled() {
		assertThatThrownBy(() -> tools.readFile(AUTH)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("@AgentTransactional");
		assertThatThrownBy(() -> tools.stageEdit(AUTH, "content")).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("@AgentTransactional");
		assertThatThrownBy(() -> tools.listFiles()).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("@AgentTransactional");
	}

}
