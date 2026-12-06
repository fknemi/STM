package dev.fknemi.stmswarm.stm_swarm.verify;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import dev.fknemi.stmswarm.stm_swarm.workspace.FileSystemStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import static org.assertj.core.api.Assertions.assertThat;

class VerificationGateTest {

	private VerificationGate gate(Path root, String command) {
		FileSystemStore store = new FileSystemStore(root, List.of("**/*.xml"), List.of(".git/**"), 1_048_576);
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		factory.registerSingleton("store", store);
		ObjectProvider<FileSystemStore> provider = factory.getBeanProvider(FileSystemStore.class);
		return new VerificationGate(provider, true, command, 60);
	}

	@Test
	void passingCommandReportsSuccess(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project/>");

		VerificationResult result = gate(root, "grep -q updated pom.xml")
			.verify(Map.of("pom.xml", "<project>updated</project>"));

		assertThat(result.passed()).isTrue();
	}

	@Test
	void failingCommandReportsTheOutputAndLeavesTheWorkspaceUntouched(@TempDir Path root) throws Exception {
		Files.writeString(root.resolve("pom.xml"), "<project/>");

		VerificationResult result = gate(root, "echo 'compile error' && exit 1")
			.verify(Map.of("pom.xml", "<project>broken</project>"));

		assertThat(result.passed()).isFalse();
		assertThat(result.output()).contains("compile error");
		assertThat(Files.readString(root.resolve("pom.xml"))).isEqualTo("<project/>");
	}

	@Test
	void theGateIsSkippedWhenNoFilesystemStoreIsConfigured() {
		DefaultListableBeanFactory factory = new DefaultListableBeanFactory();
		VerificationGate gate = new VerificationGate(factory.getBeanProvider(FileSystemStore.class), true, "exit 1",
				10);

		assertThat(gate.applicable()).isFalse();
		assertThat(gate.verify(Map.of("a", "b")).passed()).isTrue();
	}

}
