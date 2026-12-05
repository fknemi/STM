package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspaceGuardTest {

	private FileSystemStore store(Path root) {
		return new FileSystemStore(root, List.of("**/*.java"), List.of(".git/**"), 1_000_000);
	}

	@Test
	void aCleanRepositoryPasses(@TempDir Path root) throws Exception {
		git(root, "init", "-q");
		Files.writeString(root.resolve("App.java"), "class App {}");
		git(root, "add", "-A");
		git(root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init");

		assertThatCode(() -> new WorkspaceGuard(store(root), true)).doesNotThrowAnyException();
	}

	@Test
	void uncommittedChangesAreRefused(@TempDir Path root) throws Exception {
		git(root, "init", "-q");
		Files.writeString(root.resolve("App.java"), "class App {}");
		git(root, "add", "-A");
		git(root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init");
		Files.writeString(root.resolve("App.java"), "class App { int x; }");

		assertThatThrownBy(() -> new WorkspaceGuard(store(root), true)).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("uncommitted changes");
	}

	@Test
	void theGuardCanBeDisabled(@TempDir Path root) throws Exception {
		git(root, "init", "-q");
		Files.writeString(root.resolve("App.java"), "class App {}");

		assertThatCode(() -> new WorkspaceGuard(store(root), false)).doesNotThrowAnyException();
	}

	@Test
	void aPlainDirectoryIsAccepted(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("App.java"), "class App {}");

		assertThatCode(() -> new WorkspaceGuard(store(root), true)).doesNotThrowAnyException();
	}

	private void git(Path root, String... args) throws Exception {
		ProcessBuilder builder = new ProcessBuilder();
		builder.command().add("git");
		builder.command().add("-C");
		builder.command().add(root.toString());
		builder.command().addAll(List.of(args));
		builder.redirectErrorStream(true);
		Process process = builder.start();
		process.getInputStream().readAllBytes();
		process.waitFor(60, TimeUnit.SECONDS);
	}

}
