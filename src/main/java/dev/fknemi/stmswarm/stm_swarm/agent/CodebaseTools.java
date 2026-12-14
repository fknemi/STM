package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.List;

import dev.fknemi.stmswarm.stm_swarm.rollback.DiffBuilder;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class CodebaseTools {

	private final DiffBuilder diffBuilder = new DiffBuilder();

	private final double maxChurn;

	private final int minLines;

	private final int maxReadChars;

	private final int maxListedFiles;

	@Autowired
	public CodebaseTools(@Value("${stmswarm.edit.max-churn:0.8}") double maxChurn,
			@Value("${stmswarm.edit.min-lines:40}") int minLines,
			@Value("${stmswarm.edit.max-read-chars:6000}") int maxReadChars,
			@Value("${stmswarm.edit.max-listed-files:200}") int maxListedFiles) {
		this.maxChurn = maxChurn;
		this.minLines = minLines;
		this.maxReadChars = maxReadChars;
		this.maxListedFiles = maxListedFiles;
	}

	public CodebaseTools(double maxChurn, int minLines) {
		this(maxChurn, minLines, 6000, 200);
	}

	@Tool(description = "Read the current content of a file from this agent's private snapshot of the codebase.")
	public String readFile(@ToolParam(description = "file key, for example auth/service.java") String filename) {
		String content = requireShadow().read(filename).value();
		if (content.length() <= maxReadChars) {
			return content;
		}
		return content.substring(0, maxReadChars) + "\n... (" + (content.length() - maxReadChars)
				+ " more characters truncated; edit with stagePatch instead of rewriting the whole file)\n";
	}

	@Tool(description = "Read a line range of a file from this agent's snapshot, for files too large to read whole.")
	public String readFileLines(@ToolParam(description = "file key") String filename,
			@ToolParam(description = "first line to read, 1-based") int fromLine,
			@ToolParam(description = "last line to read, inclusive") int toLine) {
		List<String> lines = requireShadow().read(filename).value().lines().toList();
		int from = Math.max(1, fromLine);
		int to = Math.min(lines.size(), toLine);
		if (from > to) {
			throw new IllegalArgumentException(
					"line range " + fromLine + ".." + toLine + " is outside " + filename + " (" + lines.size()
							+ " lines)");
		}
		return String.join("\n", lines.subList(from - 1, to));
	}

	@Tool(description = "Replace every occurrence of oldText with newText in a file. Prefer this over stageEdit for small changes.")
	public String stagePatch(@ToolParam(description = "file key, for example auth/service.java") String filename,
			@ToolParam(description = "exact text to replace, copied from the file content") String oldText,
			@ToolParam(description = "replacement text") String newText) {
		ShadowContext shadow = requireShadow();
		String current = stagedOrSnapshot(shadow, filename);
		if (oldText.isEmpty()) {
			throw new IllegalArgumentException("oldText must not be empty");
		}
		long matches = countOccurrences(current, oldText);
		if (matches == 0) {
			throw new IllegalArgumentException("oldText does not appear in " + filename);
		}
		if (matches > 1) {
			throw new IllegalArgumentException("oldText appears " + matches + " times in " + filename
					+ "; include more surrounding text so the anchor is unique");
		}
		String patched = current.replace(oldText, newText);
		if (patched.equals(shadow.read(filename).value())) {
			return "no change: " + filename + " already contains that text";
		}
		shadow.stageWrite(filename, patched);
		return "patched " + filename;
	}

	@Tool(description = "Stage a full replacement of a file's content. The edit lands only if the transaction commits.")
	public String stageEdit(@ToolParam(description = "file key, for example auth/service.java") String filename,
			@ToolParam(description = "complete new content of the file") String newContent) {
		ShadowContext shadow = requireShadow();
		String current = stagedOrSnapshot(shadow, filename);
		guardChurn(filename, current, newContent);
		if (current.equals(newContent)) {
			return "no change: " + filename + " already has that content";
		}
		shadow.stageWrite(filename, newContent);
		return "staged " + filename;
	}

	@Tool(description = "List the files available in this agent's snapshot.")
	public List<String> listFiles() {
		return requireShadow().getAllowedKeys().stream().sorted().limit(maxListedFiles).toList();
	}

	private static long countOccurrences(String content, String needle) {
		long count = 0;
		int index = content.indexOf(needle);
		while (index >= 0) {
			count++;
			index = content.indexOf(needle, index + needle.length());
		}
		return count;
	}

	private String stagedOrSnapshot(ShadowContext shadow, String filename) {
		String staged = shadow.getStagedWrites().get(filename);
		return staged != null ? staged : shadow.read(filename).value();
	}

	private void guardChurn(String filename, String before, String after) {
		if (maxChurn <= 0 || before.equals(after)) {
			return;
		}
		long lines = Math.max(1, before.lines().count());
		long changed = diffBuilder.diff(before, after).lines().filter(line -> line.startsWith("- ")).count();
		double churn = (double) changed / lines;
		if (lines >= minLines && churn > maxChurn) {
			throw new IllegalArgumentException("Refusing to rewrite " + filename + ": " + Math.round(churn * 100)
					+ "% of its " + lines + " lines would change. Use stagePatch for targeted edits.");
		}
		if (lines < minLines && lines > 3 && changed >= lines) {
			throw new IllegalArgumentException(
					"Refusing to replace every line of " + filename + ". Use stagePatch for targeted edits.");
		}
	}

	private ShadowContext requireShadow() {
		ShadowContext shadow = ShadowContextHolder.get();
		if (shadow == null) {
			throw new IllegalStateException(
					"No ShadowContext on the current thread: the agent must run inside @AgentTransactional");
		}
		return shadow;
	}

}
