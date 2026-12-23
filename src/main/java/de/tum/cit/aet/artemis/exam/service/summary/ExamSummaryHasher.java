package de.tum.cit.aet.artemis.exam.service.summary;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExamInfoDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ExerciseSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.ResultOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.StudentInfoDTO;

/**
 * Computes the content hash of an {@link ExamSummaryDocumentDTO}: the SHA-256 of its canonical JSON.
 * <p>
 * The hash covers the content of the document and the renderer version and view profile. It deliberately excludes the generation timestamp, the language and the
 * time zone, so generating the same persisted state twice, or in another language, yields the same hash, while a changed score, feedback text or complaint response yields a
 * different one. The canonical form does not depend on the configured mapper: properties are sorted and timestamps are written as ISO-8601 text.
 */
class ExamSummaryHasher {

    private final JsonMapper canonicalMapper;

    ExamSummaryHasher(JsonMapper jsonMapper) {
        this.canonicalMapper = jsonMapper.rebuild().enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();
    }

    /**
     * The part of a document that the hash covers.
     */
    record HashedContent(String rendererVersion, ExamSummaryViewProfile viewProfile, ExamInfoDTO exam, StudentInfoDTO student, List<ExamSummaryNotice> notices,
            @Nullable ResultOverviewDTO result, List<ExerciseSummaryDTO> exercises) {
    }

    /**
     * Computes the content hash.
     *
     * @param document the document model
     * @return the lower-case hexadecimal SHA-256 of the canonical JSON of the content
     */
    String contentHash(ExamSummaryDocumentDTO document) {
        var meta = document.meta();
        var content = new HashedContent(meta.rendererVersion(), meta.viewProfile(), document.exam(), document.student(), document.notices(), document.result(),
                document.exercises());
        byte[] canonicalJson = canonicalMapper.writeValueAsString(content).getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonicalJson));
        }
        catch (NoSuchAlgorithmException e) {
            // every Java platform has to provide SHA-256
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
