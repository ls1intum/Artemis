package de.tum.cit.aet.artemis.communication.repository.conversation;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.dto.ChannelIdAndNameDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelListEntryDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelSubTypeReferenceDatesDTO;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;

@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface ChannelRepository extends ArtemisJpaRepository<Channel, Long> {

    /** Single exercise or lecture channel. Keep the course and visibility checks ahead of any disclosure. */
    record LinkedChannel(long courseId, boolean visible, ChannelListEntryDTO details) {
    }

    @Query("""
            SELECT new de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository$LinkedChannel(c.course.id,
                (e.exerciseGroup IS NULL AND (e.releaseDate IS NULL OR e.releaseDate < :now) AND (exam.id IS NULL OR exam.visibleDate < :now)),
                new de.tum.cit.aet.artemis.communication.dto.ChannelListEntryDTO(
                    c.id, c.creationDate, c.lastMessageDate, creator.id, creator.login, creator.firstName, creator.lastName, creator.imageUrl,
                    c.name, c.description, c.topic, c.isPublic, c.isAnnouncementChannel, c.isArchived, c.isCourseWide, e.id, l.id, exam.id, null, null))
            FROM Channel c
                LEFT JOIN c.creator creator
                LEFT JOIN c.exercise e
                LEFT JOIN c.lecture l
                LEFT JOIN c.exam exam
            WHERE e.id = :exerciseId OR l.id = :lectureId
            """)
    LinkedChannel findLinkedChannel(Long exerciseId, Long lectureId, ZonedDateTime now);

    record Overview(long channelId, long userId, Long participantId, Boolean moderator, Boolean favorite, Boolean hidden, Boolean muted, ZonedDateTime lastRead, Long unread,
            long members) {
    }

    /**
     * Fetch the viewer's settings even when a channel has no other members. Course-wide membership is counted once per course.
     *
     * @param channelIds the channels in the overview
     * @param userId     the viewer
     * @return one row per channel with nullable settings for non-members
     */
    @Query("""
            SELECT c.id, :userId, viewer.id, viewer.isModerator, viewer.isFavorite, viewer.isHidden, viewer.isMuted, viewer.lastRead, viewer.unreadMessagesCount, COUNT(participant.id)
            FROM Channel c
                LEFT JOIN c.conversationParticipants viewer ON viewer.user.id = :userId
                LEFT JOIN c.conversationParticipants participant ON c.isCourseWide = FALSE
            WHERE c.id IN :channelIds
            GROUP BY c.id, viewer.id, viewer.isModerator, viewer.isFavorite, viewer.isHidden, viewer.isMuted, viewer.lastRead, viewer.unreadMessagesCount
            """)
    List<Overview> findOverview(@Param("channelIds") Set<Long> channelIds, @Param("userId") long userId);

    /**
     * Fetch personalized settings for a membership update. A removed recipient still needs a row, with no membership.
     * The uncorrelated count is shared across recipients, avoiding a join of every viewer to every participant.
     *
     * @param channelId the updated channel
     * @param userIds   the recipients
     * @return one overview per viewer
     */
    @Query("""
            SELECT c.id, u.id, viewer.id, viewer.isModerator, viewer.isFavorite, viewer.isHidden, viewer.isMuted, viewer.lastRead, viewer.unreadMessagesCount,
                (SELECT COUNT(p.id) FROM ConversationParticipant p WHERE p.conversation.id = :channelId)
            FROM Channel c
                JOIN User u ON u.id IN :userIds
                LEFT JOIN c.conversationParticipants viewer ON viewer.user = u
            WHERE c.id = :channelId
            """)
    List<Overview> findMembershipOverviews(long channelId, Set<Long> userIds);

    @Query("""
            SELECT DISTINCT channel
            FROM Channel channel
                LEFT JOIN FETCH channel.creator
                JOIN FETCH channel.course
            WHERE channel.course.id = :courseId
            ORDER BY channel.name
            """)
    List<Channel> findChannelsByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT channel
            FROM Channel channel
            WHERE channel.course.id = :courseId AND channel.lecture IS NOT NULL
            """)
    Set<Channel> findLectureChannelsByCourseId(@Param("courseId") Long courseId);

    @Query("""
            SELECT channel.name
            FROM Channel channel
            WHERE channel.lecture.id = :lectureId
            """)
    String findChannelNameByLectureId(@Param("lectureId") Long lectureId);

    @Query("""
            SELECT channel
            FROM Channel channel
            WHERE channel.lecture.id = :lectureId
            """)
    Channel findChannelByLectureId(@Param("lectureId") Long lectureId);

    @Query("""
            SELECT DISTINCT channel
            FROM Channel channel
            WHERE channel.exam.id = :examId
            """)
    Channel findChannelByExamId(@Param("examId") Long examId);

    @Query("""
            SELECT DISTINCT channel
            FROM Channel channel
            WHERE channel.exercise.id = :exerciseId
            """)
    Channel findChannelByExerciseId(@Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT DISTINCT channel.id
            FROM Channel channel
            WHERE channel.exercise.id = :exerciseId
            """)
    Long findChannelIdByExerciseId(@Param("exerciseId") Long exerciseId);

    /**
     * Reads the name of the channel of an exercise.
     * <p>
     * A projection, because the channel points back at its exercise and its course with eager associations: loading the channel as an entity to read its name reads
     * the exercise with all its columns, and the course, as well.
     *
     * @param exerciseId the id of the exercise
     * @return the name of the channel, or null if the exercise has none
     */
    @Query("""
            SELECT DISTINCT channel.name
            FROM Channel channel
            WHERE channel.exercise.id = :exerciseId
            """)
    String findChannelNameByExerciseId(@Param("exerciseId") Long exerciseId);

    @Query("""
            SELECT DISTINCT channel.id
            FROM Channel channel
            WHERE channel.exam.id = :examId
            """)
    Long findChannelIdByExamId(@Param("examId") Long examId);

    /**
     * Join only this viewer's membership, even in course-wide channels. Student visibility is independent of
     * membership. Lectures stay visible and the exam visibility date can precede its start.
     *
     * @param courseId          the course
     * @param userId            the viewer
     * @param joinedOnly        restrict the sidebar to joined and course-wide channels
     * @param studentVisibility apply the release rules for students
     * @param now               the visibility cutoff
     * @return the channels in name order
     */
    @Query("""
            SELECT c.id, c.creationDate, c.lastMessageDate, creator.id, creator.login, creator.firstName, creator.lastName, creator.imageUrl,
                c.name, c.description, c.topic, c.isPublic, c.isAnnouncementChannel, c.isArchived, c.isCourseWide, e.id, l.id, exam.id,
                COALESCE(e.releaseDate, l.startDate, exam.startDate), COALESCE(e.dueDate, l.endDate, exam.endDate)
            FROM Channel c
                LEFT JOIN c.conversationParticipants viewer ON viewer.user.id = :userId
                LEFT JOIN c.creator creator
                LEFT JOIN c.exercise e
                LEFT JOIN c.lecture l
                LEFT JOIN c.exam exam
            WHERE c.course.id = :courseId
                AND (:joinedOnly = FALSE OR c.isCourseWide = TRUE OR viewer.id IS NOT NULL)
                AND (:studentVisibility = FALSE OR (e.exerciseGroup IS NULL AND (e.releaseDate IS NULL OR e.releaseDate < :now)
                    AND (exam.id IS NULL OR exam.visibleDate < :now)))
            ORDER BY c.name
            """)
    List<ChannelListEntryDTO> findChannelList(long courseId, long userId, boolean joinedOnly, boolean studentVisibility, ZonedDateTime now);

    /**
     * Reads the given channels, regardless of whether a viewer joined them or may see them. The caller checks the access.
     *
     * @param channelIds the channels to read
     * @return the channels in no particular order
     */
    @Query("""
            SELECT c.id, c.creationDate, c.lastMessageDate, creator.id, creator.login, creator.firstName, creator.lastName, creator.imageUrl,
                c.name, c.description, c.topic, c.isPublic, c.isAnnouncementChannel, c.isArchived, c.isCourseWide, e.id, l.id, exam.id,
                COALESCE(e.releaseDate, l.startDate, exam.startDate), COALESCE(e.dueDate, l.endDate, exam.endDate)
            FROM Channel c
                LEFT JOIN c.creator creator
                LEFT JOIN c.exercise e
                LEFT JOIN c.lecture l
                LEFT JOIN c.exam exam
            WHERE c.id IN :channelIds
            """)
    List<ChannelListEntryDTO> findListEntriesByIds(Set<Long> channelIds);

    @Query("""
            SELECT c.id, c.name
            FROM Channel c
                LEFT JOIN c.exercise e
                LEFT JOIN c.exam exam
            WHERE c.course.id = :courseId
                AND (c.isCourseWide = TRUE OR c.isPublic = TRUE)
                AND e.exerciseGroup IS NULL
                AND (e.releaseDate IS NULL OR e.releaseDate < :now)
                AND (exam.id IS NULL OR exam.visibleDate < :now)
            """)
    List<ChannelIdAndNameDTO> findPublicChannelNames(long courseId, ZonedDateTime now);

    @Query("""
            SELECT DISTINCT channel
            FROM Channel channel
            WHERE channel.course.id = :courseId
                AND channel.name = :name
            ORDER BY channel.name
            """)
    Set<Channel> findChannelByCourseIdAndName(@Param("courseId") Long courseId, @Param("name") String name);

    boolean existsChannelByNameAndCourseId(String name, Long courseId);

    boolean existsByIdAndIsCourseWideTrue(long channelId);

    boolean existsByCourseIdAndNameIn(Long courseId, Collection<String> names);

    @Query("""
            SELECT DISTINCT channel
            FROM Channel channel
            WHERE channel.course.id = :courseId
                AND channel.name = :name
                AND channel.id <> :channelId
            ORDER BY channel.name
            """)
    Set<Channel> findChannelByCourseIdAndNameAndIdNot(@Param("courseId") Long courseId, @Param("name") String name, @Param("channelId") Long channelId);

    /**
     * Projects the dates of the exercise, lecture or exam the given channels belong to.
     * <p>
     * The conversation sidebar marks a channel as current when its referenced item is happening around now. Taking the
     * dates off {@code channel.getExercise()} and friends would resolve one lazy proxy per channel; this answers for all
     * of them in a single query and reads three columns rather than three entity graphs.
     *
     * @param channelIds the channels to look up
     * @return the reference dates, one entry per channel that references an exercise, lecture or exam
     */
    @Query("""
            SELECT NEW de.tum.cit.aet.artemis.communication.dto.ChannelSubTypeReferenceDatesDTO(
                channel.id,
                COALESCE(exercise.releaseDate, lecture.startDate, exam.startDate),
                COALESCE(exercise.dueDate, lecture.endDate, exam.endDate))
            FROM Channel channel
                LEFT JOIN channel.exercise exercise
                LEFT JOIN channel.lecture lecture
                LEFT JOIN channel.exam exam
            WHERE channel.id IN :channelIds
                AND (channel.exercise IS NOT NULL OR channel.lecture IS NOT NULL OR channel.exam IS NOT NULL)
            """)
    Set<ChannelSubTypeReferenceDatesDTO> findSubTypeReferenceDates(@Param("channelIds") Collection<Long> channelIds);

    /**
     * Writes the name, description and topic of a channel and no other column, so that a change of another setting since the channel was read is kept.
     *
     * @param channelId   the channel
     * @param name        the new name, or null to keep the stored one
     * @param description the new description, or null to keep the stored one
     * @param topic       the new topic, or null to keep the stored one
     * @return the number of updated rows, 0 if the channel no longer exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE Channel channel
            SET channel.name = COALESCE(:name, channel.name),
                channel.description = COALESCE(:description, channel.description),
                channel.topic = COALESCE(:topic, channel.topic)
            WHERE channel.id = :channelId
            """)
    int updateNameDescriptionAndTopic(@Param("channelId") long channelId, @Param("name") @Nullable String name, @Param("description") @Nullable String description,
            @Param("topic") @Nullable String topic);

    /**
     * Archives or unarchives a channel without writing any other column.
     *
     * @param channelId  the channel
     * @param isArchived the new state
     * @return the number of updated rows, 0 if the channel already has this state or no longer exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE Channel channel
            SET channel.isArchived = :isArchived
            WHERE channel.id = :channelId
                AND channel.isArchived <> :isArchived
            """)
    int updateIsArchived(@Param("channelId") long channelId, @Param("isArchived") boolean isArchived);

    /**
     * Makes a channel public or private without writing any other column.
     *
     * @param channelId the channel
     * @param isPublic  the new state
     * @return the number of updated rows, 0 if the channel no longer exists
     */
    @Transactional // ok because of modifying query
    @Modifying
    @Query("""
            UPDATE Channel channel
            SET channel.isPublic = :isPublic
            WHERE channel.id = :channelId
            """)
    int updateIsPublic(@Param("channelId") long channelId, @Param("isPublic") boolean isPublic);
}
