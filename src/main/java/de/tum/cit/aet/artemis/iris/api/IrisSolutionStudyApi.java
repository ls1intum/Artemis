package de.tum.cit.aet.artemis.iris.api;

import java.time.Instant;
import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.dto.UserNameRefDTO;
import de.tum.cit.aet.artemis.iris.config.IrisEnabled;
import de.tum.cit.aet.artemis.iris.service.solutionstudy.IrisSolutionStudyService;

/**
 * The Iris solution study for the exercise module, whose participations tutors start for the students of a study exercise.
 */
@Conditional(IrisEnabled.class)
@Controller
@Lazy
public class IrisSolutionStudyApi extends AbstractIrisApi {

    private final IrisSolutionStudyService irisSolutionStudyService;

    public IrisSolutionStudyApi(IrisSolutionStudyService irisSolutionStudyService) {
        this.irisSolutionStudyService = irisSolutionStudyService;
    }

    public List<UserNameRefDTO> findStudentsAwaitingStart(long courseId, long exerciseId) {
        return irisSolutionStudyService.findStudentsAwaitingStart(courseId, exerciseId);
    }

    /**
     * Assigns a student a tutor started the study exercise for to a group of the study.
     *
     * @param exerciseId the study exercise
     * @param userId     the student
     * @param login      the student's login
     * @param startedAt  when the tutor started the exercise
     */
    public void assignGroup(long exerciseId, long userId, String login, Instant startedAt) {
        irisSolutionStudyService.assignGroup(exerciseId, userId, login, startedAt);
    }
}
