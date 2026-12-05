package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.util.Map;
import java.util.Set;

public interface CodebaseStore {

	Set<String> index();

	String read(String key);

	String hash(String key);

	void create(String key, String content);

	void apply(Map<String, String> staged);

}
