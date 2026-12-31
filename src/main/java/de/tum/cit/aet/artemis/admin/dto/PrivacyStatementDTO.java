package de.tum.cit.aet.artemis.admin.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.admin.domain.LegalDocumentType;
import de.tum.cit.aet.artemis.core.domain.Language;

/**
 * @param type     the type of the document
 * @param text     the Markdown
 * @param language the language of the text
 * @param html     the rendered text for readers, who may not be signed in, missing if the server does not render Markdown
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record PrivacyStatementDTO(LegalDocumentType type, String text, Language language, @Nullable String html) implements LegalDocument {

    public PrivacyStatementDTO(String text, Language language) {
        this(LegalDocumentType.PRIVACY_STATEMENT, text, language, null);
    }
}
