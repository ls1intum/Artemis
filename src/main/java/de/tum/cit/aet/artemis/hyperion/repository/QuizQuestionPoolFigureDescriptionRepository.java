package de.tum.cit.aet.artemis.hyperion.repository;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolFigureDescription;

/**
 * Spring Data repository for the descriptions of the figures on the slide pages of lecture units, one row per described page.
 */
@Lazy
@Repository
@Conditional(HyperionEnabled.class)
public interface QuizQuestionPoolFigureDescriptionRepository extends ArtemisJpaRepository<QuizQuestionPoolFigureDescription, Long> {

    /**
     * Finds the described pages of one version of a lecture unit's material.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @param fingerprint   the fingerprint of the material whose pages were described
     * @return the described pages of that material, in no particular order
     */
    @Query("""
            SELECT description
            FROM QuizQuestionPoolFigureDescription description
            WHERE description.course.id = :courseId
                AND description.lectureUnitId = :lectureUnitId
                AND description.fingerprint = :fingerprint
            """)
    List<QuizQuestionPoolFigureDescription> findAllByMaterial(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId,
            @Param("fingerprint") String fingerprint);

    /**
     * Deletes the described pages of a lecture unit that belong to other material than the one the unit's record names, such as after the
     * material changed or was removed. Builds never read them (see {@link #findAllByMaterial}), so a failure before this runs only leaves rows
     * that the next change of the material deletes.
     *
     * @param courseId      the course
     * @param lectureUnitId the lecture unit
     * @return the number of deleted rows
     */
    @Modifying
    @Transactional // ok because of the delete
    @Query("""
            DELETE FROM QuizQuestionPoolFigureDescription description
            WHERE description.course.id = :courseId
                AND description.lectureUnitId = :lectureUnitId
                AND NOT EXISTS (
                    SELECT unit.id
                    FROM QuizQuestionPoolLectureUnit unit
                    WHERE unit.course.id = :courseId
                        AND unit.lectureUnitId = :lectureUnitId
                        AND unit.fingerprint = description.fingerprint
                )
            """)
    int deleteAllOfOtherMaterial(@Param("courseId") long courseId, @Param("lectureUnitId") long lectureUnitId);
}
