package dev.fknemi.stmswarm.stm_swarm.stm;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

public final class ShadowContext {

	public record VersionedEntry(String value, long version, String hash) {
	}

	@FunctionalInterface
	public interface EntryLoader {

		VersionedEntry load(String key);

	}

	private final Set<String> allowedKeys;

	private final EntryLoader loader;

	private final Map<String, VersionedEntry> reads = new LinkedHashMap<>();

	private final Map<String, String> stagedWrites = new LinkedHashMap<>();

	public ShadowContext() {
		this.allowedKeys = new LinkedHashSet<>();
		this.loader = null;
	}

	public ShadowContext(Set<String> allowedKeys, EntryLoader loader) {
		this.allowedKeys = new LinkedHashSet<>(allowedKeys);
		this.loader = loader;
	}

	public VersionedEntry read(String key) {
		VersionedEntry cached = reads.get(key);
		if (cached != null) {
			return cached;
		}
		if (!allowedKeys.contains(key)) {
			throw new IllegalArgumentException("Key is not part of this snapshot: " + key);
		}
		if (loader == null) {
			throw new IllegalArgumentException("Unknown key: " + key);
		}
		VersionedEntry loaded = loader.load(key);
		reads.put(key, loaded);
		return loaded;
	}

	public VersionedEntry readEntry(String key) {
		return reads.get(key);
	}

	public void snapshot(String key, String value, long version) {
		snapshot(key, value, version, null);
	}

	public void snapshot(String key, String value, long version, String hash) {
		allowedKeys.add(key);
		reads.put(key, new VersionedEntry(value, version, hash));
	}

	public void stageWrite(String key, String newValue) {
		read(key);
		stagedWrites.put(key, newValue);
	}

	public Set<String> getAllowedKeys() {
		return Collections.unmodifiableSet(allowedKeys);
	}

	public Map<String, VersionedEntry> getReadEntries() {
		return Collections.unmodifiableMap(reads);
	}

	public Map<String, String> getStagedWrites() {
		return Collections.unmodifiableMap(stagedWrites);
	}

	public void clear() {
		reads.clear();
		stagedWrites.clear();
	}

	public boolean isEmpty() {
		return reads.isEmpty() && stagedWrites.isEmpty();
	}

}
