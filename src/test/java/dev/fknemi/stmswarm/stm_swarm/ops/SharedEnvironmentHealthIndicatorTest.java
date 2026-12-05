package dev.fknemi.stmswarm.stm_swarm.ops;

import java.util.Map;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.junit.jupiter.api.Test;

import org.springframework.boot.actuate.health.Status;

import static org.assertj.core.api.Assertions.assertThat;

class SharedEnvironmentHealthIndicatorTest {

	@Test
	void reportsDownWhenNothingIsLoaded() {
		SharedEnvironmentHealthIndicator indicator = new SharedEnvironmentHealthIndicator(new SharedEnvironment(Map.of()));

		assertThat(indicator.health().getStatus()).isEqualTo(Status.DOWN);
		assertThat(indicator.health().getDetails()).containsEntry("files", 0);
	}

	@Test
	void reportsUpWithTheTrackedFileCount() {
		SharedEnvironment environment = new SharedEnvironment(
				Map.of("auth/service.java", "auth", "user/repository.java", "user"));
		SharedEnvironmentHealthIndicator indicator = new SharedEnvironmentHealthIndicator(environment);

		assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
		assertThat(indicator.health().getDetails()).containsEntry("files", 2);
	}

}
