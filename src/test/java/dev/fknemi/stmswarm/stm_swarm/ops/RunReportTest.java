package dev.fknemi.stmswarm.stm_swarm.ops;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class RunReportTest {

	@Test
	void writesOneEntryPerTask(@TempDir Path dir) {
		RunReport report = new RunReport(dir.resolve("run-report.json").toString());

		Path file = report.write(List.of(
				new RunReport.Entry("Agent-A", "add a guard", "Committed", List.of("src/A.java"), "txn-1"),
				new RunReport.Entry("Agent-B", "add a test", "Abandoned", List.of(), "")));

		assertThat(file).content()
			.contains("\"agentId\" : \"Agent-A\"")
			.contains("\"outcome\" : \"Committed\"")
			.contains("\"outcome\" : \"Abandoned\"")
			.contains("\"tasks\" : [");
	}

}
