package DevPilot.backend.services.indexing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import DevPilot.backend.services.indexing.CodeFileFilter;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import DevPilot.backend.services.ai.RagSettings;

@Component
public class CodeChunker {
    private final TokenTextSplitter splitter;
    private final CodeFileFilter fileFilter;


    public CodeChunker(
            @Value("${app.indexing.chunk-size:800}") int chunkSize,
            CodeFileFilter fileFilter) {
        // Spring AI splits by tokens; ~4 characters per token is a reasonable default for code.
        int chunkTokens = Math.max(50, chunkSize / 4);

        this.splitter = TokenTextSplitter.builder()
                .withChunkSize(chunkTokens)
                .build();
        this.fileFilter = fileFilter;
    }

    public List<Document> chunkFile(String repoId, String filePath, String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }

        String language = fileFilter.detectLanguage(filePath);
        String header = "// File: " + filePath + "\n";

        String sourceText = header + content;
        Document source = new Document(sourceText, baseMetadata(repoId, filePath, language));
        List<Document> split = splitter.apply(List.of(source));

        NormalizedText normalizedSource = normalizeWhitespace(sourceText);
        List<Document> chunks = new ArrayList<>(split.size());
        int searchFrom = 0;
        for (int i = 0; i < split.size(); i++) {
            Document chunk = split.get(i);
            String normalizedChunk = normalizeWhitespace(chunk.getText()).text();
            int normalizedStart = normalizedSource.text().indexOf(normalizedChunk, searchFrom);
            if (normalizedStart < 0) {
                throw new IllegalStateException("Could not map chunk back to source lines for " + filePath);
            }

            int sourceStart = normalizedSource.sourceOffsets()[normalizedStart];
            int sourceEnd = normalizedSource.sourceOffsets()[normalizedStart + normalizedChunk.length() - 1] + 1;
            int bodyStart = Math.max(0, Math.min(content.length(), sourceStart - header.length()));
            int bodyEnd = Math.max(bodyStart, Math.min(content.length(), sourceEnd - header.length()));
            int startLine = lineNumberAt(content, bodyStart);
            int endLine = lineNumberAt(content, Math.max(bodyStart, bodyEnd - 1));

            chunks.add(withChunkIndex(chunk, repoId, filePath, language, i, startLine, endLine));
            searchFrom = normalizedStart + normalizedChunk.length();
        }
        return List.copyOf(chunks);
    }

    private static Map<String, Object> baseMetadata(String repoId, String filePath, String language) {
        Map<String, Object> metadata = new HashMap<>();
        metadata.put(RagSettings.METADATA_REPO_ID, repoId);
        metadata.put("filePath", filePath);
        metadata.put("language", language);
        return metadata;
    }

    private static Document withChunkIndex(
            Document chunk,
            String repoId,
            String filePath,
            String language,
            int chunkIndex,
            int startLine,
            int endLine) {
        Map<String, Object> metadata = new HashMap<>(chunk.getMetadata());
        metadata.put(RagSettings.METADATA_REPO_ID, repoId);
        metadata.put("filePath", filePath);
        metadata.put("language", language);
        metadata.put("chunkIndex", chunkIndex);
        metadata.put("startLine", startLine);
        metadata.put("endLine", endLine);
        return new Document(chunk.getText(), metadata);
    }

    private static NormalizedText normalizeWhitespace(String text) {
        StringBuilder normalized = new StringBuilder(text.length());
        int[] sourceOffsets = new int[text.length()];
        int normalizedLength = 0;
        boolean previousWasWhitespace = false;

        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (Character.isWhitespace(character)) {
                if (!previousWasWhitespace) {
                    normalized.append(' ');
                    sourceOffsets[normalizedLength++] = i;
                }
                previousWasWhitespace = true;
            } else {
                normalized.append(character);
                sourceOffsets[normalizedLength++] = i;
                previousWasWhitespace = false;
            }
        }

        return new NormalizedText(normalized.toString(), Arrays.copyOf(sourceOffsets, normalizedLength));
    }

    private static int lineNumberAt(String content, int offset) {
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (content.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private record NormalizedText(String text, int[] sourceOffsets) {
    }
}