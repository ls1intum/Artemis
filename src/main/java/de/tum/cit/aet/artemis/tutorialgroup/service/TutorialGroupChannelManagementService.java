package de.tum.cit.aet.artemis.tutorialgroup.service;

import static jakarta.persistence.Persistence.getPersistenceUtil;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.tutorialgroup.config.TutorialGroupEnabled;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupRegistration;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup_;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroupsConfiguration;
import de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupRegistrationRepository;
import de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupRepository;
import de.tum.cit.aet.artemis.tutorialgroup.repository.TutorialGroupsConfigurationRepository;

/**
 * Service for managing the channel connected to a tutorial group.
 */
@Conditional(TutorialGroupEnabled.class)
@Lazy
@Service
public class TutorialGroupChannelManagementService {

    private final ChannelService channelService;

    private final ConversationService conversationService;

    private final TutorialGroupRepository tutorialGroupRepository;

    private final TutorialGroupRegistrationRepository tutorialGroupRegistrationRepository;

    private final ChannelRepository channelRepository;

    private final TutorialGroupsConfigurationRepository configurationRepository;

    private static final Logger log = LoggerFactory.getLogger(TutorialGroupChannelManagementService.class);

    /** Any whitespace in a tutorial group title, which the channel name spells as a hyphen. */
    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    public TutorialGroupChannelManagementService(ChannelService channelService, ConversationService conversationService, TutorialGroupRepository tutorialGroupRepository,
            TutorialGroupRegistrationRepository tutorialGroupRegistrationRepository, ChannelRepository channelRepository,
            TutorialGroupsConfigurationRepository configurationRepository) {
        this.configurationRepository = configurationRepository;
        this.channelService = channelService;
        this.conversationService = conversationService;
        this.tutorialGroupRepository = tutorialGroupRepository;
        this.tutorialGroupRegistrationRepository = tutorialGroupRegistrationRepository;
        this.channelRepository = channelRepository;
    }

    /**
     * Sets up the channels for all tutorial groups of the given course.
     *
     * @param configuration the course settings for the new channels
     */
    public void configureTutorialGroupChannels(TutorialGroupsConfiguration configuration) {
        boolean publicChannels = configuration.getUsePublicTutorialGroupChannels();
        var changed = tutorialGroupRepository.findAllByCourseIdWithChannel(configuration.getCourse().getId()).stream()
                .map(group -> createChannelForTutorialGroup(group, publicChannels)).filter(channel -> channel.getIsPublic() != publicChannels).toList();
        changed.forEach(channel -> channelRepository.updateIsPublic(channel.getId(), publicChannels));
    }

    /**
     * @param course the destination course whose channel settings apply
     * @param groups the tutorial groups imported into the course
     */
    public void createChannelsForImportedGroups(Course course, Collection<TutorialGroup> groups) {
        if (groups.isEmpty()) {
            return;
        }
        var config = configurationRepository.findByCourseId(course.getId()).filter(TutorialGroupsConfiguration::getUseTutorialGroupChannels);
        if (config.isEmpty()) {
            return;
        }
        var members = tutorialGroupRegistrationRepository.findAllByTutorialGroupIn(groups).stream().collect(
                Collectors.groupingBy(registration -> registration.getTutorialGroup().getId(), Collectors.mapping(TutorialGroupRegistration::getStudent, Collectors.toSet())));
        for (var group : groups) {
            var channel = Optional.ofNullable(group.getTutorialGroupChannel()).orElseGet(() -> createTutorialGroupChannel(group, config.get().getUsePublicTutorialGroupChannels()));
            var students = members.getOrDefault(group.getId(), Set.of());
            if (!students.isEmpty()) {
                conversationService.registerUsersToConversation(course, students, channel, Optional.empty());
            }
            registerTeachingAssistant(group, Optional.of(channel));
        }
    }

    /**
     * Removes the channels for all tutorial groups of the given course.
     *
     * @param course the course for which the channels should be removed
     */
    public void removeTutorialGroupChannelsForCourse(Course course) {
        log.debug("Remove tutorial group channels for course with id {}", course.getId());
        Set<TutorialGroup> tutorialGroups = tutorialGroupRepository.findAllByCourseIdWithChannel(course.getId());
        tutorialGroups.forEach(tutorialGroup -> deleteTutorialGroupChannel(tutorialGroup.getId()));
    }

