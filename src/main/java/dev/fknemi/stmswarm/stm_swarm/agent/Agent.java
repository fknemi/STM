package dev.fknemi.stmswarm.stm_swarm.agent;

public interface Agent {

	TaskResult run(AgentTask task) throws Exception;

}
