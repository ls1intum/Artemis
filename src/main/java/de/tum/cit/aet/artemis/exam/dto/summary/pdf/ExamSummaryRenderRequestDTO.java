package de.tum.cit.aet.artemis.exam.dto.summary.pdf;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * What Artemis sends to the exam PDF renderer service: the document, everything the renderer cannot decide itself, and nothing it could use to reach anything else.
 * <p>
 * The wire format is a contract between Artemis and the service (the template reads it). Change it only together with {@code services/exam-pdf}, and increase
 * {@link #SCHEMA_VERSION} when the template needs to know.
 *
 * @param schemaVersion         the version of this format
 * @param createdAtEpochSeconds the creation time of the document in seconds since the epoch, which the service writes as the creation date of the PDF so that the same request
 *                                  yields the same file
 * @param contentHash           the content hash of the document, printed in the footer
 * @param labels                every text of the document that is not content, in the language of the document, by key
 * @param document              the document; its timestamps are local times in the zone of {@code document.meta.timeZone}
 * @param markdown              the markdown texts of the document as trees, by the key the template looks them up with, see {@code ExamSummaryRenderRequestService}
 * @param math                  formula sizes in em by image key, empty for version 2
 * @param images                the pictures of the document by the key the template looks them up with (for example {@code e30.diagram} for the model of exercise 30): an SVG
 *                                  document, or a PNG, JPEG, GIF or WebP file as {@code data:} address in Base64. The service drops an SVG that refers to anything outside of
 *                                  itself
 *                                  and a file that is not what it says, and the template prints the alternative text for a picture that is missing
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamSummaryRenderRequestDTO(int schemaVersion, long createdAtEpochSeconds, String contentHash, Map<String, String> labels, ExamSummaryDocumentDTO document,
        Map<String, ExamSummaryMarkdownDTO> markdown, Map<String, String> images, Map<String, MathSizeDTO> math) {

    /** The version of the wire format. */
    public static final int SCHEMA_VERSION = 3;

    /** Height includes the part below the baseline. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record MathSizeDTO(double widthEm, double heightEm, double depthEm) {
    }
}
