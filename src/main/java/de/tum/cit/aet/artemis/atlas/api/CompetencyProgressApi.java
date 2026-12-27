package de.tum.cit.aet.artemis.atlas.api;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.dto.export.CompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.export.UserCompetencyProgressExportDTO;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyProgressRepository;
import de.tum.cit.aet.artemis.atlas.repository.CompetencyRepository;
import de.tum.cit.aet.artemis.atlas.service.competency.CompetencyProgressService;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;

@Controller
@Conditional(AtlasEnabled.class)
@Lazy
public class CompetencyProgressApi extends AbstractAtlasApi {

    private final CompetencyProgressService competencyProgressService;

    private final CompetencyRepository competencyRepository;

    private final CompetencyProgressRepository competencyProgressRepository;

    public CompetencyProgressApi(CompetencyProgressService competencyProgressService, CompetencyRepository competencyRepository,
            CompetencyProgressRepository competencyProgressRepository) {
        this.competencyProgressService = competencyProgressService;
        this.competencyRepository = competencyRepository;
        this.competencyProgressRepository = competencyProgressRepository;
    }

    /**
     * Refresh the learner's progress for competencies linked to the lecture unit after a completion change.
     *
     * @param lectureUnitId the changed lecture unit
     * @param userId        the affected learner
     */
    public void updateProgressForLectureUnitAsync(long lectureUnitId, long userId) {
        competencyProgressService.updateProgressForLectureUnitAsync(lectureUnitId, userId);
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
