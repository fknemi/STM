package dev.fknemi.stmswarm.stm_swarm.ops;

import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class SharedEnvironmentHealthIndicator implements HealthIndicator {

	private final SharedEnvironment environment;

	public SharedEnvironmentHealthIndicator(SharedEnvironment environment) {
		this.environment = environment;
	}

	@Override
	public Health health() {
		int files = environment.keys().size();
		if (files == 0) {
			return Health.down().withDetail("files", 0).withDetail("reason", "shared environment is empty").build();
		}
		return Health.up().withDetail("files", files).build();
	}

}
