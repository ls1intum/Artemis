package de.tum.cit.aet.artemis.exam.dto;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.core.util.ServedFileUrl;

/**
 * The stored files of an exam user and the course that decides who may read them.
 *
 * @param examUserId           the id of the exam user
 * @param courseId             the id of the course of the exam
 * @param storedSignatureImage the stored signature reference, null if the student has not signed
 * @param storedStudentImage   the stored photo reference, null if there is no photo
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamUserFilesDTO(long examUserId, long courseId, @Nullable String storedSignatureImage, @Nullable String storedStudentImage) {

    /**
     * @return the path the signature is served under
     */
    public @Nullable String signingImagePath() {
        return ServedFileUrl.examUserSignature(examUserId, storedSignatureImage);
    }

    /**
     * @return the path the identification photo is served under
     */
    public @Nullable String studentImagePath() {
        return ServedFileUrl.examUserImage(examUserId, storedStudentImage);
    }
}
