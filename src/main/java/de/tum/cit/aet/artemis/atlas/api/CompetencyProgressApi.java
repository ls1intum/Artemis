package de.tum.cit.aet.artemis.atlas.api;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyProgressDTO;
import de.tum.cit.aet.artemis.atlas.dto.export.CompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.export.UserCompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.atlas.repository.CourseCompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

@Controller
@Conditional(AtlasEnabled.class)
@Lazy
public class CompetencyProgressApi extends AbstractAtlasApi {

    private static final Logger log = LoggerFactory.getLogger(CompetencyProgressApi.class);

    private final CompetencyProgressService competencyProgressService;

    private final CompetencyRepository competencyRepository;

    private final CompetencyProgressRepository competencyProgressRepository;

    private final CourseCompetencyRepository courseCompetencyRepository;

    public CompetencyProgressApi(CompetencyProgressService competencyProgressService, CompetencyRepository competencyRepository,
            CompetencyProgressRepository competencyProgressRepository, CourseCompetencyRepository courseCompetencyRepository) {
        this.competencyProgressService = competencyProgressService;
        this.competencyRepository = competencyRepository;
        this.competencyProgressRepository = competencyProgressRepository;
        this.courseCompetencyRepository = courseCompetencyRepository;
    }

    /**
     * Return fresh progress for the open competency and refresh the remaining links asynchronously.
     *
     * @param courseId      the lecture's course
     * @param lectureUnitId the changed lecture unit
     * @param userId        the learner who changed the completion
     * @param competencyId  the open competency, if any
     * @return the learner's progress when the competency is linked to this unit
     */
    public Optional<CompetencyProgressDTO> updateProgressForLectureUnit(long courseId, long lectureUnitId, long userId, @Nullable Long competencyId) {
        Long refreshedId = null;
        Optional<CompetencyProgressDTO> progress = Optional.empty();
        try {
            if (competencyId != null && courseCompetencyRepository.isLinkedToLectureUnit(competencyId, courseId, lectureUnitId)) {
                competencyProgressService.refreshForUserIds(Set.of(competencyId), Set.of(userId));
                refreshedId = competencyId;
                progress = competencyProgressRepository.findStudentProgress(competencyId, userId);
            }
        }
        catch (RuntimeException ex) {
            // Completion is already saved. The response can omit progress just as it does outside competency details.
            log.warn("Could not return progress for competency {} after completion of lecture unit {}", competencyId, lectureUnitId, ex);
        }
        competencyProgressService.updateProgressForLectureUnitAsync(lectureUnitId, userId, refreshedId);
        return progress;
    }

    /**
     * Recalculate linked competencies after the playback transaction commits.
     *
     * @param unitId unit whose coverage changed
     * @param userId learner who watched the recording
     */
    public void refreshPlayback(long unitId, long userId) {
        competencyProgressService.refreshPlaybackAsync(unitId, userId);
    }

    public void updateProgressByLearningObjectForUsersAsync(LearningObject learningObject, Set<User> users) {
        competencyProgressService.updateProgressByLearningObjectForUsersAsync(learningObject, users);
    }

    public void updateProgressByLearningObjectAsync(LearningObject learningObject) {
        competencyProgressService.updateProgressByLearningObjectAsync(learningObject);
    }

    public void updateProgressByCompetencyAsync(CourseCompetency competency) {
        competencyProgressService.updateProgressByCompetencyAsync(competency);
    }

    public void updateProgressForUpdatedLearningObjectAsync(LearningObject originalLearningObject, Optional<LearningObject> updatedLearningObject) {
        competencyProgressService.updateProgressForUpdatedLearningObjectAsync(originalLearningObject, updatedLearningObject);
    }

    public void updateProgressForUpdatedExerciseAsync(ExerciseProgressSnapshotDTO original, Exercise updated) {
        competencyProgressService.updateProgressForUpdatedExerciseAsync(original, updated);
    }

    public void updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(Set<Long> originalCompetencyIds, LearningObject updatedLearningObject) {
        competencyProgressService.updateProgressForUpdatedLearningObjectAsyncWithOriginalCompetencyIds(originalCompetencyIds, updatedLearningObject);
    }

    /**
     * Commit the invalidation and the database deletion in one repository transaction.
     *
     * @param resultId result whose removal affects progress
     * @param delete   operation that removes the result
     */
    public void withResultRemoval(long resultId, Runnable delete) {
        competencyProgressRepository.withResultRemoval(resultId, delete);
    }

    public long countCompetencyProgressByCourseId(long courseId) {
        return competencyProgressRepository.countByCourseId(courseId);
    }

    public void resetProgressByCourseId(long courseId) {
        competencyProgressRepository.resetProgressByCourseId(courseId);
    }

    public void deleteCompetenciesByCourseId(long courseId) {
        competencyRepository.deleteAllByCourseId(courseId);
    }

    /**
     * Find all competency progress records for a course for export.
     *
     * @param courseId the id of the course
     * @return list of competency progress export DTOs
     */
    public List<CompetencyProgressExportDTO> findAllForExportByCourseId(long courseId) {
        return competencyProgressRepository.findAllForExportByCourseId(courseId);
    }

    /**
     * Find all competency progress records for a user for GDPR data export.
     *
     * @param userId the id of the user
     * @return list of user competency progress export DTOs with course information
     */
    public List<UserCompetencyProgressExportDTO> findAllForExportByUserId(long userId) {
        return competencyProgressRepository.findAllForExportByUserId(userId);
    }
}
