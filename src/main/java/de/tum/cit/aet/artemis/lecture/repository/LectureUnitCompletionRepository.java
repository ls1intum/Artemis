package de.tum.cit.aet.artemis.lecture.repository;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.lecture.config.LectureEnabled;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnitCompletion;

@Conditional(LectureEnabled.class)
@Lazy
@Repository
public interface LectureUnitCompletionRepository extends ArtemisJpaRepository<LectureUnitCompletion, Long> {

    @Query("""
            SELECT lectureUnitCompletion
            FROM LectureUnitCompletion lectureUnitCompletion
                LEFT JOIN FETCH lectureUnitCompletion.user
                LEFT JOIN FETCH lectureUnitCompletion.lectureUnit
            WHERE lectureUnitCompletion.lectureUnit.id = :lectureUnitId
                AND lectureUnitCompletion.user.id = :userId
            """)
    Optional<LectureUnitCompletion> findByLectureUnitIdAndUserId(@Param("lectureUnitId") Long lectureUnitId, @Param("userId") Long userId);

    @Query("""
            SELECT lectureUnitCompletion
            FROM LectureUnitCompletion lectureUnitCompletion
                LEFT JOIN FETCH lectureUnitCompletion.lectureUnit
            WHERE lectureUnitCompletion.lectureUnit IN :lectureUnits
                AND lectureUnitCompletion.user.id = :userId
            """)
    <T extends LectureUnit> Set<LectureUnitCompletion> findByLectureUnitsAndUserId(@Param("lectureUnits") Collection<T> lectureUnits, @Param("userId") Long userId);

    @Query("""
            SELECT user
            FROM LectureUnitCompletion lectureUnitCompletion
                LEFT JOIN lectureUnitCompletion.user user
            WHERE lectureUnitCompletion.lectureUnit = :lectureUnit
            """)
    Set<User> findCompletedUsersForLectureUnit(@Param("lectureUnit") LectureUnit lectureUnit);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            INSERT INTO LectureUnitCompletion (id.lectureUnitId, id.userId, completedAt)
                VALUES (:unitId, :userId, :completedAt)
                ON CONFLICT DO NOTHING
            """)
    void completeIfAbsent(long unitId, long userId, ZonedDateTime completedAt);

    @Modifying
    @Transactional // ok because of modifying query
    @Query("""
            DELETE FROM LectureUnitCompletion completion
            WHERE completion.id.lectureUnitId = :unitId
                AND completion.id.userId = :userId
            """)
    void removeCompletion(long unitId, long userId);

    @EntityGraph(attributePaths = { "id" })
    Set<LectureUnitCompletion> findForDisplayByLectureUnitInAndUserId(Collection<? extends LectureUnit> units, long userId);
}