    /**
     * Perform setup of channel for the given tutorial group
     * <p>
     * - Create channel if it does not exist
     * - Add all students of tutorial group to channel
     * - Add teaching assistant to channel and make them moderator
     *
     * @param tutorialGroupToSetUp the tutorial group for which the channel should be set up
     * @param publicChannel        whether a new channel should be public
     * @return the created or existing channel
     */
    public Channel createChannelForTutorialGroup(TutorialGroup tutorialGroupToSetUp, boolean publicChannel) {
        var channel = getTutorialGroupChannel(tutorialGroupToSetUp).orElseGet(() -> createTutorialGroupChannel(tutorialGroupToSetUp, publicChannel));
        addAllStudentsOfTutorialGroupToChannel(tutorialGroupToSetUp);
        addTeachingAssistantToTutorialGroupChannel(tutorialGroupToSetUp);
        log.debug("Setup channel for tutorial group with id {} with channel id {}", tutorialGroupToSetUp.getId(), channel.getId());
        return channel;
    }

    /**
     * Updates the name of the tutorial group channel to the current title of the tutorial group.
     *
     * @param tutorialGroup the tutorial group for which the channel should be updated
     */
    public void updateNameOfTutorialGroupChannelIfItExists(TutorialGroup tutorialGroup) {
        getTutorialGroupChannel(tutorialGroup).ifPresentOrElse(channel -> {
            channel.setName(determineUniqueTutorialGroupChannelName(tutorialGroup, channel));
            channelRepository.updateNameDescriptionAndTopic(channel.getId(), channel.getName(), null, null);
            log.debug("Updated title of channel with id {} of tutorial group with id {}", channel.getId(), tutorialGroup.getId());
        }, () -> log.debug("Channel for tutorial group with id {} does not exist, cannot update title", tutorialGroup.getId()));
    }

    /**
     * Delete the tutorial group channel of the given tutorial group.
     *
     * @param tutorialGroupId the id of the tutorial group of the channel to be deleted
     */
    public void deleteTutorialGroupChannel(Long tutorialGroupId) {
        tutorialGroupRepository.getTutorialGroupWithChannel(tutorialGroupId).ifPresentOrElse(tgroup -> {
            if (tgroup.getTutorialGroupChannel() != null) {
                var channel = tgroup.getTutorialGroupChannel();
                tgroup.setTutorialGroupChannel(null);
                tutorialGroupRepository.save(tgroup);
                conversationService.deleteConversation(channel.getId());
            }
            log.debug("Tutorial group with id {} does not have a channel, cannot delete channel", tutorialGroupId);
        }, () -> log.debug("Tutorial with id {} does not exist, cannot delete channel", tutorialGroupId));
    }

    /**
     * Registers the teaching assistant of the given tutorial group to the channel of the tutorial group.
     * <p>
     * In addition, grants the teaching assistant the moderator role for the channel.
     *
     * @param tutorialGroup the tutorial group for which the teaching assistant should be registered to the channel
     */
    public void addTeachingAssistantToTutorialGroupChannel(TutorialGroup tutorialGroup) {
        registerTeachingAssistant(tutorialGroup, getTutorialGroupChannel(tutorialGroup));
    }

    private void registerTeachingAssistant(TutorialGroup tutorialGroup, Optional<Channel> tutorialGroupChannelOptional) {
        var teachingAssistantOptional = getTeachingAssistant(tutorialGroup);

        if (teachingAssistantOptional.isPresent() && tutorialGroupChannelOptional.isPresent()) {
            var teachingAssistant = teachingAssistantOptional.get();
            var channel = tutorialGroupChannelOptional.get();
            conversationService.registerUsersToConversation(tutorialGroup.getCourse(), Set.of(teachingAssistant), channel, Optional.empty());
            log.debug("Added teaching assistant with id {} to the channel with id {} of the tutorial group with id {}", teachingAssistant.getId(), channel.getId(),
                    tutorialGroup.getId());
            channelService.grantChannelModeratorRole(channel, Set.of(teachingAssistant));
            log.debug("Granted teaching assistant with id {} moderator role for the channel with id {} of the tutorial group with id {}", teachingAssistant.getId(),
                    channel.getId(), tutorialGroup.getId());
        }
        else {
            tutorialGroupChannelOptional.ifPresent(
                    channel -> log.debug("Could not add teaching assistant to channel with id {} of tutorial group with id {} because the teaching assistant is not present",
                            channel.getId(), tutorialGroup.getId()));
            teachingAssistantOptional.ifPresent(
                    teachingAssistant -> log.debug("Could not add teaching assistant with id {} to channel of tutorial group with id {} because the channel is not present",
                            teachingAssistant.getId(), tutorialGroup.getId()));
        }
    }

