package DevPilot.backend.services.ai;

import java.util.List;
import java.util.stream.Collectors;

import DevPilot.backend.dto.ChatMessageResponse;
import org.springframework.stereotype.Component;

/**
 * Builds the prompts sent to OpenAI.
 *
 * <p>We use two messages:
 * <ul>
 *   <li><b>System</b> — rules for how the assistant should behave</li>
 *   <li><b>User</b> — retrieved code context + the actual question</li>
 * </ul>
 */
@Component
public class ChatPromptBuilder {

    public String systemPrompt(String repositoryFullName) {
        return """
                You are DevPilot, an expert assistant for the %s codebase.
                Answer using ONLY the provided code context.
                Use conversation history only to understand follow-up references, not as evidence about the code.
                If the context is insufficient, say you are unsure.
                Cite file paths and line ranges when relevant.
                Be concise and technical.
                """.formatted(repositoryFullName);
    }

    public String userPrompt(
            String codeContext,
            List<ChatMessageResponse> history,
            String question) {
        String conversation = history.isEmpty()
                ? "No previous messages."
                : history.stream()
                        .map(message -> message.role() + ": " + message.content())
                        .collect(Collectors.joining("\n"));
        return """
                Conversation history (oldest first):
                %s

                Code context:
                %s

                User question:
                %s
                """.formatted(conversation, codeContext, question);
    }
}