package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Set;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.exercise.dto.ExercisePeerMetadataDTO;

/** Scalar statistics projections inherited by {@link ExerciseRepository}, without a separate repository bean. */
@Profile(PROFILE_CORE)
@Lazy
@Repository
@NoRepositoryBean
public interface ExerciseStatisticsRepository {

    /**
     * Filter before slicing so neither hidden exercises nor an outstanding individual extension can consume a slot.
     * The additional row fetched by Slice determines whether there is an older page without a count query.
     *
     * @param courseId         the authorized course
     * @param now              cutoff for release, submission and assessment
     * @param requireLtiLaunch whether the learner must have launched each exercise
     * @param userLogin        the requesting learner
     * @param search           literal title substring
     * @param type             JSON exercise type, or empty for all
     * @param excludedIds      excluded by the statistics page's category and optional exercise settings
     * @param before           cursor deadline, initially now
     * @param beforeId         cursor tie breaker
     * @param referenceOnly    restrict the comparison group to exercises that count fully toward the course score
     * @param pageable         first slice after the cursor
     * @return the newest matching finished exercises
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExercisePeerMetadataDTO(
                e.id, e.title, TYPE(e), e.releaseDate, COALESCE(e.dueDate, e.assessmentDueDate), e.includedInOverallScore)
            FROM Exercise e
            WHERE e.course.id = :courseId
                AND (e.releaseDate IS NULL OR e.releaseDate <= :now)
                AND (e.dueDate IS NULL OR e.dueDate < :now)
                AND (e.assessmentDueDate IS NULL OR e.assessmentDueDate < :now)
                AND NOT EXISTS (SELECT p.id FROM Participation p WHERE p.exercise = e AND p.individualDueDate >= :now)
                AND (:requireLtiLaunch = FALSE OR EXISTS (SELECT l.id FROM LtiResourceLaunch l WHERE l.exercise = e AND l.user.login = :userLogin))
                AND (:referenceOnly = FALSE OR e.includedInOverallScore = INCLUDED_COMPLETELY)
                AND e.id NOT IN :excludedIds
                AND (:search = '' OR LOCATE(LOWER(:search), LOWER(e.title)) > 0)
                AND (:type = '' OR (:type = 'programming' AND TYPE(e) = ProgrammingExercise)
                    OR (:type = 'quiz' AND TYPE(e) = QuizExercise) OR (:type = 'text' AND TYPE(e) = TextExercise)
                    OR (:type = 'modeling' AND TYPE(e) = ModelingExercise) OR (:type = 'file-upload' AND TYPE(e) = FileUploadExercise))
                AND (COALESCE(e.dueDate, e.assessmentDueDate) < :before
                    OR (COALESCE(e.dueDate, e.assessmentDueDate) = :before AND e.id < :beforeId))
            ORDER BY COALESCE(e.dueDate, e.assessmentDueDate) DESC, e.id DESC
            """)
    Slice<ExercisePeerMetadataDTO> findMetadataForPeerComparison(@Param("courseId") long courseId, @Param("now") ZonedDateTime now,
            @Param("requireLtiLaunch") boolean requireLtiLaunch, @Param("userLogin") String userLogin, @Param("search") String search, @Param("type") String type,
            @Param("excludedIds") Set<Long> excludedIds, @Param("before") ZonedDateTime before, @Param("beforeId") long beforeId, @Param("referenceOnly") boolean referenceOnly,
            Pageable pageable);
}
