package de.tum.cit.aet.artemis.iris;

import static de.tum.cit.aet.artemis.core.util.TimeUtil.toInstant;
import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.userTopic;
import static de.tum.cit.aet.artemis.iris.util.IrisChatWebsocketMatchers.messageDTO;
import static de.tum.cit.aet.artemis.iris.util.IrisChatWebsocketMatchers.statusDTO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.communication.domain.AnswerPost;
import de.tum.cit.aet.artemis.communication.domain.ConversationParticipant;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.AnswerPostRepository;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.test_repository.ConversationParticipantTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessage;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatMode;
import de.tum.cit.aet.artemis.iris.dto.IrisChatSessionResponseDTO;
import de.tum.cit.aet.artemis.iris.dto.IrisChatWebsocketDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisTutorSuggestionSessionRepository;
import de.tum.cit.aet.artemis.iris.service.IrisMessageService;
import de.tum.cit.aet.artemis.iris.service.pyris.PyrisJobService;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.TutorSuggestionStatusUpdateDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisProgrammingExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.data.PyrisTextExerciseDTO;
import de.tum.cit.aet.artemis.iris.service.pyris.dto.status.PyrisRunState;
import de.tum.cit.aet.artemis.iris.test_repository.IrisMessageTestRepository;
import de.tum.cit.aet.artemis.iris.web.internal.PyrisInternalStatusUpdateResource;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

// Note: Iris is enabled via artemis.iris.enabled=true in the base class AbstractSpringIntegrationLocalCILocalVCTest
class IrisTutorSuggestionIntegrationTest extends AbstractIrisIntegrationTest {

    private static final String TEST_PREFIX = "iristutorsuggestionintegration";

    @Autowired
    private IrisTutorSuggestionSessionRepository irisTutorSuggestionSessionRepository;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    protected UserTestRepository userTestRepository;

    @Autowired
    private IrisMessageTestRepository irisMessageRepository;

    @Autowired
    private ConversationParticipantTestRepository conversationParticipantRepository;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private AnswerPostRepository answerPostRepository;

    @Autowired
    private CourseTestRepository courseRepository;

    @Autowired
    private IrisMessageService irisMessageService;

    @Autowired
    private PyrisInternalStatusUpdateResource publicPyrisStatusUpdateResource;

    private ProgrammingExercise programmingExercise;

    private TextExercise textExercise;

    private Course course;

    private AtomicBoolean pipelineDone;

