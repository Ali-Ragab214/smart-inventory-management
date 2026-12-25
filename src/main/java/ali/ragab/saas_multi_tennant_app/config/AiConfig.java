package ali.ragab.saas_multi_tennant_app.config;

import ali.ragab.saas_multi_tennant_app.agents.common.DeterministicLlmGateway;
import ali.ragab.saas_multi_tennant_app.agents.common.LlmGateway;
import ali.ragab.saas_multi_tennant_app.agents.common.SpringAiLlmGateway;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

//this class is responsible for configuring the LlmGateway bean based on application properties and available beans in the Spring context. It provides two implementations of the LlmGateway interface: one that uses Spring AI's chat client and another deterministic implementation as a fallback.
//and this allows us to switch from the deterministic implementation to the Spring AI implementation by simply changing the application properties without modifying the code.
@Configuration
public class AiConfig {

    @Bean
    @ConditionalOnProperty(name = "app.ai.enabled", havingValue = "true")
    @ConditionalOnBean(ChatClient.Builder.class)
    public LlmGateway springAiLlmGateway(
            final ChatClient.Builder chatClientBuilder,
            @Value("${spring.ai.ollama.chat.model:spring-ai-chat}") final String chatModelName) {
        return new SpringAiLlmGateway(chatClientBuilder.build(), chatModelName);
    }

    @Bean
    @ConditionalOnMissingBean(LlmGateway.class)
    public LlmGateway deterministicLlmGateway() {
        return new DeterministicLlmGateway();
    }
}
