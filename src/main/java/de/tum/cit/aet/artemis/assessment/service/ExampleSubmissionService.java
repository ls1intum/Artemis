package de.tum.cit.aet.artemis.assessment.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.ExampleSubmissionImportRequestDTO;
import de.tum.cit.aet.artemis.assessment.dto.ExampleSubmissionRequestDTO;
import de.tum.cit.aet.artemis.assessment.repository.ExampleParticipationRepository;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.repository.TutorParticipationRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.repository.SubmissionRepository;
import de.tum.cit.aet.artemis.modeling.api.ModelingExerciseImportApi;
import de.tum.cit.aet.artemis.modeling.config.ModelingApiNotPresentException;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.text.api.TextSubmissionApi;
import de.tum.cit.aet.artemis.text.api.TextSubmissionImportApi;
import de.tum.cit.aet.artemis.text.config.TextApiNotPresentException;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ExampleSubmissionService {

    private static final String ENTITY_NAME = "exampleSubmission";

    private final ExampleParticipationRepository exampleParticipationRepository;

    private final SubmissionRepository submissionRepository;

    private final Optional<ModelingExerciseImportApi> modelingExerciseImportApi;

    private final Optional<TextSubmissionImportApi> textSubmissionImportApi;

    private final GradingCriterionRepository gradingCriterionRepository;

    private final TutorParticipationRepository tutorParticipationRepository;

    public ExampleSubmissionService(ExampleParticipationRepository exampleParticipationRepository, SubmissionRepository submissionRepository,
            Optional<ModelingExerciseImportApi> modelingExerciseImportApi, Optional<TextSubmissionImportApi> textSubmissionImportApi,
            GradingCriterionRepository gradingCriterionRepository, TutorParticipationRepository tutorParticipationRepository) {
        this.exampleParticipationRepository = exampleParticipationRepository;
        this.submissionRepository = submissionRepository;
        this.modelingExerciseImportApi = modelingExerciseImportApi;
        this.textSubmissionImportApi = textSubmissionImportApi;
        this.gradingCriterionRepository = gradingCriterionRepository;
        this.tutorParticipationRepository = tutorParticipationRepository;
    }

    /**
     * Creates an example submission for the given exercise from the request body. The submission entity is built from the
     * exercise type (text or modeling); the request never carries an entity.
     *
     * @param exercise the managed exercise the example submission belongs to
     * @param request  the request body
     * @return the saved example submission
     */
    public ExampleParticipation create(Exercise exercise, ExampleSubmissionRequestDTO request) {
        ExampleParticipation exampleParticipation = new ExampleParticipation();
        exampleParticipation.setExercise(exercise);
        exampleParticipation.setSubmission(newSubmissionFor(exercise, request.submission()));
        applyMetadata(exampleParticipation, request);
        return save(exampleParticipation);
    }

    /**
     * Applies the request body to an existing example submission: metadata and the submitted content. The example
     * assessment is not touched; it is managed through the exercise type's example assessment endpoint.
     *
     * @param exampleParticipation the example submission loaded with its submission and results
     * @param request              the request body
     * @return the saved example submission
     */
    public ExampleParticipation update(ExampleParticipation exampleParticipation, ExampleSubmissionRequestDTO request) {
        applyContent(exampleParticipation.getSubmission(), request.submission());
        applyMetadata(exampleParticipation, request);
        return save(exampleParticipation);
    }

    private static void applyMetadata(ExampleParticipation exampleParticipation, ExampleSubmissionRequestDTO request) {
        // null means "keep the default"; on create there is nothing to keep, so it means "not used for tutorial".
        if (request.usedForTutorial() != null) {
            exampleParticipation.setUsedForTutorial(request.usedForTutorial());
        }
        else if (exampleParticipation.getId() == null) {
            exampleParticipation.setUsedForTutorial(Boolean.FALSE);
        }
        exampleParticipation.setTitle(request.title());
        exampleParticipation.setAssessmentExplanation(request.assessmentExplanation());
    }

    private static Submission newSubmissionFor(Exercise exercise, ExampleSubmissionRequestDTO.SubmissionRequestDTO content) {
        Submission submission = switch (exercise) {
            case TextExercise ignored -> new TextSubmission();
            case ModelingExercise ignored -> new ModelingSubmission();
            default -> throw new BadRequestAlertException("Example submissions are not supported for this exercise type", ENTITY_NAME, "exerciseTypeNotSupported");
        };
        applyContent(submission, content);
        return submission;
    }

    private static void applyContent(Submission submission, ExampleSubmissionRequestDTO.SubmissionRequestDTO content) {
        switch (submission) {
            case TextSubmission textSubmission -> textSubmission.setText(content.text());
            case ModelingSubmission modelingSubmission -> {
                modelingSubmission.setModel(content.model());
                modelingSubmission.setExplanationText(content.explanationText());
            }
            default -> {
            }
        }
    }

    /**
     * Saves the example participation and its submission, which is marked as an example.
     *
     * @param exampleParticipation the example submission to save
     * @return the exampleParticipation entity
     */
    public ExampleParticipation save(ExampleParticipation exampleParticipation) {
        Submission submission = exampleParticipation.getSubmission();
        if (submission == null) {
            // An example is the submission it shows, so one without a submission says nothing. Answering the request tells the caller what is wrong.
            throw new BadRequestAlertException("An example submission must reference a submission", "exampleSubmission", "submissionMissing");
        }
        submission.setExampleSubmission(true);
        // Result.exerciseId is a non-null FK column the cascade merge writes back. Clients echo results they loaded from
        // DTO-shaped endpoints that do not carry it, so derive it from the example submission's (already checked) exercise
        // instead of trusting the payload.
        Long exerciseId = exampleParticipation.getExercise().getId();
        for (Result result : submission.getResults()) {
            if (result != null) {
                result.setExerciseId(exerciseId);
            }
        }
        // Rebuild connection between result and submission, if it has been lost, because hibernate needs it
        if (submission.getLatestResult() != null && submission.getLatestResult().getSubmission() == null) {
            submission.getLatestResult().setSubmission(submission);
        }
        if (exampleParticipation.getId() == null) {
            // The submission points to the participation, so the participation is stored first and must not list the unsaved submission yet.
            exampleParticipation.setSubmissions(new HashSet<>());
        }
        ExampleParticipation savedExampleParticipation = exampleParticipationRepository.save(exampleParticipation);
        submission.setParticipation(savedExampleParticipation);
        submissionRepository.save(submission);
        savedExampleParticipation.setSubmission(submission);
        return savedExampleParticipation;
    }

    /**
     * Deletes an example with its submission and results, and the participations of the tutors who trained on it.
     *
     * @param exampleParticipationId the ID of the example participation to delete
     */
    public void deleteById(long exampleParticipationId) {
        exampleParticipationRepository.findByIdWithResultsAndTutorParticipations(exampleParticipationId).ifPresent(exampleParticipation -> {
            tutorParticipationRepository.deleteAll(exampleParticipation.getTutorParticipations());
            // the submission points to the participation, so it is deleted first, together with its results
            submissionRepository.deleteAllById(exampleParticipation.getSubmissions().stream().map(Submission::getId).toList());
            exampleParticipationRepository.deleteById(exampleParticipationId);
        });
    }

    /**
     * Creates new example submission by copying the student submission with its assessments
     * calls copySubmission of required service depending on type of exercise
     *
     * @param submissionId The original student submission id to be copied
     * @param exercise     The exercise to which the example submission belongs
     * @param request      the title and the training mode of the example
     * @return the exampleParticipation entity
     */
    public ExampleParticipation importStudentSubmissionAsExampleSubmission(Long submissionId, Exercise exercise, ExampleSubmissionImportRequestDTO request) {
        ExampleParticipation newExampleParticipation = new ExampleParticipation();
        newExampleParticipation.setExercise(exercise);
        newExampleParticipation.setTitle(request.title());
        newExampleParticipation.setUsedForTutorial(request.usedForTutorial());

        var gradingCriteria = this.gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(exercise.getId());
        Map<Long, GradingInstruction> gradingInstructionCopyTracker = new HashMap<>();
        gradingCriteria.stream().flatMap(gradingCriterion -> gradingCriterion.getStructuredGradingInstructions().stream())
                .forEach(gradingInstruction -> gradingInstructionCopyTracker.put(gradingInstruction.getId(), gradingInstruction));

        if (exercise instanceof ModelingExercise) {
            var api = modelingExerciseImportApi.orElseThrow(() -> new ModelingApiNotPresentException(ModelingExerciseImportApi.class));
            ModelingSubmission modelingSubmission = (ModelingSubmission) submissionRepository.findOneWithEagerResultAndFeedbackAndAssessmentNote(submissionId);
            checkGivenExerciseIdSameForSubmissionParticipation(exercise.getId(), modelingSubmission.getParticipation().getExercise().getId());

            ExampleParticipation savedExampleParticipation = exampleParticipationRepository.save(newExampleParticipation);
            savedExampleParticipation.setSubmission(api.copySubmission(modelingSubmission, savedExampleParticipation, gradingInstructionCopyTracker));
            return savedExampleParticipation;
        }
        else if (exercise instanceof TextExercise) {
            var api = textSubmissionImportApi.orElseThrow(() -> new TextApiNotPresentException(TextSubmissionApi.class));
            TextSubmission textSubmission = api.findStudentSubmissionForImport(submissionId, exercise);

            ExampleParticipation savedExampleParticipation = exampleParticipationRepository.save(newExampleParticipation);
            savedExampleParticipation.setSubmission(api.copySubmission(textSubmission, savedExampleParticipation, gradingInstructionCopyTracker));
            return savedExampleParticipation;
        }
        // Only modeling and text exercises can copy a student submission into an example submission. For anything
        // else there is nothing to copy, and the example would be stored without the submission it is supposed to show.
        throw new BadRequestAlertException("Example submissions cannot be imported for this exercise type", "exampleSubmission", "exerciseTypeNotSupported");
    }

    /**
     * Checks the original exercise id is matched with the exercise id in the submission participation
     *
     * @param originalExerciseId     given exercise id in the request
     * @param exerciseIdInSubmission exercise id in submission participation
     */
    public void checkGivenExerciseIdSameForSubmissionParticipation(long originalExerciseId, long exerciseIdInSubmission) {
        if (!Objects.equals(originalExerciseId, exerciseIdInSubmission)) {
            throw new BadRequestAlertException("ExerciseId does not match with the exerciseId in submission participation", ENTITY_NAME, "idNotMatched");
        }
    }

}
