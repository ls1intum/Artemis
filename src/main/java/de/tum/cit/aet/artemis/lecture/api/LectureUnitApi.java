package de.tum.cit.aet.artemis.lecture.api;

import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.NonNull;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitMaterialDTO;
import de.tum.cit.aet.artemis.lecture.dto.LectureUnitSlideSourceDTO;
import de.tum.cit.aet.artemis.lecture.repository.ExerciseUnitRepository;
import de.tum.cit.aet.artemis.lecture.repository.LectureUnitRepository;
import de.tum.cit.aet.artemis.lecture.service.LectureUnitImportService;
import de.tum.cit.aet.artemis.lecture.service.LectureUnitService;

/**
 * API for managing lecture/exercise units.
 */
@Conditional(LectureEnabled.class)
@Controller
@Lazy
public class LectureUnitApi extends AbstractLectureApi {

    private final LectureUnitService lectureUnitService;

    private final LectureUnitImportService lectureUnitImportService;

    private final LectureUnitRepository lectureUnitRepository;

    private final ExerciseUnitRepository exerciseUnitRepository;

    public LectureUnitApi(LectureUnitService lectureUnitService, LectureUnitRepository lectureUnitRepository, LectureUnitImportService lectureUnitImportService,
            ExerciseUnitRepository exerciseUnitRepository) {
        this.lectureUnitService = lectureUnitService;
        this.lectureUnitRepository = lectureUnitRepository;
        this.lectureUnitImportService = lectureUnitImportService;
        this.exerciseUnitRepository = exerciseUnitRepository;
    }

    public <T extends LectureUnit> void setCompletedForAllLectureUnits(List<T> lectureUnits, @NonNull User user, boolean completed) {
        lectureUnitService.setCompletedForAllLectureUnits(lectureUnits, user, completed);
    }

    public LectureUnit save(LectureUnit lectureUnit) {
        return lectureUnitRepository.save(lectureUnit);
    }

    public void removeLectureUnitFromExercise(long exerciseId) {
        List<ExerciseUnit> exerciseUnits = this.exerciseUnitRepository.findByIdWithCompetenciesBidirectional(exerciseId);
        for (ExerciseUnit exerciseUnit : exerciseUnits) {
            lectureUnitService.removeLectureUnit(exerciseUnit);
        }
    }

    public LectureUnit importLectureUnit(LectureUnit sourceLectureUnit, Lecture newLecture) {
        return lectureUnitImportService.importLectureUnit(sourceLectureUnit, newLecture);
    }

    /**
     * Finds all lecture units for the given IDs.
     *
     * @param ids the lecture unit IDs to fetch
     * @return list of lecture units
     */
    public List<LectureUnit> findAllByIds(Collection<Long> ids) {
        return lectureUnitRepository.findAllByIdsWithLecture(ids);
    }

    /**
     * @param courseId the course to inspect
     * @return availability of text, slides and transcripts in lecture order
     */
    public List<LectureUnitMaterialDTO> findMaterialByCourseId(long courseId) {
        return lectureUnitRepository.findMaterialByCourseId(courseId);
    }

    /**
     * @param ids the lecture unit ids
     * @return lecture names and attachment metadata of the requested units
     */
    public List<LectureUnitSlideSourceDTO> findSlideSources(Collection<Long> ids) {
        return lectureUnitRepository.findSlideSources(ids);
    }

    /**
     * @param courseId the course to check
     * @param ids      the requested lecture unit ids
     * @return which of the requested lecture units belong to the course
     */
    public Set<Long> findIdsInCourse(long courseId, Collection<Long> ids) {
        return lectureUnitRepository.findIdsInCourse(courseId, ids);
    }
}
