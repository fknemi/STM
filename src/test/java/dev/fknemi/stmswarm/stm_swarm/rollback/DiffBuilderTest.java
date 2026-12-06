package dev.fknemi.stmswarm.stm_swarm.rollback;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DiffBuilderTest {

	private final DiffBuilder diffBuilder = new DiffBuilder();

	@Test
	void identicalContentProducesNoDiff() {
		assertThat(diffBuilder.diff("a\nb\n", "a\nb\n")).isEmpty();
	}

	@Test
	void oneChangedLineBecomesAnAdjacentRemoveAndAddPair() {
		String diff = diffBuilder.diff("class A {\n\tint x = 1;\n}", "class A {\n\tint x = 2;\n}");

		assertThat(diff).isEqualTo("  class A {\n- \tint x = 1;\n+ \tint x = 2;\n  }\n");
	}

	@Test
	void insertedLineIsMarkedAsAnAddition() {
		String diff = diffBuilder.diff("a\nb", "a\nb\nc");

		assertThat(diff).isEqualTo("  a\n  b\n+ c\n");
	}

	@Test
	void removedLineIsMarkedAsARemoval() {
		String diff = diffBuilder.diff("a\nb\nc", "a\nc");

		assertThat(diff).isEqualTo("  a\n- b\n  c\n");
	}

	@Test
	void multiLineChangeProducesSeparateHunksInOneDiff() {
		String before = "header\nold one\nunchanged\nold two\nfooter";
		String after = "header\nnew one\nunchanged\nnew two\nfooter";

		String diff = diffBuilder.diff(before, after);

		assertThat(diff).isEqualTo("  header\n- old one\n+ new one\n  unchanged\n- old two\n+ new two\n  footer\n");
	}

	@Test
	void emptyContentIsHandled() {
		assertThat(diffBuilder.diff("", "a\nb")).isEqualTo("+ a\n+ b\n");
		assertThat(diffBuilder.diff("a\nb", "")).isEqualTo("- a\n- b\n");
	}

}
