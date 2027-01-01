package de.tum.cit.aet.artemis.communication.service;

import static de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics.COURSE_WIDE_POSTS;
import static de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics.PLAGIARISM_CASE_POSTS;
import static de.tum.cit.aet.artemis.communication.web.CommunicationWebsocketTopics.USER_CONVERSATION_POSTS;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.ConversationNotificationRecipientSummary;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.UserRole;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.domain.conversation.GroupChat;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.PostBroadcastDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDetailsDTO;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.SavedPostRepository;
import de.tum.cit.aet.artemis.communication.repository.SavedPostRepository.SavedKey;
import de.tum.cit.aet.artemis.core.dto.UserRoleDTO;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;

public abstract class PostingService {

    private static final Logger log = LoggerFactory.getLogger(PostingService.class);

    protected final CourseRepository courseRepository;

    protected final UserRepository userRepository;

    protected final ExerciseRepository exerciseRepository;

    protected final SavedPostRepository savedPostRepository;

    protected final ConversationParticipantRepository conversationParticipantRepository;

    protected final AuthorizationCheckService authorizationCheckService;

    private final WebsocketMessagingService websocketMessagingService;

    protected static final String POST_ENTITY_NAME = "messages.post";

    protected PostingService(CourseRepository courseRepository, UserRepository userRepository, ExerciseRepository exerciseRepository,
            AuthorizationCheckService authorizationCheckService, WebsocketMessagingService websocketMessagingService,
            ConversationParticipantRepository conversationParticipantRepository, SavedPostRepository savedPostRepository) {
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
        this.exerciseRepository = exerciseRepository;
        this.authorizationCheckService = authorizationCheckService;
        this.websocketMessagingService = websocketMessagingService;
        this.conversationParticipantRepository = conversationParticipantRepository;
        this.savedPostRepository = savedPostRepository;
    }

    /**
     * Finds the bookmarks of a user among the given posts and their answers with one query and combines them with the roles of the authors.
     *
     * @param posts       the posts with their answers
     * @param viewerId    the user whose bookmarks are shown
     * @param authorRoles the known roles of the authors by user id
     * @return the details that the responses for the posts need
     */
    public PostingDetailsDTO findDetails(Collection<Post> posts, long viewerId, Map<Long, UserRole> authorRoles) {
        if (posts.isEmpty()) {
            return PostingDetailsDTO.withoutBookmarks(authorRoles);
        }
        var postIds = posts.stream().map(Post::getId).collect(Collectors.toSet());
        var answerIds = posts.stream().flatMap(post -> post.getAnswers().stream()).map(AnswerPost::getId).collect(Collectors.toSet());
        var saved = savedPostRepository.findSavedOnPage(viewerId, postIds, answerIds);
        return new PostingDetailsDTO(authorRoles, savedIds(saved, PostingType.POST), savedIds(saved, PostingType.ANSWER));
    }

    private static Set<Long> savedIds(Set<SavedKey> saved, PostingType type) {
        return saved.stream().filter(key -> key.type() == type).map(SavedKey::postId).collect(Collectors.toSet());
    }

    /**
     * Broadcasts an update of a post.
     *
     * @param post     the updated post
     * @param courseId the id of the course the post belongs to
     * @param userId   the user who caused the update
     * @return the details of the post for the user who caused the update, with their bookmarks
     */
    public PostingDetailsDTO broadcastPostUpdate(Post post, long courseId, long userId) {
        var details = findDetails(List.of(post), userId, Map.of());
        broadcastForPost(post, CommunicationCrudAction.UPDATE, courseId, null, details);
        return details;
    }

    /**
     * Helper method to prepare the post included in the websocket message and initiate the broadcasting
     *
     * @param updatedAnswerPost answer post that was updated
     * @param courseId          the id of the course the answer post belongs to
     * @param userId            the user who caused the update
     * @param authorRoles       the known roles of the authors by user id
     * @return the details of the post for the user who caused the update, with their bookmarks
     */
    public PostingDetailsDTO preparePostAndBroadcast(AnswerPost updatedAnswerPost, long courseId, long userId, Map<Long, UserRole> authorRoles) {
        // we need to explicitly (and newly) add the updated answer post to the answers of the broadcast post to share up-to-date information
        Post updatedPost = updatedAnswerPost.getPost();
        // remove and add operations on sets identify an AnswerPost by its id; to update a certain property of an existing answer post,
        // we need to remove the existing AnswerPost (based on unchanged id in updatedAnswerPost) and add the updatedAnswerPost afterwards
        updatedPost.removeAnswerPost(updatedAnswerPost);
        updatedPost.addAnswerPost(updatedAnswerPost);
        var details = findDetails(List.of(updatedPost), userId, authorRoles);
        broadcastForPost(updatedPost, CommunicationCrudAction.UPDATE, courseId, null, details);
        return details;
    }

