package dev.fknemi.stmswarm.stm_swarm.demo;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;

public final class TaskFile {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private TaskFile() {
	}

	public static List<AgentTask> read(Path file) {
		try {
			JsonNode root = MAPPER.readTree(Files.readString(file));
			if (!root.isArray()) {
				throw new IllegalArgumentException(file + " must contain a JSON array of tasks");
			}
			List<AgentTask> tasks = new ArrayList<>();
			int index = 0;
			for (JsonNode node : root) {
				index++;
				String instruction = node.path("instruction").asText("").strip();
				if (instruction.isEmpty()) {
					throw new IllegalArgumentException("task " + index + " has no instruction");
				}
				String agentId = node.path("agentId").asText("Agent-" + index);
				List<String> keys = new ArrayList<>();
				node.path("keys").forEach(key -> keys.add(key.asText()));
				tasks.add(new AgentTask(agentId, instruction, Set.copyOf(keys)));
			}
			if (tasks.isEmpty()) {
				throw new IllegalArgumentException(file + " contains no tasks");
			}
			return tasks;
		}
		catch (IOException ex) {
			throw new IllegalStateException("cannot read " + file, ex);
		}
	}

}
