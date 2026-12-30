package de.tum.cit.aet.artemis.communication.web.conversation;

import static de.tum.cit.aet.artemis.communication.service.conversation.ChannelService.CHANNEL_ENTITY_NAME;
import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.dto.ChannelDTO;
import de.tum.cit.aet.artemis.communication.dto.ChannelIdAndNameDTO;
import de.tum.cit.aet.artemis.communication.dto.FeedbackChannelRequestDTO;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ChannelService;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationDTOService;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.service.conversation.auth.ChannelAuthorizationService;
import de.tum.cit.aet.artemis.core.config.openapi.NullableSuccessBody;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenAlertException;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.exception.ErrorConstants;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.EnforceAtLeastStudent;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastStudentInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastTutorInCourse;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.ChannelSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.AddedToChannelNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.ChannelDeletedNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.RemovedFromChannelNotification;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.tutorialgroup.api.TutorialGroupChannelManagementApi;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

@Profile(PROFILE_CORE)
@Lazy
@FeatureUsage(UserFeature.CHANNELS)
@RestController
@RequestMapping("api/communication/courses/")
public class ChannelResource extends ConversationManagementResource {

    private static final Logger log = LoggerFactory.getLogger(ChannelResource.class);

    private static final String NO_ACCESS = "The caller lacks the required role in the course, communication is disabled in the course, or the course does not exist.";

    private static final String NOT_ALLOWED = "The caller lacks the required rights, communication is disabled in the course, or the course does not exist.";

    private static final String NOT_READABLE = "The caller is not a member of the course or the channel, the channel is not visible to students yet, or communication is disabled in the course.";

    private static final String COURSE_NOT_FOUND = "The course does not exist.";

    private static final String CHANNEL_NOT_FOUND = "The channel does not exist.";

    private static final String OTHER_COURSE = "The channel belongs to another course.";

    private static final String INVALID_CHANNEL = "The request has no type, or the name is invalid or taken.";

    private final ChannelService channelService;

    private final ChannelRepository channelRepository;

    private final ChannelAuthorizationService channelAuthorizationService;

    private final AuthorizationCheckService authorizationCheckService;

    private final ConversationDTOService conversationDTOService;

    private final UserRepository userRepository;

    private final ConversationService conversationService;

    private final Optional<TutorialGroupChannelManagementApi> tutorialGroupChannelManagementApi;

    private final ConversationParticipantRepository conversationParticipantRepository;

    private final CourseNotificationService courseNotificationService;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    public ChannelResource(ConversationParticipantRepository conversationParticipantRepository, ChannelService channelService, ChannelRepository channelRepository,
            ChannelAuthorizationService channelAuthorizationService, AuthorizationCheckService authorizationCheckService, ConversationDTOService conversationDTOService,
            CourseRepository courseRepository, UserRepository userRepository, ConversationService conversationService,
            Optional<TutorialGroupChannelManagementApi> tutorialGroupChannelManagementApi, CourseNotificationService courseNotificationService,
            Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService) {
        super(courseRepository);
        this.channelService = channelService;
        this.channelRepository = channelRepository;
        this.channelAuthorizationService = channelAuthorizationService;
        this.authorizationCheckService = authorizationCheckService;
        this.conversationDTOService = conversationDTOService;
        this.userRepository = userRepository;
        this.conversationService = conversationService;
        this.tutorialGroupChannelManagementApi = tutorialGroupChannelManagementApi;
        this.conversationParticipantRepository = conversationParticipantRepository;
        this.courseNotificationService = courseNotificationService;
        this.searchableEntityWeaviateService = searchableEntityWeaviateService;
    }

    /**
     * GET courses/:courseId/channels/overview: Returns an overview of all channels in a course
     *
     * @param courseId the id of the course
     * @return ResponseEntity with status 200 (OK) and with body containing the list of channels the user is authorized to see
     */
    @Operation(summary = "Get the channels a student can see", description = "Released channels of the course that are public, course-wide or joined by the caller, sorted by name.")
    @ApiResponse(responseCode = "200", description = "The channels")
    @ApiResponse(responseCode = "403", description = NO_ACCESS, content = @Content)
    @GetMapping("{courseId}/channels/overview")
    @EnforceAtLeastStudentInCourse
    public ResponseEntity<List<ChannelDTO>> getCourseChannelsOverview(@PathVariable Long courseId) {
        return courseChannelsOverview(courseId, true, true);
    }

