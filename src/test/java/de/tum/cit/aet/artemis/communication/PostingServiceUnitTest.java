package de.tum.cit.aet.artemis.communication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.http.HttpStatus;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.domain.conversation.Conversation;
import de.tum.cit.aet.artemis.communication.service.ConversationMessagingService;
import de.tum.cit.aet.artemis.communication.service.PostingService;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.course.domain.Course;

class PostingServiceUnitTest {

    @InjectMocks
    private ConversationMessagingService postingService;

    @Mock
    private UserTestRepository userRepository;

    @Mock
    private AuthorizationCheckService authorizationCheckService;

    private Method parseUserMentions;

    private Method ensureConversationBelongsToCourse;

    private AutoCloseable closeable;

    @Mock
    private SavedPostTestRepository savedPostRepository;

    private User testUser;

    private Post testPost;

    private SavedPost savedPost;

    private SavedPost savedAnswer;

    private SavedPost savedAnswer2;

    @BeforeEach
    void initTestCase() throws NoSuchMethodException {
        closeable = MockitoAnnotations.openMocks(this);

        parseUserMentions = PostingService.class.getDeclaredMethod("parseUserMentions", Course.class, String.class);
        parseUserMentions.setAccessible(true);
        ensureConversationBelongsToCourse = PostingService.class.getDeclaredMethod("ensureConversationBelongsToCourseElseThrow", Conversation.class, Long.class);
        ensureConversationBelongsToCourse.setAccessible(true);

        testUser = new User();
        testUser.setId(1L);

        testPost = new Post();
        testPost.setId(2L);

        AnswerPost testAnswer1 = new AnswerPost();
        testAnswer1.setId(3L);

        AnswerPost testAnswer2 = new AnswerPost();
        testAnswer2.setId(4L);

        Set<AnswerPost> answers = new HashSet<>();
        answers.add(testAnswer1);
        answers.add(testAnswer2);
        testPost.setAnswers(answers);

        savedPost = new SavedPost();
        savedPost.setPostId(testPost.getId());
        savedAnswer = new SavedPost();
        savedAnswer.setPostId(testAnswer1.getId());
        savedAnswer2 = new SavedPost();
        savedAnswer2.setPostId(testAnswer2.getId());

        when(userRepository.getUserIdElseThrow()).thenReturn(testUser.getId());
    }

    @AfterEach
    void tearDown() throws Exception {
        if (closeable != null) {
            closeable.close();
        }
    }

    @Test
    void testParseUserMentionsEmptyContent() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();
        String content = "";

