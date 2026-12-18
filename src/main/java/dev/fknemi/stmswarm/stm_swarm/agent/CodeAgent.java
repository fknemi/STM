package dev.fknemi.stmswarm.stm_swarm.agent;

import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import dev.fknemi.stmswarm.stm_swarm.stm.annotation.AgentTransactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "stmswarm.agent.mode", havingValue = "llm")
public class CodeAgent implements Agent {

	private static final Logger log = LoggerFactory.getLogger(CodeAgent.class);

	private static final String SYSTEM_PROMPT = """
			You are one autonomous agent among several editing the same shared codebase in parallel.
			Every file you read comes from a private snapshot taken before you started, so your view may
			be stale by the time you finish. Use readFile to inspect a file, stageEdit to propose a full
			replacement, and listFiles to see which files are in your snapshot.
			Your staged edits land atomically only if no file you read was changed by another agent in the
			meantime. If something changed, your work is discarded and you are asked again with a diff of
			what happened, so re-read the files before editing.
			You must call stageEdit at least once, with the complete new content of the file you changed.
			Do not answer with prose instead of a tool call; a reply without a stageEdit call is discarded.
			Only the tools listed in this request exist. Never call any other tool, and never invent one
			such as "search": an unknown tool name makes the provider reject the whole call.
			Always pass the exact parameter names from each tool schema, for example readFile(filename="path").
			After staging, reply with a short description of the edit.
			""";

	private static final String RETRY_PROMPT = """

			You did not call stageEdit. Call stageEdit now with the complete new content of the file.
			""";

	private final ChatClient chatClient;

	private final CodebaseTools codebaseTools;

	private final boolean noThink;

	public CodeAgent(ChatClient.Builder chatClientBuilder, CodebaseTools codebaseTools,
			@Value("${stmswarm.agent.no-think:false}") boolean noThink,
			@Value("${spring.ai.openai.base-url:unset}") String baseUrl,
			@Value("${spring.ai.openai.chat.options.model:unset}") String model) {
		this.chatClient = chatClientBuilder.build();
		this.codebaseTools = codebaseTools;
		this.noThink = noThink;
		log.info("reasoning with {} at {}", model, baseUrl);
	}

	@Override
	@AgentTransactional
	public TaskResult run(AgentTask task) {
		String plan = call(task.instruction());
		log.info("[{}] plan: {}", task.agentId(), plan);
		if (stagedNothing()) {
			log.warn("[{}] answered without staging an edit, asking once more", task.agentId());
			String retried = call(task.instruction() + RETRY_PROMPT);
			log.info("[{}] plan after retry: {}", task.agentId(), retried);
			if (stagedNothing()) {
				throw new IllegalStateException(task.agentId() + " answered twice without staging an edit");
			}
		}
		return null;
	}

	private String call(String instruction) {
		try {
			return request(instruction);
		}
		catch (NonTransientAiException ex) {
			if (ex.getMessage() == null || !ex.getMessage().contains("tool call validation failed")) {
				throw ex;
			}
			log.warn("model produced a malformed tool call, asking once more");
			return request(instruction + "\n\nYour previous tool call was malformed. Pass the exact parameters "
					+ "named in the tool schema, for example readFile(filename=\"path\").");
		}
	}

	private String request(String instruction) {
		return chatClient.prompt()
			.system(SYSTEM_PROMPT)
			.user(noThink ? instruction + "\n\n/no_think" : instruction)
			.tools(this.codebaseTools)
			.call()
			.content();
	}

	private boolean stagedNothing() {
		ShadowContext shadow = ShadowContextHolder.get();
		return shadow == null || shadow.getStagedWrites().isEmpty();
	}

}
