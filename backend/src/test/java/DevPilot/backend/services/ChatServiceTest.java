package DevPilot.backend.services;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import DevPilot.backend.entity.ChatMessage;
import DevPilot.backend.entity.ChatSession;
import DevPilot.backend.entity.IndexStatus;
import DevPilot.backend.entity.MessageRole;
import DevPilot.backend.entity.Repository;
import DevPilot.backend.repository.ChatMessageRepository;
import DevPilot.backend.repository.ChatSessionRepository;
import DevPilot.backend.services.ai.ChatPromptBuilder;
import DevPilot.backend.services.ai.ChatStreamHandler;
import DevPilot.backend.services.ai.CitationMapper;
import DevPilot.backend.services.ai.CodeContextRetriever;
import DevPilot.backend.services.ai.RetrievedContext;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatServiceTest {
    private final UUID userId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final UUID repositoryId = UUID.randomUUID();
    private final ChatSessionRepository chatSessionRepository = mock(ChatSessionRepository.class);
    private final ChatMessageRepository chatMessageRepository = mock(ChatMessageRepository.class);
    private final RepoService repoService = mock(RepoService.class);
    private final CodeContextRetriever codeContextRetriever = mock(CodeContextRetriever.class);
    private final ChatPromptBuilder chatPromptBuilder = new ChatPromptBuilder();
    private final ChatStreamHandler chatStreamHandler = mock(ChatStreamHandler.class);
    private final CitationMapper citationMapper = mock(CitationMapper.class);

    @Test
    void includesRecentMessagesInRetrievalAndGenerationPrompts() {
        ChatSession session = ChatSession.builder()
                .id(sessionId)
                .userId(userId)
                .repositoryId(repositoryId)
                .build();
        Repository repository = Repository.builder()
                .id(repositoryId)
                .userId(userId)
                .fullName("owner/repo")
                .indexStatus(IndexStatus.READY)
                .build();
        ChatMessage previousAssistant = message(MessageRole.ASSISTANT, "The route is in AuthController.");
        ChatMessage previousUser = message(MessageRole.USER, "Where is the login route?");
        ChatMessage currentUser = message(MessageRole.USER, "Explain that more.");
        when(chatSessionRepository.findByIdAndUserId(sessionId, userId)).thenReturn(Optional.of(session));
        when(repoService.requireOwned(repositoryId, userId)).thenReturn(repository);
        when(chatMessageRepository.findTop6BySessionIdOrderByCreatedAtDescIdDesc(sessionId))
                .thenReturn(List.of(previousAssistant, previousUser));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenReturn(currentUser);
        when(citationMapper.fromJson(anyString())).thenReturn(List.of());
        when(codeContextRetriever.retrieve(eq(repositoryId), anyString()))
                .thenReturn(new RetrievedContext(List.of(), "AuthController code"));
        when(chatStreamHandler.stream(any(), any(), anyList(), anyString(), anyString()))
                .thenReturn(new SseEmitter());

        ChatService chatService = new ChatService(
                chatSessionRepository,
                chatMessageRepository,
                repoService,
                codeContextRetriever,
                chatPromptBuilder,
                chatStreamHandler,
                citationMapper);

        chatService.streamReply(userId, sessionId, currentUser.getContent());

        var retrievalQuery = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(codeContextRetriever).retrieve(eq(repositoryId), retrievalQuery.capture());
        assertThat(retrievalQuery.getValue())
                .contains("Where is the login route?")
                .contains("Explain that more.");

        var prompt = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(chatStreamHandler).stream(
                eq(sessionId), any(), anyList(), anyString(), prompt.capture());
        String promptText = prompt.getValue();
        int previousQuestion = promptText.indexOf("USER: Where is the login route?");
        int previousAnswer = promptText.indexOf("ASSISTANT: The route is in AuthController.");
        assertThat(promptText)
                .contains("Explain that more.");
        assertThat(previousQuestion).isGreaterThanOrEqualTo(0).isLessThan(previousAnswer);
    }

    private ChatMessage message(MessageRole role, String content) {
        return ChatMessage.builder()
                .id(UUID.randomUUID())
                .sessionId(sessionId)
                .role(role)
                .content(content)
                .citations("[]")
                .createdAt(Instant.now())
                .build();
    }
}
