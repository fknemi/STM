package dev.fknemi.stmswarm.stm_swarm.stm;

import java.util.concurrent.atomic.AtomicLong;

public final class VersionedRef<V> {

	private volatile V value;

	private final AtomicLong version;

	public VersionedRef(V value) {
		this(value, 0L);
	}

	public VersionedRef(V value, long version) {
		this.value = value;
		this.version = new AtomicLong(version);
	}

	public V getValue() {
		return value;
	}

	public long getVersion() {
		return version.get();
	}

	public boolean commitIfVersion(V newValue, long expectedVersion) {
		if (!version.compareAndSet(expectedVersion, expectedVersion + 1)) {
			return false;
		}
		value = newValue;
		return true;
	}

	void setValueAndIncrement(V newValue) {
		value = newValue;
		version.incrementAndGet();
	}

}
