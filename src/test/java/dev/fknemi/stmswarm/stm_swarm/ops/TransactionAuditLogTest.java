package dev.fknemi.stmswarm.stm_swarm.ops;

import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = { "stmswarm.audit.enabled=true",
		"stmswarm.audit.file=target/test-audit/transactions.jsonl" })
class TransactionAuditLogTest {

	@Autowired
	private AgentTransactionOrchestrator orchestrator;

	@Autowired
	private TransactionAuditLog auditLog;

	@Test
	void everyTransactionOutcomeIsAppendedAsOneJsonLine() throws Exception {
		String agentId = "audit-" + UUID.randomUUID();

		orchestrator.submit(new AgentTask(agentId, "audit probe", Set.of(MockCodebase.AUTH_SERVICE)))
			.get(30, TimeUnit.SECONDS);

		assertThat(auditLog.file()).exists();
		List<String> lines = Files.readAllLines(auditLog.file());
		assertThat(lines).anySatisfy(line -> assertThat(line).contains("\"agentId\":\"" + agentId + "\"")
			.contains("\"outcome\":\"committed\"")
			.contains("\"attempt\":1")
			.contains(MockCodebase.AUTH_SERVICE)
			.contains("\"durationMillis\":"));
	}

}
