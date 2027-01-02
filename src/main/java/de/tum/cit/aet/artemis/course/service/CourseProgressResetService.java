package de.tum.cit.aet.artemis.course.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Optional;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.atlas.api.CompetencyProgressApi;
import de.tum.cit.aet.artemis.lecture.api.LectureUnitRepositoryApi;

/** Clears learning progress during a course reset. Lectures and Atlas can be enabled independently. */
@Service
@Profile(PROFILE_CORE)
@Lazy
public class CourseProgressResetService {

    private final Optional<LectureUnitRepositoryApi> lectures;

    private final Optional<CompetencyProgressApi> competencies;

    public CourseProgressResetService(Optional<LectureUnitRepositoryApi> lectures, Optional<CompetencyProgressApi> competencies) {
        this.lectures = lectures;
        this.competencies = competencies;
    }

    void resetProgress(long courseId) {
        lectures.ifPresent(api -> api.deletePlaybackByCourseId(courseId));
        competencies.ifPresent(api -> api.resetProgressByCourseId(courseId));
    }
}
