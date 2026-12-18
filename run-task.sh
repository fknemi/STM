#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'USAGE'
usage: run-task.sh [options] -- "<instruction>"

options:
  --workspace <dir>   run against a real directory (filesystem mode, proposal only)
  --file <key>        restrict the snapshot to one file key (repeatable)
  --dry-run           write the proposal to logs/staged/ and commit nothing
  --verify <command>  verify the proposal first, e.g. --verify "./mvnw -q -o test"
                      (off by default; a failed check re-prompts with the output)
  --tasks <path>      run a JSON file of tasks instead of one instruction
  --model <id>        override the model from .env
  --base-url <url>    override the provider endpoint from .env
  --mock              use the mock agent (2 s per agent, no model)
  --rebuild           rebuild target/stm-swarm.jar before running
  -h, --help          show this help

examples:
  run-task.sh --mock -- "rename validateToken to isValidToken"
  run-task.sh --workspace ~/projects/shop --file src/Invoice.java \
    -- "format invoice totals to two decimal places"
USAGE
}

invocation_dir="$PWD"
workspace=""
files=()
dry_run=false
mock=false
rebuild=false
verify_command=""
model=""
base_url=""
tasks_file=""
task=""

while [[ $# -gt 0 ]]; do
  case "$1" in
    --workspace) workspace="${2:?--workspace needs a directory}"; shift 2 ;;
    --file) files+=("${2:?--file needs a key}"); shift 2 ;;
    --dry-run) dry_run=true; shift ;;
    --verify) verify_command="${2:?--verify needs a command}"; shift 2 ;;
    --model) model="${2:?--model needs an id}"; shift 2 ;;
    --tasks) tasks_file="${2:?--tasks needs a file}"; shift 2 ;;
    --base-url) base_url="${2:?--base-url needs a url}"; shift 2 ;;
    --mock) mock=true; shift ;;
    --rebuild) rebuild=true; shift ;;
    -h|--help) usage; exit 0 ;;
    --) shift; task="$*"; break ;;
    *) task="$*"; break ;;
  esac
done

if [[ -z "$task" && -z "$tasks_file" ]]; then
  echo "error: no instruction given" >&2
  usage >&2
  exit 2
fi

if [[ -n "$workspace" ]]; then
  case "$workspace" in
    /*) ;;
    *) workspace="$invocation_dir/$workspace" ;;
  esac
  workspace="$(cd "$workspace" && pwd)"
fi

cd "$(dirname "$0")"

args=(--stmswarm.demo.enabled=false)
if [[ -n "$tasks_file" ]]; then
  args+=("--stmswarm.task.file=$tasks_file")
else
  args+=("--stmswarm.task=$task")
fi
if $mock; then
  args+=(--stmswarm.agent.mode=mock)
else
  args+=(--stmswarm.agent.mode=llm)
fi
if [[ -n "$workspace" ]]; then
  args+=(--stmswarm.workspace.mode=filesystem "--stmswarm.workspace.root=$workspace")
fi
if ((${#files[@]})); then
  keys="$(IFS=,; echo "${files[*]}")"
  args+=("--stmswarm.task.keys=$keys")
fi
$dry_run && args+=(--stmswarm.dry-run=true)
if [[ -n "$verify_command" ]]; then
  args+=(--stmswarm.verify.enabled=true "--stmswarm.verify.command=$verify_command")
fi

# Run deterministically against the repository's .env unless flags say otherwise;
# stray provider variables exported in the shell would silently win over the file.
unset OPENAI_API_KEY OPENAI_BASE_URL OPENAI_MODEL STM_SWARM_CHAT_MODEL STM_SWARM_AGENT_MODE
[[ -n "$model" ]] && args+=("--spring.ai.openai.chat.options.model=$model")
[[ -n "$base_url" ]] && args+=("--spring.ai.openai.base-url=$base_url")

if $rebuild || [[ ! -f target/stm-swarm.jar ]]; then
  ./mvnw -q -DskipTests package
fi

echo "workspace: ${workspace:-in-memory demo codebase}"
echo "agent:     $([[ $mock == true ]] && echo mock || echo llm)"
if [[ -n "$tasks_file" ]]; then
  echo "tasks:     $tasks_file"
else
  echo "task:      $task"
fi
echo "verify:    ${verify_command:-disabled (proposal is unverified)}"
exec java -jar target/stm-swarm.jar "${args[@]}"
