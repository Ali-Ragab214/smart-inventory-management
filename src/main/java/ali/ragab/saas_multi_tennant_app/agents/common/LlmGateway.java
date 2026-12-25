package ali.ragab.saas_multi_tennant_app.agents.common;

public interface LlmGateway {

    String complete(String systemPrompt, String userPrompt);

    String completeJson(String systemPrompt, String userPrompt);

    String modelName();
}
