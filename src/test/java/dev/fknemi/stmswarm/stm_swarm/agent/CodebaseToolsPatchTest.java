package dev.fknemi.stmswarm.stm_swarm.agent;

import java.util.Map;
import java.util.Set;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodebaseToolsPatchTest {

	private static final String FILE = "src/App.java";

	private final SharedEnvironment environment = new SharedEnvironment(Map.of(FILE, """
			class App {
				int value = 1;

				int read() {
					return value;
				}
			}
			"""));

	private final CodebaseTools tools = new CodebaseTools(0.8, 1);

	@AfterEach
	void clearShadow() {
		ShadowContextHolder.clear();
	}

	@Test
	void patchReplacesTheGivenTextAndStagesTheResult() {
		ShadowContext shadow = environment.snapshot(Set.of(FILE));
		ShadowContextHolder.set(shadow);

		tools.stagePatch(FILE, "int value = 1;", "int value = 2;");

		assertThat(shadow.getStagedWrites().get(FILE)).contains("int value = 2;");
		assertThat(environment.getValue(FILE)).contains("int value = 1;");
	}

	@Test
	void patchWorksOnTopOfAPreviouslyStagedEdit() {
		ShadowContext shadow = environment.snapshot(Set.of(FILE));
		ShadowContextHolder.set(shadow);
		CodebaseTools unguarded = new CodebaseTools(0, 1);

		unguarded.stageEdit(FILE, "class App { }");
		unguarded.stagePatch(FILE, "class App { }", "class App { int x; }");

		assertThat(shadow.getStagedWrites().get(FILE)).isEqualTo("class App { int x; }");
	}

	@Test
	void lineRangeReadsReturnOnlyTheRequestedWindow() {
		ShadowContextHolder.set(environment.snapshot(Set.of(FILE)));

		String window = tools.readFileLines(FILE, 3, 5);

		assertThat(window.lines()).hasSize(3);
		assertThat(window).doesNotContain("class App");
	}

	@Test
	void lineRangeOutsideTheFileIsRejected() {
		ShadowContextHolder.set(environment.snapshot(Set.of(FILE)));

		assertThatThrownBy(() -> tools.readFileLines(FILE, 40, 50))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("outside");
	}

	@Test
	void patchRefusesAnAmbiguousAnchor() {
		SharedEnvironment duplicated = new SharedEnvironment(Map.of(FILE, "class App {\n\tint x = 1;\n\tint y = 1;\n}\n"));
		ShadowContextHolder.set(duplicated.snapshot(Set.of(FILE)));

		assertThatThrownBy(() -> tools.stagePatch(FILE, "= 1;", "= 2;"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("anchor is unique");
	}

	@Test
	void stageEditRefusesEmptyContent() {
		ShadowContextHolder.set(environment.snapshot(Set.of(FILE)));

		assertThatThrownBy(() -> tools.stageEdit(FILE, "   \n"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("empty content");
	}

	@Test
	void identicalStagingIsReportedAsNoChange() {
		ShadowContext shadow = environment.snapshot(Set.of(FILE));
		ShadowContextHolder.set(shadow);
		String original = shadow.read(FILE).value();

		assertThat(tools.stageEdit(FILE, original)).contains("no change");
		assertThat(shadow.getStagedWrites()).isEmpty();
	}

	@Test
	void readFileIsTruncatedForLargeFiles() {
		SharedEnvironment large = new SharedEnvironment(Map.of(FILE, "x".repeat(200)));
		ShadowContextHolder.set(large.snapshot(Set.of(FILE)));
		CodebaseTools bounded = new CodebaseTools(0.8, 40, 50, 200);

		assertThat(bounded.readFile(FILE)).contains("truncated").hasSizeLessThan(200);
	}

	@Test
	void patchRejectsTextThatIsNotInTheFile() {
		ShadowContextHolder.set(environment.snapshot(Set.of(FILE)));

		assertThatThrownBy(() -> tools.stagePatch(FILE, "no such text", "x"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("does not appear");
	}

	@Test
	void stageEditRefusesToRewriteMostOfALargeFile() {
		StringBuilder big = new StringBuilder("class Big {\n");
		for (int i = 0; i < 80; i++) {
			big.append("\tint field").append(i).append(" = ").append(i).append(";\n");
		}
		big.append("}\n");
		SharedEnvironment large = new SharedEnvironment(Map.of(FILE, big.toString()));
		ShadowContextHolder.set(large.snapshot(Set.of(FILE)));
		CodebaseTools guarded = new CodebaseTools(0.5, 40);

		assertThatThrownBy(() -> guarded.stageEdit(FILE, "class Big { }\n"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("stagePatch");
	}

}
