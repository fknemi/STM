package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryStore implements CodebaseStore {

	private final Map<String, String> content = new ConcurrentHashMap<>();

	public InMemoryStore() {
	}

	public InMemoryStore(Map<String, String> initialContent) {
		initialContent.forEach(this::create);
	}

	@Override
	public Set<String> index() {
		return Set.copyOf(new LinkedHashSet<>(content.keySet()));
	}

	@Override
	public String read(String key) {
		String value = content.get(key);
		if (value == null) {
			throw new IllegalArgumentException("Unknown key: " + key);
		}
		return value;
	}

	@Override
	public String hash(String key) {
		return Hashes.sha256(read(key));
	}

	@Override
	public void create(String key, String value) {
		if (content.putIfAbsent(key, value) != null) {
			throw new IllegalArgumentException("Key already defined: " + key);
		}
	}

	@Override
	public void apply(Map<String, String> staged) {
		staged.forEach(content::put);
	}

}