    /**
     * Grants the given users the moderator role for the channel of the given tutorial group.
     *
     * @param tutorialGroup the tutorial group of the channel for which the users should be granted the moderator role
     * @param users         the users for which the moderator role should be granted
     */
    public void grantUsersModeratorRoleToTutorialGroupChannel(TutorialGroup tutorialGroup, Set<User> users) {
        getTutorialGroupChannel(tutorialGroup).ifPresentOrElse(channel -> {
            channelService.grantChannelModeratorRole(channel, users);
            log.debug("Granted users with ids {} moderator role for the channel with id {} of the tutorial group with id {}",
                    users.stream().map(User::getId).collect(Collectors.toSet()), channel.getId(), tutorialGroup.getId());
        }, () -> log.debug("Channel for tutorial group with id {} does not exist, cannot grant users moderator role for channel", tutorialGroup.getId()));
    }

    /**
     * Add the given users to the tutorial group channel of the given tutorial group.
     *
     * @param tutorialGroup the tutorial group of the channel to which the users should be added
     * @param usersToAdd    the users to be added to the channel
     */
    public void addUsersToTutorialGroupChannel(TutorialGroup tutorialGroup, Set<User> usersToAdd) {
        registerUsers(tutorialGroup, usersToAdd, getTutorialGroupChannel(tutorialGroup));
    }

    void registerUsers(TutorialGroup tutorialGroup, Set<User> usersToAdd, Optional<Channel> tutorialGroupChannel) {
        tutorialGroupChannel.ifPresentOrElse(channel -> {
            conversationService.registerUsersToConversation(tutorialGroup.getCourse(), usersToAdd, channel, Optional.empty());
            log.debug("Added users with ids {} to the channel with id {} of the tutorial group with id {}", usersToAdd.stream().map(User::getId).collect(Collectors.toSet()),
                    channel.getId(), tutorialGroup.getId());
        }, () -> log.debug("Channel for tutorial group with id {} does not exist, cannot add users to channel", tutorialGroup.getId()));
    }

    /**
     * Remove the given users from the tutorial group channel of the given tutorial group.
     *
     * @param tutorialGroup the tutorial group of the channel from which the users should be removed
     * @param usersToRemove the users to be removed from the channel
     */
    public void removeUsersFromTutorialGroupChannel(TutorialGroup tutorialGroup, Set<User> usersToRemove) {
        getTutorialGroupChannel(tutorialGroup).ifPresentOrElse(channel -> {
            conversationService.deregisterUsersFromAConversation(tutorialGroup.getCourse(), usersToRemove, channel);
            log.debug("Removed users with ids {} from the channel with id {} of the tutorial group with id {}", usersToRemove.stream().map(User::getId).collect(Collectors.toSet()),
                    channel.getId(), tutorialGroup.getId());
        }, () -> log.debug("Channel for tutorial group with id {} does not exist, cannot remove users from channel", tutorialGroup.getId()));
    }

    /**
     * Removes the given users from all tutorial group channels of the given course, except the channel of their target group, where they keep their membership.
     *
     * @param course             the course of the tutorial groups
     * @param targetGroupToUsers the users to be removed from the other channels, by their target group
     */
    public void removeUsersFromOtherTutorialGroupChannelsInCourse(Course course, Map<TutorialGroup, Set<User>> targetGroupToUsers) {
        var users = targetGroupToUsers.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        tutorialGroupRepository.findChannelsWithMembers(course.getId(), users).forEach(channel -> {
            var usersToRemove = targetGroupToUsers.entrySet().stream().filter(entry -> !channel.equals(entry.getKey().getTutorialGroupChannel()))
                    .flatMap(entry -> entry.getValue().stream()).collect(Collectors.toSet());
            if (!usersToRemove.isEmpty()) {
                conversationService.deregisterUsersFromAConversation(course, usersToRemove, channel);
            }
        });
    }

    /**
     * Add all students of the given tutorial group to the channel of the tutorial group.
     *
     * @param tutorialGroup the tutorial group for which all students should be added to the channel
     */
    private void addAllStudentsOfTutorialGroupToChannel(TutorialGroup tutorialGroup) {
        var studentsToAdd = tutorialGroupRegistrationRepository.findAllByTutorialGroup(tutorialGroup).stream().map(TutorialGroupRegistration::getStudent)
                .collect(Collectors.toSet());
        addUsersToTutorialGroupChannel(tutorialGroup, studentsToAdd);
    }

