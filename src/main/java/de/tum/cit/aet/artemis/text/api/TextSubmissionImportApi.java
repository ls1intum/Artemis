package de.tum.cit.aet.artemis.text.api;

import java.util.Map;
import java.util.Objects;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.repository.TextSubmissionRepository;
import de.tum.cit.aet.artemis.text.service.TextExerciseImportService;

@Conditional(TextEnabled.class)
@Controller
@Lazy
public class TextSubmissionImportApi extends AbstractTextApi {

    private final TextSubmissionRepository textSubmissionRepository;

    private final TextExerciseImportService textExerciseImportService;

    public TextSubmissionImportApi(TextSubmissionRepository textSubmissionRepository, TextExerciseImportService textExerciseImportService) {
        this.textSubmissionRepository = textSubmissionRepository;
        this.textExerciseImportService = textExerciseImportService;
    }

    /**
     * Loads a student submission with everything an example copies from it.
     *
     * @param submissionId   the id of the submission to import
     * @param targetExercise the exercise the submission must belong to
     * @return the submission with its results, feedback and text blocks
     */
    public TextSubmission findStudentSubmissionForImport(long submissionId, Exercise targetExercise) {
        TextSubmission textSubmission = textSubmissionRepository.findByIdWithEagerResultsAndFeedbackAndTextBlocksElseThrow(submissionId);
        checkGivenExerciseIdSameForSubmissionParticipation(targetExercise.getId(), textSubmission.getParticipation().getExercise().getId());
        return textSubmission;
    }

    /**
     * Copies a submission with its latest assessment into an example.
     *
     * @param originalSubmission            the submission to copy
     * @param targetExample                 the saved example that owns the copy
     * @param gradingInstructionCopyTracker mapping of the gradingInstructionID to the gradingInstruction
     * @return the copied submission
     */
    public TextSubmission copySubmission(TextSubmission originalSubmission, ExampleParticipation targetExample, Map<Long, GradingInstruction> gradingInstructionCopyTracker) {
        return textExerciseImportService.copySubmission(originalSubmission, targetExample, gradingInstructionCopyTracker);
    }

    private void checkGivenExerciseIdSameForSubmissionParticipation(long originalExerciseId, long exerciseIdInSubmission) {
        if (!Objects.equals(originalExerciseId, exerciseIdInSubmission)) {
            throw new BadRequestAlertException("ExerciseId does not match with the exerciseId in submission participation", "exampleSubmission", "idNotMatched");
        }
    }
}
