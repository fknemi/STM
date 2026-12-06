package dev.fknemi.stmswarm.stm_swarm.publish;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.rollback.DiffBuilder;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PatchPublisher {

	private static final Logger log = LoggerFactory.getLogger(PatchPublisher.class);

	private final Path runsDirectory;

	private final DiffBuilder diffBuilder = new DiffBuilder();

	private final ObjectMapper mapper = new ObjectMapper();

	public PatchPublisher(@Value("${stmswarm.publish.dir:logs/runs}") String runsDirectory) {
		this.runsDirectory = Path.of(runsDirectory).toAbsolutePath().normalize();
	}

	public Path publish(String transactionId, AgentTask task, Map<String, String> staged,
			SharedEnvironment environment) {
		Path runDirectory = runsDirectory.resolve(transactionId).normalize();
		if (!runDirectory.startsWith(runsDirectory)) {
			throw new IllegalArgumentException("Run directory escapes the publish root");
		}
		List<String> files = new ArrayList<>();
		StringBuilder diff = new StringBuilder();
		try {
			for (Map.Entry<String, String> entry : staged.entrySet()) {
				Path target = runDirectory.resolve("files").resolve(entry.getKey()).normalize();
				if (!target.startsWith(runDirectory)) {
					log.warn("skipping {} - it escapes the run directory", entry.getKey());
					continue;
				}
				Files.createDirectories(target.getParent());
				Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
				files.add(entry.getKey());
				diff.append("--- a/").append(entry.getKey()).append('\n');
				diff.append("+++ b/").append(entry.getKey()).append('\n');
				diff.append(diffBuilder.diff(environment.getValue(entry.getKey()), entry.getValue()));
			}
			Files.createDirectories(runDirectory);
			Files.writeString(runDirectory.resolve("change.diff"), diff.toString(), StandardCharsets.UTF_8);
			Map<String, Object> manifest = new LinkedHashMap<>();
			manifest.put("transactionId", transactionId);
			manifest.put("agentId", task.agentId());
			manifest.put("attempt", task.attempt());
			manifest.put("instruction", task.instruction());
			manifest.put("files", files);
			manifest.put("publishedAt", java.time.Instant.now().toString());
			Files.writeString(runDirectory.resolve("manifest.json"), mapper.writerWithDefaultPrettyPrinter()
				.writeValueAsString(manifest), StandardCharsets.UTF_8);
			log.info("proposal written to {} ({} file(s))", runDirectory, files.size());
			return runDirectory;
		}
		catch (IOException ex) {
			throw new IllegalStateException("Cannot publish the proposal to " + runDirectory, ex);
		}
	}

	public Path runsDirectory() {
		return runsDirectory;
	}

}
