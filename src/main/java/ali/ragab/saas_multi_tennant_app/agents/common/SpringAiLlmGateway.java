package ali.ragab.saas_multi_tennant_app.agents.common;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.ChatOptions;

//this is the class that uses a real LLM service (Spring AI) to generate responses based on the input prompts. It implements the LlmGateway interface and uses the ChatClient to send prompts and receive responses from the LLM service.
public class SpringAiLlmGateway implements LlmGateway {

    //RagChatService → LlmGateway → SpringAiLlmGateway → ChatClient → LLM
    private static final double DEFAULT_TEMPERATURE = 0.1;

    private final ChatClient chatClient;
    private final String modelName;

    public SpringAiLlmGateway(final ChatClient chatClient, final String modelName) {
        this.chatClient = chatClient;
        this.modelName = modelName == null || modelName.isBlank() ? "spring-ai-chat" : modelName.trim();
    }

    //this is Understand the prompt and the LLM service will generate a response based on the prompt. The systemPrompt is used to set the context for the conversation, and the userPrompt is the actual input from the user. The method returns the generated response as a string.
    @Override
    public String complete(final String systemPrompt, final String userPrompt) {
        final String content = chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .options(ChatOptions.builder().temperature(DEFAULT_TEMPERATURE))
                .call()
                .content();
        return content == null ? "" : content.trim();
    }

    @Override
    public String completeJson(final String systemPrompt, final String userPrompt) {
        final String content = chatClient.prompt()
                .system(systemPrompt + "\nRespond with valid JSON only. Do not include markdown fences.")
                .user(userPrompt)
                .options(ChatOptions.builder().temperature(0.0))
                .call()
                .content();
        return content == null ? "{}" : content.trim();
    }

    @Override
    public String modelName() {
        return modelName;
    }
}
