package de.tum.cit.aet.artemis.communication.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.ConversationNotificationRecipientSummary;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.dto.AnswerMessageDTO;
import de.tum.cit.aet.artemis.communication.dto.AnswerPostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.CreateAnswerPostDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDetailsDTO;
import de.tum.cit.aet.artemis.communication.dto.UpdatePostingDTO;
import de.tum.cit.aet.artemis.communication.dto.VerifyAnswerMessageDTO;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.ConversationMessageRepository;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.PostRepository;
import de.tum.cit.aet.artemis.communication.repository.SavedPostRepository;
import de.tum.cit.aet.artemis.communication.service.conversation.ConversationService;
import de.tum.cit.aet.artemis.communication.service.conversation.auth.ChannelAuthorizationService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.globalsearch.config.schema.entityschemas.SearchableEntitySchema;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.AnswerPostSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.dto.searchableentity.PostSearchableEntityDTO;
import de.tum.cit.aet.artemis.globalsearch.service.SearchableEntityWeaviateService;
import de.tum.cit.aet.artemis.iris.api.AutonomousTutorApi;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewAnswerNotification;
import de.tum.cit.aet.artemis.notification.domain.course_notifications.NewMentionNotification;
import de.tum.cit.aet.artemis.notification.service.CourseNotificationService;
import de.tum.cit.aet.artemis.notification.service.notifications.SingleUserNotificationService;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class AnswerMessageService extends PostingService {

    private static final Logger log = LoggerFactory.getLogger(AnswerMessageService.class);

    private static final String ANSWER_POST_ENTITY_NAME = "messages.answerPost";

    private final AnswerPostRepository answerPostRepository;

    private final ConversationMessageRepository conversationMessageRepository;

    private final ConversationService conversationService;

    private final ChannelAuthorizationService channelAuthorizationService;

    private final SingleUserNotificationService singleUserNotificationService;

    private final CourseNotificationService courseNotificationService;

    private final PostRepository postRepository;

    private final Optional<AutonomousTutorApi> autonomousTutorApi;

    private final Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService;

    @SuppressWarnings("PMD.ExcessiveParameterList")
    public AnswerMessageService(SingleUserNotificationService singleUserNotificationService, CourseRepository courseRepository, AuthorizationCheckService authorizationCheckService,
            UserRepository userRepository, AnswerPostRepository answerPostRepository, ConversationMessageRepository conversationMessageRepository,
            ConversationService conversationService, ExerciseRepository exerciseRepository, SavedPostRepository savedPostRepository,
            WebsocketMessagingService websocketMessagingService, ConversationParticipantRepository conversationParticipantRepository,
            ChannelAuthorizationService channelAuthorizationService, PostRepository postRepository, CourseNotificationService courseNotificationService,
            Optional<AutonomousTutorApi> autonomousTutorApi, Optional<SearchableEntityWeaviateService> searchableEntityWeaviateService) {
        super(courseRepository, userRepository, exerciseRepository, authorizationCheckService, websocketMessagingService, conversationParticipantRepository, savedPostRepository);
        this.answerPostRepository = answerPostRepository;
        this.conversationMessageRepository = conversationMessageRepository;
        this.conversationService = conversationService;
        this.channelAuthorizationService = channelAuthorizationService;
        this.singleUserNotificationService = singleUserNotificationService;
        this.postRepository = postRepository;
        this.courseNotificationService = courseNotificationService;
        this.autonomousTutorApi = autonomousTutorApi;
        this.searchableEntityWeaviateService = searchableEntityWeaviateService;
    }

    /**
     * Checks course, user and answer message and associated post validity,
     * determines the associated post, the answer message's author,
     * persists the answer message
     *
     * @param courseId      id of the course the answer post belongs to
     * @param answerMessage answer message to create
     * @return created answer message that was persisted
     */
    public AnswerPostResponseDTO createAnswerMessage(Long courseId, CreateAnswerPostDTO answerMessage) {
        final User author = this.userRepository.getUserWithCourseRolesAndAuthorities();

        var newAnswerMessage = new AnswerPost();
        newAnswerMessage.setContent(answerMessage.content());

        Post post = conversationMessageRepository.findReplyParentElseThrow(answerMessage.post().id());
        // Only linked channels need the exercise or exam for visibility checks and the broadcast.
        if (post.getConversation() instanceof Channel channel && (channel.getExercise() != null || channel.getExam() != null)) {
            post.setConversation(conversationService.getConversationById(channel.getId()));
        }
        // the path courseId is authoritative: reject answers targeting a conversation that belongs to a different course.
        // this must happen before isMemberOrCreateForCourseWideElseThrow, which would otherwise persist a course-wide auto-join for a mismatching course.
        ensureConversationBelongsToCourseElseThrow(post.getConversation(), courseId);

        var conversationId = post.getConversation().getId();
        // For group chats we need the participants to generate the conversation title
        conversationService.isMemberOrCreateForCourseWideElseThrow(post.getConversation(), author, Optional.empty());
        var conversation = conversationService.loadParticipantsIfGroupChat(post.getConversation());

        var course = conversation.getCourse();
        preCheckUserAndCourseForCommunicationOrMessaging(author, course);

        if (conversation instanceof Channel channel) {
            channelAuthorizationService.checkRepliesAllowed(channel);
        }

        Set<User> mentionedUsers = parseUserMentions(course, answerMessage.content());

        // use post from database rather than user input
        newAnswerMessage.setPost(post);
        // set author to current user
        newAnswerMessage.setAuthor(author);
        // on creation of an answer message, we set the resolves_post field to false per default since this feature is not used for messages
        newAnswerMessage.setResolvesPost(false);
        // Capture the same eligible audience before persisting. The new reply only adds its own author to the
        // replier query, and that author is excluded from both unread counters and notifications.
        var replies = answerPostRepository.findThreadRepliesByPostId(post.getId());
        replies.forEach(reply -> reply.setPost(post));
        post.setAnswers(replies);
        // The recipient query checks current membership for repliers. The original author is always a candidate.
        var usersInvolved = replies.stream().map(reply -> reply.getAuthor().getId()).collect(Collectors.toSet());
        usersInvolved.add(post.getAuthor().getId());

        boolean visibleToStudents = !(conversation instanceof Channel channel) || channel.isVisibleToStudents();
        // Only group chats support @all. In course-wide channels explicit mentions are resolved separately.
        boolean mentionAll = mentionsAllMembers(conversation, newAnswerMessage.getContent());
        var candidates = mentionAll ? getNotificationRecipients(conversation) : getThreadRecipients(conversation, usersInvolved, post.getAuthor().getId());
        var notificationRecipientsList = candidates.filter(recipient -> visibleToStudents || recipient.isAtLeastTutorInCourse()).toList();
        var unreadRecipients = replyRecipients(usersInvolved, notificationRecipientsList, author.getId());
        AnswerPost savedAnswerMessage = answerPostRepository.saveWithUnreadMessages(newAnswerMessage, unreadRecipients.stream().map(User::getId).collect(Collectors.toSet()));
        savedAnswerMessage.getPost().setConversation(conversation);

        var newAnswerNotification = new NewAnswerNotification(courseId, conversation.getCourse().getTitle(), conversation.getCourse().getCourseIcon(), post.getContent(),
                post.getCreationDate().toString(), post.getAuthor().getName(), post.getId(), newAnswerMessage.getContent(), newAnswerMessage.getCreationDate().toString(),
                newAnswerMessage.getAuthor().getName(), newAnswerMessage.getAuthor().getId(), newAnswerMessage.getAuthor().getImageUrl(), newAnswerMessage.getId(),
                conversation.getHumanReadableNameForReceiver(newAnswerMessage.getAuthor()), conversationId, newAnswerMessage.getAuthor().isBot());

        var explicitMentionRecipients = singleUserNotificationService.filterAllowedRecipientsInMentionedUsers(mentionedUsers, conversation)
                .filter((mentionedUser) -> !Objects.equals(mentionedUser.getId(), newAnswerMessage.getAuthor().getId())).toList();
        // "@all" in a group chat adds all members who did not mute or hide it. They get the mention notification instead of the new answer notification.
        var mentionedUserRecipients = resolveMentionRecipients(explicitMentionRecipients, mentionAll, notificationRecipientsList, newAnswerMessage.getAuthor().getId());

        // We only send notifications to users that are part of the conversation, did not mute or hide it and if they were not mentioned (since they get a separate notification
        // for that)
        var mentionedIds = mentionedUserRecipients.stream().map(User::getId).collect(Collectors.toSet());
        var filteredUsersInvolved = notificationRecipientsList.stream().filter(ConversationNotificationRecipientSummary::shouldNotifyRecipient)
                .filter(recipient -> usersInvolved.contains(recipient.userId()) && recipient.userId() != author.getId() && !mentionedIds.contains(recipient.userId()))
                .map(ConversationNotificationRecipientSummary::toUser).collect(Collectors.toCollection(ArrayList::new));

        this.courseNotificationService.sendCourseNotification(newAnswerNotification, filteredUsersInvolved);

        if (!unreadRecipients.isEmpty()) {
            conversationService.broadcastOnConversationMembershipChannel(course, CommunicationCrudAction.NEW_MESSAGE, conversation, unreadRecipients);
        }

        var mentionCourseNotification = new NewMentionNotification(courseId, conversation.getCourse().getTitle(), conversation.getCourse().getCourseIcon(),
                newAnswerMessage.getContent(), post.getCreationDate().toString(), post.getAuthor().getName(), post.getId(), newAnswerMessage.getContent(),
                newAnswerMessage.getCreationDate().toString(), newAnswerMessage.getAuthor().getName(), newAnswerMessage.getAuthor().getId(),
                newAnswerMessage.getAuthor().getImageUrl(), newAnswerMessage.getId(), conversation.getHumanReadableNameForReceiver(newAnswerMessage.getAuthor()), conversationId,
                newAnswerMessage.getAuthor().isBot());

        this.courseNotificationService.sendCourseNotification(mentionCourseNotification, mentionedUserRecipients);

        syncAnswerPostWithWeaviate(savedAnswerMessage, conversation);

        // Both the broadcast and Iris need the new answer. The current viewer is the author on creation.
        post.addAnswerPost(savedAnswerMessage);
        PostingDetailsDTO details = findDetails(List.of(post), author.getId(), Map.of(author.getId(), determineAuthorRole(author, course)));
        broadcastForPost(post, CommunicationCrudAction.UPDATE, courseId, null, details);
        try {
            autonomousTutorApi.ifPresent(api -> api.onNewAnswerMessage(savedAnswerMessage, post, conversation, course));
        }
        catch (Exception e) {
            log.error("Failed to forward answer message to autonomous tutor pipeline for answer post {}", savedAnswerMessage.getId(), e);
        }

        return AnswerPostResponseDTO.from(savedAnswerMessage, details);
    }

    /**
     * Select the thread author and earlier repliers who can receive the reply, excluding its author and muted users.
     * The caller persists their unread counters with the reply, then broadcasts the membership update after commit.
     *
     * @param usersInvolved             the thread author and earlier repliers
     * @param notificationRecipientList conversation members eligible to see the reply
     * @param replyAuthorId             the author of the new reply
     * @return recipients whose unread counters should be raised
     */
    private static Set<User> replyRecipients(Set<Long> usersInvolved, List<ConversationNotificationRecipientSummary> notificationRecipientList, Long replyAuthorId) {
        return notificationRecipientList.stream().filter(recipient -> usersInvolved.contains(recipient.userId()) && recipient.userId() != replyAuthorId)
                .filter(recipient -> !recipient.isConversationMuted()).map(ConversationNotificationRecipientSummary::toUser).collect(Collectors.toSet());
    }

    /**
     * Checks course, user and associated message validity,
     * updates non-restricted field of the answer message, persists the answer message,
     * and ensures that sensitive information is filtered out
     *
     * @param courseId        id of the course the answer message belongs to
     * @param answerMessageId id of the answer message to update
     * @param answerMessage   answer message to update
     * @return updated answer message that was persisted
     */
    public AnswerPostResponseDTO updateAnswerMessage(Long courseId, Long answerMessageId, UpdatePostingDTO answerMessage) {
        final User user = userRepository.getUserWithAuthorities();

        // checks
        if (!Objects.equals(answerMessage.id(), answerMessageId)) {
            throw new BadRequestAlertException("Invalid id", ANSWER_POST_ENTITY_NAME, "idnull");
        }
        AnswerPost existingAnswerMessage = this.findById(answerMessageId);

        AnswerPost updatedAnswerMessage;

        Conversation conversation = conversationService.getConversationById(existingAnswerMessage.getPost().getConversation().getId());
        ensureConversationBelongsToCourseElseThrow(conversation, courseId);
        var course = preCheckUserAndCourseForMessaging(user, courseId);
        conversationService.checkConversationVisibilityElseThrow(conversation, user);

        // A pending (unverified) Iris reply is invisible to students and must also be immutable for them: block any
        // non-tutor (e.g. the author of the parent post, who would otherwise pass mayMarkAnswerMessageAsResolvingElseThrow)
        // from editing the content or toggling the resolve flag before a tutor verifies or rejects the reply.
        if (existingAnswerMessage.isUnverifiedIrisReply() && !authorizationCheckService.isAtLeastTeachingAssistantInCourse(course, user)) {
            throw new AccessForbiddenException("Answer Post", existingAnswerMessage.getId());
        }

        parseUserMentions(course, answerMessage.content());

        // Changing the resolve flag and changing the content are authorized separately: the author of the original
        // message may mark someone else's answer as resolving, but that does not allow them to rewrite its content.
        // A request that toggles the flag usually sends the stored content back unchanged; any different content is
        // checked like an ordinary edit.
        if (existingAnswerMessage.doesResolvePost() != answerMessage.resolvesPost()) {
            // check if requesting user is allowed to mark this answer message as resolving, i.e. if user is author or original message or at least tutor
            mayMarkAnswerMessageAsResolvingElseThrow(existingAnswerMessage, user, course, conversation);
            if (!Objects.equals(existingAnswerMessage.getContent(), answerMessage.content())) {
                // check if requesting user is allowed to update the content, i.e. if user is author of answer message or at least tutor
                mayUpdateOrDeleteAnswerMessageElseThrow(existingAnswerMessage, user);
                existingAnswerMessage.setContent(answerMessage.content());
                existingAnswerMessage.setUpdatedDate(ZonedDateTime.now());
            }
            existingAnswerMessage.setResolvesPost(answerMessage.resolvesPost());
            // sets the message as resolved if there exists any resolving answer
            existingAnswerMessage.getPost().setResolved(existingAnswerMessage.getPost().getAnswers().stream().anyMatch(AnswerPost::doesResolvePost));
            postRepository.save(existingAnswerMessage.getPost());
        }
        else {
            // check if requesting user is allowed to update the content, i.e. if user is author of answer message or at least tutor
            mayUpdateOrDeleteAnswerMessageElseThrow(existingAnswerMessage, user);
            existingAnswerMessage.setContent(answerMessage.content());
            existingAnswerMessage.setUpdatedDate(ZonedDateTime.now());
        }

        updatedAnswerMessage = answerPostRepository.save(existingAnswerMessage);
        updatedAnswerMessage.getPost().setConversation(conversation);

        syncAnswerPostWithWeaviate(updatedAnswerMessage, conversation);

        var details = this.preparePostAndBroadcast(updatedAnswerMessage, course.getId(), user.getId(), Map.of());
        return AnswerPostResponseDTO.from(updatedAnswerMessage, details);
    }

    private Conversation mayUpdateOrDeleteAnswerMessageElseThrow(AnswerPost existingAnswerPost, User user) {
        boolean userIsAuthor = existingAnswerPost.getAuthor().getId().equals(user.getId());
        Conversation conversation = conversationService.getConversationById(existingAnswerPost.getPost().getConversation().getId());
        conversationService.checkConversationVisibilityElseThrow(conversation, user);
        boolean isAllowedToEditOrDeleteOtherUsersMessage = conversation instanceof Channel channel
                && this.channelAuthorizationService.isAllowedToEditOrDeleteMessagesOfOtherUsers(channel, user);
        boolean isArchivedChannel = conversation instanceof Channel channel && channel.getIsArchived();

        if ((!userIsAuthor && !isAllowedToEditOrDeleteOtherUsersMessage) || isArchivedChannel) {
            throw new AccessForbiddenException("Answer Post", existingAnswerPost.getId());
        }

        return conversation;
    }

    /**
     * Checks course and user validity,
     * determines authority to delete answer message and deletes the answer message
     *
     * @param courseId        id of the course the answer message belongs to
     * @param answerMessageId id of the answer message to delete
     */
    public void deleteAnswerMessageById(Long courseId, Long answerMessageId) {
        final User user = userRepository.getUserWithAuthorities();

        // checks
        AnswerPost answerMessage = this.findById(answerMessageId);
        var course = preCheckUserAndCourseForMessaging(user, courseId);

        // Tutors are allowed to reject (delete) unverified Iris replies even if they are not the author, but
        // only within conversations they actually belong to — mirroring mayUpdateOrDeleteAnswerMessageElseThrow,
        // so a tutor cannot reject a reply in a restricted channel they are not a member of.
        Conversation conversation;
        if (answerMessage.isUnverifiedIrisReply() && authorizationCheckService.isAtLeastTeachingAssistantInCourse(course, user)) {
            Long conversationId = answerMessage.getPost().getConversation().getId();
            conversationService.isMemberOrCreateForCourseWideElseThrow(conversationId, user, Optional.empty());
            conversation = conversationService.getConversationById(conversationId);
        }
        else {
            conversation = mayUpdateOrDeleteAnswerMessageElseThrow(answerMessage, user);
        }
        ensureConversationBelongsToCourseElseThrow(conversation, courseId);

        // we need to explicitly remove the answer post from the answers of the broadcast post to share up-to-date information
        Post updatedMessage = answerMessage.getPost();
        updatedMessage.removeAnswerPost(answerMessage);
        updatedMessage.setResolved(updatedMessage.getAnswers().stream().anyMatch(AnswerPost::doesResolvePost));
        updatedMessage.setConversation(conversation);
        // update on the message properties
        conversationMessageRepository.save(updatedMessage);

        // delete
        answerPostRepository.deleteById(answerMessageId);
        searchableEntityWeaviateService.ifPresent(service -> service.deleteEntityAsync(SearchableEntitySchema.TypeValues.ANSWER_POST, answerMessageId));

        // Delete all connected saved posts
        var savedPosts = savedPostRepository.findSavedPostByPostIdAndPostType(answerMessageId, PostingType.ANSWER);
        savedPostRepository.deleteAll(savedPosts);

        broadcastPostUpdate(updatedMessage, course.getId(), user.getId());
    }

    /**
     * Retrieve the entity name used in ResponseEntity
     */
    @Override
    public String getEntityName() {
        return ANSWER_POST_ENTITY_NAME;
    }

    /**
     * Retrieve answer message from database by id
     *
     * @param answerMessageId id of requested answer message
     * @return retrieved answer message
     */
    public AnswerPost findById(Long answerMessageId) {
        return answerPostRepository.findAnswerMessageByIdElseThrow(answerMessageId);
    }

    public List<AnswerPost> findByIdIn(List<Long> answerMessageIds) {
        return answerPostRepository.findByIdIn(answerMessageIds);
    }

    /**
     * Same as {@link #findByIdIn(List)} but filters out unverified Iris-generated answers when the
     * requesting user is not at least a tutor in the given course. Used to prevent students from
     * resolving unverified Iris content via direct id lookup (e.g. when following a forwarded link).
     *
     * @param courseId         id of the course used for the role check
     * @param answerMessageIds requested answer post ids
     * @return list of visible answer posts
     */
    public List<AnswerPost> findVisibleByIdIn(Long courseId, List<Long> answerMessageIds) {
        return findVisibleByIdIn(authorizationCheckService.isAtLeastTeachingAssistantInCourse(courseId), answerMessageIds);
    }

    /**
     * Filter unpublished Iris replies using the viewer's verified role in the requested course.
     *
     * @param staff            whether the viewer has at least tutor access
     * @param answerMessageIds requested answer post IDs
     * @return the replies visible to the viewer
     */
    public List<AnswerPost> findVisibleByIdIn(boolean staff, List<Long> answerMessageIds) {
        List<AnswerPost> answerPosts = answerPostRepository.findByIdIn(answerMessageIds);
        if (staff) {
            return answerPosts;
        }
        return answerPosts.stream().filter(answerPost -> !answerPost.isUnverifiedIrisReply()).toList();
    }

    /**
     * Approves an Iris-generated answer message so that it becomes visible to students. The tutor may
     * optionally provide updated content to edit-and-approve in a single request. The answer is
     * marked as verified, the verifier and verification timestamp are recorded, and the post is
     * re-broadcast to all participants of the conversation so student clients receive the now-visible
     * reply.
     *
     * @param courseId        id of the course the answer message belongs to
     * @param answerMessageId id of the answer message to verify
     * @param verifyDto       optional updated content; if null or blank, the existing content is kept
     * @return the persisted, verified answer message
     */
    public AnswerMessageDTO verifyAnswerMessage(Long courseId, Long answerMessageId, VerifyAnswerMessageDTO verifyDto) {
        final User user = userRepository.getUserWithAuthorities();
        var course = preCheckUserAndCourseForMessaging(user, courseId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, course, user);

        AnswerPost existingAnswerMessage = answerPostRepository.findAnswerMessageWithPostConversationAndVerifierByIdElseThrow(answerMessageId);
        Conversation targetConversation = existingAnswerMessage.getPost().getConversation();
        try {
            ensureConversationBelongsToCourseElseThrow(targetConversation, courseId);
        }
        catch (BadRequestAlertException exception) {
            // Keep the verification endpoint's existing error response when the shared check rejects the course.
            if ("conversationCourseMismatch".equals(exception.getErrorKey())) {
                throw new BadRequestAlertException("Answer message does not belong to the specified course", ANSWER_POST_ENTITY_NAME, "invalidCourse");
            }
            throw exception;
        }
        if (!existingAnswerMessage.getAuthor().isBot()) {
            throw new BadRequestAlertException("Only Iris-generated answers can be verified", ANSWER_POST_ENTITY_NAME, "notIrisAnswer");
        }
        if (existingAnswerMessage.isVerified()) {
            throw new BadRequestAlertException("Answer message is already verified", ANSWER_POST_ENTITY_NAME, "alreadyVerified");
        }
        // The acting tutor must belong to the conversation, mirroring mayUpdateOrDeleteAnswerMessageElseThrow:
        // any course member may verify in a course-wide channel, but a restricted channel requires membership.
        conversationService.isMemberOrCreateForCourseWideElseThrow(existingAnswerMessage.getPost().getConversation(), user, Optional.empty());

        Set<User> mentionedUsers = Set.of();
        String updatedContent = null;
        if (verifyDto != null && verifyDto.content() != null && !verifyDto.content().isBlank()) {
            mentionedUsers = parseUserMentions(course, verifyDto.content());
            updatedContent = verifyDto.content();
        }
        // The isVerified() check above is only a fast rejection for the common case; two tutors pressing approve at the
        // same moment both pass it. This is the one that decides, because the guard lives inside the statement.
        if (!answerPostRepository.verifyIfUnverified(answerMessageId, user, ZonedDateTime.now(), updatedContent)) {
            throw new BadRequestAlertException("Answer message is already verified", ANSWER_POST_ENTITY_NAME, "alreadyVerified");
        }

        // The update above is a bulk statement and does not touch the instance read before it, so re-read what is
        // broadcast and returned. Each repository call runs in its own session, so this read sees the committed row.
        AnswerPost verifiedAnswerMessage = answerPostRepository.findAnswerMessageWithPostConversationAndVerifierByIdElseThrow(answerMessageId);
        Conversation conversation = conversationService.getConversationById(verifiedAnswerMessage.getPost().getConversation().getId());
        verifiedAnswerMessage.getPost().setConversation(conversation);

        // Strip any other unverified Iris siblings before broadcast so students never receive their content via the post update.
        verifiedAnswerMessage.getPost().getAnswers().removeIf(answer -> !Objects.equals(answer.getId(), verifiedAnswerMessage.getId()) && answer.isUnverifiedIrisReply());

        sendMentionNotificationForAnswerMessage(course, conversation, verifiedAnswerMessage, mentionedUsers);
        var details = this.preparePostAndBroadcast(verifiedAnswerMessage, course.getId(), user.getId(), Map.of());
        return new AnswerMessageDTO(verifiedAnswerMessage, details.savedAnswerIds().contains(answerMessageId));
    }

    private void sendMentionNotificationForAnswerMessage(Course course, Conversation conversation, AnswerPost answerMessage, Set<User> mentionedUsers) {
        var mentionedUserRecipients = singleUserNotificationService.filterAllowedRecipientsInMentionedUsers(mentionedUsers, conversation)
                .filter(mentionedUser -> !Objects.equals(mentionedUser.getId(), answerMessage.getAuthor().getId())).toList();

        if (mentionedUserRecipients.isEmpty()) {
            return;
        }

        var post = answerMessage.getPost();
        var mentionCourseNotification = new NewMentionNotification(course.getId(), conversation.getCourse().getTitle(), conversation.getCourse().getCourseIcon(),
                answerMessage.getContent(), post.getCreationDate().toString(), post.getAuthor().getName(), post.getId(), answerMessage.getContent(),
                answerMessage.getCreationDate().toString(), answerMessage.getAuthor().getName(), answerMessage.getAuthor().getId(), answerMessage.getAuthor().getImageUrl(),
                answerMessage.getId(), conversation.getHumanReadableNameForReceiver(answerMessage.getAuthor()), conversation.getId(), answerMessage.getAuthor().isBot());

        this.courseNotificationService.sendCourseNotification(mentionCourseNotification, mentionedUserRecipients);
    }

    /**
     * Checks if the requesting user is authorized to mark the answer message as resolving, i.e. the user has to be the author of the original message associated with the
     * answer message, or at least a teaching assistant who takes part in the conversation. Instructors and members of course-wide channels count as taking part.
     *
     * @param answerMessage answer message that should be marked as resolving
     * @param user          requesting user
     * @param course        the course of the conversation
     * @param conversation  the conversation the answer message belongs to
     */
    void mayMarkAnswerMessageAsResolvingElseThrow(AnswerPost answerMessage, User user, Course course, Conversation conversation) {
        if (answerMessage.getPost().getAuthor().equals(user)) {
            return;
        }
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.TEACHING_ASSISTANT, course, user);
        boolean courseWideChannel = conversation instanceof Channel channel && channel.getIsCourseWide();
        if (!courseWideChannel && !authorizationCheckService.isAtLeastInstructorInCourse(course, user) && !conversationService.isMember(conversation.getId(), user.getId())) {
            throw new AccessForbiddenException("Only members of the conversation can mark an answer as resolving");
        }
    }

    /**
     * Synchronizes an answer post with Weaviate. Only answer posts in public, non-archived channels are indexed.
     */
    private void syncAnswerPostWithWeaviate(AnswerPost answerPost, Conversation conversation) {
        if (!(conversation instanceof Channel channel)) {
            return;
        }
        searchableEntityWeaviateService.ifPresent(service -> {
            if (PostSearchableEntityDTO.isIndexable(channel)) {
                service.upsertAnswerPostAsync(AnswerPostSearchableEntityDTO.fromAnswerPost(answerPost, channel));
            }
        });
    }
}
