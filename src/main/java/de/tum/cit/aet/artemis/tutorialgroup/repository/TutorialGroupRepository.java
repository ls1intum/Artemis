package de.tum.cit.aet.artemis.tutorialgroup.repository;

import java.util.List;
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
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.tutorialgroup.config.TutorialGroupEnabled;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupExportRowDTO;
import de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentDTO;
import de.tum.cit.aet.artemis.tutorialgroup.util.RawTutorialGroupDTO;

@Conditional(TutorialGroupEnabled.class)
@Lazy
@Repository
public interface TutorialGroupRepository extends ArtemisJpaRepository<TutorialGroup, Long> {

    @Query("""
            SELECT g.id, g.title, s.dayOfWeek, s.startTime, s.endTime, s.location, g.campus, g.language, g.additionalInformation, g.capacity, g.isOnline,
                NULL, NULL, NULL, NULL
            FROM TutorialGroup g
                LEFT JOIN g.tutorialGroupSchedule s
            WHERE g.course.id = :courseId
            ORDER BY g.title
            """)
    List<TutorialGroupExportRowDTO> findExportRowsByCourseId(@Param("courseId") long courseId);

    /**
     * Read groups and registrations in the same statement so concurrent edits cannot mix two versions of a roster.
     *
     * @param courseId the course whose tutorial groups to export
     * @return one row per registration and one row with empty student fields for each group without registrations
     */
    @Query("""
            SELECT g.id, g.title, s.dayOfWeek, s.startTime, s.endTime, s.location, g.campus, g.language, g.additionalInformation, g.capacity, g.isOnline,
                u.id, u.registrationNumber, u.firstName, u.lastName
            FROM TutorialGroup g
                LEFT JOIN g.tutorialGroupSchedule s
                LEFT JOIN g.registrations r
                LEFT JOIN r.student u
            WHERE g.course.id = :courseId
            ORDER BY g.title
            """)
    List<TutorialGroupExportRowDTO> findExportRowsWithStudentsByCourseId(@Param("courseId") long courseId);

    /**
     * @param courseIds the courses
     * @return the number of tutorial groups of these courses
     */
    long countByCourseIdIn(Set<Long> courseIds);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
                LEFT JOIN FETCH tutorialGroup.tutorialGroupChannel
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Optional<TutorialGroup> getTutorialGroupWithChannel(@Param("tutorialGroupId") Long tutorialGroupId);

