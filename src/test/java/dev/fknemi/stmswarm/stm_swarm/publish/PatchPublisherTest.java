package dev.fknemi.stmswarm.stm_swarm.publish;

import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class PatchPublisherTest {

	private static final String FILE = "src/App.java";

	private static final AgentTask TASK = new AgentTask("Agent-A", "add a field", Set.of(FILE));

	@Test
	void writesTheProposedFilesDiffAndManifest(@TempDir Path runs) {
		PatchPublisher publisher = new PatchPublisher(runs.toString());

		Path run = publisher.publish("txn-1", TASK, Map.of(FILE, "class App { int x; }\n"),
				Map.of(FILE, "class App {}\n"));

		assertThat(run).isEqualTo(runs.resolve("txn-1"));
		assertThat(run.resolve("files").resolve(FILE)).hasContent("class App { int x; }\n");
		assertThat(run.resolve("change.diff")).content()
			.contains("- class App {}")
			.contains("+ class App { int x; }");
		assertThat(run.resolve("manifest.json")).content()
			.contains("\"agentId\" : \"Agent-A\"")
			.contains("\"files\" : [ \"" + FILE + "\" ]");
	}

	@Test
	void theDiffUsesTheSnapshotEvenAfterTheWriteWasApplied(@TempDir Path runs) {
		PatchPublisher publisher = new PatchPublisher(runs.toString());

		Path run = publisher.publish("txn-3", TASK, Map.of(FILE, "class App { int x; }\n"),
				Map.of(FILE, "class App {}\n"));

		assertThat(run.resolve("change.diff")).content().contains("- class App {}");
	}

	@Test
	void keysThatEscapeTheRunDirectoryAreSkipped(@TempDir Path runs) {
		PatchPublisher publisher = new PatchPublisher(runs.toString());

		Path run = publisher.publish("txn-2", new AgentTask("Agent-A", "escape", Set.of()),
				Map.of("../../escape.java", "nope"), Map.of());

		assertThat(run.resolve("../../escape.java").normalize()).doesNotExist();
	}

}
