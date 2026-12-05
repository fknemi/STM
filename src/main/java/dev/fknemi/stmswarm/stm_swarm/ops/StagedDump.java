package dev.fknemi.stmswarm.stm_swarm.ops;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class StagedDump {

	private static final Logger log = LoggerFactory.getLogger(StagedDump.class);

	private final Path outputDir;

	public StagedDump(@Value("${stmswarm.dry-run.dir:logs/staged}") String outputDir) {
		this.outputDir = Path.of(outputDir).toAbsolutePath().normalize();
	}

	public Path directory() {
		return outputDir;
	}

	public void write(Map<String, String> staged) {
		staged.forEach((key, content) -> {
			Path target = outputDir.resolve(key).normalize();
			if (!target.startsWith(outputDir)) {
				log.warn("skipping {} - it escapes the dry-run directory", key);
				return;
			}
			try {
				Files.createDirectories(target.getParent());
				Files.writeString(target, content);
			}
			catch (IOException ex) {
				log.error("failed to write {}: {}", key, ex.getMessage());
			}
		});
		log.info("dry run: staged content written to {}", outputDir);
	}

}
