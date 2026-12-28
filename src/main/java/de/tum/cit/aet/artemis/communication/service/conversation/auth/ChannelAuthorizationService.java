package de.tum.cit.aet.artemis.communication.service.conversation.auth;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipantSettingsView;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ChannelAuthorizationService extends ConversationAuthorizationService {

    public ChannelAuthorizationService(UserRepository userRepository, AuthorizationCheckService authorizationCheckService,
            ConversationParticipantRepository conversationParticipantRepository) {
        super(conversationParticipantRepository, userRepository, authorizationCheckService);
    }

    /**
     * Checks if a user is allowed to create a channel in a course or throws an exception if not
     *
     * Teaching assistants can create regular channels, announcement channels can only be created by instructors, as only instructors can moderate them.
     *
     * @param course                the course the channel should be created in
     * @param user                  the user that wants to create the channel
     * @param isAnnouncementChannel whether the channel to create is an announcement channel
     */
    public void isAllowedToCreateChannel(@NonNull Course course, @NonNull User user, boolean isAnnouncementChannel) {
        var userToCheck = getUserIfNecessary(user);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(isAnnouncementChannel ? Role.INSTRUCTOR : Role.TEACHING_ASSISTANT, course, userToCheck);
    }

    /**
     * Checks if a user is allowed to create a new message in a channel or throws an exception if not
     *
     * @param channel the channel the message should be created
     * @param user    the user that wants to create the message
     */
    public void isAllowedToCreateNewAnswerPostInChannel(@NonNull Channel channel, @NonNull User user) {
        checkRepliesAllowed(channel);
        var userToCheck = getUserIfNecessary(user);
        var isChannelMember = isMember(channel, userToCheck.getId());
        if (!isChannelMember) {
            throw new AccessForbiddenException("User is not a member of the channel");
        }
    }

    /**
     * Checks if a user is allowed to create a new answer message in a channel or throws an exception if not
     *
     * @param channel the channel the answer message should be created
     * @param user    the user that wants to create answer the message
     */
    public void isAllowedToCreateNewPostInChannel(@NonNull Channel channel, @NonNull User user) {
        var isAnnouncementChannel = channel.getIsAnnouncementChannel();
        var isArchivedChannel = channel.getIsArchived();
        if (isArchivedChannel) {
            throw new AccessForbiddenException("You are not allowed to create a new post in an archived channel.");
        }
        var userToCheck = getUserIfNecessary(user);
        if (isAnnouncementChannel) {
            if (!hasChannelModerationRights(channel, userToCheck)) {
                throw new AccessForbiddenException("You are not allowed to post in this channel");
            }
        }
    }

    /**
     * Checks if a user is allowed to edit a channel or throws an exception if not
     *
     * @param channel the channel that should be edited
     * @param user    the user that wants to edit the channel
     */
    public void isAllowedToUpdateChannel(@NonNull Channel channel, @NonNull User user) {
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        if (!hasChannelModerationRights(channel, userToCheck)) {
            throw new AccessForbiddenException("You are not allowed to update this channel");
        }
    }

    /**
     * Checks if a user is allowed to edit or delete messages of other users in a channel
     *
     * @param channel the channel that should be edited
     * @param user    the user that wants to edit or delete messages
     * @return true if the user is allowed to edit or delete messages in the channel, false otherwise
     */
    public boolean isAllowedToEditOrDeleteMessagesOfOtherUsers(@NonNull Channel channel, @NonNull User user) {
        var userToCheck = getUserIfNecessary(user);
        return hasChannelModerationRights(channel, userToCheck);
    }

    /**
     * Checks if a user is allowed to delete a channel or throws an exception if not
     *
     * @param channel the channel that should be deleted
     * @param user    the user that wants to delete the channel
     */
    public void isAllowedToDeleteChannel(@NonNull Channel channel, @NonNull User user) {
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        // either instructor or moderator who is also the creator
        var isInstructor = authorizationCheckService.isAtLeastInstructorInCourse(channel.getCourse(), userToCheck);
        if (!isInstructor && (!userToCheck.equals(channel.getCreator()) || !isChannelModerator(channel.getId(), userToCheck.getId()))) {
            throw new AccessForbiddenException("You are not allowed to delete this channel");
        }
    }

    /**
     * Checks if a user is a member of a channel
     *
     * @param channel the channel loaded for this request
     * @param userId  the id of the user
     * @return whether the channel is course-wide or has an explicit membership
     */
    private boolean isMember(Channel channel, long userId) {
        return channel.getIsCourseWide() || conversationParticipantRepository.existsByConversationIdAndUserId(channel.getId(), userId);
    }

    /**
     * Checks if a user is a member of a channel
     *
     * @param courseWide  whether every member of the course belongs to the channel
     * @param participant optional participant for the user
     * @return true if the user is a member of the channel, false otherwise
     */
    public boolean isMember(boolean courseWide, Optional<ConversationParticipantSettingsView> participant) {
        return courseWide || participant.isPresent();
    }

    /**
     * Checks if a user is a moderator of a channel
     *
     * @param channelId the id of the channel
     * @param userId    the id of the user
     * @return true if the user is a moderator of the channel, false otherwise
     */
    private boolean isChannelModerator(long channelId, long userId) {
        return conversationParticipantRepository.existsByConversationIdAndUserIdAndIsModeratorTrue(channelId, userId);
    }

    /**
     * Checks if a user has channel moderation rights to a channel
     * <p>
     * Note: Either the user is a course instructor or a channel moderator to have moderation rights
     *
     * @param channel the persisted channel loaded for this request
     * @param user    the user to check
     * @return whether the user moderates the channel or is an instructor
     */
    public boolean hasChannelModerationRights(@NonNull Channel channel, @NonNull User user) {
        return isChannelModerator(channel.getId(), user.getId()) || authorizationCheckService.isAtLeastInstructorInCourse(channel.getCourse(), getUserIfNecessary(user));
    }

    /**
     * Checks if a user has channel moderation rights to a channel
     * <p>
     * Note: Either the user is a course instructor or a channel moderator to have moderation rights
     *
     * @param courseId    the course
     * @param user        the user
     * @param participant optional participant for the user
     * @return true if the user has moderation rights, false otherwise
     */
    public boolean hasChannelModerationRights(long courseId, @NonNull User user, Optional<ConversationParticipantSettingsView> participant) {
        return participant.map(ConversationParticipantSettingsView::isModerator).orElse(false) || isCourseInstructor(courseId, user);
    }

    /**
     * Resolve moderation rights shared by all channels in the course.
     *
     * @param courseId course containing the channels
     * @param user     channel viewer
     * @return whether the viewer has instructor access
     */
    public boolean isCourseInstructor(long courseId, User user) {
        return authorizationCheckService.isAtLeastInstructorInCourse(courseId, user);
    }

    /**
     * Checks if a user is allowed to register users to a channel or throws an exception if not
     *
     * @param channel    the channel the users should be registered to
     * @param userLogins the logins of the users that should be registered
     * @param user       the user that wants to register the users
     */
    public void isAllowedToRegisterUsersToChannel(@NonNull Channel channel, @Nullable List<String> userLogins, @NonNull User user) {
        var userLoginsToCheck = Objects.requireNonNullElse(userLogins, new ArrayList<>());
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        var isJoinRequest = userLoginsToCheck.size() == 1 && userLoginsToCheck.getFirst().equals(userToCheck.getLogin());
        if (isJoinRequest) {
            if (!channel.getIsPublic() && !authorizationCheckService.isAtLeastInstructorInCourse(channel.getCourse(), userToCheck)) {
                throw new AccessForbiddenException("You are not allowed to join this channel");
            }
        }
        else if (!hasChannelModerationRights(channel, userToCheck)) {
            throw new AccessForbiddenException("You are not allowed to register users to this channel");
        }
    }

    /**
     * Checks if a user is allowed to grant the channel moderator role to a user or throws an exception if not
     *
     * @param channel the channel
     * @param user    the user that wants to grant the channel moderator role
     */
    public void isAllowedToGrantChannelModeratorRole(@NonNull Channel channel, @NonNull User user) {
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        if (!hasChannelModerationRights(channel, userToCheck)) {
            throw new AccessForbiddenException("You are not allowed to grant channel moderator role");
        }
    }

    /**
     * Checks if a user is allowed to revoke channel moderator role from a user or throws an exception if not
     *
     * @param channel the channel the rights should be revoked from
     * @param user    the user that wants to revoke the channel moderator role
     */
    public void isAllowedToRevokeChannelModeratorRole(@NonNull Channel channel, @NonNull User user) {
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        if (!hasChannelModerationRights(channel, userToCheck)) {
            throw new AccessForbiddenException("You are not allowed to revoke the channel moderator role");
        }
    }

    /**
     * Checks if a user is allowed to remove a user from a channel or throws an exception if not
     *
     * @param channel    the channel the user should be removed from
     * @param userLogins the logins of the users that should be removed
     * @param user       the user that wants to remove the users
     */
    public void isAllowedToDeregisterUsersFromChannel(@NonNull Channel channel, @Nullable List<String> userLogins, @NonNull User user) {
        var userLoginsToCheck = Objects.requireNonNullElse(userLogins, new ArrayList<>());
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        if (hasChannelModerationRights(channel, userToCheck)) {
            return;
        }
        var isChannelMember = isMember(channel, userToCheck.getId());
        if (!isChannelMember) {
            throw new AccessForbiddenException("User is not a member of the channel");
        }
        var isSelfDeRegistration = userLoginsToCheck.size() == 1 && userLoginsToCheck.getFirst().equals(userToCheck.getLogin());
        if (!isSelfDeRegistration) {
            throw new AccessForbiddenException("You are not allowed to deregister other users from this channel");
        }
    }

    /**
     * Checks if a user is allowed to archive a channel or throws an exception if not
     *
     * @param channel the channel that should be archived
     * @param user    the user that wants to archive the channel
     */
    public void isAllowedToArchiveChannel(@NonNull Channel channel, @NonNull User user) {
        isAllowedToChangeArchivalStatus(channel, user);
    }

    /**
     * Checks if a user is allowed to unarchive a channel or throws an exception if not
     *
     * @param channel the channel that should be unarchived
     * @param user    the user that wants to unarchive the channel
     */
    public void isAllowedToUnArchiveChannel(@NonNull Channel channel, @NonNull User user) {
        isAllowedToChangeArchivalStatus(channel, user);
    }

    private void isAllowedToChangeArchivalStatus(@NonNull Channel channel, @NonNull User user) {
        var userToCheck = getUserIfNecessary(user);
        checkChannelAccessibleToUserElseThrow(channel, userToCheck);
        if (!hasChannelModerationRights(channel, userToCheck)) {
            throw new AccessForbiddenException("You are not allowed to archive/unarchive this channel");
        }
    }

    private void checkChannelAccessibleToUserElseThrow(Channel channel, User user) {
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, channel.getCourse(), user);
        if (!channel.isVisibleToStudents() && !authorizationCheckService.isAtLeastTeachingAssistantInCourse(channel.getCourse(), user)) {
            throw new AccessForbiddenException("This channel is not visible to students yet");
        }
    }

    /**
     * Check whether a verified channel member may reply.
     *
     * @param channel the channel of the parent post
     */
    public void checkRepliesAllowed(Channel channel) {
        if (channel.getIsArchived()) {
            throw new AccessForbiddenException("You are not allowed to create a new answer post in an archived channel.");
        }
    }
}
