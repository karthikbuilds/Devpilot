package DevPilot.backend.services.ai;

import DevPilot.backend.dto.CitationDto;

import java.util.List;

public record RetrievedContext (
    List<CitationDto> citations,
    String contextText

){}