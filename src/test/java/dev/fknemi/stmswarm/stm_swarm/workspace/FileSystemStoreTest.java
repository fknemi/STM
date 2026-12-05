package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FileSystemStoreTest {

	private FileSystemStore store(Path root) {
		return new FileSystemStore(root, List.of("**/*.java", "**/*.xml"), List.of("target/**", ".git/**"),
				1024);
	}

	@Test
	void indexHonoursIncludeAndExcludeGlobs(@TempDir Path root) throws Exception {
		Files.createDirectories(root.resolve("src"));
		Files.createDirectories(root.resolve("target"));
		Files.writeString(root.resolve("src/App.java"), "class App {}");
		Files.writeString(root.resolve("pom.xml"), "<project/>");
		Files.writeString(root.resolve("readme.txt"), "ignored");
		Files.writeString(root.resolve("target/Generated.java"), "ignored");

		assertThat(store(root).index()).containsExactlyInAnyOrder("src/App.java", "pom.xml");
	}

	@Test
	void readAndHashReflectTheFileContent(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project/>");
		FileSystemStore store = store(root);

		assertThat(store.read("pom.xml")).isEqualTo("<project/>");
		assertThat(store.hash("pom.xml")).isEqualTo(store.hash("pom.xml")).hasSize(64);
	}

	@Test
	void applyWritesEveryStagedFile(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project/>");
		Files.createDirectories(root.resolve("src"));
		Files.writeString(root.resolve("src/App.java"), "class App {}");

		store(root).apply(Map.of("pom.xml", "<project>updated</project>", "src/App.java", "class App { int x; }"));

		assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo("<project>updated</project>");
		assertThat(Files.readString(root.resolve("src/App.java"))).isEqualTo("class App { int x; }");
	}

	@Test
	void keysThatEscapeTheRootAreRejected(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project/>");

		assertThatThrownBy(() -> store(root).read("../pom.xml"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("escapes");
	}

	@Test
	void symbolicLinksAreRejected(@TempDir Path root) throws Exception {
		Path outside = Files.createTempFile("outside", ".java");
		Files.writeString(outside, "class Outside {}");
		Files.createSymbolicLink(root.resolve("link.java"), outside);

		assertThatThrownBy(() -> store(root).read("link.java"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("symbolic link");
	}

	@Test
	void oversizedFilesAreRejected(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "x".repeat(2048));

		assertThatThrownBy(() -> store(root).read("pom.xml"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("size cap");
	}

	@Test
	void createRejectsAnExistingKey(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project/>");

		assertThatThrownBy(() -> store(root).create("pom.xml", "<other/>"))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("already defined");
	}

}
