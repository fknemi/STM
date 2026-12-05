package dev.fknemi.stmswarm.stm_swarm.ops;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TransactionAuditLog {

	private static final Logger log = LoggerFactory.getLogger(TransactionAuditLog.class);

	private final boolean enabled;

	private final Path file;

	private final ObjectMapper mapper = new ObjectMapper();

	private final Object lock = new Object();

	private BufferedWriter writer;

	public TransactionAuditLog(@Value("${stmswarm.audit.enabled:true}") boolean enabled,
			@Value("${stmswarm.audit.file:logs/stm-swarm-audit.jsonl}") String file) {
		this.enabled = enabled;
		this.file = Path.of(file).toAbsolutePath();
	}

	@PostConstruct
	void open() {
		if (!enabled) {
			log.info("transaction audit disabled");
			return;
		}
		try {
			Path parent = file.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
					StandardOpenOption.APPEND);
			log.info("transaction audit writing to {}", file);
		}
		catch (IOException ex) {
			throw new IllegalStateException("Cannot open the transaction audit log at " + file, ex);
		}
	}

	public void record(AuditEntry entry) {
		if (!enabled) {
			return;
		}
		try {
			String line = mapper.writeValueAsString(entry);
			synchronized (lock) {
				writer.write(line);
				writer.newLine();
				writer.flush();
			}
		}
		catch (IOException ex) {
			log.error("Failed to append audit entry for txn={}", entry.transactionId(), ex);
		}
	}

	public Path file() {
		return file;
	}

	@PreDestroy
	void close() {
		if (writer == null) {
			return;
		}
		synchronized (lock) {
			try {
				writer.close();
			}
			catch (IOException ex) {
				log.warn("Failed to close the audit log", ex);
			}
		}
	}

}
