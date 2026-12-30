package DevPilot.backend.services.indexing;

import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

import static org.assertj.core.api.Assertions.assertThat;

class CodeChunkerTest {

    @Test
    void recordsOneBasedSourceLineRangesForEveryChunk() {
        CodeChunker chunker = new CodeChunker(800, new CodeFileFilter());
        String content = IntStream.rangeClosed(1, 80)
                .mapToObj(line -> "int value" + line + " = calculateValue(\"item" + line + "\");\n")
                .collect(java.util.stream.Collectors.joining());

        List<Document> chunks = chunker.chunkFile("repo-id", "Example.java", content);

        assertThat(chunks).hasSizeGreaterThan(1);
        assertThat(chunks.getFirst().getMetadata())
                .containsEntry("startLine", 1);
        assertThat(chunks.getLast().getMetadata())
                .containsEntry("endLine", 80);

        int previousStartLine = 0;
        for (Document chunk : chunks) {
            int startLine = (int) chunk.getMetadata().get("startLine");
            int endLine = (int) chunk.getMetadata().get("endLine");
            assertThat(startLine).isGreaterThanOrEqualTo(previousStartLine);
            assertThat(endLine).isGreaterThanOrEqualTo(startLine);
            previousStartLine = startLine;
        }
    }
}
