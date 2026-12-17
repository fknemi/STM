package dev.fknemi.stmswarm.stm_swarm.ops;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class RunReport {

	private static final Logger log = LoggerFactory.getLogger(RunReport.class);

	public record Entry(String agentId, String instruction, String outcome, List<String> files,
			String transactionId) {
	}

	private final Path file;

	private final ObjectMapper mapper = new ObjectMapper();

	public RunReport(@Value("${stmswarm.report.file:logs/run-report.json}") String file) {
		this.file = Path.of(file).toAbsolutePath().normalize();
	}

	public Path write(List<Entry> entries) {
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Map<String, Object> report = new LinkedHashMap<>();
			report.put("generatedAt", Instant.now().toString());
			report.put("tasks", entries);
			Files.writeString(file, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report),
					StandardCharsets.UTF_8);
			log.info("run report written to {} ({} task(s))", file, entries.size());
			entries.forEach(entry -> log.info("  {} -> {} {}", entry.agentId(), entry.outcome(), entry.files()));
			return file;
		}
		catch (IOException ex) {
			log.error("cannot write the run report to {}: {}", file, ex.getMessage());
			return file;
		}
	}

	public Path file() {
		return file;
	}

}
