package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class ToolCallbackContractTest {

	private static final String AUTH = MockCodebase.AUTH_SERVICE;

	private final SharedEnvironment environment = new SharedEnvironment(Map.of(AUTH, "global v0"));

	private final CodebaseTools tools = new CodebaseTools(0.8, 40);

	private final ToolCallback[] callbacks = ToolCallbacks.from(tools);

	@AfterEach
	void clearShadow() {
		ShadowContextHolder.clear();
	}

	@Test
	void springAiTranslatesEveryToolIntoAFunctionDeclaration() {
		assertThat(callbacks).extracting(callback -> callback.getToolDefinition().name())
			.containsExactlyInAnyOrder("readFile", "readFileLines", "stageEdit", "stagePatch", "listFiles");
		assertThat(callback("readFile").getToolDefinition().inputSchema()).contains("filename");
		assertThat(callback("stageEdit").getToolDefinition().inputSchema()).contains("filename", "newContent");
	}

	@Test
	void callbackInvocationReadsTheCallingThreadsShadow() {
		ShadowContextHolder.set(environment.snapshot(Set.of(AUTH)));
		ShadowContext competitor = environment.snapshot(Set.of(AUTH));
		competitor.stageWrite(AUTH, "global v1");
		environment.commitIfClean(competitor);

		String result = callback("readFile").call("{\"filename\":\"" + AUTH + "\"}");

		assertThat(result).isEqualTo("\"global v0\"");
		assertThat(environment.getValue(AUTH)).isEqualTo("global v1");
	}

	@Test
	void callbackInvocationStagesEditsIntoTheShadowOnly() {
		ShadowContext shadow = environment.snapshot(Set.of(AUTH));
		ShadowContextHolder.set(shadow);

		String result = callback("stageEdit")
			.call("{\"filename\":\"" + AUTH + "\",\"newContent\":\"rewritten by the model\"}");

		assertThat(result).isEqualTo("\"staged " + AUTH + "\"");
		assertThat(shadow.getStagedWrites()).containsEntry(AUTH, "rewritten by the model");
		assertThat(environment.getValue(AUTH)).isEqualTo("global v0");
		assertThat(environment.getVersion(AUTH)).isZero();
	}

	@Test
	void callbackInvocationFailsLoudlyWhenTheAspectDidNotRun() {
		Throwable thrown = catchThrowable(() -> callback("readFile").call("{\"filename\":\"" + AUTH + "\"}"));

		assertThat(thrown).isNotNull();
		assertThat(rootMessage(thrown)).contains("@AgentTransactional");
	}

	private ToolCallback callback(String name) {
		return Arrays.stream(callbacks)
			.filter(callback -> callback.getToolDefinition().name().equals(name))
			.findFirst()
			.orElseThrow();
	}

	private static String rootMessage(Throwable thrown) {
		Throwable current = thrown;
		while (current.getCause() != null) {
			current = current.getCause();
		}
		return String.valueOf(current.getMessage());
	}

}