    @Autowired
    private PyrisJobService pyrisJobService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);

        course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndTestCases(TEST_PREFIX);
        course.addExercises(textExerciseUtilService.createSampleTextExercise(course));
        course = courseRepository.save(course);
        programmingExercise = ExerciseUtilService.getFirstExerciseWithType(course, ProgrammingExercise.class);
        textExercise = ExerciseUtilService.getFirstExerciseWithType(course, TextExercise.class);
        activateIrisGlobally();
        activateIrisFor(course);
        activateIrisFor(programmingExercise);

        pipelineDone = new AtomicBoolean(false);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void createSession() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);
        var actualIrisSession = irisTutorSuggestionSessionRepository.findByIdElseThrow(irisSession.id());
        assertThat(actualIrisSession.getUserId()).isEqualTo(userUtilService.getUserByLogin(TEST_PREFIX + "tutor1").getId());
        assertThat(post.getId()).isEqualTo(actualIrisSession.getPostId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateTutorSuggestionSessionShouldReturnDifferentResponsesForSamePost() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var firstResponse = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);
        var secondResponse = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);
        assertThat(firstResponse).isNotEqualTo(secondResponse);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getCurrentSession() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var created = request.postWithoutResponseBody(tutorSuggestionUrl(post.getId()) + "/current", null, HttpStatus.CREATED, null);
        var irisSession = request.getObjectMapper().readValue(created.getContentAsString(), IrisChatSessionResponseDTO.class);
        assertThat(created.getHeader("Location")).isEqualTo(irisSessionUrl(irisSession.id()));
        var currentIrisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()) + "/current", null, IrisChatSessionResponseDTO.class, HttpStatus.OK);
        assertThat(currentIrisSession.id()).isEqualTo(irisSession.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getCurrentMessagesForSession() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var irisSessionDTO = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);
        var irisSession = irisTutorSuggestionSessionRepository.findByIdElseThrow(irisSessionDTO.id());
        var message = new IrisMessage();
        message.addContent(new IrisTextMessageContent("Test tutor suggestion request"));
        message.setSender(IrisMessageSender.LLM);
        message.setSession(irisSession);
        irisMessageService.saveMessage(message, irisSession, IrisMessageSender.LLM);
        var messages = irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(irisSessionDTO.id());
        assertThat(messages).hasSize(1);
        assertThat(messages.getFirst().getContent().getFirst().toString()).contains("Test tutor suggestion request");
        assertThat(messages.getFirst().getSender()).isEqualTo(IrisMessageSender.LLM);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testCreateTutorSuggestionShouldProcessRequestAndReturnResponse() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);
        irisRequestMockProvider.mockTutorSuggestionResponse(dto -> {
            assertThat(dto.settings().authenticationToken()).isNotNull();
            assertThat(dto.chatMode()).as("Pyris rejects the request without a chat mode").isEqualTo(IrisChatMode.COURSE_CHAT);

            pipelineDone.set(true);
        });

        String suggestionUrl = irisSessionUrl(irisSession.id()) + "/tutor-suggestion";
        var created = request.postWithoutResponseBody(suggestionUrl, null, HttpStatus.CREATED, null);
        assertThat(created.getHeader("Location")).isEqualTo(suggestionUrl);
        assertThat(created.getContentAsString()).isEmpty();
        await().atMost(java.time.Duration.ofSeconds(5)).until(pipelineDone::get);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testSendTutorSuggestionMessageForSessionOfOtherUserIsForbidden() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);

        userUtilService.changeUser(TEST_PREFIX + "instructor1");
        request.postWithResponseBody(irisSessionUrl(irisSession.id()) + "/tutor-suggestion", null, Void.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetTutorSuggestionSessionAsStudent() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorSuggestionPipelineWithTextExercise() throws Exception {
        var post = createPostInTextExerciseChat(textExercise, TEST_PREFIX);
        var conversation = post.getConversation();
        conversation.setCourse(course);
        post = postRepository.save(post);

        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);

        var dummyTextExerciseDTO = new PyrisTextExerciseDTO(textExercise.getId(), textExercise.getTitle(), textExercise.getProblemStatement(), Optional.empty(), null, null);

        pipelineDone.set(false);
        irisRequestMockProvider.mockTutorSuggestionResponse(dto -> {
            assertThat(dto.textExerciseDTO()).contains(dummyTextExerciseDTO);
            pipelineDone.set(true);
        });

        request.postWithResponseBody(irisSessionUrl(irisSession.id()) + "/tutor-suggestion", null, Void.class, HttpStatus.CREATED);
        await().atMost(java.time.Duration.ofSeconds(5)).until(pipelineDone::get);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorSuggestionPipelineWithExerciseDTO() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var conversation = post.getConversation();
        conversation.setCourse(course);
        post = postRepository.save(post);

        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);

        var dummyExerciseDTO = new PyrisProgrammingExerciseDTO(programmingExercise.getId(), programmingExercise.getTitle(), programmingExercise.getProgrammingLanguage(), null,
                null, null, programmingExercise.getProblemStatement(), toInstant(programmingExercise.getReleaseDate()), toInstant(programmingExercise.getDueDate()));

        pipelineDone.set(false);
        irisRequestMockProvider.mockTutorSuggestionResponse(dto -> {
            assertThat(dto.programmingExerciseDTO()).contains(dummyExerciseDTO);
            pipelineDone.set(true);
        });

        request.postWithResponseBody(irisSessionUrl(irisSession.id()) + "/tutor-suggestion", null, Void.class, HttpStatus.CREATED);
        await().atMost(java.time.Duration.ofSeconds(5)).until(pipelineDone::get);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testExecuteTutorSuggestionPipelineShouldSendStatusUpdates() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var conversation = post.getConversation();
        conversation.setCourse(course);
        post = postRepository.saveAndFlush(post);
        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);

        pipelineDone.set(false);
        Post finalPost = post;
        irisRequestMockProvider.mockTutorSuggestionResponse(dto -> {
            assertThat(dto.settings().authenticationToken()).isNotNull();
            assertThat(dto.post()).isNotNull();
            assertThat(dto.post().id()).isEqualTo(finalPost.getId());
            assertThat(dto.post().content()).isEqualTo(finalPost.getContent());
            pipelineDone.set(true);
        });

        request.postWithResponseBody(irisSessionUrl(irisSession.id()) + "/tutor-suggestion", null, Void.class, HttpStatus.CREATED);
        await().atMost(java.time.Duration.ofSeconds(5)).until(pipelineDone::get);

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorSuggestionPipelineShouldIncludeAnswerPosts() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var conversation = post.getConversation();
        conversation.setCourse(course);
        post = postRepository.save(post);

        // Add an answer post to the post
        var answerPost = new AnswerPost();
        answerPost.setContent("Answer content");
        answerPost.setPost(post);
        answerPost.setAuthor(userTestRepository.findOneByLogin(TEST_PREFIX + "tutor1").orElseThrow());
        answerPost = answerPostRepository.save(answerPost);
        post.addAnswerPost(answerPost);
        post = postRepository.save(post);

        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);

        pipelineDone.set(false);
        irisRequestMockProvider.mockTutorSuggestionResponse(dto -> {
            // Check that the answer posts are included in the DTO
            assertThat(dto.post().answers()).isNotEmpty();
            pipelineDone.set(true);
        });

        request.postWithResponseBody(irisSessionUrl(irisSession.id()) + "/tutor-suggestion", null, Void.class, HttpStatus.CREATED);
        await().atMost(java.time.Duration.ofSeconds(5)).until(pipelineDone::get);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testTutorSuggestionStatusUpdateShouldBeHandled() throws Exception {
        var post = createPostInProgrammingExerciseChat(programmingExercise, TEST_PREFIX);
        var conversation = post.getConversation();
        conversation.setCourse(course);
        post = postRepository.save(post);

        var irisSession = request.postWithResponseBody(tutorSuggestionUrl(post.getId()), null, IrisChatSessionResponseDTO.class, HttpStatus.CREATED);

        String runId = pyrisJobService.addTutorSuggestionJob(post.getId(), course.getId(), irisSession.id());
        String token = pyrisCallbackCredentials(runId).token();

        // Manually authenticate the job to verify its registration
        var mockRequest = new org.springframework.mock.web.MockHttpServletRequest();
        mockRequest.addHeader(HttpHeaders.AUTHORIZATION, Constants.BEARER_PREFIX + token);
        var job = pyrisJobService.getAndAuthenticateJobFromHeaderElseThrow(mockRequest, runId, de.tum.cit.aet.artemis.iris.service.pyris.job.TutorSuggestionJob.class);
        assertThat(job).isNotNull();
        assertThat(job.jobId()).isEqualTo(runId);
        var statusUpdate = new TutorSuggestionStatusUpdateDTO("Test suggestion", "Test result", PyrisRunState.FINISHED, null, null);
        var mockRequestForStatusUpdate = new org.springframework.mock.web.MockHttpServletRequest();
        mockRequestForStatusUpdate.addHeader(HttpHeaders.AUTHORIZATION, Constants.BEARER_PREFIX + token);
        publicPyrisStatusUpdateResource.setTutorSuggestionJobStatus(runId, statusUpdate, mockRequestForStatusUpdate);

        // Remove the job and assert that accessing it throws an exception
        var requestAfterRemoval = new org.springframework.mock.web.MockHttpServletRequest();
        requestAfterRemoval.addHeader(HttpHeaders.AUTHORIZATION, Constants.BEARER_PREFIX + token);
        assertThatThrownBy(
                () -> pyrisJobService.getAndAuthenticateJobFromHeaderElseThrow(requestAfterRemoval, runId, de.tum.cit.aet.artemis.iris.service.pyris.job.TutorSuggestionJob.class))
                .isInstanceOf(de.tum.cit.aet.artemis.core.exception.AccessForbiddenException.class).hasMessageContaining("No valid token provided");

        // Check if the messages where saved
        var messages = irisMessageRepository.findAllBySessionIdOrderBySentAtAscIdAsc(irisSession.id());
        assertThat(messages).hasSize(2);
        assertThat(messages.getFirst().getContent().getFirst().toString()).contains("Test suggestion");
        assertThat(messages.getFirst().getSender()).isEqualTo(IrisMessageSender.ARTIFACT);
        assertThat(messages.get(1).getContent().getFirst().toString()).contains("Test result");
        assertThat(messages.get(1).getSender()).isEqualTo(IrisMessageSender.LLM);

        // Without the final state, the chat of the tutor would show "Thinking..." until a reload
        verifyWebsocketActivityWasExactly(TEST_PREFIX + "tutor1", String.valueOf(irisSession.id()), messageDTO("Test suggestion"), messageDTO("Test result"),
                statusDTO(PyrisRunState.FINISHED));
        // The messages can arrive after the final state, so they must not carry a state that replaces it
        verify(websocketMessagingService, never()).sendMessageToUser(eq(TEST_PREFIX + "tutor1"), userTopic("/topic/iris/" + irisSession.id()),
                argThat(payload -> payload instanceof IrisChatWebsocketDTO dto && dto.message() != null && dto.runState() != null));
    }

    private static String tutorSuggestionUrl(long sessionId) {
        return "/api/iris/tutor-suggestion/posts/" + sessionId + "/sessions";
    }

    private static String irisSessionUrl(long sessionId) {
        return "/api/iris/sessions/" + sessionId;
    }

    private Post createPostInProgrammingExerciseChat(ProgrammingExercise exercise, String userPrefix) {
        var student = userTestRepository.findOneByLogin(userPrefix + "student1").orElseThrow();
        var tutor = userTestRepository.findOneByLogin(userPrefix + "tutor1").orElseThrow();
        var chat = new Channel();
        chat.setExercise(exercise);
        chat.setName("Test channel");
        chat.setCourse(course);
        chat = channelRepository.save(chat);
        var participant1 = new ConversationParticipant();
        participant1.setConversation(chat);
        participant1.setUser(student);
        conversationParticipantRepository.save(participant1);
        var participant2 = new ConversationParticipant();
        participant2.setConversation(chat);
        participant2.setUser(tutor);
        conversationParticipantRepository.save(participant2);
        chat = channelRepository.findById(chat.getId()).orElseThrow();
        Post post = new Post();
        post.setAuthor(student);
        post.setDisplayPriority(DisplayPriority.NONE);
        post.setConversation(chat);
        post.setContent("Test content");
        post = postRepository.save(post);
        return post;
    }

    private Post createPostInTextExerciseChat(TextExercise exercise, String userPrefix) {
        var student = userTestRepository.findOneByLogin(userPrefix + "student1").orElseThrow();
        var tutor = userTestRepository.findOneByLogin(userPrefix + "tutor1").orElseThrow();
        var chat = new Channel();
        chat.setExercise(exercise);
        chat.setName("Test channel");
        chat.setCourse(course);
        chat = channelRepository.save(chat);
        var participant1 = new ConversationParticipant();
        participant1.setConversation(chat);
        participant1.setUser(student);
        conversationParticipantRepository.save(participant1);
        var participant2 = new ConversationParticipant();
        participant2.setConversation(chat);
        participant2.setUser(tutor);
        conversationParticipantRepository.save(participant2);
        chat = channelRepository.findById(chat.getId()).orElseThrow();
        Post post = new Post();
        post.setAuthor(student);
        post.setDisplayPriority(DisplayPriority.NONE);
        post.setConversation(chat);
        post.setContent("Test content");
        post = postRepository.save(post);
        return post;
    }

}