    /**
     * Retrieves released and unreleased channels that are public, course-wide or joined by the staff member.
     *
     * @param courseId the course to inspect
     * @return the sorted staff overview
     */
    @Operation(summary = "Get the channels a staff member can see", description = "Requires at least the tutor role in the course. Lists released and unreleased channels that are public, course-wide or joined by the caller, sorted by name.")
    @ApiResponse(responseCode = "200", description = "The channels")
    @ApiResponse(responseCode = "403", description = NO_ACCESS, content = @Content)
    @GetMapping("{courseId}/channels/overview/for-staff")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<List<ChannelDTO>> getCourseChannelsOverviewForStaff(@PathVariable Long courseId) {
        return courseChannelsOverview(courseId, false, true);
    }

    /**
     * Retrieves every channel in a course, including private channels without membership.
     *
     * @param courseId the course to inspect
     * @return the sorted instructor overview
     */
    @Operation(summary = "Get all channels of a course", description = "Requires the instructor role in the course. Includes private channels the caller has not joined.")
    @ApiResponse(responseCode = "200", description = "The channels")
    @ApiResponse(responseCode = "403", description = NO_ACCESS, content = @Content)
    @GetMapping("{courseId}/channels/overview/for-instructor")
    @EnforceAtLeastInstructorInCourse
    public ResponseEntity<List<ChannelDTO>> getCourseChannelsOverviewForInstructor(@PathVariable Long courseId) {
        return courseChannelsOverview(courseId, false, false);
    }

    private ResponseEntity<List<ChannelDTO>> courseChannelsOverview(Long courseId, boolean studentVisibility, boolean memberVisibility) {
        checkCommunicationEnabledElseThrow(courseId);
        var requestingUser = userRepository.getUserWithCourseRolesAndAuthorities();
        var channels = channelRepository.findChannelList(courseId, requestingUser.getId(), false, studentVisibility, ZonedDateTime.now()).stream().map(ChannelDTO::new).toList();
        var channelDTOs = conversationDTOService.convertChannelsToDTOs(requestingUser, courseId, channels).stream();
        if (memberVisibility) {
            channelDTOs = filterVisibleChannelsForNonInstructors(channelDTOs);
        }
        var sortedChannelDTOs = channelDTOs.sorted(Comparator.comparing(ChannelDTO::getName)).toList();
        return ResponseEntity.ok(sortedChannelDTOs);
    }

    /**
     * GET courses/:courseId/channels/public-overview: Returns a list of channels in a course that are visible to every course member
     *
     * @param courseId the id of the course
     * @return ResponseEntity with status 200 (OK) and with body containing the list of channels visible to all course members
     */
    @Operation(summary = "Get the names of the public and course-wide channels of a course")
    @ApiResponse(responseCode = "200", description = "The channels, sorted by name")
    @ApiResponse(responseCode = "403", description = NO_ACCESS, content = @Content)
    @GetMapping("{courseId}/channels/public-overview")
    @EnforceAtLeastStudent
    public ResponseEntity<List<ChannelIdAndNameDTO>> getCoursePublicChannelsOverview(@PathVariable Long courseId) {
        log.debug("REST request to get all public channels of course: {}", courseId);
        checkCommunicationEnabledElseThrow(courseId);
        var requestingUser = userRepository.getUserWithAuthorities();
        var course = courseRepository.findByIdElseThrow(courseId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, requestingUser);
        var channelDTOs = channelRepository.findPublicChannelNames(courseId, ZonedDateTime.now()).stream();
        return ResponseEntity.ok(channelDTOs.sorted(Comparator.comparing(ChannelIdAndNameDTO::name)).toList());
    }