    /**
     * Broadcasts a posting related event in a course under a specific topic via websockets.
     * <p>
     * The wire payload is a {@link PostBroadcastDTO}: a cycle-free projection that drops the
     * {@code reactions → Reaction.user → User} and {@code answers → AnswerPost.post} cycles
     * before the frame leaves the server. Sending the {@link Post} entity directly used to walk
     * the same JSON cycle that fires Jackson's {@code DeserializerCache} race during integration
     * test deserialization (see {@code JacksonDeserializerInitializationConfig}).
     * <p>
     * The conversation of the post must still carry the exercise and exam of its channel: whether students may see the channel depends on them, so hide the
     * details of the conversation only after broadcasting.
     *
     * @param post       the affected post
     * @param action     the action performed on the post
     * @param courseId   the id of the course the posting belongs to
     * @param recipients the recipients for this broadcast, can be null. Note: this set is ignored when the post carries a pending Iris reply
     *                       ({@link #hasPendingIrisReply}); in that case recipients are re-resolved via {@link #getNotificationRecipients}
     *                       because per-user delivery needs each recipient's course role to choose the tutor vs. student payload.
     * @param details    the details of the post, of which only the author roles are sent
     */
    public void broadcastForPost(Post post, CommunicationCrudAction action, Long courseId, @Nullable Set<ConversationNotificationRecipientSummary> recipients,
            PostingDetailsDTO details) {
        // A pending (unverified) Iris reply must never reach students. Clients replace their whole cached
        // post — including its answers — on every UPDATE frame, so a single shared payload cannot serve
        // students and tutors at once: re-broadcasting an unrelated change (a reaction, an edit, another
        // reply) would otherwise push the pending reply out on the course-wide topic students subscribe to.
        // When the post carries a pending Iris reply we therefore deliver per-user instead.
        Conversation postConversation = post.getConversation();
        if (postConversation != null && hasPendingIrisReply(post)) {
            broadcastPostWithPendingIrisReply(post, action, postConversation, details);
            return;
        }

        // Build the cycle-free wire payload before adjusting entity state — PostResponseDTO.from
        // walks the entity exactly once.
        PostBroadcastDTO broadcastPayload = PostBroadcastDTO.from(post, action, details);

        if (postConversation != null) {
            if (postConversation instanceof Channel channel && channel.getIsCourseWide()) {
                if (channel.isVisibleToStudents()) {
                    websocketMessagingService.sendMessage(COURSE_WIDE_POSTS.at(courseId), broadcastPayload);
                }
                else {
                    // Staff discuss an exercise or exam in its channel before students can see it. The course-wide topic reaches every
                    // student of the course, so the post goes to the personal topic of each staff member instead.
                    userRepository.findStaffNotificationRecipientsInCourseForConversation(channel.getId(), courseId)
                            .forEach(recipient -> websocketMessagingService.sendMessage(USER_CONVERSATION_POSTS.at(recipient.userId()), broadcastPayload));
                }
            }
            else {
                var recipientIds = recipients == null ? conversationParticipantRepository.findUserIdsByConversationId(postConversation.getId()).stream()
                        : recipients.stream().map(ConversationNotificationRecipientSummary::userId);
                recipientIds.forEach(userId -> websocketMessagingService.sendMessage(USER_CONVERSATION_POSTS.at(userId), broadcastPayload));
            }
        }
        else if (post.getPlagiarismCase() != null) {
            websocketMessagingService.sendMessage(PLAGIARISM_CASE_POSTS.at(post.getPlagiarismCase().getId()), broadcastPayload);
        }
    }

    /**
     * @return {@code true} if the post carries at least one unverified Iris reply that students must not see
     */
    private boolean hasPendingIrisReply(Post post) {
        return post.getAnswers() != null && post.getAnswers().stream().anyMatch(AnswerPost::isUnverifiedIrisReply);
    }

