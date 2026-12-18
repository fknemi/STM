# STM Swarm

Parallel LLM agents reasoning over one shared codebase, coordinated by an in-process Software Transactional Memory engine instead of locks, queues, or serialization.

Each agent runs on its own Java 21 virtual thread. When it starts, the engine copies the files it declared into a private shadow context and records their version numbers. Everything the agent reads and writes during reasoning touches only that shadow, so the shared state is never locked and never partially visible. At commit time every recorded version is compared against the live state: if all of them still match, all staged edits land atomically; if any file moved because another agent committed first, the whole transaction is dropped, the diff of what changed is injected into a new prompt, and the agent re-reasons against the current content.

```java
@AgentTransactional(keys = { "src/main/java/com/acme/shop/service/AuthService.java" })
public void run(AgentTask task) {
    String plan = chatClient.prompt()
        .system("Read files with readFile, propose replacements with stageEdit.")
        .user(task.instruction())
        .tools(codebaseTools)
        .call()
        .content();
    log.info("[{}] plan: {}", task.agentId(), plan);
}
```

The annotated method never sees `SharedEnvironment`. Its `@Tool` calls resolve the shadow from the current thread, so `readFile` returns the snapshot value and `stageEdit` only records a pending mutation. Applying those mutations is the commit engine's job, and it happens after the method returns.

## Demo

`./mvnw spring-boot:run` submits three agents against `AuthService.java`. In mock mode the reasoning sleeps instead of calling a model; with `STM_SWARM_AGENT_MODE=llm` it calls the local Ollama model instead.

```
submitting 3 agents against src/main/java/com/acme/shop/service/AuthService.java (version 0)
[Agent-A] START attempt=1 add a null-token guard to AuthService.validateToken
[Agent-B] START attempt=1 make token validation in AuthService reject blank payloads
[Agent-C] START attempt=1 extract the token shape check in AuthService into a helper
CONFLICT src/main/java/com/acme/shop/service/AuthService.java (v0 -> v1) | txn=... | 0.30s
COMMITTED [src/main/java/com/acme/shop/service/AuthService.java] | txn=... | 0.30s
[Agent-A] CONFLICT src/main/java/com/acme/shop/service/AuthService.java (v0 -> v1) | RE-PROMPTED attempt 2/3
...
final src/main/java/com/acme/shop/service/AuthService.java version=3
```

That is the deterministic mock run: reasoning sleeps instead of calling a model, and all three agents end up committed after re-planning.

Against a real local model the sequence is identical but slow: 2-6 minutes per generation on a 6 GB GPU, and an agent that answers without calling `stageEdit` commits without changing anything, so the version can end lower than 3 (the `qwen3:8b` run on this machine finished at `version=1`). Both transcripts are in [`docs/demo-output.txt`](docs/demo-output.txt).

The agents never touch the repository. The codebase is a small Spring Boot shop project (11 files: controller, service, repository, model, billing, properties, a test) held as strings in `SharedEnvironment`, seeded by `MockCodebase`. When the demo finishes it dumps the resulting content to `logs/demo-codebase/`, so you can read what was actually written:

```bash
cat logs/demo-codebase/src/main/java/com/acme/shop/service/AuthService.java
```

## Guarantees

| Property | Mechanism |
|---|---|
| No partial write | Versions are validated for every read key before any staged write is applied, and both steps run under one short commit lock |
| No torn read | Agents only ever read their private shadow during reasoning |
| No deadlock | No lock is held while the model reasons; the commit lock lives for microseconds |
| No stale re-plan | An aborted agent is re-prompted with a line diff of what changed while it was reasoning |

Multi-key atomicity needs that single commit lock. Per-key compare-and-set looks lock-free but breaks atomicity: if the second key's CAS fails after the first succeeded, the transaction has already half-committed.

## Requirements

Java 21 (virtual threads, no preview flags) and Maven 3.9+. Always use the wrapper.

```bash
./mvnw test              # unit and integration tests
./mvnw clean package     # target/stm-swarm.jar
./mvnw spring-boot:run   # mock-mode demo, no API key needed
```

## Configuration

The app is provider-agnostic: it talks to any OpenAI-compatible chat API. The defaults point at a local Ollama server, so a machine running `ollama` with `qwen3:8b` pulled can switch to real reasoning with one variable.

