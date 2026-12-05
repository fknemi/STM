package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "stmswarm.workspace.mode", havingValue = "filesystem")
public class WorkspaceGuard {

	public WorkspaceGuard(FileSystemStore store,
			@Value("${stmswarm.workspace.require-clean:true}") boolean requireClean) {
		if (!requireClean) {
			return;
		}
		Path root = store.root();
		if (!Files.isDirectory(root.resolve(".git"))) {
			return;
		}
		String status = run(List.of("git", "-C", root.toString(), "status", "--porcelain"));
		if (status == null) {
			return;
		}
		if (!status.isBlank()) {
			String preview = status.lines().limit(5).reduce("", (left, right) -> left + "\n  " + right);
			throw new IllegalStateException("workspace has uncommitted changes, commit or stash them first:"
					+ preview + "\n(set stmswarm.workspace.require-clean=false to override)");
		}
	}

	private String run(List<String> command) {
		try {
			Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
			String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
			if (!process.waitFor(60, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				return null;
			}
			return process.exitValue() == 0 ? output : null;
		}
		catch (IOException ex) {
			return null;
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			return null;
		}
	}

}
