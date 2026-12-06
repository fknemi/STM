package dev.fknemi.stmswarm.stm_swarm.publish;

import java.nio.file.Path;
import java.util.Map;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class PatchPublisherTest {

	private static final String FILE = "src/App.java";

	@Test
	void writesTheProposedFilesDiffAndManifest(@TempDir Path runs) throws Exception {
		SharedEnvironment environment = new SharedEnvironment(Map.of(FILE, "class App {}\n"));
		PatchPublisher publisher = new PatchPublisher(runs.toString());

		Path run = publisher.publish("txn-1", new AgentTask("Agent-A", "add field", java.util.Set.of(FILE)),
				Map.of(FILE, "class App { int x; }\n"), environment);

		assertThat(run).isEqualTo(runs.resolve("txn-1"));
		assertThat(run.resolve("files").resolve(FILE)).hasContent("class App { int x; }\n");
		assertThat(run.resolve("change.diff")).content().contains("- class App {}").contains("+ class App { int x; }");
		assertThat(run.resolve("manifest.json")).content().contains("\"agentId\" : \"Agent-A\"")
			.contains("\"files\" : [ \"" + FILE + "\" ]");
	}

	@Test
	void keysThatEscapeTheRunDirectoryAreSkipped(@TempDir Path runs) throws Exception {
		SharedEnvironment environment = new SharedEnvironment(Map.of(FILE, "class App {}\n"));
		PatchPublisher publisher = new PatchPublisher(runs.toString());

		Path run = publisher.publish("txn-2", new AgentTask("Agent-A", "escape", java.util.Set.of()),
				Map.of("../../escape.java", "nope"), environment);

		assertThat(run.resolve("../../escape.java").normalize()).doesNotExist();
	}

}
