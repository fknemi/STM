package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.nio.file.Path;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class WorkspaceConfiguration {

	@Bean
	@ConditionalOnProperty(name = "stmswarm.workspace.mode", havingValue = "memory", matchIfMissing = true)
	public InMemoryStore inMemoryStore() {
		return new InMemoryStore();
	}

	@Bean
	@ConditionalOnProperty(name = "stmswarm.workspace.mode", havingValue = "filesystem")
	public FileSystemStore fileSystemStore(@Value("${stmswarm.workspace.root:.}") String root,
			@Value("${stmswarm.workspace.include:**/*.java,**/*.xml,**/*.properties,**/*.yml,**/*.yaml,**/*.md}") List<String> include,
			@Value("${stmswarm.workspace.exclude:.git/**,target/**,build/**,node_modules/**,logs/**,**/.env*,**/*.pem,**/id_*}") List<String> exclude,
			@Value("${stmswarm.workspace.max-bytes:1048576}") long maxBytes) {
		return new FileSystemStore(Path.of(root), include, exclude, maxBytes);
	}

}