    /**
     * GET courses/:courseId/exercises/:exerciseId/channel Returns the channel by exercise id
     *
     * @param courseId   the id of the course
     * @param exerciseId the id of the channel
     * @return ResponseEntity with status 200 (OK) and with body containing the channel
     */
    @Operation(summary = "Get the channel of an exercise")
    @ApiResponse(responseCode = "200", description = "The channel, or an empty body if the exercise has none")
    @ApiResponse(responseCode = "400", description = "The channel of the exercise belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_READABLE, content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    @NullableSuccessBody
    @GetMapping("{courseId}/exercises/{exerciseId}/channel")
    @EnforceAtLeastStudent
    public ResponseEntity<ChannelDTO> getExerciseChannel(@PathVariable Long courseId, @PathVariable Long exerciseId) {
        return linkedChannel(courseId, exerciseId, null);
    }

    /**
     * GET courses/:courseId/lectures/:lectureId/channel Returns the channel by lecture id
     *
     * @param courseId  the id of the course
     * @param lectureId the id of the channel
     * @return ResponseEntity with status 200 (OK) and with body containing the channel
     */
    @Operation(summary = "Get the channel of a lecture")
    @ApiResponse(responseCode = "200", description = "The channel, or an empty body if the lecture has none")
    @ApiResponse(responseCode = "400", description = "The channel of the lecture belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_READABLE, content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    @NullableSuccessBody
    @GetMapping("{courseId}/lectures/{lectureId}/channel")
    @EnforceAtLeastStudent
    public ResponseEntity<ChannelDTO> getLectureChannel(@PathVariable Long courseId, @PathVariable Long lectureId) {
        return linkedChannel(courseId, null, lectureId);
    }

    private ResponseEntity<ChannelDTO> linkedChannel(long courseId, Long exerciseId, Long lectureId) {
        checkCommunicationEnabledElseThrow(courseRepository.findInformationSharingConfiguration(courseId).orElseThrow(() -> new EntityNotFoundException("Course", courseId)));
        var viewer = authorizationCheckService.getCurrentCourseViewerElseThrow(courseId);
        var channel = channelRepository.findLinkedChannel(exerciseId, lectureId, ZonedDateTime.now());
        if (channel == null) {
            return ResponseEntity.ok(null);
        }
        if (channel.courseId() != courseId) {
            throw new BadRequestAlertException("The courseId in the path does not match the courseId in the channel", CHANNEL_ENTITY_NAME, "courseIdMismatch");
        }
        if (!channel.visible() && !viewer.staff()) {
            throw new AccessForbiddenException("This channel is not visible to students yet");
        }
        var result = conversationDTOService.convertChannelsToDTOs(viewer.userId(), viewer.instructor(), courseId, List.of(new ChannelDTO(channel.details()))).stream().findFirst();
        if (result.isPresent() && !result.get().getIsMember()) {
            throw new AccessForbiddenAlertException(ErrorConstants.DEFAULT_TYPE, "You don't have access to this channel, but you could join it.", "channel", "noAccessButCouldJoin",
                    true);
        }
        return ResponseEntity.ok(result.orElse(null));
    }

    /**
     * POST courses/:courseId/channels/: Creates a new channel in a course
     *
     * @param courseId   the id of the course
     * @param channelDTO the dto containing the properties of the channel to be created
     * @return ResponseEntity with status 201 (Created) and with body containing the created channel
     */
    @Operation(summary = "Create a channel", description = "Requires at least the tutor role in the course, and the instructor role for an announcement channel.")
    @ApiResponse(responseCode = "201", description = "The created channel")
    @ApiResponse(responseCode = "400", description = INVALID_CHANNEL, content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller lacks the required role in the course, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels")
    @EnforceAtLeastStudent
    public ResponseEntity<ChannelDTO> createChannel(@PathVariable Long courseId, @RequestBody ChannelDTO channelDTO) throws URISyntaxException {
        log.debug("REST request to create channel in course {} with properties : {}", courseId, channelDTO);
        var requestingUser = userRepository.getUserWithAuthorities();
        var course = courseRepository.findByIdElseThrow(courseId);
        checkCommunicationEnabledElseThrow(course);
        channelAuthorizationService.isAllowedToCreateChannel(course, requestingUser, Boolean.TRUE.equals(channelDTO.getIsAnnouncementChannel()));

        var channelToCreate = new Channel();
        channelToCreate.setName(channelDTO.getName());
        channelToCreate.setIsPublic(channelDTO.getIsPublic());
        channelToCreate.setIsAnnouncementChannel(channelDTO.getIsAnnouncementChannel());
        channelToCreate.setIsArchived(false);
        channelToCreate.setDescription(channelDTO.getDescription());
        channelToCreate.setIsCourseWide(channelDTO.getIsCourseWide());

        if (channelDTO.getName() != null && channelDTO.getName().trim().startsWith("$")) {
            throw new BadRequestAlertException("User generated channels cannot start with $", "channel", "channelNameInvalid");
        }

        var createdChannel = channelService.createChannel(course, channelDTO.toChannel(), Optional.of(requestingUser));

        if (createdChannel.getIsCourseWide()) {
            var addedToChannelNotification = new AddedToChannelNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(), createdChannel.getName(),
                    createdChannel.getId());
            var recipients = userRepository.findAllCourseNotificationRecipients(courseId).stream().filter(recipient -> !recipient.id().equals(requestingUser.getId())).toList();
            courseNotificationService.sendCourseNotificationToRecipients(addedToChannelNotification, recipients);
        }

        return ResponseEntity.created(new URI("/api/channels/" + createdChannel.getId())).body(conversationDTOService.convertChannelToDTO(requestingUser, createdChannel));
    }

    /**
     * PUT courses/:courseId/channels/:channelId: Updates a channel in a course
     *
     * @param courseId   the id of the course
     * @param channelId  the id of the channel to be updated
     * @param channelDTO the dto containing the properties of the channel to be updated
     * @return ResponseEntity with status 200 (Ok) and with body containing the updated channel
     */
    @Operation(summary = "Update the name, description or topic of a channel", description = "Fields that are left out keep their value. The server ignores all other fields. Requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The updated channel")
    @ApiResponse(responseCode = "400", description = "The request has no type, the name is invalid or taken, or the channel belongs to another course.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PutMapping("{courseId}/channels/{channelId}")
    @EnforceAtLeastStudent
    public ResponseEntity<ChannelDTO> updateChannel(@PathVariable Long courseId, @PathVariable Long channelId, @RequestBody ChannelDTO channelDTO) {
        log.debug("REST request to update channel {} with properties : {}", channelId, channelDTO);
        checkCommunicationEnabledElseThrow(courseId);

        var originalChannel = channelRepository.findByIdElseThrow(channelId);
        var requestingUser = userRepository.getUserWithAuthorities();
        if (!originalChannel.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The channel does not belong to the course", CHANNEL_ENTITY_NAME, "channel.course.mismatch");
        }
        channelAuthorizationService.isAllowedToUpdateChannel(originalChannel, requestingUser);

        if (channelDTO.getName() != null && channelDTO.getName().trim().startsWith("$")) {
            throw new BadRequestAlertException("User generated channels cannot start with $", "channel", "channelNameInvalid");
        }

        var updatedChannel = channelService.updateChannel(originalChannel.getId(), courseId, channelDTO);
        return ResponseEntity.ok().body(conversationDTOService.convertChannelToDTO(requestingUser, updatedChannel));
    }

    /**
     * DELETE courses/:courseId/channels/:channelId: Deletes a channel in a course
     *
     * @param courseId  the id of the course
     * @param channelId the id of the channel to be deleted
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Delete a channel", description = "Requires the instructor role in the course, or being the creator and a moderator of the channel.")
    @ApiResponse(responseCode = "200", description = "The channel was deleted. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The channel belongs to another course or to a tutorial group.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @DeleteMapping("{courseId}/channels/{channelId}")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deleteChannel(@PathVariable Long courseId, @PathVariable Long channelId) {
        log.debug("REST request to delete channel {}", channelId);
        checkCommunicationEnabledElseThrow(courseId);
        var channel = channelRepository.findByIdElseThrow(channelId);
        if (!channel.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The channel does not belong to the course", CHANNEL_ENTITY_NAME, "channel.course.mismatch");
        }
        var requestingUser = userRepository.getUserWithAuthorities();
        channelAuthorizationService.isAllowedToDeleteChannel(channel, requestingUser);

        tutorialGroupChannelManagementApi.flatMap(groupChannelManagementApi -> groupChannelManagementApi.getTutorialGroupBelongingToChannel(channel)).ifPresent(tutorialGroup -> {
            throw new BadRequestAlertException("The channel belongs to tutorial group " + tutorialGroup.getTitle(), CHANNEL_ENTITY_NAME, "channel.tutorialGroup.mismatch");
        });

        var usersToNotify = conversationParticipantRepository.findConversationParticipantsByConversationId(channel.getId()).stream().map(ConversationParticipant::getUser)
                .filter(user -> conversationService.isConversationVisibleToUser(channel, user)).collect(Collectors.toSet());
        channelService.deleteChannel(channel);

        var course = channel.getCourse();
        var channelDeletedNotification = new ChannelDeletedNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(), channel.getName());

        courseNotificationService.sendCourseNotification(channelDeletedNotification,
                usersToNotify.stream().filter((user) -> !Objects.equals(user.getId(), requestingUser.getId())).toList());
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/archive : Archives a channel in a course
     *
     * @param courseId  the id of the course
     * @param channelId the id of the channel to be archived
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Archive a channel", description = "Requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The channel is archived. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = OTHER_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/archive")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> archiveChannel(@PathVariable Long courseId, @PathVariable Long channelId) {
        log.debug("REST request to archive channel : {}", channelId);
        checkCommunicationEnabledElseThrow(courseId);
        var channelFromDatabase = channelRepository.findByIdElseThrow(channelId);
        checkEntityIdMatchesPathIds(channelFromDatabase, Optional.of(courseId), Optional.of(channelId));
        channelAuthorizationService.isAllowedToArchiveChannel(channelFromDatabase, userRepository.getUserWithAuthorities());
        channelService.archiveChannel(channelId);
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/unarchive : Unarchives an archived channel in a course
     *
     * @param courseId  the id of the course
     * @param channelId the id of the archived channel to be unarchived
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Unarchive a channel", description = "Requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The channel is no longer archived. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = OTHER_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/unarchive")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> unArchiveChannel(@PathVariable Long courseId, @PathVariable Long channelId) {
        log.debug("REST request to unarchive channel : {}", channelId);
        checkCommunicationEnabledElseThrow(courseId);
        var channelFromDatabase = channelRepository.findByIdElseThrow(channelId);
        checkEntityIdMatchesPathIds(channelFromDatabase, Optional.of(courseId), Optional.of(channelId));
        channelAuthorizationService.isAllowedToUnArchiveChannel(channelFromDatabase, userRepository.getUserWithAuthorities());
        channelService.unarchiveChannel(channelId);
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/grant-channel-moderator : Grants members of a channel the channel moderator role
     *
     * @param courseId   the id of the course
     * @param channelId  the id of the channel
     * @param userLogins the logins of the channel members to be granted the channel moderator role
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Make users moderators of a channel", description = "The body lists the logins. The server ignores logins of users outside the course. Requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The users are moderators. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = OTHER_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/grant-channel-moderator")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> grantChannelModeratorRole(@PathVariable Long courseId, @PathVariable Long channelId, @RequestBody List<String> userLogins) {
        log.debug("REST request to grant channel moderator role to users {} in channel {}", userLogins.toString(), channelId);
        checkCommunicationEnabledElseThrow(courseId);
        var channel = channelRepository.findByIdElseThrow(channelId);
        if (!channel.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The channel does not belong to the course", CHANNEL_ENTITY_NAME, "channel.course.mismatch");
        }
        channelAuthorizationService.isAllowedToGrantChannelModeratorRole(channel, userRepository.getUserWithAuthorities());
        var usersToGrant = conversationService.findCourseUsersInDatabase(channel.getCourse(), userLogins);
        channelService.grantChannelModeratorRole(channel, usersToGrant);
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/revoke-channel-moderator : Revokes the channel moderator role
     *
     * @param courseId   the id of the course
     * @param channelId  the id of the channel
     * @param userLogins the logins of the channel members to be revoked the channel moderator role
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Take the moderator role of a channel from users", description = "The body lists the logins. Requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The users are no longer moderators. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The channel belongs to another course, or the logins contain its creator.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/revoke-channel-moderator")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> revokeChannelModeratorRole(@PathVariable Long courseId, @PathVariable Long channelId, @RequestBody List<String> userLogins) {
        log.debug("REST request to revoke channel moderator role from users {} in channel {}", userLogins.toString(), channelId);
        checkCommunicationEnabledElseThrow(courseId);
        var channel = channelRepository.findByIdElseThrow(channelId);
        if (!channel.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The channel does not belong to the course", CHANNEL_ENTITY_NAME, "channel.course.mismatch");
        }
        channelAuthorizationService.isAllowedToRevokeChannelModeratorRole(channel, userRepository.getUserWithAuthorities());
        var usersToGrantChannelModeratorRole = conversationService.findUsersInDatabase(userLogins);
        if (usersToGrantChannelModeratorRole.contains(channel.getCreator())) {
            throw new BadRequestAlertException("The creator of the channel cannot lose the channel moderator role", CHANNEL_ENTITY_NAME, "channel.creator.revoke");
        }

        channelService.revokeChannelModeratorRole(channel, usersToGrantChannelModeratorRole);
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/register : Registers users to a channel of a course
     *
     * @param courseId          the id of the course
     * @param channelId         the id of the channel
     * @param userLogins        the logins of the course users to be registered for a channel
     * @param addAllStudents    true if all course students should be added
     * @param addAllTutors      true if all course tutors and editors should be added
     * @param addAllInstructors true if all course instructors should be added
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Add users to a channel", description = "The body lists the logins. The server ignores logins of users outside the course. A student may join a public channel with their own login; everything else requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The users are members. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = OTHER_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/register")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> registerUsersToChannel(@PathVariable Long courseId, @PathVariable Long channelId, @RequestBody(required = false) List<String> userLogins,
            @RequestParam(defaultValue = "false") Boolean addAllStudents, @RequestParam(defaultValue = "false") Boolean addAllTutors,
            @RequestParam(defaultValue = "false") Boolean addAllInstructors) {
        checkCommunicationEnabledElseThrow(courseId);
        List<String> usersLoginsToRegister = new ArrayList<>();
        if (userLogins != null) {
            usersLoginsToRegister.addAll(userLogins);
        }
        usersLoginsToRegister = usersLoginsToRegister.stream().filter(Objects::nonNull).map(String::trim).collect(Collectors.toSet()).stream().toList();

        if (!usersLoginsToRegister.isEmpty()) {
            log.debug("REST request to register {} users to channel : {}", usersLoginsToRegister.size(), channelId);
        }
        if (addAllStudents || addAllTutors || addAllInstructors) {
            var registerAllString = "addAllStudents: " + addAllStudents + ", addAllTutors: " + addAllTutors + ", addAllInstructors: " + addAllInstructors;
            log.debug("REST request to register {} to channel : {}", registerAllString, channelId);
        }
        var course = courseRepository.findByIdElseThrow(courseId);
        var channelFromDatabase = channelRepository.findByIdElseThrow(channelId);
        checkEntityIdMatchesPathIds(channelFromDatabase, Optional.of(courseId), Optional.of(channelId));
        var requestingUser = userRepository.getUserWithAuthorities();
        channelAuthorizationService.isAllowedToRegisterUsersToChannel(channelFromDatabase, usersLoginsToRegister, requestingUser);
        Set<User> registeredUsers = channelService.registerUsersToChannel(addAllStudents, addAllTutors, addAllInstructors, usersLoginsToRegister, course, channelFromDatabase);

        var addedToChannelNotification = new AddedToChannelNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(),
                channelFromDatabase.getName(), channelFromDatabase.getId());

        courseNotificationService.sendCourseNotification(addedToChannelNotification,
                registeredUsers.stream().filter(user -> conversationService.isConversationVisibleToUser(channelFromDatabase, user)).toList());

        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/deregister : Deregisters users from a channel of a course
     *
     * @param courseId   the id of the course
     * @param channelId  the id of the channel
     * @param userLogins the logins of the course users to be deregistered from a channel
     * @return ResponseEntity with status 200 (Ok)
     */
    @Operation(summary = "Remove users from a channel", description = "The body lists the logins. A member may leave with their own login; removing others requires moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The users are no longer members. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "400", description = "The channel belongs to another course, or the logins are empty or contain its creator.", content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/deregister")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> deregisterUsers(@PathVariable Long courseId, @PathVariable Long channelId, @RequestBody List<String> userLogins) {
        checkCommunicationEnabledElseThrow(courseId);
        if (userLogins == null || userLogins.isEmpty()) {
            throw new BadRequestAlertException("No user logins provided", CHANNEL_ENTITY_NAME, "userLoginsEmpty");
        }
        // ToDo: maybe limit how many users can be deregistered at once?
        log.debug("REST request to deregister {} users from the channel : {}", userLogins.size(), channelId);
        var course = courseRepository.findByIdElseThrow(courseId);

        var channelFromDatabase = channelRepository.findByIdElseThrow(channelId);
        checkEntityIdMatchesPathIds(channelFromDatabase, Optional.of(courseId), Optional.of(channelId));

        var requestingUser = userRepository.getUserWithAuthorities();

        channelAuthorizationService.isAllowedToDeregisterUsersFromChannel(channelFromDatabase, userLogins, requestingUser);
        var usersToDeRegister = conversationService.findUsersInDatabase(userLogins);
        // you are not allowed to deregister the creator of a channel
        var creator = channelFromDatabase.getCreator();
        if (usersToDeRegister.contains(creator)) {
            throw new BadRequestAlertException("You are not allowed to deregister the creator of a channel", "conversation", "creatorDeregistration");
        }

        // only the users that were participants and have been removed are notified, the other logins are ignored
        var removedUsers = conversationService.deregisterUsersFromAConversation(course, usersToDeRegister, channelFromDatabase);

        var removedFromChannelNotification = new RemovedFromChannelNotification(courseId, course.getTitle(), course.getCourseIcon(), requestingUser.getName(),
                channelFromDatabase.getName(), channelFromDatabase.getId());

        courseNotificationService.sendCourseNotification(removedFromChannelNotification,
                removedUsers.stream().filter(user -> conversationService.isConversationVisibleToUser(channelFromDatabase, user)).toList());
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/: Creates a new feedback-specific channel in a course.
     *
     * @param courseId               where the channel is being created.
     * @param exerciseId             for which the feedback channel is being created.
     * @param feedbackChannelRequest containing a DTO with the properties of the channel (e.g., name, description, visibility)
     *                                   and the feedback detail text used to determine the affected students to be added to the channel.
     * @return ResponseEntity with status 201 (Created) and the body containing the details of the created channel.
     * @throws URISyntaxException       if the URI for the created resource cannot be constructed.
     * @throws BadRequestAlertException if the channel name starts with an invalid prefix (e.g., "$").
     */
    @Operation(summary = "Create a channel about feedback on an exercise", description = "Adds the students whose submissions received the feedback. Requires at least the editor role in the course, and the instructor role for an announcement channel.")
    @ApiResponse(responseCode = "201", description = "The created channel")
    @ApiResponse(responseCode = "400", description = INVALID_CHANNEL, content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller lacks the required role in the course, communication is disabled, or the course does not exist.", content = @Content)
    @ApiResponse(responseCode = "404", description = "The course does not exist. Only an administrator gets this answer.", content = @Content)
    @FeatureUsage(UserFeature.RESULTS_AND_FEEDBACK_ANALYSIS)
    @PostMapping("{courseId}/exercises/{exerciseId}/feedback-channel")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<ChannelDTO> createFeedbackChannel(@PathVariable Long courseId, @PathVariable Long exerciseId,
            @RequestBody FeedbackChannelRequestDTO feedbackChannelRequest) throws URISyntaxException {
        log.debug("REST request to create feedback channel for course {} and exercise {} with properties: {}", courseId, exerciseId, feedbackChannelRequest);

        ChannelDTO channelDTO = feedbackChannelRequest.channel();
        List<String> feedbackDetailTexts = feedbackChannelRequest.feedbackDetailTexts();
        String testCaseName = feedbackChannelRequest.testCaseName();

        User requestingUser = userRepository.getUserWithAuthorities();
        Course course = courseRepository.findByIdElseThrow(courseId);
        checkCommunicationEnabledElseThrow(course);
        channelAuthorizationService.isAllowedToCreateChannel(course, requestingUser, Boolean.TRUE.equals(channelDTO.getIsAnnouncementChannel()));
        Channel createdChannel = channelService.createFeedbackChannel(course, exerciseId, channelDTO, feedbackDetailTexts, testCaseName, requestingUser);
        return ResponseEntity.created(new URI("/api/channels/" + createdChannel.getId())).body(conversationDTOService.convertChannelToDTO(requestingUser, createdChannel));
    }

    /**
     * POST courses/:courseId/channels/mark-as-read: Marks all channels of a course as read for the current user.
     *
     * @param courseId the id of the course.
     * @return ResponseEntity with status 200 (Ok).
     */
    @Operation(summary = "Mark all conversations of a course as read")
    @ApiResponse(responseCode = "200", description = "The conversations of the caller are marked as read. The response has no body.", content = @Content)
    @ApiResponse(responseCode = "403", description = "The caller is not a member of the course, or communication is disabled in the course.", content = @Content)
    @ApiResponse(responseCode = "404", description = COURSE_NOT_FOUND, content = @Content)
    @FeatureUsage(UserFeature.CONVERSATION_ORGANIZATION)
    @PostMapping("{courseId}/channels/mark-as-read")
    @EnforceAtLeastStudent
    public ResponseEntity<Void> markAllChannelsOfCourseAsRead(@PathVariable Long courseId) {
        log.debug("REST request to mark all channels of course {} as read", courseId);
        var requestingUser = userRepository.getUserWithAuthorities();
        var course = courseRepository.findByIdElseThrow(courseId);
        checkCommunicationEnabledElseThrow(course);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, requestingUser);
        conversationService.markAllConversationOfAUserAsRead(course.getId(), requestingUser);
        return ResponseEntity.ok().build();
    }

    /**
     * POST courses/:courseId/channels/:channelId/toggle-privacy
     * <p>
     * Toggles the privacy status of a channel: If the channel is public, it becomes private;
     * if it is private, it becomes public.
     *
     * @param courseId  The ID of the course to which the channel belongs
     * @param channelId The ID of the channel whose privacy status will be changed
     * @return The updated channel's DTO
     */
    @Operation(summary = "Make a public channel private or a private channel public", description = "Requires at least the tutor role in the course and moderation rights for the channel.")
    @ApiResponse(responseCode = "200", description = "The updated channel")
    @ApiResponse(responseCode = "400", description = OTHER_COURSE, content = @Content)
    @ApiResponse(responseCode = "403", description = NOT_ALLOWED, content = @Content)
    @ApiResponse(responseCode = "404", description = CHANNEL_NOT_FOUND, content = @Content)
    @PostMapping("{courseId}/channels/{channelId}/toggle-privacy")
    @EnforceAtLeastTutorInCourse
    public ResponseEntity<ChannelDTO> toggleChannelPrivacy(@PathVariable Long courseId, @PathVariable Long channelId) {
        log.debug("REST request to toggle privacy for channel : {}", channelId);
        checkCommunicationEnabledElseThrow(courseId);

        var channelFromDatabase = channelRepository.findByIdElseThrow(channelId);
        if (!channelFromDatabase.getCourse().getId().equals(courseId)) {
            throw new BadRequestAlertException("The channel does not belong to the course", CHANNEL_ENTITY_NAME, "channel.course.mismatch");
        }
        var requestingUser = userRepository.getUserWithAuthorities();

        channelAuthorizationService.isAllowedToUpdateChannel(channelFromDatabase, requestingUser);
        channelFromDatabase.setIsPublic(!channelFromDatabase.getIsPublic());
        var updatedChannel = channelRepository.save(channelFromDatabase);
        searchableEntityWeaviateService.ifPresent(service -> {
            if (ChannelSearchableEntityDTO.isIndexable(updatedChannel)) {
                service.upsertChannelAsync(ChannelSearchableEntityDTO.fromChannel(updatedChannel));
            }
            else {
                service.deleteEntityAsync(SearchableEntitySchema.TypeValues.CHANNEL, updatedChannel.getId());
                service.deleteAllPostsForChannelAsync(updatedChannel.getId());
            }
        });
        return ResponseEntity.ok(conversationDTOService.convertChannelToDTO(requestingUser, updatedChannel));
    }

    private void checkEntityIdMatchesPathIds(Channel channel, Optional<Long> courseId, Optional<Long> conversationId) {
        courseId.ifPresent(courseIdValue -> {
            if (!channel.getCourse().getId().equals(courseIdValue)) {
                throw new BadRequestAlertException("The courseId in the path does not match the courseId in the channel", CHANNEL_ENTITY_NAME, "courseIdMismatch");
            }
        });
        conversationId.ifPresent(conversationIdValue -> {
            if (!channel.getId().equals(conversationIdValue)) {
                throw new BadRequestAlertException("The conversationId in the path does not match the channelId in the channel", CHANNEL_ENTITY_NAME, "channelIdMismatch");
            }
        });
    }

    private Stream<ChannelDTO> filterVisibleChannelsForNonInstructors(Stream<ChannelDTO> channelDTOs) {
        return channelDTOs.filter(channelDTO -> channelDTO.getIsPublic() || channelDTO.getIsMember());
    }
}
