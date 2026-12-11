package de.tum.cit.aet.artemis.assessment.dto;

import java.time.ZonedDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessmentMode;
import de.tum.cit.aet.artemis.assessment.domain.PresentationGradingMethod;

/**
 * A presentation of the requesting student with its result and the remark of the course staff.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StudentPresentationAssessmentDTO(PresentationAssessmentDTO presentationAssessment, Long instanceId, ZonedDateTime presentationDate, Double resultPoints,
        Boolean passed, Double rubricScore, String language, PresentationAssessmentMode mode, String location, String meetingLink, String remark) {

    public StudentPresentationAssessmentDTO(Long assessmentId, String title, String description, PresentationGradingMethod gradingMethod, Double maxPoints, Long courseId,
            Long exerciseId, String exerciseTitle, Long instanceId, ZonedDateTime presentationDate, Double resultPoints, Boolean passed, Double rubricScore, String language,
            PresentationAssessmentMode mode, String location, String meetingLink, String remark) {
        this(new PresentationAssessmentDTO(assessmentId, title, description, gradingMethod, maxPoints, courseId, exerciseId, exerciseTitle), instanceId, presentationDate,
                resultPoints, passed, rubricScore, language, mode, location, meetingLink, remark);
    }
}
