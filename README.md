# STM Swarm

Parallel LLM agents reasoning over one shared codebase, coordinated by an in-process
Software Transactional Memory engine instead of locks or serialization.

Each agent runs on its own Java 21 virtual thread. It reads the files it needs into a
private shadow copy, stages its edits there, and the engine applies them only if nothing
it read has changed in the meantime. A stale transaction is discarded and the agent is
asked again with the difference.

Status: early. The demo and the engine live in one Spring Boot process; no server, no
database, no message broker.
