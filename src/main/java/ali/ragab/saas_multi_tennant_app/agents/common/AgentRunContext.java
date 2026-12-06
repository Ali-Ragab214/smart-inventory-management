package ali.ragab.saas_multi_tennant_app.agents.common;

import java.util.concurrent.atomic.AtomicInteger;

public class AgentRunContext {

    private final String runId;
    private final AgentType agentType;
    private final AtomicInteger stepCounter;

    public AgentRunContext(final String runId, final AgentType agentType) {
        this(runId, agentType, 0);
    }

    public AgentRunContext(final String runId, final AgentType agentType, final int initialStep) {
        this.runId = runId;
        this.agentType = agentType;
        this.stepCounter = new AtomicInteger(initialStep);
    }

    public String getRunId() {
        return runId;
    }

    public AgentType getAgentType() {
        return agentType;
    }

    public int nextStep() {
        return stepCounter.incrementAndGet();
    }

    public int currentStep() {
        return stepCounter.get();
    }
}
