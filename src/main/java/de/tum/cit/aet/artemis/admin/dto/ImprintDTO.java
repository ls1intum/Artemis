package de.tum.cit.aet.artemis.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.admin.domain.LegalDocumentType;
import de.tum.cit.aet.artemis.core.domain.Language;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ImprintDTO(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) LegalDocumentType type,
        @Schema(description = "The text in Markdown, left out if it is empty") String text, @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Language language)
        implements LegalDocument {

    public ImprintDTO(String text, Language language) {
        this(LegalDocumentType.IMPRINT, text, language);
    }
}
