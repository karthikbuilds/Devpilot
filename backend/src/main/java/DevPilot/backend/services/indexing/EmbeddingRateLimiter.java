package DevPilot.backend.services.indexing;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.genai.errors.ApiException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@Slf4j
public class EmbeddingRateLimiter {
    private static final long MIN_REQUEST_INTERVAL_MS = 1_200;
    private static final long MAX_RETRY_DELAY_MS = 60_000;
    private static final int MAX_RATE_LIMIT_RETRIES = 5;
    private static final Pattern RETRY_DELAY_PATTERN = Pattern.compile(
            "(?:retry in\\s+|retryDelay\"\\s*:\\s*\")([0-9]+(?:\\.[0-9]+)?)s",
            Pattern.CASE_INSENSITIVE);

    private final long requestIntervalNanos;
    private long nextRequestAtNanos;

    public EmbeddingRateLimiter(
            @Value("${app.indexing.embedding-delay-ms:1200}") long requestIntervalMs) {
        long safeIntervalMs = Math.max(MIN_REQUEST_INTERVAL_MS, requestIntervalMs);
        this.requestIntervalNanos = TimeUnit.MILLISECONDS.toNanos(safeIntervalMs);
    }

    public void execute(Runnable request) {
        int retries = 0;
        while (true) {
            awaitRequestPermit();
            try {
                request.run();
                return;
            } catch (RuntimeException ex) {
                ApiException apiException = findApiException(ex);
                if (apiException == null || apiException.code() != 429) {
                    throw ex;
                }
                if (isDailyQuotaExceeded(apiException)) {
                    throw new IllegalStateException(
                            "Gemini's daily embedding request quota is exhausted. Wait for the quota reset "
                                    + "or increase the project's quota before retrying indexing.",
                            ex);
                }
                if (retries >= MAX_RATE_LIMIT_RETRIES) {
                    throw ex;
                }

                long delayMs = retryDelayMs(apiException, retries);
                retries++;
                log.warn("Gemini embedding quota reached; retrying in {} ms (attempt {})", delayMs, retries);
                sleepNanos(TimeUnit.MILLISECONDS.toNanos(delayMs));
            }
        }
    }

    private synchronized void awaitRequestPermit() {
        long waitNanos = nextRequestAtNanos - System.nanoTime();
        if (waitNanos > 0) {
            sleepNanos(waitNanos);
        }
        nextRequestAtNanos = System.nanoTime() + requestIntervalNanos;
    }

    private static ApiException findApiException(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof ApiException apiException) {
                return apiException;
            }
        }
        return null;
    }

    private static boolean isDailyQuotaExceeded(ApiException apiException) {
        String message = (apiException.message() + "\n" + apiException.getMessage())
                .toLowerCase(Locale.ROOT);
        return message.contains("per day") || message.contains("perday");
    }

    private static long retryDelayMs(ApiException apiException, int retryNumber) {
        String message = apiException.message() + "\n" + apiException.getMessage();
        Matcher matcher = RETRY_DELAY_PATTERN.matcher(message);
        if (matcher.find()) {
            double retrySeconds = Double.parseDouble(matcher.group(1));
            long suggestedDelayMs = (long) Math.ceil(retrySeconds * 1_000) + 250;
            return Math.min(MAX_RETRY_DELAY_MS, Math.max(1_000, suggestedDelayMs));
        }

        long exponentialDelayMs = 1_000L << Math.min(retryNumber, 5);
        return Math.min(MAX_RETRY_DELAY_MS, exponentialDelayMs);
    }

    private static void sleepNanos(long nanos) {
        try {
            TimeUnit.NANOSECONDS.sleep(nanos);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for Gemini embedding quota", ex);
        }
    }
}
