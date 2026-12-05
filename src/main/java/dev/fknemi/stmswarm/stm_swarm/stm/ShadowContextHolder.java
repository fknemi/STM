package dev.fknemi.stmswarm.stm_swarm.stm;

public final class ShadowContextHolder {

	private static final ThreadLocal<ShadowContext> CURRENT = new ThreadLocal<>();

	private ShadowContextHolder() {
	}

	public static ShadowContext get() {
		return CURRENT.get();
	}

	public static void set(ShadowContext shadowContext) {
		CURRENT.set(shadowContext);
	}

	public static void clear() {
		CURRENT.remove();
	}

}
