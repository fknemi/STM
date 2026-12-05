package dev.fknemi.stmswarm.stm_swarm.stm;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import dev.fknemi.stmswarm.stm_swarm.workspace.CodebaseStore;
import dev.fknemi.stmswarm.stm_swarm.workspace.Hashes;
import dev.fknemi.stmswarm.stm_swarm.workspace.InMemoryStore;
import dev.fknemi.stmswarm.stm_swarm.workspace.FileSystemStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public final class SharedEnvironment {

	private final CodebaseStore store;

	private final Map<String, VersionedRef<String>> refs = new ConcurrentHashMap<>();

	private final Object commitLock = new Object();

	private final boolean applyWrites;

	@Autowired
	public SharedEnvironment(CodebaseStore store,
			@Value("${stmswarm.workspace.apply:}") String applySetting) {
		this.store = store;
		this.applyWrites = applySetting == null || applySetting.isBlank() ? !(store instanceof FileSystemStore)
				: Boolean.parseBoolean(applySetting);
	}

	public SharedEnvironment(CodebaseStore store) {
		this(store, "");
	}

	public SharedEnvironment(Map<String, String> initialContent) {
		this(new InMemoryStore(initialContent));
	}

	public boolean appliesWrites() {
		return applyWrites;
	}

	public void define(String key, String content) {
		store.create(key, content);
		refs.put(key, new VersionedRef<>(content));
	}

	public CodebaseStore store() {
		return store;
	}

	public Set<String> keys() {
		return Set.copyOf(new LinkedHashSet<>(store.index()));
	}

	public String getValue(String key) {
		return store.read(key);
	}

	public long getVersion(String key) {
		return ref(key).getVersion();
	}

	public ShadowContext snapshot(Set<String> keys) {
		Set<String> index = store.index();
		if (keys.isEmpty()) {
			return new ShadowContext(index, this::load);
		}
		ShadowContext shadow = new ShadowContext(new LinkedHashSet<>(keys), this::load);
		synchronized (commitLock) {
			for (String key : keys) {
				if (!index.contains(key)) {
					throw new IllegalArgumentException("Unknown key: " + key);
				}
				shadow.read(key);
			}
		}
		return shadow;
	}

	private ShadowContext.VersionedEntry load(String key) {
		synchronized (commitLock) {
			String content = store.read(key);
			return new ShadowContext.VersionedEntry(content, ref(key, content).getVersion(), Hashes.sha256(content));
		}
	}

	private VersionedRef<String> ref(String key) {
		VersionedRef<String> ref = refs.get(key);
		return ref != null ? ref : ref(key, store.read(key));
	}

	private VersionedRef<String> ref(String key, String content) {
		VersionedRef<String> ref = refs.get(key);
		if (ref != null) {
			return ref;
		}
		VersionedRef<String> created = new VersionedRef<>(content);
		VersionedRef<String> previous = refs.putIfAbsent(key, created);
		return previous == null ? created : previous;
	}

	public CommitResult commitIfClean(ShadowContext shadow) {
		synchronized (commitLock) {
			for (Map.Entry<String, ShadowContext.VersionedEntry> read : shadow.getReadEntries().entrySet()) {
				VersionedRef<String> ref = ref(read.getKey());
				if (ref.getVersion() != read.getValue().version()) {
					return new CommitResult.Conflict(read.getKey(), read.getValue().version(), ref.getVersion());
				}
				if (!store.read(read.getKey()).equals(read.getValue().value())) {
					return new CommitResult.Conflict(read.getKey(), read.getValue().version(), ref.getVersion());
				}
			}
			Map<String, String> staged = shadow.getStagedWrites();
			if (applyWrites) {
				store.apply(staged);
			}
			staged.forEach((key, content) -> {
				VersionedRef<String> ref = ref(key);
				ref.setValueAndIncrement(content);
			});
			return new CommitResult.Success();
		}
	}

}
