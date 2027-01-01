package de.tum.cit.aet.artemis.plagiarism.service;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.dto.CommunicationCrudAction;
import de.tum.cit.aet.artemis.communication.dto.PostContextFilterDTO;
import de.tum.cit.aet.artemis.communication.dto.PostResponseDTO;
import de.tum.cit.aet.artemis.communication.dto.PostRowDTO;
import de.tum.cit.aet.artemis.communication.dto.PostingDetailsDTO;
import de.tum.cit.aet.artemis.communication.repository.ConversationParticipantRepository;
import de.tum.cit.aet.artemis.communication.repository.PostRepository;
import de.tum.cit.aet.artemis.communication.repository.SavedPostRepository;
import de.tum.cit.aet.artemis.communication.service.PostingReadService;
import de.tum.cit.aet.artemis.communication.service.PostingService;
import de.tum.cit.aet.artemis.communication.service.WebsocketMessagingService;
import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.repository.CourseRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseRepository;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismPostCreationDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismPostCreationResponseDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismPostUpdateRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;

@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class PlagiarismPostService extends PostingService {

    private final PostRepository postRepository;

    private final PlagiarismCaseRepository plagiarismCaseRepository;

    private final PlagiarismCaseService plagiarismCaseService;

    private final PostingReadService postingReadService;

    protected PlagiarismPostService(CourseRepository courseRepository, AuthorizationCheckService authorizationCheckService, UserRepository userRepository,
            SavedPostRepository savedPostRepository, PostRepository postRepository, ExerciseRepository exerciseRepository, WebsocketMessagingService websocketMessagingService,
            PlagiarismCaseService plagiarismCaseService, PlagiarismCaseRepository plagiarismCaseRepository, ConversationParticipantRepository conversationParticipantRepository,
            PostingReadService postingReadService) {
        super(courseRepository, userRepository, exerciseRepository, authorizationCheckService, websocketMessagingService, conversationParticipantRepository, savedPostRepository);
        this.postRepository = postRepository;
        this.plagiarismCaseRepository = plagiarismCaseRepository;
        this.plagiarismCaseService = plagiarismCaseService;
        this.postingReadService = postingReadService;
    }

    /**
     * Checks course, user, and post-validity,
     * determines the post's author, persists the post,
     * and sends a notification to affected users
     *
     * @param courseId id of course the post belongs to
     * @param postDto  post to create
     * @return the created post as {@link PlagiarismPostCreationResponseDTO}
     */
    public PlagiarismPostCreationResponseDTO createPost(Long courseId, PlagiarismPostCreationDTO postDto) {
        Post post = postDto.toEntity();
        final User user = this.userRepository.getUserWithAuthorities();
        final Course course = courseRepository.findByIdElseThrow(courseId);
        if (course.getCourseInformationSharingConfiguration() == CourseInformationSharingConfiguration.DISABLED) {
            throw new BadRequestAlertException("Posting is disabled for this course.", PlagiarismPostCreationDTO.PLAGIARISM_POST_ENTITY_NAME, "courseInformationSharingDisabled");
        }

        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, course, user);
        checkPlagiarismCaseBelongsToCourseElseThrow(postDto.plagiarismCaseId(), courseId);

        parseUserMentions(course, post.getContent());
        // set author to current user
        post.setAuthor(user);
        // set default value display priority -> NONE
        post.setDisplayPriority(DisplayPriority.NONE);

        Post savedPost = postRepository.savePlagiarismCasePostIfAbsent(post).orElseThrow(() -> new ConflictException("The student was already notified about this plagiarism case",
                PlagiarismPostCreationDTO.PLAGIARISM_POST_ENTITY_NAME, "postAlreadyExists"));
        plagiarismCaseService.savePostForPlagiarismCaseAndNotifyStudent(savedPost.getPlagiarismCase().getId(), savedPost);
        PlagiarismCase fullCase = plagiarismCaseRepository.findByIdElseThrow(savedPost.getPlagiarismCase().getId());
        savedPost.setPlagiarismCase(fullCase);
        return PlagiarismPostCreationResponseDTO.of(savedPost, determineAuthorRole(user, course));
    }

    /**
     * Persists the continuous plagiarism control plagiarism case post
     * and sends a notification to affected users.
     * Skips cases for which a notification already exists.
     *
     * @param post post to create
     */
    public void createContinuousPlagiarismControlPlagiarismCasePost(Post post) {
        var savedPost = postRepository.savePlagiarismCasePostIfAbsent(post);
        savedPost.ifPresent(created -> plagiarismCaseService.saveAnonymousPostForPlagiarismCaseAndNotifyStudent(created.getPlagiarismCase().getId(), created));
    }

    /**
     * Checks course, user, and post-validity,
     * updates non-restricted field of the post, persists the post,
     * and ensures that sensitive information is filtered out.
     *
     * @param courseId id of course the post belongs to
     * @param postId   id of the post to update
     * @param request  update payload carrying the fields the instructor may mutate
     * @return updated post that was persisted
     */
    public PostResponseDTO updatePost(Long courseId, Long postId, PlagiarismPostUpdateRequestDTO request) {
        final User user = userRepository.getUserWithAuthorities();
        final Course course = courseRepository.findByIdElseThrow(courseId);
        Post existingPost = postRepository.findPostByIdElseThrow(postId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, course, user);
        checkPostBelongsToCourseElseThrow(existingPost, courseId);

        parseUserMentions(course, request.content());

        boolean hasContentChanged = request.content() != null && !Objects.equals(existingPost.getContent(), request.content());
        if (hasContentChanged) {
            existingPost.setUpdatedDate(ZonedDateTime.now());
        }

        // Partial-update semantics: only overwrite a field when the client explicitly sent a non-null value.
        // Omitting `title` from the JSON body leaves the existing title untouched; sending `"title": null` is
        // equivalent to omission here. Use a sentinel field on the DTO if a future caller needs to explicitly
        // clear the title.
        if (request.title() != null) {
            existingPost.setTitle(request.title());
        }
        if (request.content() != null) {
            existingPost.setContent(request.content());
        }

        Post updatedPost = postRepository.save(existingPost);

        var details = broadcastPostUpdate(updatedPost, course.getId(), user.getId());
        return PostResponseDTO.from(updatedPost, details);
    }

    /**
     * Checks course, user, and post-validity,
     * retrieves and filters posts for a plagiarism case by its id
     * and ensures that sensitive information is filtered out
     *
     * @param postContextFilter filter object
     * @return page of posts that belong to the plagiarism case
     */
    public List<PostResponseDTO> getAllPlagiarismCasePosts(PostContextFilterDTO postContextFilter) {
        final User user = userRepository.getUserWithAuthorities();
        final Course course = courseRepository.findByIdElseThrow(postContextFilter.courseId());
        // the user has to be at least a student in the course
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);
        final PlagiarismCase plagiarismCase = plagiarismCaseRepository.findByIdElseThrow(postContextFilter.plagiarismCaseId());

        // checks
        final Course exerciseCourse = plagiarismCase.getExercise().getCourseViaExerciseGroupOrCourseMemberElseThrow();
        final boolean isInstructor = authorizationCheckService.isAtLeastInstructorInCourse(exerciseCourse, user);
        if (!isInstructor && !isAffectedStudent(plagiarismCase, user)) {
            throw notAccessibleForUser(course, user, plagiarismCase.getId(),
                    "Only instructors in the course or the students affected by the plagiarism case are allowed to view its post");
        }
        // retrieve posts
        List<PostRowDTO> plagiarismCasePosts = postRepository.findRowsByPlagiarismCaseId(postContextFilter.plagiarismCaseId());
        if (!isInstructor && plagiarismCasePosts.isEmpty()) {
            throw notAccessibleForUser(course, user, plagiarismCase.getId(), "The plagiarism case has not been communicated to the student yet");
        }

        // the posts of plagiarism cases have no conversation and are shown without bookmarks
        return postingReadService.createPostResponses(plagiarismCasePosts, Map.of(), true, authorIds -> findAuthorRoles(authorIds, course.getId()));
    }

    /**
     * Checks course, user, and post-validity,
     * determines authority to delete a post, and deletes the post
     *
     * @param courseId id of course the post belongs to
     * @param postId   id of the post to delete
     */
    public void deletePostById(Long courseId, Long postId) {
        final Course course = courseRepository.findByIdElseThrow(courseId);

        Post post = postRepository.findPostByIdElseThrow(postId);
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, course, null);
        checkPostBelongsToCourseElseThrow(post, courseId);

        PlagiarismCase plagiarismCase = post.getPlagiarismCase();
        if (plagiarismCase != null) {
            switch (plagiarismCaseRepository.deletePostIfNoVerdict(plagiarismCase.getId(), postId)) {
                case VERDICT_DETERMINED -> throw new ConflictException("The notification of a plagiarism case with a verdict cannot be deleted",
                        PlagiarismPostCreationDTO.PLAGIARISM_POST_ENTITY_NAME, "verdictAlreadyDetermined");
                case POST_NOT_FOUND -> throw new EntityNotFoundException("Post", postId);
                case DELETED -> {
                    // The case removed its notification and replies.
                }
            }
        }
        else {
            postRepository.deleteById(postId);
        }
        broadcastForPost(post, CommunicationCrudAction.DELETE, course.getId(), null, PostingDetailsDTO.withoutBookmarks(Map.of()));
    }

    /**
     * Validates that the request parameters of a post interaction belong together: the user has to be a member of the course, and a post of a plagiarism case
     * has to belong to that course and may only be used by the instructors of the course or the student affected by the case.
     *
     * @param user   the requesting user
     * @param post   the post that is interacted with
     * @param course the course from the request path
     */
    public void checkUserMayInteractWithPostElseThrow(User user, Post post, Course course) {
        authorizationCheckService.checkHasAtLeastRoleInCourseElseThrow(Role.STUDENT, course, user);
        if (post.getPlagiarismCase() == null) {
            throw new BadRequestAlertException("The post does not belong to a plagiarism case", PlagiarismPostCreationDTO.PLAGIARISM_POST_ENTITY_NAME, "postWithoutPlagiarismCase");
        }
        PlagiarismCase plagiarismCase = plagiarismCaseRepository.findByIdElseThrow(post.getPlagiarismCase().getId());
        Course caseCourse = plagiarismCase.getExercise().getCourseViaExerciseGroupOrCourseMemberElseThrow();
        // checked before the course, so that students cannot find out about the posts of other courses either
        if (!isAffectedStudent(plagiarismCase, user) && !authorizationCheckService.isAtLeastInstructorInCourse(caseCourse, user)) {
            throw notAccessibleForUser(course, user, plagiarismCase.getId(),
                    "Only instructors in the course or the students affected by the plagiarism case are allowed to use its posts");
        }
        if (!Objects.equals(caseCourse.getId(), course.getId())) {
            throw new ConflictException("The plagiarism case does not belong to the given course", PlagiarismPostCreationDTO.PLAGIARISM_POST_ENTITY_NAME, "courseMismatch");
        }
    }

    private static boolean isAffectedStudent(PlagiarismCase plagiarismCase, User user) {
        return plagiarismCase.getStudent() != null && Objects.equals(plagiarismCase.getStudent().getId(), user.getId());
    }

    /**
     * Students get the same answer as for a nonexistent plagiarism case, so they cannot find out about the cases of others or about cases they were not notified about yet.
     * Other users keep the more detailed answer.
     *
     * @param course           the course from the request path
     * @param user             the requesting user
     * @param plagiarismCaseId the id of the plagiarism case
     * @param forbiddenMessage the message for users who are not only students in the course
     * @return the exception to throw
     */
    private RuntimeException notAccessibleForUser(Course course, User user, long plagiarismCaseId, String forbiddenMessage) {
        if (authorizationCheckService.isOnlyStudentInCourse(course, user)) {
            return new EntityNotFoundException("PlagiarismCase", plagiarismCaseId);
        }
        return new AccessForbiddenException(forbiddenMessage);
    }

    /**
     * Checks that the plagiarism case belongs to the given course, so that the role of the user in the course covers the case.
     *
     * @param plagiarismCaseId id of the plagiarism case
     * @param courseId         id of the course from the path
     */
    private void checkPlagiarismCaseBelongsToCourseElseThrow(Long plagiarismCaseId, Long courseId) {
        if (!Objects.equals(plagiarismCaseRepository.findCourseIdByIdElseThrow(plagiarismCaseId), courseId)) {
            throw new ConflictException("The plagiarism case does not belong to the given course", PlagiarismPostCreationDTO.PLAGIARISM_POST_ENTITY_NAME, "courseMismatch");
        }
    }

    /**
     * Checks that the post belongs to a plagiarism case of the given course, so that the role of the user in the course covers the post.
     *
     * @param post     the post to check
     * @param courseId id of the course from the path
     */
    private void checkPostBelongsToCourseElseThrow(Post post, Long courseId) {
        checkPlagiarismCaseBelongsToCourseElseThrow(post.getPlagiarismCase().getId(), courseId);
    }

    /**
     * Retrieve the entity name used in ResponseEntity
     */
    @Override
    public String getEntityName() {
        return POST_ENTITY_NAME;
    }

    /**
     * Retrieve post from the database by id
     *
     * @param postId id of requested post
     * @return retrieved post
     */
    public Post findById(Long postId) {
        return postRepository.findPostByIdElseThrow(postId);
    }

    /**
     * Retrieve post or message post from the database by id
     *
     * @param postOrMessageId ID of requested post or message
     * @return retrieved post
     */
    public Post findPostOrMessagePostById(Long postOrMessageId) {
        return postRepository.findPostOrMessagePostByIdElseThrow(postOrMessageId);
    }
}
