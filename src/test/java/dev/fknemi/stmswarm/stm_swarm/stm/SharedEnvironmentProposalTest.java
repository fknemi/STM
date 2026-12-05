package dev.fknemi.stmswarm.stm_swarm.stm;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.workspace.FileSystemStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class SharedEnvironmentProposalTest {

	@Test
	void proposalModeBumpsTheVersionWithoutTouchingTheFile(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("App.java"), "class App {}\n");
		FileSystemStore store = new FileSystemStore(root, List.of("**/*.java"), List.of(), 1_000_000);
		SharedEnvironment environment = new SharedEnvironment(store, "false");

		ShadowContext shadow = environment.snapshot(Set.of("App.java"));
		shadow.stageWrite("App.java", "class App { int x; }\n");
		CommitResult outcome = environment.commitIfClean(shadow);

		assertThat(outcome).isInstanceOf(CommitResult.Success.class);
		assertThat(environment.appliesWrites()).isFalse();
		assertThat(environment.getVersion("App.java")).isEqualTo(1L);
		assertThat(environment.getValue("App.java")).isEqualTo("class App {}\n");
		assertThat(Files.readString(root.resolve("App.java"))).isEqualTo("class App {}\n");
	}

	@Test
	void applyModeWritesTheFileWhenEnabled(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("App.java"), "class App {}\n");
		FileSystemStore store = new FileSystemStore(root, List.of("**/*.java"), List.of(), 1_000_000);
		SharedEnvironment environment = new SharedEnvironment(store, "true");

		ShadowContext shadow = environment.snapshot(Set.of("App.java"));
		shadow.stageWrite("App.java", "class App { int x; }\n");
		environment.commitIfClean(shadow);

		assertThat(Files.readString(root.resolve("App.java"))).isEqualTo("class App { int x; }\n");
	}

	@Test
	void anExternalEditAfterTheReadStillConflicts(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("App.java"), "class App {}\n");
		FileSystemStore store = new FileSystemStore(root, List.of("**/*.java"), List.of(), 1_000_000);
		SharedEnvironment environment = new SharedEnvironment(store, "false");
		ShadowContext shadow = environment.snapshot(Set.of("App.java"));
		shadow.stageWrite("App.java", "class App { int x; }\n");

		Files.writeString(root.resolve("App.java"), "class App { /* human */ }\n");

		assertThat(environment.commitIfClean(shadow)).isInstanceOf(CommitResult.Conflict.class);
	}

}
