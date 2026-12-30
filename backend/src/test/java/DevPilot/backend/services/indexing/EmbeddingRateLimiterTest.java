package DevPilot.backend.services.indexing;

import java.util.concurrent.atomic.AtomicInteger;

import com.google.genai.errors.ClientException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingRateLimiterTest {

    @Test
    void retriesGeminiRateLimitUsingRetryDelay() {
        EmbeddingRateLimiter limiter = new EmbeddingRateLimiter(1_200);
        AtomicInteger attempts = new AtomicInteger();
        long startedAt = System.nanoTime();

        limiter.execute(() -> {
            if (attempts.getAndIncrement() == 0) {
                throw new ClientException(429, "Too Many Requests", "Please retry in 0.001s.");
            }
        });

        long elapsedMillis = (System.nanoTime() - startedAt) / 1_000_000;
        assertThat(attempts).hasValue(2);
        assertThat(elapsedMillis).isGreaterThanOrEqualTo(1_000);
    }

    @Test
    void doesNotRetryNonRateLimitClientErrors() {
        EmbeddingRateLimiter limiter = new EmbeddingRateLimiter(1_200);
        ClientException failure = new ClientException(403, "Forbidden", "Invalid API key");

        assertThatThrownBy(() -> limiter.execute(() -> {
            throw failure;
        })).isSameAs(failure);
    }
}