| Setting | Property / variable | Default |
|---|---|---|
| Agent implementation | `stmswarm.agent.mode` (`STM_SWARM_AGENT_MODE`) | `mock` |
| Chat model bean | `spring.ai.model.chat` (`STM_SWARM_CHAT_MODEL`) | `openai` |
| API key | `spring.ai.openai.api-key` (`OPENAI_API_KEY`) | `ollama` (any non-empty string) |
| API base URL | `spring.ai.openai.base-url` (`OPENAI_BASE_URL`) | `http://localhost:11434` |
| Model name | `spring.ai.openai.chat.options.model` (`OPENAI_MODEL`) | `qwen3:8b` |
| Re-prompt ceiling | `stmswarm.retry.max-attempts` | `3` |
| Per-transaction timeout | `stmswarm.transaction.timeout-seconds` | `1800` |
| Re-prompt wait | `stmswarm.retry.await-seconds` | `2400` |
| Your own task | `stmswarm.task` | empty, the canned demo runs |
| Task agent id | `stmswarm.task.agent-id` | `Agent-A` |
| Task file keys | `stmswarm.task.keys` (comma separated) | all seeded files |
| Disable qwen3 thinking | `stmswarm.agent.no-think` | `false` |
| Workspace | `stmswarm.workspace.mode` / `.root` | `memory` / `.` |
| Workspace files | `stmswarm.workspace.include` / `.exclude` / `.max-bytes` | java/xml/properties/yml/md, build dirs excluded, 1 MB |
| Workspace writes | `stmswarm.workspace.apply` | `false` for filesystem, `true` for memory |
| Workspace cleanliness | `stmswarm.workspace.require-clean` | `true` (git-backed roots) |
| Proposal output | `stmswarm.publish.dir` | `logs/runs` |
| Verification | `stmswarm.verify.enabled` / `.command` / `.timeout-seconds` | `false` / `./mvnw -q -o compile` / `300` |
| Edit guard | `stmswarm.edit.max-churn` / `.min-lines` | `0.8` / `40` |
| Tool output bounds | `stmswarm.edit.max-read-chars` / `.max-listed-files` | `6000` / `200` |
| Git commits | `stmswarm.git.enabled` / `.branch` | `false` / `stm-swarm` |
| Dry run | `stmswarm.dry-run` / `.dir` | `false` / `logs/staged` |
| Batch mode | `stmswarm.task.file` / `.max-concurrency` | empty / `1` |
| Run report | `stmswarm.report.file` | `logs/run-report.json` |
| Shutdown grace | `stmswarm.shutdown.grace-seconds` | `30` |
| Audit log | `stmswarm.audit.enabled` / `stmswarm.audit.file` | `true` / `logs/stm-swarm-audit.jsonl` |
| Provider retries | `spring.ai.retry.*` | 4 attempts, 1s backoff, x2, capped at 10s |

Export them in the shell, or put them in a git-ignored `.env` file in the working directory:

```bash
cp .env.example .env
```

`spring.config.import=optional:file:.env[.properties]` loads that file as a Java properties file, so it takes `KEY=value` lines with no `export` and no quotes, and `#` starts a comment. Entries in `.env` use the dotted property name (`stmswarm.transaction.timeout-seconds=1800`); the same setting as a shell variable is `STMSWARM_TRANSACTION_TIMEOUT_SECONDS=1800` (the prefix uppercases to `STMSWARM`, there is no underscore inside it), and on the command line it is `--stmswarm.transaction.timeout-seconds=1800`. The import is optional, so the app still starts when the file is missing. Command-line arguments override OS environment variables, which in turn override `.env`.

The defaults are sized for local models: 1800 s watchdog per transaction, 2400 s for a re-prompted retry. The watchdog covers the whole task, including the synchronous wait for a retry, so it must exceed the worst-case chain (attempts times generation time). Raise `stmswarm.transaction.timeout-seconds` further, and `stmswarm.retry.await-seconds` if conflicts trigger re-prompts. A local server like Ollama answers one request at a time, so three parallel agents queue behind each other and can blow past the watchdog; set `stmswarm.demo.agents=1` to submit a single agent while experimenting. `DemoRunner` waits for each task for the transaction timeout plus 30 seconds, so it follows that setting instead of capping the run at 30 seconds.

## Pointing it at a real repository

Filesystem mode is **proposal-only by default**: the transaction is still validated and versioned in memory, but nothing is written to your checkout. Each successful transaction publishes its result to `logs/runs/<transactionId>/`:

