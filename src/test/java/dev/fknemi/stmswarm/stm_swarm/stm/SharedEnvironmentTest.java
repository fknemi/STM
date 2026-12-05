package dev.fknemi.stmswarm.stm_swarm.stm;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SharedEnvironmentTest {

	private static final String AUTH = "auth/service.java";

	private static final String USER = "user/repository.java";

	@Test
	void snapshotPopulatesShadowWithLiveValueAndVersion() {
		SharedEnvironment env = new SharedEnvironment(Map.of(AUTH, "class Auth {}", USER, "class User {}"));

		ShadowContext shadow = env.snapshot(Set.of(AUTH, USER));

		assertThat(shadow.readEntry(AUTH).value()).isEqualTo("class Auth {}");
		assertThat(shadow.readEntry(AUTH).version()).isEqualTo(env.getVersion(AUTH));
		assertThat(shadow.readEntry(USER).value()).isEqualTo("class User {}");
	}

	@Test
	void snapshotOnUnknownKeyFailsFast() {
		SharedEnvironment env = new SharedEnvironment(Map.of(AUTH, "class Auth {}"));

		assertThatThrownBy(() -> env.snapshot(Set.of("missing.java"))).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("missing.java");
	}

	@Test
	void commitAppliesStagedWritesAndIncrementsVersionsWhenAllVersionsMatch() {
		SharedEnvironment env = new SharedEnvironment(Map.of(AUTH, "old auth"));
		ShadowContext shadow = env.snapshot(Set.of(AUTH));
		shadow.stageWrite(AUTH, "new auth");

		CommitResult result = env.commitIfClean(shadow);

		assertThat(result).isInstanceOf(CommitResult.Success.class);
		assertThat(env.getValue(AUTH)).isEqualTo("new auth");
		assertThat(env.getVersion(AUTH)).isEqualTo(1L);
	}

	@Test
	void commitAppliesZeroWritesWhenASingleVersionMismatches() {
		SharedEnvironment env = new SharedEnvironment(Map.of(AUTH, "old auth"));
		ShadowContext stale = env.snapshot(Set.of(AUTH));
		stale.stageWrite(AUTH, "loser");

		ShadowContext winner = env.snapshot(Set.of(AUTH));
		winner.stageWrite(AUTH, "winner");
		assertThat(env.commitIfClean(winner)).isInstanceOf(CommitResult.Success.class);

		CommitResult result = env.commitIfClean(stale);

		assertThat(result).isEqualTo(new CommitResult.Conflict(AUTH, 0L, 1L));
		assertThat(env.getValue(AUTH)).isEqualTo("winner");
		assertThat(env.getVersion(AUTH)).isEqualTo(1L);
	}

	@Test
	void multiKeyTransactionWithOneStaleKeyWritesNothing() {
		SharedEnvironment env = new SharedEnvironment(Map.of(AUTH, "auth v0", USER, "user v0"));
		ShadowContext shadow = env.snapshot(Set.of(AUTH, USER));
		shadow.stageWrite(AUTH, "auth v1");
		shadow.stageWrite(USER, "user v1");

		ShadowContext competing = env.snapshot(Set.of(USER));
		competing.stageWrite(USER, "user v1 by other agent");
		assertThat(env.commitIfClean(competing)).isInstanceOf(CommitResult.Success.class);

		CommitResult result = env.commitIfClean(shadow);

		assertThat(result).isEqualTo(new CommitResult.Conflict(USER, 0L, 1L));
		assertThat(env.getValue(AUTH)).isEqualTo("auth v0");
		assertThat(env.getVersion(AUTH)).isZero();
		assertThat(env.getValue(USER)).isEqualTo("user v1 by other agent");
		assertThat(env.getVersion(USER)).isEqualTo(1L);
	}

	@Test
	void concurrentCommitsToSameKeyYieldExactlyOneSuccessAndOneConflict() throws Exception {
		SharedEnvironment env = new SharedEnvironment(Map.of(AUTH, "base"));
		ShadowContext first = env.snapshot(Set.of(AUTH));
		ShadowContext second = env.snapshot(Set.of(AUTH));
		first.stageWrite(AUTH, "first");
		second.stageWrite(AUTH, "second");

		CountDownLatch start = new CountDownLatch(1);
		List<CommitResult> results = runConcurrently(start, () -> env.commitIfClean(first),
				() -> env.commitIfClean(second));

		assertThat(results).hasSize(2);
		assertThat(results).filteredOn(CommitResult.Success.class::isInstance).hasSize(1);
		assertThat(results).filteredOn(CommitResult.Conflict.class::isInstance).hasSize(1);
		assertThat(env.getValue(AUTH)).isIn("first", "second");
		assertThat(env.getVersion(AUTH)).isEqualTo(1L);
	}

	@Test
	void concurrentCommitsToDifferentKeysAllSucceed() throws Exception {
		SharedEnvironment env = new SharedEnvironment(Map.of("a.java", "a0", "b.java", "b0", "c.java", "c0"));
		ShadowContext a = env.snapshot(Set.of("a.java"));
		ShadowContext b = env.snapshot(Set.of("b.java"));
		ShadowContext c = env.snapshot(Set.of("c.java"));
		a.stageWrite("a.java", "a1");
		b.stageWrite("b.java", "b1");
		c.stageWrite("c.java", "c1");

		CountDownLatch start = new CountDownLatch(1);
		List<CommitResult> results = runConcurrently(start, () -> env.commitIfClean(a),
				() -> env.commitIfClean(b), () -> env.commitIfClean(c));

		assertThat(results).allMatch(CommitResult.Success.class::isInstance);
		assertThat(env.getValue("a.java")).isEqualTo("a1");
		assertThat(env.getValue("b.java")).isEqualTo("b1");
		assertThat(env.getValue("c.java")).isEqualTo("c1");
	}

	@Test
	void observerNeverSeesHalfAppliedMultiKeyCommit() throws Exception {
		SharedEnvironment env = new SharedEnvironment(Map.of("a.java", "0", "b.java", "0"));
		AtomicBoolean done = new AtomicBoolean(false);
		AtomicReference<String> observed = new AtomicReference<>();

		Thread observer = new Thread(() -> {
			while (!done.get()) {
				ShadowContext view = env.snapshot(Set.of("a.java", "b.java"));
				String a = view.readEntry("a.java").value();
				String b = view.readEntry("b.java").value();
				if (!a.equals(b)) {
					observed.set(a + " | " + b);
				}
			}
		});
		observer.start();

		try {
			for (int i = 1; i <= 500; i++) {
				ShadowContext shadow = env.snapshot(Set.of("a.java", "b.java"));
				shadow.stageWrite("a.java", "v" + i);
				shadow.stageWrite("b.java", "v" + i);
				assertThat(env.commitIfClean(shadow)).isInstanceOf(CommitResult.Success.class);
			}
		}
		finally {
			done.set(true);
			observer.join(TimeUnit.SECONDS.toMillis(10));
		}

		assertThat(observed.get()).isNull();
		assertThat(env.getValue("a.java")).isEqualTo(env.getValue("b.java"));
	}

	@Test
	void defineRejectsOverrideOfExistingKey() {
		SharedEnvironment env = new SharedEnvironment(Map.of());

		env.define(AUTH, "class Auth {}");

		assertThatThrownBy(() -> env.define(AUTH, "class Other {}")).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining(AUTH);
	}

	private static List<CommitResult> runConcurrently(CountDownLatch start, Commit... commits) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(commits.length);
		try {
			List<Future<CommitResult>> futures = new ArrayList<>();
			for (Commit commit : commits) {
				futures.add(pool.submit(() -> {
					start.await();
					return commit.get();
				}));
			}
			start.countDown();
			List<CommitResult> results = new ArrayList<>();
			for (Future<CommitResult> future : futures) {
				results.add(future.get(10, TimeUnit.SECONDS));
			}
			return results;
		}
		finally {
			pool.shutdownNow();
		}
	}

	@FunctionalInterface
	private interface Commit {

		CommitResult get() throws Exception;

	}

}