    /**
     * Central visibility rule for pending (unverified) Iris replies: students must never see them. Strips every
     * unverified Iris reply from the in-memory answers of the given posts unless the requesting user is at least a
     * tutor in the course. Callers must apply this before projecting posts to a REST/websocket response on any
     * lookup path that a student can reach (paginated messages, source posts, saved posts, forwarded messages, ...).
     *
     * @param posts                   the posts whose answers are filtered in place
     * @param requesterIsAtLeastTutor whether the viewer has staff access to the course
     */
    public static void hidePendingIrisRepliesFromStudents(Collection<Post> posts, boolean requesterIsAtLeastTutor) {
        if (requesterIsAtLeastTutor) {
            return;
        }
        posts.forEach(post -> {
            if (post.getAnswers() != null) {
                post.getAnswers().removeIf(AnswerPost::isUnverifiedIrisReply);
            }
        });
    }

    /**
     * Broadcasts a post that carries at least one unverified Iris reply. The full post (pending reply
     * included) goes to tutors so the review controls stay live, while everyone else receives a copy
     * with the pending Iris replies stripped. Both payloads are addressed to each recipient's personal
     * topic — never the shared course-wide topic — because students subscribe to it as well and a client
     * replaces its whole cached post on every UPDATE, which would otherwise expose the pending reply.
     *
     * @param post         the post to broadcast; its answers are mutated in place to build the student payload
     * @param action       the CRUD action this broadcast describes
     * @param conversation the conversation the post belongs to
     * @param details      the details of the post, of which only the author roles are sent
     */
    private void broadcastPostWithPendingIrisReply(Post post, CommunicationCrudAction action, Conversation conversation, PostingDetailsDTO details) {
        // Tutor payload first, while the pending reply is still attached.
        PostBroadcastDTO tutorPayload = PostBroadcastDTO.from(post, action, details);
        // Then strip the pending replies and re-project for everyone else.
        post.getAnswers().removeIf(AnswerPost::isUnverifiedIrisReply);
        PostBroadcastDTO studentPayload = PostBroadcastDTO.from(post, action, details);

        // Students must not see posts of a channel whose exercise or exam is not visible to them yet.
        boolean visibleToStudents = !(conversation instanceof Channel channel) || channel.isVisibleToStudents();
        // Resolve recipients together with their course role — a caller-supplied set need not carry the tutor flag.
        getNotificationRecipients(conversation).filter(recipient -> visibleToStudents || recipient.isAtLeastTutorInCourse()).forEach(recipient -> {
            PostBroadcastDTO payload = recipient.isAtLeastTutorInCourse() ? tutorPayload : studentPayload;
            websocketMessagingService.sendMessage(USER_CONVERSATION_POSTS.at(recipient.userId()), payload);
        });
    }

    /**
     * Determines the participants of a conversation that should receive the new message.
     *
     * @param conversation conversation the participants are supposed be retrieved
     * @return users that should receive the new message
     */
    protected Stream<ConversationNotificationRecipientSummary> getNotificationRecipients(Conversation conversation) {
        if (conversation instanceof Channel channel && channel.getIsCourseWide()) {
            Course course = conversation.getCourse();
            return userRepository.findAllNotificationRecipientsInCourseForConversation(conversation.getId(), course.getId()).stream();
        }

        return notificationRecipients(conversation, conversationParticipantRepository.findConversationParticipantsWithUserCourseRolesByConversationId(conversation.getId()));
    }

    protected Stream<ConversationNotificationRecipientSummary> getThreadRecipients(Conversation conversation, Set<Long> userIds, long postAuthorId) {
        if (conversation instanceof Channel channel && channel.getIsCourseWide()) {
            return userRepository.findThreadNotificationRecipients(channel.getId(), channel.getCourse().getId(), userIds, postAuthorId).stream();
        }
        return notificationRecipients(conversation, conversationParticipantRepository.findWithRolesByConversationIdAndUserIdIn(conversation.getId(), userIds));
    }

    private Stream<ConversationNotificationRecipientSummary> notificationRecipients(Conversation conversation, Set<ConversationParticipant> participants) {
        return participants.stream().map(participant -> new ConversationNotificationRecipientSummary(participant.getUser(), participant.getIsMuted(), participant.getIsHidden(),
                authorizationCheckService.isAtLeastTeachingAssistantInCourse(conversation.getCourse(), participant.getUser())));
    }

