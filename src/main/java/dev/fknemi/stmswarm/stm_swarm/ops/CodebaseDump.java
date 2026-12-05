package dev.fknemi.stmswarm.stm_swarm.ops;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CodebaseDump {

	private static final Logger log = LoggerFactory.getLogger(CodebaseDump.class);

	private final Path outputDir;

	private final boolean enabled;

	public CodebaseDump(@Value("${stmswarm.demo.output-dir:logs/demo-codebase}") String outputDir,
			@Value("${stmswarm.workspace.mode:memory}") String workspaceMode) {
		this.outputDir = Path.of(outputDir).toAbsolutePath().normalize();
		this.enabled = !"filesystem".equalsIgnoreCase(workspaceMode);
	}

	public Path directory() {
		return outputDir;
	}

	public boolean enabled() {
		return enabled;
	}

	public void write(SharedEnvironment environment) {
		if (!enabled) {
			return;
		}
		for (String key : environment.keys()) {
			Path target = outputDir.resolve(key).normalize();
			if (!target.startsWith(outputDir)) {
				log.warn("skipping {} - it escapes the output directory", key);
				continue;
			}
			try {
				Path parent = target.getParent();
				if (parent != null) {
					Files.createDirectories(parent);
				}
				Files.writeString(target, environment.getValue(key));
			}
			catch (IOException ex) {
				log.error("failed to write {} to {}: {}", key, target, ex.getMessage());
				return;
			}
		}
		log.info("committed codebase written to {}", outputDir);
	}

}