    /**
     * Creates a channel for the given tutorial group in the database.
     *
     * @param tutorialGroup the tutorial group for which the channel should be created
     * @param publicChannel whether the new channel should be public
     * @return the created channel
     */
    private Channel createTutorialGroupChannel(TutorialGroup tutorialGroup, boolean publicChannel) {
        var tutorialGroupChannel = new Channel();
        tutorialGroupChannel.setName(determineUniqueTutorialGroupChannelName(tutorialGroup, tutorialGroupChannel));
        tutorialGroupChannel.setIsPublic(publicChannel);
        tutorialGroupChannel.setIsAnnouncementChannel(false);
        var persistedChannel = channelService.createChannel(tutorialGroup.getCourse(), tutorialGroupChannel, Optional.empty());
        log.debug("Created channel with id {} for tutorial group with id {}", persistedChannel.getId(), tutorialGroup.getId());
        tutorialGroup.setTutorialGroupChannel(persistedChannel);
        tutorialGroupRepository.attachChannel(tutorialGroup.getId(), persistedChannel);
        log.debug("Added channel with id {} to tutorial group with id {}", persistedChannel.getId(), tutorialGroup.getId());

        return persistedChannel;
    }

    /**
     * Determines a unique channel name for the given tutorial group based on the tutorial group title.
     *
     * @param tutorialGroup        the tutorial group for which the channel name should be determined
     * @param tutorialGroupChannel the existing channel, or a new channel without a name during creation
     * @return a unique channel name for the given tutorial group
     * @throws IllegalStateException if a unique channel name could not be determined
     */
    private String determineUniqueTutorialGroupChannelName(TutorialGroup tutorialGroup, Channel tutorialGroupChannel) {
        Course course = tutorialGroup.getCourse();
        String cleanedGroupTitle = WHITESPACE.matcher(tutorialGroup.getTitle()).replaceAll("-").toLowerCase(Locale.ROOT);
        String channelName = "tutorgroup-" + cleanedGroupTitle.substring(0, Math.min(cleanedGroupTitle.length(), 18));

        if (channelName.equals(tutorialGroupChannel.getName()) || !channelRepository.existsChannelByNameAndCourseId(channelName, course.getId())) {
            // The channel already owns this name, or it is not used in the course yet.
            return channelName;
        }

        // Keep the separator on every retry, shortening the base to leave room for the numeric suffix.
        StringBuilder suffix = new StringBuilder("-");
        // Retain at least the first character of the base name within the 30-character limit.
        while (suffix.length() < 29) {
            suffix.append(ThreadLocalRandom.current().nextInt(0, 10));
            String candidate = channelName.substring(0, Math.min(channelName.length(), 30 - suffix.length())) + suffix;
            if (candidate.equals(tutorialGroupChannel.getName()) || !channelRepository.existsChannelByNameAndCourseId(candidate, course.getId())) {
                return candidate;
            }
        }

        throw new IllegalStateException("Could not create a unique channel name for tutorial group with id " + tutorialGroup.getId());
    }

    /**
     * Get the tutorial group belonging to the given channel.
     *
     * @param channel the channel for which the tutorial group should be fetched
     * @return the tutorial group belonging to the channel, if it exists
     */
    public Optional<TutorialGroup> getTutorialGroupBelongingToChannel(Channel channel) {
        return tutorialGroupRepository.findByTutorialGroupChannelId(channel.getId());
    }

    /**
     * Get the channel of the given tutorial group.
     *
     * @param tutorialGroup the tutorial group for which the channel should be fetched
     * @return the channel of the tutorial group, if it exists
     */
    public Optional<Channel> getTutorialGroupChannel(TutorialGroup tutorialGroup) {
        return tutorialGroupRepository.getTutorialGroupChannel(tutorialGroup.getId());
    }

    /**
     * Get the teaching assistant of the given tutorial group. If the teaching assistant is not loaded, it will be fetched from the database.
     *
     * @param tutorialGroup the tutorial group for which the teaching assistant should be fetched
     * @return the teaching assistant of the tutorial group, if it exists
     */
    private Optional<User> getTeachingAssistant(TutorialGroup tutorialGroup) {
        if (getPersistenceUtil().isLoaded(tutorialGroup, TutorialGroup_.TEACHING_ASSISTANT)) {
            return Optional.ofNullable(tutorialGroup.getTeachingAssistant());
        }
        else {
            return Optional.ofNullable(tutorialGroupRepository.findByIdWithTeachingAssistantAndCourseElseThrow(tutorialGroup.getId()).getTeachingAssistant());
        }
    }
}
