package dev.fknemi.stmswarm.stm_swarm.demo;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaskFileTest {

	@Test
	void readsAgentInstructionAndKeys(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("tasks.json");
		Files.writeString(file, """
				[
				  {"agentId": "Agent-A", "instruction": "rename validateToken", "keys": ["src/A.java"]},
				  {"instruction": "add a guard"}
				]
				""");

		List<AgentTask> tasks = TaskFile.read(file);

		assertThat(tasks).hasSize(2);
		assertThat(tasks.get(0).agentId()).isEqualTo("Agent-A");
		assertThat(tasks.get(0).keys()).containsExactly("src/A.java");
		assertThat(tasks.get(1).agentId()).isEqualTo("Agent-2");
		assertThat(tasks.get(1).keys()).isEmpty();
	}

	@Test
	void rejectsATaskWithoutInstruction(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("tasks.json");
		Files.writeString(file, "[{\"agentId\": \"Agent-A\"}]");

		assertThatThrownBy(() -> TaskFile.read(file)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("no instruction");
	}

	@Test
	void rejectsAFileThatIsNotAnArray(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("tasks.json");
		Files.writeString(file, "{\"instruction\": \"single\"}");

		assertThatThrownBy(() -> TaskFile.read(file)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("JSON array");
	}

}