    protected Course preCheckUserAndCourseForMessaging(User user, Long courseId) {
        final Course course = courseRepository.findByIdElseThrow(courseId);
        preCheckUserAndCourseForCommunicationOrMessaging(user, course);
        return course;
    }

    /**
     * Ensures that user is allowed to communicate or message in the given course
     *
     * @param user   that wants to communicate or message
     * @param course the course in which the user wants to communicate or message
     */
    public void preCheckUserAndCourseForCommunicationOrMessaging(User user, Course course) {
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);

        if (course.getCourseInformationSharingConfiguration() == CourseInformationSharingConfiguration.DISABLED) {
            throw new BadRequestAlertException("Communication and messaging is disabled for this course", getEntityName(), "400", true);
        }
    }

    /**
     * Ensures that the given conversation belongs to the course identified by the (authoritative) path {@code courseId}.
     * <p>
     * The course context comes from the URL path and is used for authorization, while the target conversation is resolved
     * from the request body / loaded entity. If the two diverge, a user authorized for one course could read or write in a
     * conversation of another course (cross-course injection / broken access control). Reject such inconsistent requests.
     *
     * @param conversation the conversation the posting targets
     * @param courseId     the id of the course taken from the API path
     * @throws BadRequestAlertException if the conversation does not belong to the given course
     */
    protected void ensureConversationBelongsToCourseElseThrow(Conversation conversation, Long courseId) {
        // Conversation#course is eagerly fetched, so this is a no-DB-cost id comparison
        if (!Objects.equals(conversation.getCourse().getId(), courseId)) {
            throw new BadRequestAlertException("The conversation does not belong to the specified course", getEntityName(), "conversationCourseMismatch");
        }
    }

    /**
     * Finds the roles that the authors of the given posts and their answers have in the course, with one query.
     *
     * @param posts    the posts with their answers
     * @param courseId the ID of the course in which the posts exist
     * @return the role by user id, without an entry for an author who has no role in the course
     */
    protected Map<Long, UserRole> findAuthorRoles(Collection<Post> posts, Long courseId) {
        // prepares a unique set of userIds that authored the current list of postings
        Set<Long> userIds = new HashSet<>();
        posts.forEach(post -> {
            // needs to handle posts created by SingleUserNotificationService.notifyUserAboutNewPlagiarismCaseBySystem
            if (post.getAuthor() != null) {
                userIds.add(post.getAuthor().getId());
            }
            post.getAnswers().forEach(answerPost -> userIds.add(answerPost.getAuthor().getId()));
        });

        return findAuthorRoles(userIds, courseId);
    }

    /**
     * Finds the roles that the given authors have in the course, with one query.
     *
     * @param userIds  the ids of the authors
     * @param courseId the ID of the course in which the postings exist
     * @return the role by user id, without an entry for an author who has no role in the course
     */
    protected Map<Long, UserRole> findAuthorRoles(Set<Long> userIds, Long courseId) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        // we only fetch the minimal data needed for the mapping to avoid performance issues
        Set<UserRoleDTO> userRoles = userRepository.findUserRolesInCourse(userIds, courseId);
        log.debug("userRepository.findUserRolesInCourse done for {} authors ", userRoles.size());
        // an author who has left the course has no role
        return userRoles.stream().filter(userRole -> userRole.role() != null).collect(Collectors.toMap(UserRoleDTO::userId, UserRoleDTO::role));
    }

    /**
     * Determines the role (INSTRUCTOR, TUTOR, or USER) of the author of a new posting based on their authorities and their course roles.
     *
     * @param author the author of the posting
     * @param course the course that the posting belongs to
     * @return the role of the author in the course
     */
    protected UserRole determineAuthorRole(User author, Course course) {
        if (authorizationCheckService.isAtLeastInstructorInCourse(course, author)) {
            return UserRole.INSTRUCTOR;
        }
        if (authorizationCheckService.isTeachingAssistantInCourse(course, author) || authorizationCheckService.isEditorInCourse(course, author)) {
            return UserRole.TUTOR;
        }
        return UserRole.USER;
    }

    protected abstract String getEntityName();

    /**
     * Checks whether a posting pings all members of its conversation. The "@all" token only counts in group chats, in every other conversation it is plain text.
     *
     * @param conversation   the conversation the posting belongs to
     * @param postingContent content of the posting, may be null
     * @return true if the posting contains the "@all" token and the conversation is a group chat
     */
    protected static boolean mentionsAllMembers(Conversation conversation, String postingContent) {
        return conversation instanceof GroupChat && AtAllMentionDetector.containsAtAllMention(postingContent);
    }

    /**
     * Determines the users that receive the mention notification: the explicitly mentioned users and, if the posting pings all members, every member who did not mute or hide
     * the conversation. A user is contained once even if the posting mentions them by name and through "@all". The author never receives a mention notification.
     * Explicitly mentioned users are kept as they are, i.e. they are notified even if they muted the conversation.
     *
     * @param mentionedUserRecipients the explicitly mentioned users who are allowed to receive the notification
     * @param mentionsAllMembers      whether the posting pings all members of the conversation
     * @param conversationRecipients  the members of the conversation including their mute and hide flags
     * @param authorId                the id of the author of the posting
     * @return the users that receive the mention notification
     */
    protected static List<User> resolveMentionRecipients(List<User> mentionedUserRecipients, boolean mentionsAllMembers,
            Collection<ConversationNotificationRecipientSummary> conversationRecipients, Long authorId) {
        if (!mentionsAllMembers) {
            return mentionedUserRecipients;
        }
        Map<Long, User> recipientsById = new LinkedHashMap<>();
        mentionedUserRecipients.forEach(user -> recipientsById.put(user.getId(), user));
        conversationRecipients.stream().filter(summary -> summary.shouldNotifyRecipient() && !Objects.equals(summary.userId(), authorId))
                .forEach(summary -> recipientsById.computeIfAbsent(summary.userId(), userId -> summary.toUser()));
        return new ArrayList<>(recipientsById.values());
    }

    /**
     * Gets the list of logins for users mentioned in a posting.
     * Throws an exception, if a mentioned user is not part of the course.
     *
     * @param course         course of the posting
     * @param postingContent content of the posting
     * @return set of mentioned users
     */
    protected Set<User> parseUserMentions(@NonNull Course course, String postingContent) {
        // Define a regular expression to match text enclosed in [user]...[/user] tags, along with login inside parentheses () within those tags.
        // It makes use of the possessive quantifier "*+" to avoid backtracking and increase performance.
        // Explanation:
        // - "\\[user\\]" matches the literal string "[user]".
        // - "([^\\[\\]()]*+)" captures any characters that are not '[', ']', '(', or ')' zero or more times. This captures the full name the user mention.
        // - "\\(?" matches the literal '(' character.
        // - "([^\\[\\]()]*+)" captures any characters that are not '[', ']', '(', or ')' zero or more times. This captures the content within parentheses.
        // - "\\)?" matches the literal ')' character.
        // - "\\[/user\\]" matches the literal string "[/user]".
        String regex = "\\[user\\]([^\\[\\]()]*+)\\(?([^\\[\\]()]*+)\\)?\\[/user\\]";

        Pattern pattern = Pattern.compile(regex);
        Matcher matcher = pattern.matcher(Optional.ofNullable(postingContent).orElse(""));

        Map<String, String> matches = new HashMap<>();

        // Find and save all matches in the list
        while (matcher.find()) {
            String fullName = matcher.group(1);
            String userLogin = matcher.group(2);

            matches.put(userLogin, fullName);
        }

        if (matches.isEmpty()) {
            return Set.of();
        }

        // Pre-load course roles for all mentioned users so the per-user isAtLeastStudentInCourse check below - and the
        // isAtLeastTeachingAssistantInCourse check that SingleUserNotificationService later runs on this same set of
        // users - resolve in memory instead of one EXISTS query per mentioned user.
        Set<User> mentionedUsers = userRepository.findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn(matches.keySet());

        if (mentionedUsers.size() != matches.size()) {
            throw new BadRequestAlertException("At least one of the mentioned users does not exist", POST_ENTITY_NAME, "invalidUserMention");
        }

        mentionedUsers.forEach(user -> {
            // The membership is checked before the name, so that a user outside the course always gets the same answer and a guessed name cannot be confirmed
            if (!authorizationCheckService.isAtLeastStudentInCourse(course, user)) {
                throw new BadRequestAlertException("The user " + user.getLogin() + " is not a member of the course", POST_ENTITY_NAME, "invalidUserMention");
            }

            if (!user.getName().equals(matches.get(user.getLogin()))) {
                throw new BadRequestAlertException("The name provided for user " + user.getLogin() + " does not match the user's name", POST_ENTITY_NAME, "invalidUserMention");
            }
        });

        return mentionedUsers;
    }
}