    @Query("""
            SELECT tutorialGroup.title
            FROM TutorialGroup tutorialGroup
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Optional<String> getTutorialGroupTitle(@Param("tutorialGroupId") Long tutorialGroupId);

    @Query("""
            SELECT tutorialGroup.course.id
            FROM TutorialGroup tutorialGroup
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Optional<Long> findCourseIdById(@Param("tutorialGroupId") Long tutorialGroupId);

    @Query("""
            SELECT DISTINCT tutorialGroup.language
            FROM TutorialGroup tutorialGroup
            WHERE tutorialGroup.course.id = :courseId
                AND tutorialGroup.language IS NOT NULL
            """)
    Set<String> findAllUniqueLanguageValuesByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
            WHERE tutorialGroup.course.id = :courseId
            ORDER BY tutorialGroup.title
            """)
    Set<TutorialGroup> findAllByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT DISTINCT tutorialGroup.id
            FROM TutorialGroup tutorialGroup
                JOIN tutorialGroup.course course
                LEFT JOIN tutorialGroup.registrations registration
                LEFT JOIN registration.student student
                LEFT JOIN tutorialGroup.teachingAssistant teachingAssistant
            WHERE (student.id = :userId OR teachingAssistant.id = :userId) AND (course.id = :courseId)
            """)
    Set<Long> findTutorialGroupIdsWhereUserParticipatesForCourseId(@Param("courseId") long courseId, @Param("userId") long userId);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
                LEFT JOIN FETCH tutorialGroup.tutorialGroupChannel
            WHERE tutorialGroup.course.id = :courseId
            ORDER BY tutorialGroup.title
            """)
    Set<TutorialGroup> findAllByCourseIdWithChannel(@Param("courseId") Long courseId);

    boolean existsByTitleAndCourse(String title, Course course);

    boolean existsByTitleAndCourseAndIdNot(String title, Course course, Long id);

    boolean existsByIdAndCourse_Id(Long id, Long courseId);

    /**
     * Reads the tutor, the schedule and the channel id of all groups in an overview. Sessions and registration counts are read separately to avoid
     * multiplying the groups.
     *
     * @param courseId the ID of the course
     * @return the groups in the course, ordered by title
     */
    @Query("""
            SELECT tutorialGroup.id, tutorialGroup.title, tutorialGroup.capacity, tutorialGroup.campus, tutorialGroup.language, tutorialGroup.additionalInformation,
                tutorialGroup.isOnline, tutor.id, tutor.login, tutor.firstName, tutor.lastName, tutor.imageUrl, tutorialGroup.tutorialGroupChannel.id,
                schedule.id, schedule.dayOfWeek, schedule.startTime, schedule.endTime, schedule.repetitionFrequency, schedule.location,
                schedule.validFromInclusive, schedule.validToInclusive
            FROM TutorialGroup tutorialGroup
                LEFT JOIN tutorialGroup.teachingAssistant tutor
                LEFT JOIN tutorialGroup.tutorialGroupSchedule schedule
            WHERE tutorialGroup.course.id = :courseId
            ORDER BY tutorialGroup.title
            """)
    List<TutorialGroupOverviewRow> findAllForCourseOverview(@Param("courseId") long courseId);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
                LEFT JOIN FETCH tutorialGroup.teachingAssistant
                LEFT JOIN FETCH tutorialGroup.registrations
                LEFT JOIN FETCH tutorialGroup.tutorialGroupSessions
                LEFT JOIN FETCH tutorialGroup.tutorialGroupSchedule
                LEFT JOIN FETCH tutorialGroup.tutorialGroupChannel
            WHERE tutorialGroup.course.id = :courseId
            ORDER BY tutorialGroup.title
            """)
    Set<TutorialGroup> findAllByCourseIdWithTeachingAssistantRegistrationsAndSchedule(@Param("courseId") Long courseId);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
                LEFT JOIN FETCH tutorialGroup.teachingAssistant
                LEFT JOIN FETCH tutorialGroup.registrations
                LEFT JOIN FETCH tutorialGroup.tutorialGroupSessions
                LEFT JOIN FETCH tutorialGroup.tutorialGroupSchedule
                LEFT JOIN FETCH tutorialGroup.tutorialGroupChannel
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Optional<TutorialGroup> findByIdWithTeachingAssistantAndRegistrationsAndSessions(@Param("tutorialGroupId") long tutorialGroupId);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
                LEFT JOIN FETCH tutorialGroup.teachingAssistant
                LEFT JOIN FETCH tutorialGroup.course
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Optional<TutorialGroup> findByIdWithTeachingAssistantAndCourse(@Param("tutorialGroupId") long tutorialGroupId);

    Optional<TutorialGroup> findByTutorialGroupChannelId(Long channelId);

    record ChannelGroup(long channelId, long groupId, String title) {
    }

    /**
     * Fetch only the group details displayed in the channel overview.
     *
     * @param channelIds the channels in the overview
     * @return the associated tutorial groups
     */
    @Query("""
            SELECT g.tutorialGroupChannel.id, g.id, g.title
            FROM TutorialGroup g
            WHERE g.tutorialGroupChannel.id IN :channelIds
            """)
    List<ChannelGroup> findGroupsByChannelIds(@Param("channelIds") Set<Long> channelIds);

    @Query("""
            SELECT tutorialGroup
            FROM TutorialGroup tutorialGroup
                LEFT JOIN FETCH tutorialGroup.tutorialGroupSessions
                LEFT JOIN FETCH tutorialGroup.tutorialGroupSchedule
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Optional<TutorialGroup> findByIdWithSessionsAndSchedule(@Param("tutorialGroupId") long tutorialGroupId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.tutorialgroup.util.RawTutorialGroupDTO(
                tutorialGroup.id,
                tutorialGroup.title,
                tutorialGroup.language,
                tutorialGroup.isOnline,
                tutorialGroup.capacity,
                tutorialGroup.campus,
                CONCAT(tutorialGroup.teachingAssistant.firstName, CONCAT(' ', tutorialGroup.teachingAssistant.lastName)),
                tutorialGroup.teachingAssistant.login,
                tutorialGroup.teachingAssistant.id,
                tutorialGroup.teachingAssistant.imageUrl,
                tutorialGroup.additionalInformation,
                channel.id,
                schedule.dayOfWeek,
                schedule.startTime,
                schedule.endTime,
                schedule.location
            )
            FROM TutorialGroup tutorialGroup
                LEFT JOIN tutorialGroup.tutorialGroupChannel channel
                LEFT JOIN tutorialGroup.tutorialGroupSchedule schedule
            WHERE tutorialGroup.id = :tutorialGroupId AND tutorialGroup.course.id = :courseId
            """)
    Optional<RawTutorialGroupDTO> getRawTutorialGroupDTO(@Param("tutorialGroupId") long tutorialGroupId, @Param("courseId") long courseId);

    @Query("""
            SELECT new de.tum.cit.aet.artemis.tutorialgroup.dto.TutorialGroupStudentDTO(
                        student.id,
                        TRIM(CONCAT(COALESCE(student.firstName, ''), ' ', COALESCE(student.lastName, ''))),
                        student.imageUrl,
                        student.login,
                        student.email,
                        student.registrationNumber,
                        registration.registrationDate
                    )
            FROM TutorialGroup tutorialGroup
                JOIN tutorialGroup.registrations registration
                JOIN registration.student student
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    Set<TutorialGroupStudentDTO> getRegisteredStudentsOfTutorialGroup(@Param("tutorialGroupId") long tutorialGroupId);

    @Query("""
            SELECT COUNT(tutorialGroup) > 0
            FROM TutorialGroup tutorialGroup
            WHERE tutorialGroup.teachingAssistant.id = :userId AND tutorialGroup.id = :tutorialGroupId AND tutorialGroup.course.id = :courseId
            """)
    boolean isTutorInTutorialGroup(@Param("userId") long userId, @Param("tutorialGroupId") long tutorialGroupId, @Param("courseId") long courseId);

    default TutorialGroup findByIdWithSessionsAndScheduleElseThrow(long tutorialGroupId) {
        return getValueElseThrow(findByIdWithSessionsAndSchedule(tutorialGroupId), tutorialGroupId);
    }

    default TutorialGroup findByIdWithTeachingAssistantAndCourseElseThrow(long tutorialGroupId) {
        return getValueElseThrow(findByIdWithTeachingAssistantAndCourse(tutorialGroupId), tutorialGroupId);
    }

    default TutorialGroup findByIdWithTeachingAssistantAndRegistrationsElseThrow(long tutorialGroupId) {
        return getValueElseThrow(findByIdWithTeachingAssistantAndRegistrationsAndSessions(tutorialGroupId), tutorialGroupId);
    }

    default Optional<Channel> getTutorialGroupChannel(Long tutorialGroupId) {
        return getTutorialGroupWithChannel(tutorialGroupId).map(TutorialGroup::getTutorialGroupChannel);
    }

    Long countByCourseId(long courseId);

    @EntityGraph(attributePaths = { "course", "teachingAssistant", "tutorialGroupChannel", "tutorialGroupChannel.course", "tutorialGroupChannel.creator" })
    Set<TutorialGroup> findForImportByCourseIdAndTitleIn(long courseId, Set<String> titles);

    @Query("""
            SELECT DISTINCT channel
            FROM TutorialGroup tg
                JOIN tg.tutorialGroupChannel channel
                JOIN channel.conversationParticipants cp
            WHERE tg.course.id = :courseId AND cp.user IN :users
            """)
    Set<Channel> findChannelsWithMembers(long courseId, Set<User> users);

    @Modifying
    @Transactional
    @Query("""
            UPDATE TutorialGroup tg
            SET tg.tutorialGroupChannel = :channel
            WHERE tg.id = :groupId
            """)
    void attachChannel(long groupId, Channel channel);

    /**
     * Deletes a tutorial group with its sessions, registrations and schedule, without loading them. Nothing happens if the group does not exist.
     * The sessions come first, because they also reference the schedule.
     *
     * @param tutorialGroupId the ID of the tutorial group
     */
    @Transactional // ok because a group must not lose only a part of its data
    default void deleteWithSessionsAndRegistrationsAndSchedule(long tutorialGroupId) {
        deleteSessionsOfGroup(tutorialGroupId);
        deleteRegistrationsOfGroup(tutorialGroupId);
        deleteScheduleOfGroup(tutorialGroupId);
        deleteGroup(tutorialGroupId);
    }

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupSession session
            WHERE session.tutorialGroup.id = :tutorialGroupId
            """)
    void deleteSessionsOfGroup(@Param("tutorialGroupId") long tutorialGroupId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupRegistration registration
            WHERE registration.tutorialGroup.id = :tutorialGroupId
            """)
    void deleteRegistrationsOfGroup(@Param("tutorialGroupId") long tutorialGroupId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroupSchedule schedule
            WHERE schedule.tutorialGroup.id = :tutorialGroupId
            """)
    void deleteScheduleOfGroup(@Param("tutorialGroupId") long tutorialGroupId);

    @Transactional // ok because of delete
    @Modifying
    @Query("""
            DELETE FROM TutorialGroup tutorialGroup
            WHERE tutorialGroup.id = :tutorialGroupId
            """)
    void deleteGroup(@Param("tutorialGroupId") long tutorialGroupId);
}
