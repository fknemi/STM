package dev.fknemi.stmswarm.stm_swarm.git;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.workspace.FileSystemStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;

class GitCommitterTest {

	@Test
	void committingWritesOneGitCommitForTheChangedFiles(@TempDir Path root) throws Exception {
		git(root, "init", "-q");
		Files.writeString(root.resolve("App.java"), "class App {}");
		git(root, "add", "-A");
		git(root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "init");

		FileSystemStore store = new FileSystemStore(root, List.of("**/*.java"), List.of(), 1_000_000);
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		factory.registerSingleton("store", store);
		GitCommitter committer = new GitCommitter(factory.getBeanProvider(FileSystemStore.class), true, "stm-swarm", "test", "t@t");

		Files.writeString(root.resolve("App.java"), "class App { int x; }");
		committer.commit(new AgentTask("Agent-A", "change", Set.of("App.java")), "txn-1", Set.of("App.java"));

		assertThat(git(root, "log", "--format=%s", "stm-swarm"))
			.contains("stm-swarm: Agent-A attempt 1 txn txn-1");
		assertThat(git(root, "log", "--format=%s", "HEAD")).doesNotContain("stm-swarm: Agent-A");
		assertThat(git(root, "status", "--porcelain")).isNotEmpty();
	}

	private String git(Path root, String... args) throws Exception {
		ProcessBuilder builder = new ProcessBuilder();
		builder.command().add("git");
		builder.command().add("-C");
		builder.command().add(root.toString());
		builder.command().addAll(List.of(args));
		builder.redirectErrorStream(true);
		Process process = builder.start();
		String output = new String(process.getInputStream().readAllBytes());
		process.waitFor(60, TimeUnit.SECONDS);
		return output;
	}

}