- `files/...` the complete proposed content, per changed key
- `change.diff` a line diff against the current content
- `manifest.json` transaction id, agent, attempt, instruction, file list, timestamp

```bash
./run-task.sh --workspace ~/projects/shop --file src/Invoice.java \
  -- "format invoice totals to two decimal places"
```

Options that matter: `--mock` (2 s per agent, no model), `--dry-run` (dump to `logs/staged/` instead), `--verify "./mvnw -q -o test"` (opt-in verification), `--rebuild`. Run `./run-task.sh --help` for the full list.

Nothing outside the root is reachable: `..`, absolute keys, symlinks and special files are refused, and the exclude list (`.git`, `target`, `logs`, `.env*`, `*.pem`, `id_*`) is invisible. A dirty checkout is not fenced off, so work on a clean tree or a disposable clone.

Verification is off unless you pass `--verify`. When enabled it runs in a disposable copy of the base tree with the staged content applied; a failure leaves the workspace untouched, feeds the bounded output back into a re-prompt, and still respects `stmswarm.retry.max-attempts`. A passing check is not a security boundary: the command you supply runs with your permissions.

Two opt-ins change the default: `--stmswarm.workspace.apply=true` writes the files into the checkout (per-file atomic replace, whole-batch rollback on failure), and `stmswarm.git.enabled=true` additionally records one commit per transaction on the dedicated `stm-swarm` branch using a private git index, so your working index and current branch are never touched.

## Running your own task

Instead of the canned demo, submit one task of your own:

```bash
./mvnw spring-boot:run -Dspring-boot.run.arguments="--stmswarm.demo.enabled=false --stmswarm.task='rename validateToken to isValidToken'"
```

or put it in `.env` and just run `./mvnw spring-boot:run`:

```properties
stmswarm.demo.enabled=false
stmswarm.task=rename validateToken to isValidToken
```

Optional: `stmswarm.task.agent-id` and `stmswarm.task.keys=user/repository.java` to narrow the snapshot to one file. As a shell variable the property `stmswarm.task` becomes `STMSWARM_TASK`. The result is dumped to `logs/demo-codebase/`, and a failed task still dumps what was committed, then exits non-zero.

## Running a batch

A JSON file of tasks runs sequentially by default, bounded by `stmswarm.max-concurrency`:

```json
[
  {"agentId": "Agent-A", "instruction": "add a null-token guard to validateToken", "keys": ["src/main/java/com/acme/shop/service/AuthService.java"]},
  {"agentId": "Agent-B", "instruction": "document issueToken with a short javadoc"}
]
```

```bash
./run-task.sh --mock --tasks tasks.json
```

Every task resolves independently and the run ends with `logs/run-report.json` (agent, instruction, outcome, files, transaction). The process exits non-zero if any task did not commit or propose. `keys` is optional; omitting it lets the agent read anything in the workspace.

## Running against a model provider

Local Ollama is the default endpoint, model and key. With `ollama` running and `qwen3:8b` pulled, the only thing to change is the agent mode:

```bash
STM_SWARM_AGENT_MODE=llm ./mvnw spring-boot:run
```

Every local generation is slow (tens of seconds to a couple of minutes), and Ollama serves one request at a time, so three agents queue up. Use one agent while experimenting:

```bash
STM_SWARM_AGENT_MODE=llm ./mvnw spring-boot:run \
  -Dspring-boot.run.arguments='--stmswarm.demo.agents=1'
```

Any other OpenAI-compatible endpoint (OpenRouter, Groq, Together, vLLM, LM Studio, api.openai.com) is a matter of three variables:

```bash
OPENAI_API_KEY=... \
OPENAI_BASE_URL=https://openrouter.ai/api \
OPENAI_MODEL=google/gemini-2.5-flash \
STM_SWARM_CHAT_MODEL=openai \
STM_SWARM_AGENT_MODE=llm \
./mvnw spring-boot:run
```

Local Ollama works through its OpenAI-compatible endpoint. The base URL is the host only, because Spring AI appends `/v1/chat/completions`, and the API key can be any non-empty string:

```bash
OPENAI_API_KEY=ollama \
OPENAI_BASE_URL=http://localhost:11434 \
OPENAI_MODEL=qwen2.5:14b \
STM_SWARM_CHAT_MODEL=openai \
STM_SWARM_AGENT_MODE=llm \
./mvnw spring-boot:run
```

