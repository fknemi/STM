package dev.fknemi.stmswarm.stm_swarm.verify;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import dev.fknemi.stmswarm.stm_swarm.workspace.FileSystemStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class VerificationGate {

	private static final Logger log = LoggerFactory.getLogger(VerificationGate.class);

	private static final int MAX_OUTPUT_CHARS = 4000;

	private final ObjectProvider<FileSystemStore> storeProvider;

	private final boolean enabled;

	private final String command;

	private final long timeoutSeconds;

	public VerificationGate(ObjectProvider<FileSystemStore> storeProvider,
			@Value("${stmswarm.verify.enabled:true}") boolean enabled,
			@Value("${stmswarm.verify.command:./mvnw -q -o compile}") String command,
			@Value("${stmswarm.verify.timeout-seconds:300}") long timeoutSeconds) {
		this.storeProvider = storeProvider;
		this.enabled = enabled;
		this.command = command;
		this.timeoutSeconds = timeoutSeconds;
	}

	public String command() {
		return command;
	}

	public boolean applicable() {
		return enabled && !command.isBlank() && storeProvider.getIfAvailable() != null;
	}

	public VerificationResult verify(Map<String, String> staged) {
		FileSystemStore store = storeProvider.getIfAvailable();
		if (!applicable() || staged.isEmpty()) {
			return VerificationResult.skipped();
		}
		Path sandbox = null;
		boolean worktree = false;
		try {
			sandbox = createSandbox(store.root());
			worktree = sandbox != null && Files.exists(sandbox.resolve(".git"));
			Path target = sandbox == null ? null : sandbox;
			if (target == null) {
				return VerificationResult.skipped();
			}
			writeStaged(target, staged);
			VerificationResult result = run(target);
			log.info("verification {} in {}", result.passed() ? "passed" : "failed", target);
			return result;
		}
		catch (IOException ex) {
			return new VerificationResult(false, "verification sandbox failed: " + ex.getMessage());
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return new VerificationResult(false, "verification was interrupted before it could run");
		}
		finally {
			cleanup(store.root(), sandbox, worktree);
		}
	}

	private VerificationResult run(Path workingDirectory) throws InterruptedException {
		Process process;
		try {
			process = new ProcessBuilder("/bin/sh", "-c", command).directory(workingDirectory.toFile())
				.redirectErrorStream(true)
				.start();
		}
		catch (IOException ex) {
			return new VerificationResult(false, "cannot start the verification command: " + ex.getMessage());
		}
		try (ExecutorService drain = Executors.newVirtualThreadPerTaskExecutor()) {
			Future<String> output = drain.submit(() -> readBounded(process));
			boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
			if (!finished) {
				process.descendants().forEach(ProcessHandle::destroyForcibly);
				process.destroyForcibly();
				return new VerificationResult(false,
						"verification command timed out after " + timeoutSeconds + "s\n" + bounded(output));
			}
			int exit = process.exitValue();
			return new VerificationResult(exit == 0, trim(bounded(output)));
		}
		finally {
			if (process.isAlive()) {
				process.descendants().forEach(ProcessHandle::destroyForcibly);
				process.destroyForcibly();
			}
		}
	}

	private static String readBounded(Process process) {
		StringBuilder collected = new StringBuilder();
		try (Stream<String> lines = process.inputReader(StandardCharsets.UTF_8).lines()) {
			lines.limit(400).forEach(line -> {
				if (collected.length() < MAX_OUTPUT_CHARS) {
					collected.append(line).append('\n');
				}
			});
		}
		return collected.toString();
	}

	private static String bounded(Future<String> output) {
		try {
			return output.get(5, TimeUnit.SECONDS);
		}
		catch (Exception ex) {
			return "";
		}
	}

	private Path createSandbox(Path root) throws InterruptedException {
		try {
			Path sandboxParent = Files.createTempDirectory("stm-swarm-verify");
			if (Files.isDirectory(root.resolve(".git")) && hasGit()) {
				Path worktree = sandboxParent.resolve("worktree");
				Process process = new ProcessBuilder("git", "worktree", "add", "--detach", worktree.toString(), "HEAD")
					.directory(root.toFile())
					.redirectErrorStream(true)
					.start();
				if (process.waitFor(60, TimeUnit.SECONDS) && process.exitValue() == 0) {
					return worktree;
				}
				log.warn("git worktree unavailable for verification, falling back to a hardlink copy");
			}
			Path copy = sandboxParent.resolve("copy");
			copyTree(root, copy);
			return copy;
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot create the verification sandbox", ex);
		}
	}

	private void copyTree(Path source, Path target) throws IOException {
		try (Stream<Path> walk = Files.walk(source)) {
			for (Path path : walk.toList()) {
				Path relative = source.relativize(path);
				String key = relative.toString().replace('\\', '/');
				if (key.startsWith(".git") || key.startsWith("target") || key.startsWith("logs")) {
					continue;
				}
				Path destination = target.resolve(relative);
				if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
					Files.createDirectories(destination);
				}
				else if (Files.isRegularFile(path)) {
					Files.createDirectories(destination.getParent());
					Files.copy(path, destination);
				}
			}
		}
	}

	private void writeStaged(Path sandbox, Map<String, String> staged) throws IOException {
		for (Map.Entry<String, String> entry : staged.entrySet()) {
			Path target = sandbox.resolve(entry.getKey()).normalize();
			if (!target.startsWith(sandbox)) {
				throw new IllegalArgumentException("Staged key escapes the workspace: " + entry.getKey());
			}
			if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
				Files.delete(target);
			}
			Files.createDirectories(target.getParent());
			Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
		}
	}

	private void cleanup(Path root, Path sandbox, boolean worktree) {
		if (sandbox == null) {
			return;
		}
		try {
			if (worktree) {
				new ProcessBuilder("git", "worktree", "remove", "--force", sandbox.toString()).directory(root.toFile())
					.redirectErrorStream(true)
					.start()
					.waitFor(60, TimeUnit.SECONDS);
			}
			try (Stream<Path> walk = Files.walk(sandbox)) {
				walk.sorted(Comparator.reverseOrder()).forEach(path -> {
					try {
						Files.deleteIfExists(path);
					}
					catch (IOException ignored) {
					}
				});
			}
		}
		catch (IOException | InterruptedException ignored) {
			if (Thread.currentThread().isInterrupted()) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static boolean hasGit() {
		return Files.isExecutable(Paths.get("/usr/bin/git")) || Files.isExecutable(Paths.get("/bin/git"))
				|| Files.isExecutable(Paths.get("/usr/local/bin/git"));
	}

	private static String trim(String output) {
		if (output.length() <= MAX_OUTPUT_CHARS) {
			return output;
		}
		return output.substring(0, MAX_OUTPUT_CHARS) + "\n... (truncated)";
	}

}
