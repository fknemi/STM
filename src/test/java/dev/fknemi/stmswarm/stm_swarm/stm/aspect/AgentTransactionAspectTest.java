package dev.fknemi.stmswarm.stm_swarm.stm.aspect;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import dev.fknemi.stmswarm.stm_swarm.agent.AgentTask;
import dev.fknemi.stmswarm.stm_swarm.agent.TaskResult;
import dev.fknemi.stmswarm.stm_swarm.agent.MockAgent;
import dev.fknemi.stmswarm.stm_swarm.agent.MockCodebase;
import dev.fknemi.stmswarm.stm_swarm.orchestrator.AgentTransactionOrchestrator;
import dev.fknemi.stmswarm.stm_swarm.rollback.RollbackInjectorService;
import dev.fknemi.stmswarm.stm_swarm.stm.CommitResult;
import dev.fknemi.stmswarm.stm_swarm.stm.SharedEnvironment;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContext;
import dev.fknemi.stmswarm.stm_swarm.stm.ShadowContextHolder;
import dev.fknemi.stmswarm.stm_swarm.stm.annotation.AgentTransactional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AgentTransactionAspectTest {

	@Autowired
	private SharedEnvironment environment;

	@Autowired
	private AgentTransactionOrchestrator orchestrator;

	@Autowired
	private MockAgent mockAgent;

	@Autowired
	private ProbeAgent probeAgent;

	@Autowired
	private StaleAgent staleAgent;

	@Autowired
	private ProbeState probeState;

	@Autowired
	private StaleState staleState;

	@Autowired
	private ThreeKeyAgent threeKeyAgent;

	@MockitoBean
	private RollbackInjectorService rollbackInjector;

	private OutcomeCounter counter;

	private Logger aspectLogger;

	@BeforeEach
	void attachAppender() {
		aspectLogger = (Logger) LoggerFactory.getLogger(AgentTransactionAspect.class);
		counter = new OutcomeCounter();
		counter.start();
		aspectLogger.addAppender(counter);
	}

	@AfterEach
	void detachAppender() {
		assertThat(ShadowContextHolder.get()).isNull();
		aspectLogger.detachAppender(counter);
	}

	@Test
	void aspectInstallsShadowBeforeInvocationAndCommitsAfterwards() {
		probeAgent.run(new AgentTask("probe", "stage a probe write", Set.of(MockCodebase.AUTH_SERVICE)));

		assertThat(probeState.shadowPresentInside).isTrue();
		assertThat(probeState.threadInside).isNotNull();
		assertThat(counter.committed.get()).isEqualTo(1);
		assertThat(counter.conflicted.get()).isZero();
		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).isEqualTo("probe write");
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
	}

	@Test
	void conflictDiscardsStagedWritesAndStillClearsThreadLocal() {
		staleState.duringReasoning = () -> {
			ShadowContext competitor = environment.snapshot(Set.of(MockCodebase.AUTH_SERVICE));
			competitor.stageWrite(MockCodebase.AUTH_SERVICE, "competitor write");
			assertThat(environment.commitIfClean(competitor)).isInstanceOf(CommitResult.Success.class);
		};

		staleAgent.run(new AgentTask("stale", "stage a stale write", Set.of(MockCodebase.AUTH_SERVICE)));

		assertThat(counter.committed.get()).isZero();
		assertThat(counter.conflicted.get()).isEqualTo(1);
		verify(rollbackInjector).onConflict(Mockito.eq(new CommitResult.Conflict(MockCodebase.AUTH_SERVICE, 0L, 1L)),
				Mockito.any(ShadowContext.class), Mockito.any(AgentTask.class));
		assertThat(environment.getValue(MockCodebase.AUTH_SERVICE)).isEqualTo("competitor write");
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
	}

	@Test
	void threeAgentsOnTheSameKeyProduceExactlyOneCommit() throws Exception {
		List<AgentTask> tasks = List.of(new AgentTask("Agent-A", "add null-token error handling", Set.of()),
				new AgentTask("Agent-B", "add locale-aware token validation", Set.of()),
				new AgentTask("Agent-C", "extract a helper for token parsing", Set.of()));

		List<Future<TaskResult>> futures = tasks.stream().map(orchestrator::submit).toList();
		for (Future<TaskResult> future : futures) {
			future.get(30, TimeUnit.SECONDS);
		}

		assertThat(counter.committed.get()).isEqualTo(1);
		assertThat(counter.conflicted.get()).isEqualTo(2);
		assertThat(environment.getVersion(MockCodebase.AUTH_SERVICE)).isEqualTo(1L);
		assertThat(mockAgent.lastReasoningThread()).isNotNull();
		assertThat(mockAgent.lastReasoningThread().isVirtual()).isTrue();
	}

	@Test
	void agentsOnDistinctKeysAllCommit() throws Exception {
		try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
			List<Future<?>> futures = List.of(pool.submit(threeKeyAgent::writeRepository),
					pool.submit(threeKeyAgent::writeMain), pool.submit(threeKeyAgent::writeInvoice));
			for (Future<?> future : futures) {
				future.get(30, TimeUnit.SECONDS);
			}
		}

		assertThat(counter.committed.get()).isEqualTo(3);
		assertThat(counter.conflicted.get()).isZero();
		assertThat(environment.getVersion(MockCodebase.USER_REPOSITORY)).isEqualTo(1L);
		assertThat(environment.getVersion(MockCodebase.DEMO_MAIN)).isEqualTo(1L);
		assertThat(environment.getVersion(MockCodebase.BILLING_INVOICE)).isEqualTo(1L);
	}

	@TestConfiguration
	static class Fixtures {

		@Bean
		ProbeState probeState() {
			return new ProbeState();
		}

		@Bean
		ProbeAgent probeAgent(ProbeState probeState) {
			return new ProbeAgent(probeState);
		}

		@Bean
		StaleState staleState() {
			return new StaleState();
		}

		@Bean
		StaleAgent staleAgent(StaleState staleState) {
			return new StaleAgent(staleState);
		}

		@Bean
		ThreeKeyAgent threeKeyAgent() {
			return new ThreeKeyAgent();
		}

	}

	static class ProbeState {

		volatile boolean shadowPresentInside;

		volatile Thread threadInside;

	}

	static class StaleState {

		volatile Runnable duringReasoning = () -> {
		};

	}

	static class ProbeAgent {

		private final ProbeState state;

		ProbeAgent(ProbeState state) {
			this.state = state;
		}

		@AgentTransactional(keys = { MockCodebase.AUTH_SERVICE })
		public void run(AgentTask task) {
			state.shadowPresentInside = ShadowContextHolder.get() != null;
			state.threadInside = Thread.currentThread();
			ShadowContextHolder.get().stageWrite(MockCodebase.AUTH_SERVICE, "probe write");
		}

	}

	static class StaleAgent {

		private final StaleState state;

		StaleAgent(StaleState state) {
			this.state = state;
		}

		@AgentTransactional(keys = { MockCodebase.AUTH_SERVICE })
		public void run(AgentTask task) {
			state.duringReasoning.run();
			ShadowContextHolder.get().stageWrite(MockCodebase.AUTH_SERVICE, "stale write");
		}

	}

	static class ThreeKeyAgent {

		@AgentTransactional(keys = { MockCodebase.USER_REPOSITORY })
		public void writeRepository() {
			ShadowContextHolder.get().stageWrite(MockCodebase.USER_REPOSITORY, "repository v1");
		}

		@AgentTransactional(keys = { MockCodebase.DEMO_MAIN })
		public void writeMain() {
			ShadowContextHolder.get().stageWrite(MockCodebase.DEMO_MAIN, "main v1");
		}

		@AgentTransactional(keys = { MockCodebase.BILLING_INVOICE })
		public void writeInvoice() {
			ShadowContextHolder.get().stageWrite(MockCodebase.BILLING_INVOICE, "invoice v1");
		}

	}

	static final class OutcomeCounter extends AppenderBase<ILoggingEvent> {

		final AtomicInteger committed = new AtomicInteger();

		final AtomicInteger conflicted = new AtomicInteger();

		@Override
		protected void append(ILoggingEvent event) {
			String message = event.getFormattedMessage();
			if (message.startsWith("COMMITTED")) {
				committed.incrementAndGet();
			}
			else if (message.startsWith("CONFLICT")) {
				conflicted.incrementAndGet();
			}
		}

	}

}