`STM_SWARM_CHAT_MODEL=openai` and `STM_SWARM_AGENT_MODE=llm` must be set together: the Spring AI autoconfiguration builds its client eagerly during context refresh, so enabling the model without a key fails startup. Provider-side 429/5xx responses are retried by `spring.ai.retry.*`; free tiers may still need `--stmswarm.demo.stagger-ms=1000` to space out the three submissions.

A failing agent is reported once per task (`[Agent-X] FAILED attempt=1: <reason>`) and the run ends with a single summary exception, so a wrong model name does not produce three stack dumps. `HTTP 404 ... model '<name>' not found` means the model is not pulled or spelled differently (`ollama pull <name>`); `401` means the key is missing or wrong.

Three things to check when pointing at a new provider:
- **Tool calling must be supported by the chosen model.** The agents depend on `readFile`, `readFileLines`, `listFiles`, `stagePatch` and `stageEdit` function calls; a model without tool support will answer without ever staging an edit and the transaction commits nothing.
- Set `logging.level.org.springframework.ai=DEBUG` to see the outgoing request and the translated tool/function declarations.
- Only chat is wired: `spring.ai.model.embedding`, `.image`, `.moderation` and both `.audio.*` switches are pinned to `none`, because the OpenAI starter would otherwise try to create those beans and demand a key at startup.

The app stays a console process: `spring.main.web-application-type=none` overrides the reactive-web inference that `spring-webflux` (pulled in by the OpenAI starter) would otherwise trigger.

## Operating it

**Outcomes.** Every task resolves to one of `Committed` (the checkout was written), `Proposed` (dry run or read-only workspace: the patch is in `logs/runs/`, the checkout is untouched), `NoChanges`, `Conflict`, `Rejected`, `Abandoned`, or `Cancelled`. `TaskRunner` exits non-zero unless the outcome is `Committed` or `Proposed`, so a run cannot report success having committed nothing.

**Edits.** `stagePatch` requires a unique anchor (it refuses text that appears more than once) both tools report `no change` instead of staging an identical body, and `stageEdit` refuses to replace a file with empty content. `readFile` truncates at `max-read-chars` with an explicit marker, and `listFiles` caps its output, because a local model's context is the real budget.

**Failure handling.** An agent that answers without calling `stageEdit` is asked once more with an explicit instruction; if the second answer also stages nothing the transaction fails instead of committing an empty change. A conflict is retried up to `stmswarm.retry.max-attempts`; after that the agent is logged as `ABANDONED`, counted under `stmswarm.transactions{outcome="abandoned"}` and written to the audit log, and its staged writes are discarded. An agent that overruns `stmswarm.transaction.timeout-seconds` is interrupted by a watchdog and never commits. Shutdown stops accepting work, waits `stmswarm.shutdown.grace-seconds` for running agents, then forces termination.

**Metrics** (Micrometer, exposed over JMX at `health`, `info`, `metrics` because there is no web layer):

| Meter | Meaning |
|---|---|
| `stmswarm.transactions{outcome}` | committed / conflicted / abandoned counters |
| `stmswarm.transaction.duration{outcome}` | wall time from snapshot to commit attempt |
| `stmswarm.retries` | re-prompts issued |
| `stmswarm.environment.files` | tracked file count, also reported by the health indicator |

**Audit.** Every attempt appends one JSON line to `logs/stm-swarm-audit.jsonl` with the transaction id, agent, attempt number, outcome, keys, conflict versions and duration, so a conflict history survives the console. The directory is git-ignored.

**Log correlation.** Each transaction puts `txn`, `agent` and `attempt` into the MDC, and the console pattern prints `[txn=...]`, so interleaved agent logs stay attributable.

**CI.** `.github/workflows/ci.yml` runs `./mvnw -B verify` on Temurin 21 for every push and pull request.

**Live provider test.** `LiveProviderAgentTest` is tagged `live` and only runs when `OPENAI_API_KEY` is set:

```bash
OPENAI_API_KEY=... ./mvnw test -Dgroups=live
```

## Deliberate limits

- **`ThreadLocal` isolation.** `ScopedValue` (JEP 481) is the cleaner long-term replacement for the per-agent shadow and is deferred.
- **Tool thread affinity.** `CodebaseTools` resolves the shadow from the calling thread. Blocking `ChatClient.call()` is expected to execute tool callbacks inline; the live test is what proves it against a real provider.
- **Everything is in memory.** No persistence, no broker, no database; restarting loses all state. The audit log is the only durable record.
- **No rollback of past commits.** Only uncommitted agent work is ever discarded.
