package dev.fknemi.stmswarm.stm_swarm.git;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.workspace.FileSystemStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class GitCommitter {

	private static final Logger log = LoggerFactory.getLogger(GitCommitter.class);

	private final ObjectProvider<FileSystemStore> storeProvider;

	private final boolean enabled;

	private final String branch;

	private final String authorName;

	private final String authorEmail;

	public GitCommitter(ObjectProvider<FileSystemStore> storeProvider,
			@Value("${stmswarm.git.enabled:false}") boolean enabled,
			@Value("${stmswarm.git.branch:stm-swarm}") String branch,
			@Value("${stmswarm.git.author-name:stm-swarm}") String authorName,
			@Value("${stmswarm.git.author-email:stm-swarm@localhost}") String authorEmail) {
		this.storeProvider = storeProvider;
		this.enabled = enabled;
		this.branch = branch;
		this.authorName = authorName;
		this.authorEmail = authorEmail;
	}

	public boolean active() {
		FileSystemStore store = storeProvider.getIfAvailable();
		return enabled && store != null && Files.isDirectory(store.root().resolve(".git"));
	}

	public void commit(AgentTask task, String transactionId, Set<String> changedKeys) {
		if (!active() || changedKeys.isEmpty()) {
			return;
		}
		Path root = storeProvider.getIfAvailable().root();
		Path index;
		try {
			index = Files.createTempFile("stm-swarm-index", ".idx");
			Files.deleteIfExists(index);
		}
		catch (IOException ex) {
			log.warn("cannot create a private git index: {}", ex.getMessage());
			return;
		}
		Map<String, String> environment = new HashMap<>();
		environment.put("GIT_INDEX_FILE", index.toString());
		try {
			if (!ok(root, environment, "read-tree", "HEAD")) {
				return;
			}
			List<String> add = new ArrayList<>(List.of("git"));
			add.add("add");
			add.add("--");
			add.addAll(changedKeys);
			if (!ok(root, environment, add.subList(1, add.size()).toArray(String[]::new))) {
				return;
			}
			String tree = capture(root, environment, "write-tree").strip();
			String parent = capture(root, environment, "rev-parse", "HEAD").strip();
			if (tree.isEmpty() || parent.isEmpty()) {
				return;
			}
			String message = "stm-swarm: " + task.agentId() + " attempt " + task.attempt() + " txn " + transactionId;
			String commit = capture(root, environment, "-c", "user.name=" + authorName, "-c",
					"user.email=" + authorEmail, "commit-tree", tree, "-p", parent, "-m", message)
				.strip();
			if (commit.isEmpty()) {
				return;
			}
			if (ok(root, environment, "update-ref", "refs/heads/" + branch, commit)) {
				log.info("recorded {} on branch {} as {}", changedKeys, branch, commit);
			}
		}
		finally {
			try {
				Files.deleteIfExists(index);
			}
			catch (IOException ignored) {
			}
		}
	}

	private boolean ok(Path root, Map<String, String> environment, String... args) {
		return run(root, environment, args) != null;
	}

	private String capture(Path root, Map<String, String> environment, String... args) {
		String output = run(root, environment, args);
		return output == null ? "" : output;
	}

	private String run(Path root, Map<String, String> environment, String... args) {
		List<String> command = new ArrayList<>();
		command.add("git");
		command.add("-C");
		command.add(root.toString());
		command.addAll(List.of(args));
		try {
			ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
			builder.environment().putAll(environment);
			Process process = builder.start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (!process.waitFor(60, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				log.warn("git command timed out: {}", command);
				return null;
			}
			if (process.exitValue() != 0) {
				log.warn("git command failed ({}): {}", process.exitValue(), output.strip());
				return null;
			}
			return output;
		}
		catch (IOException ex) {
			log.warn("cannot run git: {}", ex.getMessage());
			return null;
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

}
