package de.tum.cit.aet.artemis.exercise.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.assessment.service.ResultService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import de.tum.cit.aet.artemis.exercise.dto.RenderedProblemStatementDTO;
import de.tum.cit.aet.artemis.exercise.dto.TestFeedbackInputDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ParticipationRepository;

/** Applies course and participation visibility rules before rendering a saved statement. */
@Profile(PROFILE_CORE)
@Lazy
@Service
public class CourseProblemStatementService {

    private final ProblemStatementRenderingService renderingService;

    private final ExerciseRepository exerciseRepository;

    private final AuthorizationCheckService authorization;

    private final ParticipationRepository participationRepository;

    private final ParticipationAuthorizationCheckService participationAuthorization;

    private final ResultRepository resultRepository;

    private final ResultService resultService;

    public CourseProblemStatementService(ProblemStatementRenderingService renderingService, ExerciseRepository exerciseRepository, AuthorizationCheckService authorization,
            ParticipationRepository participationRepository, ParticipationAuthorizationCheckService participationAuthorization, ResultRepository resultRepository,
            ResultService resultService) {
        this.renderingService = renderingService;
        this.exerciseRepository = exerciseRepository;
        this.authorization = authorization;
        this.participationRepository = participationRepository;
        this.participationAuthorization = participationAuthorization;
        this.resultRepository = resultRepository;
        this.resultService = resultService;
    }

    /**
     * Renders a released course statement with only the test outcomes visible to the caller.
     *
     * @param exerciseId      course exercise to render
     * @param participationId optional participation providing the test outcomes
     * @param locale          language for labels
     * @param darkMode        whether to use the dark theme
     * @param includeCss      whether to include the standalone stylesheet
     * @return the statement without executable scripts
     */
    public RenderedProblemStatementDTO render(Long exerciseId, @Nullable Long participationId, Locale locale, boolean darkMode, boolean includeCss) {
        var exercise = exerciseRepository.findByIdElseThrow(exerciseId);
        if (!authorization.isAllowedToSeeCourseExercise(exercise, null)) {
            throw new AccessForbiddenException();
        }
        var tests = participationId == null ? null : visibleTests(exerciseId, participationId);
        return renderingService.render(exercise.getProblemStatement(), tests, null, locale, darkMode, false, includeCss, false, MathMode.SERVER_SVG);
    }

    private @Nullable Map<Long, TestFeedbackInputDTO> visibleTests(Long exerciseId, Long participationId) {
        var participation = participationRepository.findByIdElseThrow(participationId);
        if (participation.getExercise() == null || !exerciseId.equals(participation.getExercise().getId())) {
            throw new AccessForbiddenException();
        }
        participationAuthorization.checkCanAccessParticipationElseThrow(participation);
        var result = resultRepository.findLatestVisibleResultWithFeedbacksForParticipation(participationId, false, ZonedDateTime.now());
        if (result.isEmpty()) {
            return null;
        }
        var visibleFeedback = resultService.loadVisibleFeedback(participation, List.of(result.get()), null).forResult(result.get());
        if (visibleFeedback == null) {
            return null;
        }
        Map<Long, TestFeedbackInputDTO> tests = new HashMap<>();
        for (var feedback : visibleFeedback) {
            var test = feedback.testCase();
            if (test != null && test.id() != null && feedback.positive() != null) {
                tests.putIfAbsent(test.id(), new TestFeedbackInputDTO(test.id(), "", feedback.positive(), null, null));
            }
        }
        return tests.isEmpty() ? null : tests;
    }
}
