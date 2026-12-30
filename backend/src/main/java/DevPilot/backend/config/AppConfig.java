package DevPilot.backend.config;

import java.util.concurrent.Executor;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.web.client.RestClient;

@Configuration
@EnableAsync
public class AppConfig {
    @Bean
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }


    @Bean(name = "indexingExecutor")
    Executor indexingExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("index-");
        executor.initialize();
        return executor;
    }

    @Bean
    ApplicationRunner validateGeminiChatModel(Environment environment) {
        return args -> {
            String model = environment.getProperty("spring.ai.google.genai.chat.model");
            if ("gemini-2.5-flash".equals(model) || "models/gemini-2.5-flash".equals(model)) {
                throw new IllegalStateException(
                        "Gemini chat model is still configured as gemini-2.5-flash; update the "
                                + "SPRING_AI_GOOGLE_GENAI_CHAT_MODEL override to gemini-3.5-flash-lite.");
            }
        };
    }
}