        parseUserMentions.invoke(postingService, course, content);
    }

    @Test
    void shouldAcceptEqualCourseIdsWhenDifferentLongObjectsAreUsed() throws InvocationTargetException, IllegalAccessException {
        Long storedCourseId = Long.valueOf(1000L);
        Long requestedCourseId = Long.valueOf(1000L);
        assertThat(storedCourseId).isNotSameAs(requestedCourseId);

        Course course = new Course();
        course.setId(storedCourseId);
        Channel conversation = new Channel();
        conversation.setId(2000L);
        conversation.setCourse(course);

        ensureConversationBelongsToCourse.invoke(postingService, conversation, requestedCourseId);
    }

    @ParameterizedTest
    @ValueSource(longs = { 999L, 2000L })
    void shouldRejectDifferentCourseIdsWhenConversationIsChecked(long requestedCourseId) {
        Course course = new Course();
        course.setId(1000L);
        Channel conversation = new Channel();
        conversation.setId(2000L);
        conversation.setCourse(course);

        assertThatThrownBy(() -> ensureConversationBelongsToCourse.invoke(postingService, conversation, requestedCourseId)).isInstanceOfSatisfying(InvocationTargetException.class,
                wrapped -> assertThat(wrapped.getCause()).isInstanceOfSatisfying(BadRequestAlertException.class, error -> {
                    assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(error.getErrorKey()).isEqualTo("conversationCourseMismatch");
                    assertThat(error.getEntityName()).isEqualTo("messages.post");
                    assertThat(error.getMessage()).isEqualTo("The conversation does not belong to the specified course");
                }));
    }

    @Test
    void testParseUserMentionsContentNull() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();

        parseUserMentions.invoke(postingService, course, null);
    }

    @Test
    void testParseUserMentionsNoUserMentioned() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();
        String content = "This is a regular content without any user mention.";

        parseUserMentions.invoke(postingService, course, content);
    }

    @Test
    void testParseUserMentionsWithValidUsers() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();
        String content = "[user]Test User 1(test_user_1)[/user] [user]Test User 2(test_user_2)[/user]";
        Set<User> users = Set.of(this.createUser("Test User 1", "test_user_1"), this.createUser("Test User 2", "test_user_2"));

        setupUserRepository(Set.of("test_user_1", "test_user_2"), users);
        when(authorizationCheckService.isAtLeastStudentInCourse(eq(course), any(User.class))).thenReturn(true);

        parseUserMentions.invoke(postingService, course, content);

        verify(userRepository).findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn(anySet());
        verify(authorizationCheckService, times(2)).isAtLeastStudentInCourse(eq(course), any(User.class));
    }

    @Test
    void testParseUserMentionsWithNonExistentUser() {
        Course course = new Course();
        String content = "[user]Test User 1(test_user_1)[/user] [user]Test User 2(test_user_2)[/user]";
        Set<User> users = Set.of(this.createUser("Test User 1", "test_user_1")); // Return only one user from database

        setupUserRepository(Set.of("test_user_1", "test_user_2"), users);

        actAndAssertInvalidUserMention(course, content);
    }

    @Test
    void testParseUserMentionsWithInvalidName() {
        Course course = new Course();
        String content = "[user]Test User 2(test_user_1)[/user]";
        User user = createUser("Test User 1", "test_user_1");  // Different name than mentioned

        setupUserRepository(Set.of("test_user_1"), Set.of(user));
        when(authorizationCheckService.isAtLeastStudentInCourse(eq(course), any(User.class))).thenReturn(true);

        actAndAssertInvalidUserMention(course, content);
        // the answer to a wrong name must not contain the name that is stored for the login
        assertThatThrownBy(() -> parseUserMentions.invoke(postingService, course, content)).hasRootCauseInstanceOf(BadRequestAlertException.class).rootCause().message()
                .doesNotContain("Test User 1");
    }

    @Test
    void testParseUserMentionsWithUserNotInCourse() {
        Course course = new Course();
        String content = "[user]Test User 1(test_user_1)[/user]";
        User user = createUser("Test User 1", "test_user_1");

        setupUserRepository(Set.of("test_user_1"), Set.of(user));
        when(authorizationCheckService.isAtLeastStudentInCourse(eq(course), any(User.class))).thenReturn(false);

        actAndAssertInvalidUserMention(course, content);
    }

    @Test
    void testParseUserMentionsWithMissingLogin() {
        Course course = new Course();
        String content = "[user]Test User 1[/user]";

        actAndAssertInvalidUserMention(course, content);
    }

    @Test
    void testParseUserMentionsWithExtraSpaces() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();
        String content = "[user] Test User 2 (test_user_1) [/user]";

        setupUserRepository(Set.of(), Set.of());

        // Should not be recognized as user mention and therefore should throw now exception
        parseUserMentions.invoke(postingService, course, content);
    }

    @Test
    void testParseUserMentionsMissingOpeningTag() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();
        String content = "Test User 2(test_user_1)[/user]";

        setupUserRepository(Set.of(), Set.of());

        // Should not be recognized as user mention and therefore should throw now exception
        parseUserMentions.invoke(postingService, course, content);
    }

    @Test
    void testParseUserMentionsMissingClosingTag() throws InvocationTargetException, IllegalAccessException {
        Course course = new Course();
        String content = "[user]Test User 2(test_user_1)";

        setupUserRepository(Set.of(), Set.of());

        // Should not be recognized as user mention and therefore should throw now exception
        parseUserMentions.invoke(postingService, course, content);
    }

    @Test
    void shouldSetCorrectFlagsWhenPostsAreSaved() {
        when(savedPostRepository.findSavedIdsOnPage(testUser.getId(), PostingType.POST, Set.of(savedPost.getPostId()))).thenReturn(Set.of(savedPost.getPostId()));

        when(savedPostRepository.findSavedIdsOnPage(testUser.getId(), PostingType.ANSWER, Set.of(savedAnswer.getPostId(), savedAnswer2.getPostId())))
                .thenReturn(Set.of(savedAnswer.getPostId(), savedAnswer2.getPostId()));

        postingService.preparePostForBroadcast(testPost);

        assertThat(testPost.getIsSaved()).isTrue();
        testPost.getAnswers().forEach(answer -> assertThat(answer.getIsSaved()).isTrue());
    }

    @Test
    void shouldSetCorrectFlagsWhenPostsAreNotSaved() {
        when(savedPostRepository.findSavedIdsOnPage(testUser.getId(), PostingType.POST, Set.of(savedPost.getPostId()))).thenReturn(Set.of());

        when(savedPostRepository.findSavedIdsOnPage(testUser.getId(), PostingType.ANSWER, Set.of(savedAnswer.getPostId(), savedAnswer2.getPostId()))).thenReturn(Set.of());

        postingService.preparePostForBroadcast(testPost);

        assertThat(testPost.getIsSaved()).isFalse();
        testPost.getAnswers().forEach(answer -> assertThat(answer.getIsSaved()).isFalse());
    }

    /**
     * Creates a user with the provided name and login
     *
     * @param name  name of the user
     * @param login login of the user
     * @return a user
     */
    private User createUser(String name, String login) {
        User user = new User();
        user.setFirstName(name);
        user.setLogin(login);
        return user;
    }

    /**
     * This helper method sets up the mock for the UserRepository.findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn method in a way,
     * so that it asserts the correct input
     *
     * @param expectedUserLogins expected set of user logins found in the message content
     * @param usersInDatabase    the mocked return value of UserRepository.findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn
     */
    private void setupUserRepository(Set<String> expectedUserLogins, Set<User> usersInDatabase) {
        when(userRepository.findAllWithCourseRolesAndAuthoritiesByDeletedIsFalseAndLoginIn(anySet())).thenAnswer(invocation -> {
            Set<String> logins = invocation.getArgument(0);
            assertThat(logins).isEqualTo(expectedUserLogins);
            return usersInDatabase;
        });
    }

    /**
     * Invokes the parseUserMentions method with the given course and content.
     * Asserts that an BadRequestAlertException exception is thrown.
     *
     * @param course  the course
     * @param content the content
     */
    private void actAndAssertInvalidUserMention(Course course, String content) {
        assertThatThrownBy(() -> parseUserMentions.invoke(postingService, course, content)).hasCauseInstanceOf(BadRequestAlertException.class);
    }
}
