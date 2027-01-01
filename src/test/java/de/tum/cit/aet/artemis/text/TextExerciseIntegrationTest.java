package de.tum.cit.aet.artemis.text;

import static de.tum.cit.aet.artemis.core.util.TestResourceUtils.HalfSecond;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExerciseExistsInWeaviate;
import static de.tum.cit.aet.artemis.globalsearch.util.WeaviateTestUtil.assertExerciseNotInWeaviate;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.CONFIRMED;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.DENIED;
import static de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus.NONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.assertj.core.data.Offset;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.util.LinkedMultiValueMap;

import tools.jackson.databind.node.ObjectNode;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.ExampleParticipation;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.GradingCriterion;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.dto.GradingCriterionDTO;
import de.tum.cit.aet.artemis.assessment.dto.GradingInstructionDTO;
import de.tum.cit.aet.artemis.assessment.repository.GradingCriterionRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.assessment.util.GradingCriterionUtil;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.LearningObject;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.dto.metrics.ExerciseProgressSnapshotDTO;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.util.ConversationUtilService;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.test_repository.StudentExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exam.util.InvalidExamExerciseDatesArgumentProvider;
import de.tum.cit.aet.artemis.exam.util.InvalidExamExerciseDatesArgumentProvider.InvalidExamExerciseDateConfiguration;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.Team;
import de.tum.cit.aet.artemis.exercise.domain.TeamAssignmentConfig;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseSettingsDTO;
import de.tum.cit.aet.artemis.exercise.dto.StudentParticipationDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseFactory;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.exercise.util.ImportedExerciseAssertions;
import de.tum.cit.aet.artemis.globalsearch.service.WeaviateService;
import de.tum.cit.aet.artemis.lecture.dto.CompetencyLinkDTO;
import de.tum.cit.aet.artemis.plagiarism.PlagiarismUtilService;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismStatus;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonStatusDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.text.domain.TextBlock;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.dto.TextExerciseListItemDTO;
import de.tum.cit.aet.artemis.text.dto.TextExerciseResponseDTO;
import de.tum.cit.aet.artemis.text.dto.TextParticipationDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionAssessmentDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionRequestDTO;
import de.tum.cit.aet.artemis.text.dto.TextSubmissionResponseDTO;
import de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.service.TextExerciseService;
import de.tum.cit.aet.artemis.text.test_repository.TextSubmissionTestRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;

class TextExerciseIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "textexerciseintegration";

    /** The exercise updated notifications in a page of course notifications, as a JSON path filter. */
    private static final String EXERCISE_UPDATED_NOTIFICATIONS = "$.content[?(@.notificationType == 'exerciseUpdatedNotification')]";

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    @Autowired
    private TeamAssignmentConfigRepository teamAssignmentConfigRepository;

    @Autowired
    private PlagiarismDetectionConfigRepository plagiarismDetectionConfigRepository;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private ResultTestRepository resultRepository;

    @Autowired
    private TextExerciseService textExerciseService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private TextSubmissionTestRepository textSubmissionRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private PlagiarismComparisonRepository plagiarismComparisonRepository;

    @Autowired
    private GradingCriterionRepository gradingCriterionRepository;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepository;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private StudentExamTestRepository studentExamRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private PageableSearchUtilService pageableSearchUtilService;

    @Autowired
    private PlagiarismUtilService plagiarismUtilService;

    @Autowired
    private CompetencyUtilService competencyUtilService;

    @Autowired
    private ConversationUtilService conversationUtilService;

    @Autowired(required = false)
    private WeaviateService weaviateService;

    private Course course;

    private TextExercise textExercise;

    private Competency competency;

    private Course unenrolledCourse;

    private TextExercise unenrolledTextExercise;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 0, 1);
        userUtilService.addInstructor(TEST_PREFIX + "instructorother1");
        course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        textExercise = textExerciseRepository.findByCourseIdWithCategories(course.getId()).getFirst();
        competency = competencyUtilService.createCompetency(course);
        unenrolledCourse = textExerciseUtilService.addCourseWithOneReleasedTextExercise();
        unenrolledTextExercise = textExerciseRepository.findByCourseIdWithCategories(unenrolledCourse.getId()).getFirst();
    }

    private static ExerciseSettingsDTO channelNamed(String channelName) {
        return ExerciseSettingsDTO.NONE.withChannelName(channelName);
    }

    private static ExerciseSettingsDTO settingsWith(PlagiarismDetectionConfig config, @Nullable String channelName) {
        return new ExerciseSettingsDTO(null, PlagiarismDetectionConfigDTO.of(config), channelName);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void responseDtosMustNotHoldLiveLazyCategoriesCollection() {
        // Load through a query that does NOT fetch the LAZY categories @ElementCollection: the repository transaction
        // is closed when the factory runs, exactly like in a REST call (OSIV is off). Pre-fix, the record stored the
        // live Hibernate collection and the dev-profile LoggingAspect's toString() threw LazyInitializationException.
        TextExercise detached = textExerciseRepository.findById(textExercise.getId()).orElseThrow();

        TextExerciseResponseDTO responseDTO = TextExerciseResponseDTO.of(detached);
        assertThatNoException().as("toString on a DTO built from an exercise without fetched categories").isThrownBy(responseDTO::toString);
        assertThat(responseDTO.categories()).as("uninitialized categories map to null instead of a live collection").isNull();

        TextExerciseListItemDTO listItemDTO = TextExerciseListItemDTO.forSearch(ExerciseDataDTO.of(detached, null));
        assertThatNoException().as("toString on a list-item DTO built from an exercise without fetched categories").isThrownBy(listItemDTO::toString);
        assertThat(listItemDTO.categories()).as("uninitialized categories map to null instead of a live collection").isNull();

        // The initialized path still carries the categories (setup loads via findByCourseIdWithCategories).
        assertThat(TextExerciseResponseDTO.of(textExercise).categories()).isEqualTo(textExercise.getCategories());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submitEnglishTextExercise() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("This Submission is written in English", Language.ENGLISH, false);
        request.postWithResponseBody("/api/exercise/exercises/" + textExercise.getId() + "/participations", null, StudentParticipationDTO.class);
        TextSubmissionRequestDTO submissionRequest = new TextSubmissionRequestDTO(textSubmission.getId(), textSubmission.getText(), textSubmission.getLanguage(),
                textSubmission.isSubmitted());
        TextSubmissionResponseDTO submissionResponse = request.postWithResponseBody("/api/text/exercises/" + textExercise.getId() + "/text-submissions", submissionRequest,
                TextSubmissionResponseDTO.class);

        Optional<TextSubmission> result = textSubmissionRepository.findById(submissionResponse.id());
        assertThat(result).isPresent();
        result.ifPresent(submission -> assertThat(submission.getLanguage()).isEqualTo(Language.ENGLISH));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteTextExerciseWithSubmissionWithTextBlocks() throws Exception {
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("Lorem Ipsum Foo Bar", Language.ENGLISH, true);
        textSubmission = textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, TEST_PREFIX + "student1");
        int submissionCount = 5;
        int submissionSize = 4;
        var textBlocks = TextExerciseFactory.generateTextBlocks(submissionCount * submissionSize);
        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(textBlocks, textSubmission);

        request.delete("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(textExercise.getId());
        assertThat(textExerciseRepository.findById(textExercise.getId())).as("text exercise was deleted").isEmpty();
        assertExerciseNotInWeaviate(weaviateService, textExercise.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTextExerciseWithChannel() throws Exception {
        Course course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        ZonedDateTime now = ZonedDateTime.now();
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, now, now, now);
        Channel exerciseChannel = conversationUtilService.addChannelToExercise(textExercise);

        request.delete("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(textExercise.getId());

        Optional<Channel> exerciseChannelAfterDelete = channelRepository.findById(exerciseChannel.getId());
        assertThat(exerciseChannelAfterDelete).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testDeleteTextExerciseWithCompetency() throws Exception {
        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, textExercise, 1)));
        textExerciseRepository.save(textExercise);

        request.delete("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(textExercise.getId());

        verify(competencyProgressApi).updateProgressByCompetencyAsync(eq(competency));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteExamTextExercise() throws Exception {
        TextExercise textExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);

        request.delete("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.ACCEPTED);
        asyncDeletionTestUtilService.awaitExerciseDeletion(textExercise.getId());
        assertThat(textExerciseRepository.findById(textExercise.getId())).isNotPresent();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteTextExercise_notFound() throws Exception {
        TextExercise textExercise = new TextExercise();
        textExercise.setId(114213211L);

        request.delete("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deleteTextExercise_isNotAtLeastInstructorInCourse_forbidden() throws Exception {
        request.delete("/api/text/text-exercises/" + unenrolledTextExercise.getId(), HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "exercise-new-text-exercise", "" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise(String channelName) throws Exception {
        courseUtilService.enableMessagingForCourse(course);

        String title = "New Text Exercise";
        DifficultyLevel difficulty = DifficultyLevel.HARD;

        textExercise.setId(null);
        textExercise.setTitle(title);
        textExercise.setDifficulty(difficulty);
        TextExerciseResponseDTO newTextExercise = request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, channelNamed(channelName)),
                TextExerciseResponseDTO.class, HttpStatus.CREATED);

        Channel channel = channelRepository.findChannelByExerciseId(newTextExercise.id());

        assertThat(newTextExercise.title()).as("text exercise title was correctly set").isEqualTo(title);
        assertThat(newTextExercise.difficulty()).as("text exercise difficulty was correctly set").isEqualTo(difficulty);
        assertThat(newTextExercise.assessmentType()).as("assessment type defaults to MANUAL on create (the create DTO does not carry it)").isEqualTo(AssessmentType.MANUAL);
        assertThat(newTextExercise.courseId()).as("course was set for normal exercise").isNotNull();
        assertThat(newTextExercise.exerciseGroupId()).as("exerciseGroup was not set for normal exercise").isNull();
        assertThat(newTextExercise.courseId()).as("courseId was set correctly").isEqualTo(course.getId());
        assertThat(channel).as("channel was created").isNotNull();
        assertThat(channel.getName()).as("channel name was set correctly").isEqualTo("exercise-new-text-exercise");
        assertExerciseExistsInWeaviate(weaviateService, textExerciseRepository.findById(newTextExercise.id()).orElseThrow());
        exerciseUtilService.assertHasPermanentConfigurations(newTextExercise.id());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTeamTextExercise() throws Exception {
        courseUtilService.enableMessagingForCourse(course);
        textExercise.setId(null);
        textExercise.setTitle("New Team Text Exercise");
        textExercise.setMode(ExerciseMode.TEAM);
        TeamAssignmentConfig teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(2);
        teamAssignmentConfig.setMaxTeamSize(5);
        var settings = new ExerciseSettingsDTO(TeamAssignmentConfigDTO.of(teamAssignmentConfig), null, "exercise-new-team-text");

        TextExerciseResponseDTO response = request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, settings), TextExerciseResponseDTO.class,
                HttpStatus.CREATED);

        assertThat(response.mode()).as("team mode was persisted on the response").isEqualTo(ExerciseMode.TEAM);
        assertThat(response.teamMode()).as("teamMode is exposed so the client activates the team UI for a team exercise").isTrue();
        assertThat(response.teamAssignmentConfig()).as("team assignment config is present on the response").isNotNull();
        assertThat(response.teamAssignmentConfig().minTeamSize()).as("min team size was persisted").isEqualTo(2);
        assertThat(response.teamAssignmentConfig().maxTeamSize()).as("max team size was persisted").isEqualTo(5);

        TextExercise reloaded = textExerciseRepository.findById(response.id()).orElseThrow();
        assertThat(reloaded.getMode()).as("team mode was persisted on the entity").isEqualTo(ExerciseMode.TEAM);
        TeamAssignmentConfig storedConfig = exerciseUtilService.teamAssignmentConfigOf(response.id());
        assertThat(storedConfig.getMinTeamSize()).as("min team size was stored").isEqualTo(2);
        assertThat(storedConfig.getMaxTeamSize()).as("max team size was stored").isEqualTo(5);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_setExerciseTitleNull_badRequest() throws Exception {
        TextExercise textExercise = new TextExercise();

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_setAssessmentDueDateWithoutExerciseDueDate_badRequest() throws Exception {
        textExercise.setId(null);
        textExercise.setDueDate(null);

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_isNotAtLeastInstructorInCourse_forbidden() throws Exception {
        unenrolledTextExercise.setId(null);
        unenrolledTextExercise.setCourse(unenrolledCourse);

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(unenrolledTextExercise), TextExerciseResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExerciseForExam() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);

        String title = "New Exam Text Exercise";
        DifficultyLevel difficulty = DifficultyLevel.HARD;
        textExercise.setTitle(title);
        textExercise.setDifficulty(difficulty);
        TextExerciseResponseDTO newTextExercise = request.postWithResponseBody("/api/text/text-exercises",
                UpdateTextExerciseDTO.of(textExercise, channelNamed("new-exam-text-exercise")), TextExerciseResponseDTO.class, HttpStatus.CREATED);
        Channel channel = channelRepository.findChannelByExerciseId(newTextExercise.id());
        assertThat(channel).isNull(); // there should not be any channel for exam exercise

        assertThat(newTextExercise.title()).as("text exercise title was correctly set").isEqualTo(title);
        assertThat(newTextExercise.difficulty()).as("text exercise difficulty was correctly set").isEqualTo(difficulty);
        assertThat(newTextExercise.courseId()).as("course was not set for exam exercise").isNull();
        assertThat(newTextExercise.exerciseGroupId()).as("exerciseGroup was set for exam exercise").isNotNull();
        assertThat(newTextExercise.exerciseGroupId()).as("exerciseGroupId was set correctly").isEqualTo(exerciseGroup.getId());
        assertThat(newTextExercise.exerciseGroup()).as("nested exerciseGroup is exposed so the student/exam editor detects exam mode").isNotNull();
        assertThat(newTextExercise.exerciseGroup().id()).as("nested exerciseGroup id matches").isEqualTo(exerciseGroup.getId());
        assertThat(newTextExercise.exerciseGroup().exam()).as("nested exam reference is exposed for the publish-results-date check").isNotNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExerciseForExam_datesSet() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        ZonedDateTime someMoment = ZonedDateTime.of(2000, 6, 15, 0, 0, 0, 0, ZoneId.of("Z"));
        String title = "New Exam Text Exercise";
        DifficultyLevel difficulty = DifficultyLevel.HARD;
        textExercise.setTitle(title);
        textExercise.setDifficulty(difficulty);
        textExercise.setDueDate(someMoment);
        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
        assertThat(exerciseGroup.getExercises()).doesNotContain(textExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_invalidPlagiarismDetectionConfig_badRequest() throws Exception {
        courseUtilService.enableMessagingForCourse(course);
        textExercise.setId(null);
        textExercise.setTitle("Text exercise with invalid config");

        var config = new PlagiarismDetectionConfig();
        config.setSimilarityThreshold(-1); // invalid: below 0
        config.setMinimumScore(50);
        config.setMinimumSize(50);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(7);

        // The create DTO now carries the plagiarism config, so the invalid value reaches server-side validation.
        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, settingsWith(config, "test-text-channel")), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_validPlagiarismDetectionConfig_persistsSubmittedValues() throws Exception {
        courseUtilService.enableMessagingForCourse(course);
        textExercise.setId(null);
        textExercise.setTitle("Text exercise with custom config");

        var config = new PlagiarismDetectionConfig();
        config.setContinuousPlagiarismControlEnabled(true);
        config.setContinuousPlagiarismControlPostDueDateChecksEnabled(true);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(14);
        config.setSimilarityThreshold(42);
        config.setMinimumScore(7);
        config.setMinimumSize(13);

        TextExerciseResponseDTO created = request.postWithResponseBody("/api/text/text-exercises",
                UpdateTextExerciseDTO.of(textExercise, settingsWith(config, "test-text-channel-custom")), TextExerciseResponseDTO.class, HttpStatus.CREATED);

        PlagiarismDetectionConfig persistedConfig = exerciseUtilService.plagiarismDetectionConfigOf(created.id());
        // The persisted values must be the submitted ones, not the server defaults.
        assertThat(persistedConfig).isNotNull();
        assertThat(persistedConfig.getSimilarityThreshold()).isEqualTo(42);
        assertThat(persistedConfig.getMinimumScore()).isEqualTo(7);
        assertThat(persistedConfig.getMinimumSize()).isEqualTo(13);
        assertThat(persistedConfig.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(14);
        assertThat(persistedConfig.isContinuousPlagiarismControlEnabled()).isTrue();
        assertThat(persistedConfig.isContinuousPlagiarismControlPostDueDateChecksEnabled()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_invalidPlagiarismDetectionConfig_badRequest() throws Exception {
        Course course = textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise("Text", TEST_PREFIX);
        TextExercise textExercise = textExerciseRepository.findByCourseIdWithCategories(course.getId()).getFirst();

        var config = new PlagiarismDetectionConfig();
        config.setContinuousPlagiarismControlEnabled(true);
        config.setContinuousPlagiarismControlPostDueDateChecksEnabled(false);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(9);
        config.setSimilarityThreshold(50);
        config.setMinimumScore(4);
        config.setMinimumSize(12);
        textExercise = textExerciseRepository.save(textExercise);
        exerciseUtilService.savePlagiarismDetectionConfig(textExercise, config);
        Long configId = exerciseUtilService.plagiarismDetectionConfigOf(textExercise.getId()).getId();
        assertThat(configId).isNotNull();

        // The update DTO now carries the plagiarism config, so the invalid value reaches server-side validation.
        config.setSimilarityThreshold(101); // invalid: above 100
        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, settingsWith(config, null)), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);

        PlagiarismDetectionConfig reloadedConfig = exerciseUtilService.plagiarismDetectionConfigOf(textExercise.getId());
        assertThat(reloadedConfig).isNotNull();
        assertThat(reloadedConfig.getId()).isEqualTo(configId);
        assertThat(reloadedConfig.isContinuousPlagiarismControlEnabled()).isTrue();
        assertThat(reloadedConfig.isContinuousPlagiarismControlPostDueDateChecksEnabled()).isFalse();
        assertThat(reloadedConfig.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(9);
        assertThat(reloadedConfig.getSimilarityThreshold()).isEqualTo(50);
        assertThat(reloadedConfig.getMinimumScore()).isEqualTo(4);
        assertThat(reloadedConfig.getMinimumSize()).isEqualTo(12);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluateAndUpdateTextExercise_invalidPlagiarismDetectionConfig_badRequestAndPreservesExistingConfig() throws Exception {
        // Use an authorized exercise; otherwise the request fails with 403 before plagiarism config validation.

        var config = new PlagiarismDetectionConfig();
        config.setContinuousPlagiarismControlEnabled(true);
        config.setContinuousPlagiarismControlPostDueDateChecksEnabled(false);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(11);
        config.setSimilarityThreshold(45);
        config.setMinimumScore(6);
        config.setMinimumSize(14);
        textExercise = textExerciseRepository.save(textExercise);
        exerciseUtilService.savePlagiarismDetectionConfig(textExercise, config);
        Long configId = exerciseUtilService.plagiarismDetectionConfigOf(textExercise.getId()).getId();
        assertThat(configId).isNotNull();

        config.setSimilarityThreshold(101); // invalid: above 100
        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate?deleteFeedback=false",
                UpdateTextExerciseDTO.of(textExercise, settingsWith(config, null)), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        PlagiarismDetectionConfig reloadedConfig = exerciseUtilService.plagiarismDetectionConfigOf(textExercise.getId());
        assertThat(reloadedConfig).isNotNull();
        assertThat(reloadedConfig.getId()).isEqualTo(configId);
        assertThat(reloadedConfig.isContinuousPlagiarismControlEnabled()).isTrue();
        assertThat(reloadedConfig.isContinuousPlagiarismControlPostDueDateChecksEnabled()).isFalse();
        assertThat(reloadedConfig.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(11);
        assertThat(reloadedConfig.getSimilarityThreshold()).isEqualTo(45);
        assertThat(reloadedConfig.getMinimumScore()).isEqualTo(6);
        assertThat(reloadedConfig.getMinimumSize()).isEqualTo(14);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_validPlagiarismDetectionConfig_updatesExistingConfigInPlace() throws Exception {
        courseUtilService.enableMessagingForCourse(course);
        textExercise.setId(null);
        textExercise.setTitle("Text exercise cfg update");
        var initialConfig = new PlagiarismDetectionConfig();
        initialConfig.setSimilarityThreshold(30);
        initialConfig.setMinimumScore(5);
        initialConfig.setMinimumSize(10);
        initialConfig.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(10);
        TextExerciseResponseDTO created = request.postWithResponseBody("/api/text/text-exercises",
                UpdateTextExerciseDTO.of(textExercise, settingsWith(initialConfig, "test-text-cfg-update")), TextExerciseResponseDTO.class, HttpStatus.CREATED);

        TextExercise stored = textExerciseRepository.findWithCompetenciesCategoriesAndGradingCriteriaByIdElseThrow(created.id());
        PlagiarismDetectionConfig storedConfig = exerciseUtilService.plagiarismDetectionConfigOf(created.id());
        Long configId = storedConfig.getId();
        assertThat(configId).isNotNull();

        storedConfig.setSimilarityThreshold(77);
        storedConfig.setMinimumScore(8);
        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(stored, settingsWith(storedConfig, null)), TextExerciseResponseDTO.class, HttpStatus.OK);

        PlagiarismDetectionConfig reloadedConfig = exerciseUtilService.plagiarismDetectionConfigOf(created.id());
        // Same config row is mutated in place (no duplicate row), and the new values are persisted.
        assertThat(reloadedConfig.getId()).isEqualTo(configId);
        assertThat(reloadedConfig.getSimilarityThreshold()).isEqualTo(77);
        assertThat(reloadedConfig.getMinimumScore()).isEqualTo(8);
        assertThat(reloadedConfig.getMinimumSize()).isEqualTo(10);
        assertThat(reloadedConfig.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(10);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_omittedPlagiarismDetectionConfig_preservesExisting() throws Exception {
        courseUtilService.enableMessagingForCourse(course);
        textExercise.setId(null);
        textExercise.setTitle("Text exercise cfg preserve");
        var initialConfig = new PlagiarismDetectionConfig();
        initialConfig.setSimilarityThreshold(33);
        initialConfig.setMinimumScore(4);
        initialConfig.setMinimumSize(9);
        initialConfig.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(12);
        TextExerciseResponseDTO created = request.postWithResponseBody("/api/text/text-exercises",
                UpdateTextExerciseDTO.of(textExercise, settingsWith(initialConfig, "test-text-cfg-preserve")), TextExerciseResponseDTO.class, HttpStatus.CREATED);

        TextExercise stored = textExerciseRepository.findWithCompetenciesCategoriesAndGradingCriteriaByIdElseThrow(created.id());
        Long configId = exerciseUtilService.plagiarismDetectionConfigOf(created.id()).getId();

        // Simulate a caller that does not send the field: without settings the DTO carries a null plagiarism config.
        UpdateTextExerciseDTO withoutConfig = UpdateTextExerciseDTO.of(stored);
        assertThat(withoutConfig.plagiarismDetectionConfig()).isNull();
        request.putWithResponseBody("/api/text/text-exercises", withoutConfig, TextExerciseResponseDTO.class, HttpStatus.OK);

        PlagiarismDetectionConfig reloadedConfig = exerciseUtilService.plagiarismDetectionConfigOf(created.id());
        // The existing config is preserved unchanged when the DTO omits it.
        assertThat(reloadedConfig).isNotNull();
        assertThat(reloadedConfig.getId()).isEqualTo(configId);
        assertThat(reloadedConfig.getSimilarityThreshold()).isEqualTo(33);
        assertThat(reloadedConfig.getMinimumScore()).isEqualTo(4);
        assertThat(reloadedConfig.getMinimumSize()).isEqualTo(9);
        assertThat(reloadedConfig.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(12);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_missingDefaultSettingsRows_areAddedByTheUpdate() throws Exception {
        courseUtilService.enableMessagingForCourse(course);
        textExercise.setId(null);
        textExercise.setTitle("Text exercise repair");
        TextExerciseResponseDTO created = request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, channelNamed("test-text-repair")),
                TextExerciseResponseDTO.class, HttpStatus.CREATED);

        // an incomplete creation left the exercise without its settings rows
        teamAssignmentConfigRepository.deleteById(teamAssignmentConfigRepository.findByExerciseId(created.id()).orElseThrow().getId());
        plagiarismDetectionConfigRepository.deleteById(plagiarismDetectionConfigRepository.findByExerciseId(created.id()).orElseThrow().getId());
        assertThat(teamAssignmentConfigRepository.existsByExerciseId(created.id())).isFalse();
        assertThat(plagiarismDetectionConfigRepository.existsByExerciseId(created.id())).isFalse();

        TextExercise stored = textExerciseRepository.findWithCompetenciesCategoriesAndGradingCriteriaByIdElseThrow(created.id());
        stored.setTitle("Text exercise repaired");
        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(stored), TextExerciseResponseDTO.class, HttpStatus.OK);

        assertThat(teamAssignmentConfigRepository.existsByExerciseId(created.id())).as("team settings row").isTrue();
        assertThat(plagiarismDetectionConfigRepository.existsByExerciseId(created.id())).as("plagiarism settings row").isTrue();
    }

    /** Submitted settings update the permanent default row instead of replacing it. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_defaultPlagiarismDetectionConfig_preservesIdentity() throws Exception {
        long configId = exerciseUtilService.plagiarismDetectionConfigOf(textExercise.getId()).getId();
        var submittedSettings = settingsWith(submittedPlagiarismDetectionConfig(), null);

        TextExerciseResponseDTO updated = request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, submittedSettings),
                TextExerciseResponseDTO.class, HttpStatus.OK);

        assertSubmittedPlagiarismDetectionConfig(updated.id(), configId);
    }

    /** Re-evaluate also updates the existing default configuration in place. */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluateTextExercise_defaultPlagiarismDetectionConfig_preservesIdentity() throws Exception {
        long configId = exerciseUtilService.plagiarismDetectionConfigOf(textExercise.getId()).getId();
        var submittedSettings = settingsWith(submittedPlagiarismDetectionConfig(), null);

        TextExerciseResponseDTO updated = request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate?deleteFeedback=false",
                UpdateTextExerciseDTO.of(textExercise, submittedSettings), TextExerciseResponseDTO.class, HttpStatus.OK);

        assertSubmittedPlagiarismDetectionConfig(updated.id(), configId);
    }

    /** Valid settings applied to the exercise's permanent default configuration. */
    private PlagiarismDetectionConfig submittedPlagiarismDetectionConfig() {
        var config = new PlagiarismDetectionConfig();
        config.setContinuousPlagiarismControlEnabled(true);
        config.setContinuousPlagiarismControlPostDueDateChecksEnabled(true);
        config.setContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(13);
        config.setSimilarityThreshold(55);
        config.setMinimumScore(8);
        config.setMinimumSize(16);
        return config;
    }

    /** Asserts that the exercise now owns a persisted config carrying exactly the submitted values. */
    private void assertSubmittedPlagiarismDetectionConfig(long exerciseId, long configId) {
        PlagiarismDetectionConfig createdConfig = exerciseUtilService.plagiarismDetectionConfigOf(exerciseId);
        assertThat(createdConfig).as("the permanent config must remain").isNotNull();
        assertThat(createdConfig.getId()).isEqualTo(configId);
        assertThat(createdConfig.isContinuousPlagiarismControlEnabled()).isTrue();
        assertThat(createdConfig.isContinuousPlagiarismControlPostDueDateChecksEnabled()).isTrue();
        assertThat(createdConfig.getContinuousPlagiarismControlPlagiarismCaseStudentResponsePeriod()).isEqualTo(13);
        assertThat(createdConfig.getSimilarityThreshold()).isEqualTo(55);
        assertThat(createdConfig.getMinimumScore()).isEqualTo(8);
        assertThat(createdConfig.getMinimumSize()).isEqualTo(16);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ArgumentsSource(InvalidExamExerciseDatesArgumentProvider.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExerciseForExam_invalidExercise_dates(InvalidExamExerciseDateConfiguration invalidDates) throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(invalidDates.applyTo(textExercise)), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_setCourseAndExerciseGroup_badRequest() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        textExercise.setCourse(exerciseGroup.getExam().getCourse());
        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_setNeitherCourseAndExerciseGroup_badRequest() throws Exception {
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(null);

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_InvalidMaxScore() throws Exception {
        textExercise.setMaxPoints(0.0);
        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_withUnicodeLettersInTitle_succeeds() throws Exception {
        // Regression test for "Lärche": editing an exercise to a title containing umlauts / other Unicode letters must
        // succeed. The shared title validation (Exercise#validateTitle, also used by the programming edit path that the
        // bug was reported on) previously rejected such titles with an ASCII-only pattern.
        textExercise.setTitle("Lärche Übung");
        TextExerciseResponseDTO updated = request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.OK);
        assertThat(updated.title()).isEqualTo("Lärche Übung");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_IncludedAsBonusInvalidBonusPoints() throws Exception {
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(1.0);
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_AS_BONUS);
        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_NotIncludedInvalidBonusPoints() throws Exception {
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(1.0);
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.NOT_INCLUDED);
        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercisePreservesGradingOrderAcrossReorderAndReload() throws Exception {
        var mapper = request.getObjectMapper();
        ObjectNode body = (ObjectNode) mapper.valueToTree(UpdateTextExerciseDTO.of(textExercise));
        var zuluInstruction = new GradingInstructionDTO(null, 1, "Good", "Zulu instruction", "Zulu feedback", 0);
        var alphaInstruction = new GradingInstructionDTO(null, 2, "Good", "Alpha instruction", "Alpha feedback", 0);
        body.set("gradingCriteria", mapper.valueToTree(List.of(new GradingCriterionDTO(null, "Zulu category", List.of(zuluInstruction, alphaInstruction)),
                new GradingCriterionDTO(null, "Alpha category", List.of()), new GradingCriterionDTO(null, "Middle category", List.of()))));

        request.putWithResponseBody("/api/text/text-exercises", body, ObjectNode.class, HttpStatus.OK);
        ObjectNode saved = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, ObjectNode.class);
        var savedCriteria = saved.path("gradingCriteria");
        assertThat(savedCriteria.get(0).path("title").asString()).isEqualTo("Zulu category");
        assertThat(savedCriteria.get(1).path("title").asString()).isEqualTo("Alpha category");
        assertThat(savedCriteria.get(2).path("title").asString()).isEqualTo("Middle category");
        var zuluCriterion = (ObjectNode) savedCriteria.get(0);
        var instructions = zuluCriterion.path("structuredGradingInstructions");
        assertThat(instructions.get(0).path("instructionDescription").asString()).isEqualTo("Zulu instruction");
        assertThat(instructions.get(1).path("instructionDescription").asString()).isEqualTo("Alpha instruction");
        long referencedInstructionId = instructions.get(0).path("id").asLong();
        long firstCriterionId = zuluCriterion.path("id").asLong();
        long lastCriterionId = savedCriteria.get(2).path("id").asLong();

        var persistedCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(textExercise.getId());
        GradingInstruction referencedInstruction = GradingCriterionUtil.findAnyInstructionWhere(persistedCriteria, instruction -> instruction.getId() == referencedInstructionId)
                .orElseThrow();
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("Answer", Language.ENGLISH, true));
        Result result = participationUtilService.addResultToSubmission(participation, submission);
        Feedback feedback = new Feedback();
        feedback.setGradingInstruction(referencedInstruction);
        feedback.setCredits(1.0);
        participationUtilService.addFeedbackToResult(feedback, result);

        zuluCriterion.set("structuredGradingInstructions", mapper.createArrayNode().add(instructions.get(1)).add(instructions.get(0)));
        body.set("gradingCriteria", mapper.createArrayNode().add(savedCriteria.get(2)).add(savedCriteria.get(1)).add(zuluCriterion));
        request.putWithResponseBody("/api/text/text-exercises", body, ObjectNode.class, HttpStatus.OK);

        ObjectNode reloaded = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, ObjectNode.class);
        var reordered = reloaded.path("gradingCriteria");
        assertThat(reordered.get(0).path("id").asLong()).isEqualTo(lastCriterionId);
        assertThat(reordered.get(0).path("title").asString()).isEqualTo("Middle category");
        assertThat(reordered.get(1).path("title").asString()).isEqualTo("Alpha category");
        assertThat(reordered.get(2).path("id").asLong()).isEqualTo(firstCriterionId);
        assertThat(reordered.get(2).path("structuredGradingInstructions").get(0).path("instructionDescription").asString()).isEqualTo("Alpha instruction");
        assertThat(reordered.get(2).path("structuredGradingInstructions").get(1).path("id").asLong()).isEqualTo(referencedInstructionId);
        var reloadedFeedback = resultRepository.findResultWithFeedbacksById(result.getId()).orElseThrow().getFeedbacks();
        assertThat(reloadedFeedback).singleElement().satisfies(retained -> {
            assertThat(retained.getId()).isEqualTo(feedback.getId());
            assertThat(retained.getGradingInstruction().getId()).isEqualTo(referencedInstructionId);
        });
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExerciseRetainsDuplicateValuedNewRubricRows() throws Exception {
        var mapper = request.getObjectMapper();
        ObjectNode body = (ObjectNode) mapper.valueToTree(UpdateTextExerciseDTO.of(textExercise));
        var instruction = new GradingInstructionDTO(null, 1, "Good", "Same instruction", "Same feedback", 0);
        var criterion = new GradingCriterionDTO(null, "Same category", List.of(instruction, instruction));
        body.set("gradingCriteria", mapper.valueToTree(List.of(criterion, criterion)));

        request.putWithResponseBody("/api/text/text-exercises", body, ObjectNode.class, HttpStatus.OK);
        ObjectNode reloaded = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, ObjectNode.class);
        var criteria = reloaded.path("gradingCriteria");
        assertThat(criteria).hasSize(2);
        assertThat(criteria.get(0).path("id").asLong()).isNotEqualTo(criteria.get(1).path("id").asLong());
        for (var row : criteria) {
            var instructions = row.path("structuredGradingInstructions");
            assertThat(instructions).hasSize(2);
            assertThat(instructions.get(0).path("id").asLong()).isNotEqualTo(instructions.get(1).path("id").asLong());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_WithStructuredGradingInstructions() throws Exception {
        GradingCriterion criterion = new GradingCriterion();
        criterion.setTitle("Test");

        GradingInstruction gradingInstruction = new GradingInstruction();
        gradingInstruction.setCredits(2);
        gradingInstruction.setGradingScale("Good");
        gradingInstruction.setInstructionDescription("Use this Feedback to test functionality");
        gradingInstruction.setFeedback("This is a test!");
        gradingInstruction.setUsageCount(5);

        criterion.addStructuredGradingInstruction(gradingInstruction);
        textExercise.setGradingCriteria(Set.of(criterion));
        TextExerciseResponseDTO actualExerciseDto = request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.OK);

        // The response DTO carries only GradingCriterionDTOs (no exercise back-reference / criterion-instruction linkage),
        // so reload the persisted grading criteria (with eager structured instructions) to assert the wiring.
        Set<GradingCriterion> persistedCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(actualExerciseDto.id());

        assertThat(persistedCriteria).hasSize(1);
        GradingCriterion testCriterion = persistedCriteria.iterator().next();
        assertThat(testCriterion.getTitle()).isEqualTo("Test");
        assertThat(testCriterion.getStructuredGradingInstructions()).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "gradingCriterion", "feedbacks")
                .containsExactly(gradingInstruction);
        assertThat(testCriterion.getExercise().getId()).isEqualTo(actualExerciseDto.id());
        assertThat(testCriterion.getStructuredGradingInstructions()).allMatch(instruction -> instruction.getGradingCriterion().getId().equals(testCriterion.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise() throws Exception {
        textExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsElseThrow(textExercise.getId());

        // update certain attributes of text exercise
        String title = "Updated Text Exercise";
        DifficultyLevel difficulty = DifficultyLevel.HARD;
        textExercise.setTitle(title);
        textExercise.setDifficulty(difficulty);

        // update problem statement
        textExercise.setProblemStatement("New problem statement");

        // add example submission to exercise
        participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission("Lorem Ipsum Foo Bar", textExercise));
        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, textExercise, 1)));

        TextExerciseResponseDTO updatedTextExercise = request.putWithResponseBody("/api/text/text-exercises",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);

        assertThat(updatedTextExercise.title()).as("text exercise title was correctly updated").isEqualTo(title);
        assertThat(updatedTextExercise.difficulty()).as("text exercise difficulty was correctly updated").isEqualTo(difficulty);
        assertThat(updatedTextExercise.courseId()).as("course was set for normal exercise").isNotNull();
        assertThat(updatedTextExercise.exerciseGroupId()).as("exerciseGroup was not set for normal exercise").isNull();
        assertThat(updatedTextExercise.courseId()).as("courseId was not updated").isEqualTo(course.getId());
        verify(examLiveEventsService, never()).createAndSendProblemStatementUpdateEvent(any(), any(), any());
        verify(groupNotificationScheduleService, timeout(2000).times(1)).checkAndCreateAppropriateNotificationsWhenUpdatingExercise(any(), any(), any(), any());
        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedExerciseAsync(argThat(original -> original.weights().isEmpty()), any());
        assertExerciseExistsInWeaviate(weaviateService, textExerciseRepository.findById(updatedTextExercise.id()).orElseThrow());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_withNotificationText_deliversTheTextToStudents() throws Exception {
        textExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsElseThrow(textExercise.getId());

        // Without a notification text, an update does not notify students at all.
        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);
        performGetExerciseUpdatedNotificationsAsStudent().andExpect(jsonPath(EXERCISE_UPDATED_NOTIFICATIONS).doesNotExist());

        var params = new LinkedMultiValueMap<String, String>();
        params.add("notificationText", "  Task 2 now asks for 300 words instead of 200  ");
        request.putWithResponseBodyAndParams("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK, params);

        // The student receives the editor's text, trimmed, next to the exercise it is about. The flat parameters carry it
        // too, because that is what the released iOS app reads.
        performGetExerciseUpdatedNotificationsAsStudent().andExpect(jsonPath(EXERCISE_UPDATED_NOTIFICATIONS, hasSize(1)))
                .andExpect(jsonPath(EXERCISE_UPDATED_NOTIFICATIONS + ".payload.notificationText", contains("Task 2 now asks for 300 words instead of 200")))
                .andExpect(jsonPath(EXERCISE_UPDATED_NOTIFICATIONS + ".parameters.notificationText", contains("Task 2 now asks for 300 words instead of 200")))
                .andExpect(jsonPath(EXERCISE_UPDATED_NOTIFICATIONS + ".payload.exerciseTitle", contains(textExercise.getTitle())));
    }

    private ResultActions performGetExerciseUpdatedNotificationsAsStudent() throws Exception {
        var result = request
                .performMvcRequest(MockMvcRequestBuilders.get("/api/notification/courses/" + course.getId() + "?page=0&size=20").with(user(TEST_PREFIX + "student1").roles("USER")))
                .andExpect(status().isOk());
        request.restoreSecurityContext();
        return result;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExerciseDueDate() throws Exception {
        final ZonedDateTime individualDueDate = ZonedDateTime.now().plusHours(20);

        {
            final TextSubmission submission1 = ParticipationFactory.generateTextSubmission("Lorem Ipsum Foo Bar", Language.ENGLISH, true);
            textExerciseUtilService.saveTextSubmission(textExercise, submission1, TEST_PREFIX + "student1");
            final TextSubmission submission2 = ParticipationFactory.generateTextSubmission("Lorem Ipsum Foo Bar", Language.ENGLISH, true);
            textExerciseUtilService.saveTextSubmission(textExercise, submission2, TEST_PREFIX + "student2");

            final var participations = new ArrayList<>(studentParticipationRepository.findByExerciseId(textExercise.getId()));
            assertThat(participations).hasSize(2);
            participations.getFirst().setIndividualDueDate(ZonedDateTime.now().plusHours(2));
            participations.get(1).setIndividualDueDate(individualDueDate);
            studentParticipationRepository.saveAll(participations);
        }

        textExercise.setDueDate(ZonedDateTime.now().plusHours(12));
        request.put("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), HttpStatus.OK);

        {
            final var participations = studentParticipationRepository.findByExerciseId(textExercise.getId());
            final var withNoIndividualDueDate = participations.stream().filter(participation -> participation.getIndividualDueDate() == null).toList();
            assertThat(withNoIndividualDueDate).hasSize(1);

            final var withIndividualDueDate = participations.stream().filter(participation -> participation.getIndividualDueDate() != null).toList();
            assertThat(withIndividualDueDate).hasSize(1);
            assertThat(withIndividualDueDate.getFirst().getIndividualDueDate()).isCloseTo(individualDueDate, HalfSecond());
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_setExerciseIdNull_created() throws Exception {
        textExercise.setId(null);
        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, channelNamed("test" + UUID.randomUUID().toString().substring(0, 8))),
                TextExerciseResponseDTO.class, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_setExerciseIdNullWithMalformedCompetencyLink_badRequest() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        UpdateTextExerciseDTO malformedCreateDto = new UpdateTextExerciseDTO(null, "text-create-" + suffix, "channel-" + suffix, "short-" + suffix,
                textExercise.getProblemStatement(), textExercise.getCategories(), textExercise.getDifficulty(), textExercise.getMaxPoints(), textExercise.getBonusPoints(),
                textExercise.getIncludedInOverallScore(), textExercise.getAllowComplaintsForAutomaticAssessments(), textExercise.getPresentationScoreEnabled(),
                textExercise.getSecondCorrectionEnabled(), textExercise.getGradingInstructions(), textExercise.getReleaseDate(), textExercise.getStartDate(),
                textExercise.getDueDate(), textExercise.getAssessmentDueDate(), textExercise.getExampleSolutionPublicationDate(), textExercise.getExampleSolution(), course.getId(),
                null, null, null, null, Set.of(new CompetencyLinkDTO(null, 1.0)), null);

        request.putWithResponseBody("/api/text/text-exercises", malformedCreateDto, TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_withMalformedCompetencyLink_badRequest() throws Exception {
        UpdateTextExerciseDTO malformedUpdateDto = new UpdateTextExerciseDTO(textExercise.getId(), textExercise.getTitle(), null, textExercise.getShortName(),
                textExercise.getProblemStatement(), textExercise.getCategories(), textExercise.getDifficulty(), textExercise.getMaxPoints(), textExercise.getBonusPoints(),
                textExercise.getIncludedInOverallScore(), textExercise.getAllowComplaintsForAutomaticAssessments(), textExercise.getPresentationScoreEnabled(),
                textExercise.getSecondCorrectionEnabled(), textExercise.getGradingInstructions(), textExercise.getReleaseDate(), textExercise.getStartDate(),
                textExercise.getDueDate(), textExercise.getAssessmentDueDate(), textExercise.getExampleSolutionPublicationDate(), textExercise.getExampleSolution(), course.getId(),
                null, null, null, null, Set.of(new CompetencyLinkDTO(null, 1.0)), null);

        request.putWithResponseBody("/api/text/text-exercises", malformedUpdateDto, TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_withCompetencyFromDifferentCourse_badRequest() throws Exception {
        Course otherCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Competency foreignCompetency = competencyUtilService.createCompetency(otherCourse);

        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(foreignCompetency, textExercise, 1)));

        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_usesOriginalCompetenciesForProgressUpdate() throws Exception {
        Competency replacementCompetency = competencyUtilService.createCompetency(course);
        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, textExercise, 1)));
        textExerciseRepository.saveAndFlush(textExercise);

        AtomicReference<Set<Long>> originalCompetencyIds = new AtomicReference<>();
        AtomicReference<Set<Long>> updatedCompetencyIds = new AtomicReference<>();
        doAnswer(invocation -> {
            @SuppressWarnings("unchecked")
            Set<Long> originalIds = invocation.getArgument(0, ExerciseProgressSnapshotDTO.class).weights().keySet();
            LearningObject updatedLearningObject = invocation.getArgument(1);

            originalCompetencyIds.set(Set.copyOf(originalIds));
            updatedCompetencyIds.set(updatedLearningObject.getCompetencyLinks().stream().map(link -> link.getCompetency().getId()).collect(Collectors.toSet()));
            return null;
        }).when(competencyProgressApi).updateProgressForUpdatedExerciseAsync(any(), any());

        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(replacementCompetency, textExercise, 1)));

        request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);

        assertThat(originalCompetencyIds.get()).containsExactly(competency.getId());
        assertThat(updatedCompetencyIds.get()).containsExactly(replacementCompetency.getId());
        verify(competencyProgressApi, timeout(1000).times(1)).updateProgressForUpdatedExerciseAsync(any(), any());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_updatingCourseId_asInstructor() throws Exception {
        // Create a text exercise.
        TextExercise existingTextExercise = textExerciseRepository.findByCourseIdWithCategories(course.getId()).getFirst();

        // Create a new course with different id.
        Course newCourse = courseUtilService.createCourse();

        // Assign new course to the text exercise.
        existingTextExercise.setCourse(newCourse);

        // Text exercise update with the new course should fail.
        TextExerciseResponseDTO returnedTextExercise = request.putWithResponseBody("/api/text/text-exercises",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(existingTextExercise), TextExerciseResponseDTO.class, HttpStatus.CONFLICT);
        assertThat(returnedTextExercise).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_isNotAtLeastInstructorInCourse_forbidden() throws Exception {
        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(unenrolledTextExercise), TextExerciseResponseDTO.class,
                HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExerciseForExam() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        textExerciseRepository.save(textExercise);
        exerciseUtilService.initializeConfigurations(textExercise);

        // Update certain attributes of text exercise
        String updateTitle = "After";
        DifficultyLevel updateDifficulty = DifficultyLevel.HARD;
        textExercise.setTitle(updateTitle);
        textExercise.setDifficulty(updateDifficulty);

        // update problem statement
        textExercise.setProblemStatement("New problem statement");

        TextExerciseResponseDTO updatedTextExercise = request.putWithResponseBody("/api/text/text-exercises",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);

        assertThat(updatedTextExercise.title()).as("text exercise title was correctly updated").isEqualTo(updateTitle);
        assertThat(updatedTextExercise.difficulty()).as("text exercise difficulty was correctly updated").isEqualTo(updateDifficulty);
        assertThat(updatedTextExercise.courseId()).as("course was not set for exam exercise").isNull();
        assertThat(updatedTextExercise.exerciseGroupId()).as("exerciseGroup was set for exam exercise").isNotNull();
        assertThat(updatedTextExercise.exerciseGroupId()).as("exerciseGroupId was not updated").isEqualTo(exerciseGroup.getId());
        verify(examLiveEventsService, timeout(2000).times(1)).createAndSendProblemStatementUpdateEvent(any(), any());
        verify(groupNotificationScheduleService, never()).checkAndCreateAppropriateNotificationsWhenUpdatingExercise(any(), any(), any(), any());
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @ArgumentsSource(InvalidExamExerciseDatesArgumentProvider.class)
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExerciseForExam_invalidExercise_dates(InvalidExamExerciseDateConfiguration invalidDates) throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        textExerciseRepository.save(textExercise);

        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(invalidDates.applyTo(textExercise)),
                TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_setCourseAndExerciseGroup_conflict() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);
        textExercise.setExerciseGroup(exerciseGroup);

        // With DTO approach, setting an exercise group from a different course results in CONFLICT
        // because the courseId from the DTO doesn't match the stored exercise's courseId
        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_setNeitherCourseAndExerciseGroup_badRequest() throws Exception {
        textExercise.setCourse(null);

        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_convertFromCourseToExamExercise_conflict() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addExerciseGroupWithExamAndCourse(true);

        textExercise.setExerciseGroup(exerciseGroup);

        // With DTO approach, converting from course to exam exercise through a different course results in CONFLICT
        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void updateTextExercise_convertFromExamToCourseExercise_badRequest() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        textExerciseRepository.save(textExercise);

        textExercise.setExerciseGroup(null);

        request.putWithResponseBody("/api/text/text-exercises", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class,
                HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createImportAndUpdateTextExerciseWithPeriodInTitle() throws Exception {
        String title = "W01E01 Strategy vs. bridge pattern";
        Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise exercise = TextExerciseFactory.generateTextExercise(null, null, null, course);
        exercise.setTitle(title);
        TextExerciseResponseDTO created = request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(exercise), TextExerciseResponseDTO.class,
                HttpStatus.CREATED);
        assertThat(created.title()).isEqualTo(title);

        TextExercise source = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(created.id());
        source.setCourse(courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX));
        TextExerciseResponseDTO imported = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + created.id(), UpdateTextExerciseDTO.of(source),
                TextExerciseResponseDTO.class, HttpStatus.CREATED);
        assertThat(imported.title()).isEqualTo(title);

        TextExercise importedExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(imported.id());
        importedExercise.setProblemStatement("Updated problem statement");
        TextExerciseResponseDTO updated = request.putWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(importedExercise), TextExerciseResponseDTO.class,
                HttpStatus.OK);
        assertThat(updated.title()).isEqualTo(title);
        assertThat(textExerciseRepository.findByIdElseThrow(imported.id()).getProblemStatement()).isEqualTo("Updated problem statement");
    }

    @ParameterizedTest
    @ValueSource(strings = { "ab", "Strategy/bridge" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExerciseWithInvalidTitleIsRejected(String title) throws Exception {
        textExercise.setId(null);
        textExercise.setTitle(title);
        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @ParameterizedTest
    @ValueSource(strings = { "ab", "Strategy/bridge" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseWithInvalidTitleIsRejected(String title) throws Exception {
        textExercise.setTitle(title);
        request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromCourseToCourse() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        courseUtilService.enableMessagingForCourse(course2);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExercise.setAssessmentType(AssessmentType.MANUAL);
        textExerciseRepository.save(textExercise);
        textExercise.setCourse(course2);
        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, textExercise, 1)));
        textExercise.getCompetencyLinks().forEach(link -> link.getCompetency().setCourse(null));

        var newTextExerciseDto = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(),
                UpdateTextExerciseDTO.of(textExercise, channelNamed("testchannel" + textExercise.getId())), TextExerciseResponseDTO.class, HttpStatus.CREATED);
        TextExercise newTextExercise = textExerciseRepository.findById(newTextExerciseDto.id()).orElseThrow();
        // The import DTO does not carry assessmentType; without setting it explicitly the new exercise would be
        // persisted with assessmentType == null instead of the MANUAL mode the old entity payload preserved.
        assertThat(newTextExercise.getAssessmentType()).as("imported text exercise keeps the MANUAL assessment type").isEqualTo(AssessmentType.MANUAL);
        // Verify the content fields (problem statement, difficulty, example solution, points, ...) are preserved.
        ImportedExerciseAssertions.assertContentPreserved(textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(textExercise.getId()),
                textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(newTextExercise.getId()));
        Channel channel = channelRepository.findChannelByExerciseId(newTextExercise.getId());
        assertThat(channel).isNotNull();
        verify(competencyProgressApi).updateProgressByLearningObjectAsync(eq(newTextExercise));
        assertExerciseExistsInWeaviate(weaviateService, newTextExercise);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseOmittingModeAndScoreKeepsEntityDefaults() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        courseUtilService.enableMessagingForCourse(course2);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExerciseRepository.save(textExercise);
        textExercise.setCourse(course2);

        // Simulate an older/API client that omits mode and includedInOverallScore in the import payload. The old entity
        // request body kept the entity defaults (INDIVIDUAL, INCLUDED_COMPLETELY) for omitted fields; the DTO mapper must
        // not overwrite them with null (null mode breaks the non-null column, null score fails validateGeneralSettings).
        var src = UpdateTextExerciseDTO.of(textExercise, channelNamed("testchannel-defaults-" + textExercise.getId()));
        var dto = new UpdateTextExerciseDTO(src.id(), src.title(), src.channelName(), src.shortName(), src.problemStatement(), src.categories(), src.difficulty(), src.maxPoints(),
                src.bonusPoints(), null, src.allowComplaintsForAutomaticAssessments(), src.presentationScoreEnabled(), src.secondCorrectionEnabled(), src.gradingInstructions(),
                src.releaseDate(), src.startDate(), src.dueDate(), src.assessmentDueDate(), src.exampleSolutionPublicationDate(), src.exampleSolution(), src.courseId(),
                src.exerciseGroupId(), null, src.teamAssignmentConfig(), src.gradingCriteria(), src.competencyLinks(), src.plagiarismDetectionConfig());

        var newTextExerciseDto = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), dto, TextExerciseResponseDTO.class,
                HttpStatus.CREATED);
        TextExercise newTextExercise = textExerciseRepository.findById(newTextExerciseDto.id()).orElseThrow();
        assertThat(newTextExercise.getMode()).as("omitted mode keeps the INDIVIDUAL entity default instead of null").isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(newTextExercise.getIncludedInOverallScore()).as("omitted includedInOverallScore keeps the INCLUDED_COMPLETELY entity default")
                .isEqualTo(IncludedInOverallScore.INCLUDED_COMPLETELY);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseWithExampleSubmissionFromCourseToCourse() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExercise = textExerciseRepository.save(textExercise);
        // Create example submission
        var exampleSubmission = participationUtilService.generateExampleSubmission("Lorem Ipsum", textExercise, true);
        exampleSubmission.setTitle("Missing argument");
        exampleSubmission = participationUtilService.addExampleSubmission(exampleSubmission);

        var automaticTextBlock = TextExerciseFactory.generateTextBlock(1, 4, "orem");
        automaticTextBlock.automatic();

        var manualTextBlock = TextExerciseFactory.generateTextBlock(1, 3, "ore");
        manualTextBlock.manual();

        textExerciseUtilService.addAndSaveTextBlocksToTextSubmission(Set.of(manualTextBlock, automaticTextBlock), (TextSubmission) exampleSubmission.getSubmission());

        participationUtilService.addResultToSubmission(exampleSubmission.getSubmission(), AssessmentType.MANUAL, textExercise.getId());
        // TextExerciseResponseDTO does not carry example submissions, so reload the imported exercise (with eager example
        // submissions, results and text blocks) to assert the copied submission content.
        TextExerciseResponseDTO newTextExerciseDto = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(),
                UpdateTextExerciseDTO.of(textExercise, channelNamed("testchannel" + textExercise.getId())), TextExerciseResponseDTO.class, HttpStatus.CREATED);
        TextExercise newTextExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(newTextExerciseDto.id());
        assertThat(newTextExercise.getExampleParticipations()).hasSize(1);
        ExampleParticipation newExampleSubmission = newTextExercise.getExampleParticipations().iterator().next();
        assertThat(newExampleSubmission.getTitle()).isEqualTo("Missing argument");
        assertThat(newExampleSubmission.isUsedForTutorial()).as("tutors still assess the example themselves").isTrue();
        var textBlocks = ((TextSubmission) newExampleSubmission.getSubmission()).getBlocks();
        assertThat(textBlocks).hasSize(2);

        TextBlock manualTextBlockFromImport = textBlocks.stream().filter(tb -> tb.getText().equals(manualTextBlock.getText())).findFirst().orElseThrow();
        assertThat(manualTextBlockFromImport.getId()).isNotEqualTo(manualTextBlock.getId());
        assertTextBlocksHaveSameContent(manualTextBlock, manualTextBlockFromImport);

        TextBlock automaticTextBlockFromImport = textBlocks.stream().filter(tb -> tb.getText().equals(automaticTextBlock.getText())).findFirst().orElseThrow();
        assertThat(automaticTextBlockFromImport.getId()).isNotEqualTo(automaticTextBlock.getId());
        assertTextBlocksHaveSameContent(automaticTextBlock, automaticTextBlockFromImport);
    }

    /**
     * An instructor can create an example submission and leave it unassessed, so the source submission has no result.
     * Copying one used to dereference that missing result and fail the whole import with a NullPointerException;
     * ModelingExerciseImportService already guarded it, the text import did not.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseWithUnassessedExampleSubmissionFromCourseToCourse() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExercise = textExerciseRepository.save(textExercise);

        // Deliberately no addResultToSubmission: this is the unassessed case.
        var exampleSubmission = participationUtilService.generateExampleSubmission("Lorem Ipsum", textExercise);
        participationUtilService.addExampleSubmission(exampleSubmission);

        TextExerciseResponseDTO newTextExerciseDto = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(),
                UpdateTextExerciseDTO.of(textExercise, channelNamed("testchannel" + textExercise.getId())), TextExerciseResponseDTO.class, HttpStatus.CREATED);

        TextExercise newTextExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(newTextExerciseDto.id());
        assertThat(newTextExercise.getExampleParticipations()).as("the example submission is imported even without a result").hasSize(1);
        ExampleParticipation newExampleSubmission = newTextExercise.getExampleParticipations().iterator().next();
        assertThat(newExampleSubmission.getSubmission().getResults()).as("no result is invented for an unassessed example submission").isEmpty();
    }

    private static void assertTextBlocksHaveSameContent(TextBlock manualTextBlock, TextBlock manualTextBlockFromImport) {
        assertThat(manualTextBlockFromImport.getType()).isEqualTo(manualTextBlock.getType());
        assertThat(manualTextBlockFromImport.getStartIndex()).isEqualTo(manualTextBlock.getStartIndex());
        assertThat(manualTextBlockFromImport.getEndIndex()).isEqualTo(manualTextBlock.getEndIndex());
        assertThat(manualTextBlockFromImport.getText()).isEqualTo(manualTextBlock.getText());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromCourseToExam() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        ExerciseGroup exerciseGroup1 = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExerciseRepository.save(textExercise);
        participationUtilService.addAssessedExampleSubmission(textExercise, "Example text", 1D);
        textExercise.setMaxPoints(8D);
        textExercise.setCourse(null);
        textExercise.setDueDate(null);
        textExercise.setAssessmentDueDate(null);
        textExercise.setReleaseDate(null);
        textExercise.setExerciseGroup(exerciseGroup1);
        Competency examCourseCompetency = competencyUtilService.createCompetency(exerciseGroup1.getExam().getCourse());
        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(examCourseCompetency, textExercise, 1)));

        var newTextExercise = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.CREATED);

        assertThat(newTextExercise.competencyLinks()).hasSize(1);
        var savedExercise = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(newTextExercise.id());
        assertThat(savedExercise.getExampleParticipations()).singleElement().satisfies(example -> {
            var copiedResult = example.getSubmission().getLatestResult();
            assertThat(copiedResult.getExerciseId()).isEqualTo(newTextExercise.id());
            assertThat(copiedResult.getScore()).isEqualTo(12.5D);
        });

        // There should not be created a channel for the imported exam exercise
        Channel channel = channelRepository.findChannelByExerciseId(newTextExercise.id());
        assertThat(channel).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromCourseToExam_forbidden() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        ExerciseGroup exerciseGroup1 = examUtilService.addExerciseGroupWithExamAndCourse(true);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExerciseRepository.save(textExercise);
        textExercise.setCourse(null);
        textExercise.setExerciseGroup(exerciseGroup1);

        request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromExamToCourse() throws Exception {
        ExerciseGroup exerciseGroup1 = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup1);
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        textExerciseRepository.save(textExercise);
        textExercise.setCourse(course1);
        textExercise.setExerciseGroup(null);
        request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(),
                UpdateTextExerciseDTO.of(textExercise, channelNamed("test" + textExercise.getId())), TextExerciseResponseDTO.class, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromExamToCourse_forbidden() throws Exception {
        ExerciseGroup exerciseGroup1 = examUtilService.addExerciseGroupWithExamAndCourse(true);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup1);
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        textExerciseRepository.save(textExercise);
        textExercise.setCourse(course1);
        textExercise.setExerciseGroup(null);

        request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromExamToExam() throws Exception {
        ExerciseGroup exerciseGroup1 = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        ExerciseGroup exerciseGroup2 = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup1);
        textExerciseRepository.save(textExercise);
        textExercise.setExerciseGroup(exerciseGroup2);

        request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.CREATED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromCourseToCourse_badRequest() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExerciseRepository.save(textExercise);
        textExercise.setCourse(null);

        request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(), UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void importTextExerciseFromCourseToCourse_exampleSolutionPublicationDate() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);

        textExercise.setExampleSolutionPublicationDate(ZonedDateTime.now());

        textExercise = textExerciseRepository.save(textExercise);
        textExercise.setCourse(course2);
        TextExerciseResponseDTO newTextExercise = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(),
                UpdateTextExerciseDTO.of(textExercise, channelNamed("test-" + textExercise.getId())), TextExerciseResponseDTO.class, HttpStatus.CREATED);
        assertThat(newTextExercise.exampleSolutionPublicationDate()).as("text example solution publication date was correctly set to null in the response").isNull();

        TextExercise newTextExerciseFromDatabase = textExerciseRepository.findById(newTextExercise.id()).orElseThrow();
        assertThat(newTextExerciseFromDatabase.getExampleSolutionPublicationDate()).as("text example solution publication date was correctly set to null in the database").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAllTextExercisesForCourse() throws Exception {
        List<TextExerciseListItemDTO> textExercises = request.getList("/api/text/courses/" + course.getId() + "/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class);

        assertThat(textExercises).as("text exercises for course were retrieved").hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAllTextExercisesForCourseLoadsOrderedRubricsOnce() {
        textExercise.setCategories(Set.of("writing", "review"));
        textExerciseRepository.save(textExercise);
        var criteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        criteria.forEach(criterion -> criterion.setSortOrder("test title2".equals(criterion.getTitle()) ? 0 : 1));
        var emptyCriterion = new GradingCriterion();
        emptyCriterion.setExercise(textExercise);
        emptyCriterion.setTitle("No instructions");
        emptyCriterion.setSortOrder(2);
        criteria.add(emptyCriterion);
        var stored = gradingCriterionRepository.saveAll(criteria);

        var second = new TextExercise();
        second.setCourse(course);
        second.setTitle("Second exercise");
        textExerciseRepository.save(second);
        var items = assertThatDb(() -> textExerciseService.getCourseExerciseList(course.getId())).hasBeenCalledTimes(2);
        assertThat(items).extracting(TextExerciseListItemDTO::id).containsExactlyInAnyOrder(textExercise.getId(), second.getId());
        var item = items.stream().filter(entry -> entry.id().equals(textExercise.getId())).findFirst().orElseThrow();
        assertThat(item.categories()).containsExactlyInAnyOrder("writing", "review");
        assertThat(item.gradingCriteria()).containsExactlyElementsOf(GradingCriterionDTO.ofAll(stored));
        assertThat(item.gradingCriteria().getFirst().title()).isEqualTo("test title2");
        assertThat(item.gradingCriteria().getLast().structuredGradingInstructions()).isEmpty();
        assertThat(item.course().id()).isEqualTo(course.getId());
        var other = items.stream().filter(entry -> entry.id().equals(second.getId())).findFirst().orElseThrow();
        assertThat(other.gradingCriteria()).isEmpty();
        assertThat(other.categories()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAllTextExercisesForCourse_listItemCarriesScoringAndModeFields() throws Exception {
        // Regression guard: the course management text-exercise table renders bonus points, the included-in-score
        // badge, the presentation-score column, and the Teams action (teamMode). The list DTO must keep these scalars;
        // dropping them left the table blank. Use non-default values so they are serialized (not dropped by NON_EMPTY).
        textExercise.setBonusPoints(7.0);
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_AS_BONUS);
        textExercise.setPresentationScoreEnabled(true);
        textExercise.setMode(ExerciseMode.TEAM);
        textExerciseRepository.save(textExercise);

        List<TextExerciseListItemDTO> textExercises = request.getList("/api/text/courses/" + course.getId() + "/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class);

        assertThat(textExercises).hasSize(1);
        TextExerciseListItemDTO dto = textExercises.getFirst();
        assertThat(dto.maxPoints()).as("maxPoints is exposed").isEqualTo(textExercise.getMaxPoints());
        assertThat(dto.bonusPoints()).as("bonusPoints is exposed for the table indicator").isEqualTo(7.0);
        assertThat(dto.includedInOverallScore()).as("includedInOverallScore is exposed for the table badge").isEqualTo(IncludedInOverallScore.INCLUDED_AS_BONUS);
        assertThat(dto.presentationScoreEnabled()).as("presentationScoreEnabled is exposed for the table column").isTrue();
        assertThat(dto.teamMode()).as("teamMode is exposed so the Teams action renders for team exercises").isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getAllTextExercisesForCourse_isNotAtLeastTeachingAssistantInCourse_forbidden() throws Exception {
        request.getList("/api/text/courses/" + unenrolledCourse.getId() + "/text-exercises", HttpStatus.FORBIDDEN, TextExerciseListItemDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextExercise_notFound() throws Exception {
        TextExercise textExercise = new TextExercise();
        textExercise.setId(114213211L);

        request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextExerciseAsTutor() throws Exception {
        Channel channel = new Channel();
        channel.setIsPublic(true);
        channel.setIsAnnouncementChannel(false);
        channel.setIsArchived(false);
        channel.setName("testchannel-" + UUID.randomUUID().toString().substring(0, 8));
        channel.setExercise(textExercise);
        channel.setCourse(course);
        channelRepository.save(channel);
        TextExerciseResponseDTO textExerciseServer = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, TextExerciseResponseDTO.class);

        assertThat(textExerciseServer).as("text exercise was retrieved").isNotNull();
        // The single GET must carry a nested course projection: the client reads exercise.course to render links.
        // Dropping it crashed the example-submissions page with "Cannot set properties of undefined (setting 'isAtLeastTutor')".
        assertThat(textExerciseServer.course()).as("nested course is present for a course exercise").isNotNull();
        assertThat(textExerciseServer.course().id()).as("nested course carries its id").isEqualTo(course.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextExerciseCarriesLinkedCompetencyTitle() throws Exception {
        // The exercise detail page renders the linked-competency names from competencyLinks[].competency.title.
        // The competency DTO must therefore carry the title, not just the id (a previous DTO conversion dropped it,
        // silently blanking the "Linked Competencies" section for every exercise).
        textExercise.setCompetencyLinks(Set.of(new CompetencyExerciseLink(competency, textExercise, 1)));
        textExerciseRepository.save(textExercise);

        TextExerciseResponseDTO textExerciseServer = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, TextExerciseResponseDTO.class);

        assertThat(textExerciseServer.competencyLinks()).as("the linked competency is returned").hasSize(1);
        var returnedCompetency = textExerciseServer.competencyLinks().iterator().next().competency();
        assertThat(returnedCompetency.id()).as("linked competency id is returned").isEqualTo(competency.getId());
        assertThat(returnedCompetency.title()).as("linked competency title is returned so the detail page can render the competency name").isEqualTo(competency.getTitle());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getExamTextExerciseCarriesNestedExamCourse() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise examTextExercise = textExerciseRepository.save(TextExerciseFactory.generateTextExerciseForExam(exerciseGroup));
        var exam = exerciseGroup.getExam();
        Course examCourse = exam.getCourse();

        TextExerciseResponseDTO textExerciseServer = request.get("/api/text/text-exercises/" + examTextExercise.getId() + "/for-exam", HttpStatus.OK,
                TextExerciseResponseDTO.class);

        assertThat(textExerciseServer).as("exam text exercise was retrieved").isNotNull();
        assertThat(textExerciseServer.exerciseGroup()).as("nested exerciseGroup is exposed for an exam exercise").isNotNull();
        var examRef = textExerciseServer.exerciseGroup().exam();
        assertThat(examRef).as("nested exam reference is exposed").isNotNull();
        // For exam exercises the client resolves the course via exercise.exerciseGroup.exam.course (top-level course is
        // null); dropping it loses course context on the exam exercise management screens.
        assertThat(examRef.course()).as("nested exam course is present for an exam exercise").isNotNull();
        assertThat(examRef.course().id()).as("nested exam course carries its id").isEqualTo(examCourse.getId());
        // The unchanged Angular views also read exam.title (detail-page exam link), exam.practiceExam (gates feedback-
        // suggestion options) and exam.numberOfCorrectionRoundsInExam (assessment controls); they must survive the DTO.
        assertThat(examRef.id()).as("nested exam id").isEqualTo(exam.getId());
        assertThat(examRef.title()).as("nested exam title for the detail-page exam link").isEqualTo(exam.getTitle());
        assertThat(examRef.examMode()).as("nested exam mode gating feedback-suggestion options").isEqualTo(exam.getExamMode());
        assertThat(examRef.numberOfCorrectionRoundsInExam()).as("nested exam correction-round count for the assessment controls")
                .isEqualTo(exam.getNumberOfCorrectionRoundsInExam());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getTextExerciseWithExampleSubmissions() throws Exception {
        var exampleSubmission = participationUtilService.generateExampleSubmission("Lorem Ipsum", textExercise);
        exampleSubmission = participationUtilService.addExampleSubmission(exampleSubmission);
        participationUtilService.addResultToSubmission(exampleSubmission.getSubmission(), AssessmentType.MANUAL, textExercise.getId());
        final long exampleSubmissionId = exampleSubmission.getId();

        TextExerciseResponseDTO textExerciseServer = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, TextExerciseResponseDTO.class);

        assertThat(textExerciseServer).as("text exercise was retrieved").isNotNull();
        assertThat(textExerciseServer.exampleSubmissions()).as("example submissions are present in the single GET").isNotNull();
        assertThat(textExerciseServer.exampleSubmissions()).as("the created example submission is returned").anySatisfy(dto -> assertThat(dto.id()).isEqualTo(exampleSubmissionId));
        assertThat(textExerciseServer.exampleSubmissions()).as("the returned example submission carries its submission").filteredOn(dto -> dto.id().equals(exampleSubmissionId))
                .first().satisfies(dto -> assertThat(dto.submission()).isNotNull());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getExamTextExerciseAsTutor_forbidden() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        textExerciseRepository.save(textExercise);

        request.get("/api/text/text-exercises/" + textExercise.getId() + "/for-exam", HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getExamTextExerciseAsInstructor() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        textExerciseRepository.save(textExercise);

        TextExerciseResponseDTO textExerciseServer = request.get("/api/text/text-exercises/" + textExercise.getId() + "/for-exam", HttpStatus.OK, TextExerciseResponseDTO.class);
        assertThat(textExerciseServer).as("text exercise was retrieved").isNotNull();
        assertThat(textExerciseServer.id()).as("Text exercise with the right id was retrieved").isEqualTo(textExercise.getId());
        // Exam exercises resolve their course client-side via the exercise group, mirroring the original entity where
        // exercise.course was only populated for course exercises; the nested course projection stays null here.
        assertThat(textExerciseServer.course()).as("nested course is not set for an exam exercise").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextExercise_isNotAtleastTeachingAssistantInCourse_forbidden() throws Exception {
        request.get("/api/text/text-exercises/" + unenrolledTextExercise.getId(), HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetTextExercise_setGradingInstructionFeedbackUsed() throws Exception {
        Channel channel = new Channel();
        channel.setName("testchannel-" + UUID.randomUUID().toString().substring(0, 8));
        channel.setIsPublic(true);
        channel.setIsAnnouncementChannel(false);
        channel.setIsArchived(false);
        channel.setExercise(textExercise);
        channel.setCourse(course);
        channelRepository.save(channel);
        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);
        // The feedback has to belong to a result: result_id is not nullable, and the exercise reports the grading
        // instruction as used by looking for feedback that references it, which a detached row could never provide.
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        Result result = participationUtilService.createSubmissionAndResult(participation, 50, true);
        Feedback feedback = new Feedback();
        feedback.setGradingInstruction(GradingCriterionUtil.findAnyInstructionWhere(gradingCriteria, instruction -> true).orElseThrow());
        participationUtilService.addFeedbackToResult(feedback, result);

        TextExerciseResponseDTO receivedTextExercise = request.get("/api/text/text-exercises/" + textExercise.getId(), HttpStatus.OK, TextExerciseResponseDTO.class);

        assertThat(receivedTextExercise.gradingInstructionFeedbackUsed()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructorother1", roles = "USER")
    void testInstructorGetsOnlyResultsFromOwningCourses() throws Exception {
        String uniqueTitle = "testInstructorGetsOnlyResultsFromOwningCourses-exercise";
        textExerciseUtilService.addCourseWithOneReleasedTextExercise(uniqueTitle); // no enrollment
        final var search = pageableSearchUtilService.configureSearch(uniqueTitle);
        final var result = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorGetResultsFromOwningCoursesNotEmpty() throws Exception {
        String courseBaseTitle1 = "testInstructorGetResultsFromOwningCoursesNotEmpty 1";
        String courseBaseTitle2 = "testInstructorGetResultsFromOwningCoursesNotEmpty 2";

        textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise(courseBaseTitle1, TEST_PREFIX);
        textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise(courseBaseTitle2 + "Bachelor", TEST_PREFIX);
        textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise(courseBaseTitle2 + "Master", TEST_PREFIX);

        final var searchText = pageableSearchUtilService.configureSearch(courseBaseTitle1);
        final var resultText = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class,
                pageableSearchUtilService.searchMapping(searchText));
        assertThat(resultText.getResultsOnPage()).hasSize(1);

        final var searchEssay = pageableSearchUtilService.configureSearch(courseBaseTitle2);
        final var resultEssay = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class,
                pageableSearchUtilService.searchMapping(searchEssay));
        assertThat(resultEssay.getResultsOnPage()).hasSize(2);

        final var searchNon = pageableSearchUtilService.configureSearch("No course has this name");
        final var resultNon = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(searchNon));
        assertThat(resultNon.getResultsOnPage()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void searchExamTextExerciseCarriesNestedExerciseGroupForImportMarker() throws Exception {
        ExerciseGroup exerciseGroup = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        TextExercise examTextExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup);
        examTextExercise.setTitle("searchExamMarker-" + UUID.randomUUID().toString().substring(0, 8));
        examTextExercise = textExerciseRepository.save(examTextExercise);

        final var search = pageableSearchUtilService.configureSearch(examTextExercise.getTitle());
        final var result = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));

        final long exerciseId = examTextExercise.getId();
        TextExerciseListItemDTO found = result.getResultsOnPage().stream().filter(e -> e.id().equals(exerciseId)).findFirst().orElseThrow();
        // The cross-course import search table shows the exam-question marker via @if (exercise.exerciseGroup); the list
        // DTO must carry a nested exerciseGroup for exam exercises or that marker disappears.
        assertThat(found.exerciseGroup()).as("exam text exercise carries a nested exerciseGroup so the import search marks it as an exam question").isNotNull();
        assertThat(found.examId()).as("flat examId is still present alongside the nested group").isEqualTo(exerciseGroup.getExam().getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCourseAndExamFiltersAsInstructor() throws Exception {
        testCourseAndExamFilters("testCourseAndExamFiltersAsInstructor");
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testCourseAndExamFiltersAsAdmin() throws Exception {
        testCourseAndExamFilters("testCourseAndExamFiltersAsAdmin");
    }

    private void testCourseAndExamFilters(String courseTitle) throws Exception {
        textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise(courseTitle, TEST_PREFIX);
        examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(courseTitle + "-Morpork", TEST_PREFIX);
        // The search endpoint now returns TextExerciseListItemDTO. We cannot reuse
        // ExerciseIntegrationTestService.testCourseAndExamFilters because it deserializes into the polymorphic Exercise
        // entity and navigates exerciseGroup.getExam() (NPE on the DTO). Replicate the same coverage against the DTO.
        testCourseAndExamFiltersForTextDto("/api/text/text-exercises", courseTitle);
    }

    private void testCourseAndExamFiltersForTextDto(String apiPath, String searchTerm) throws Exception {
        var search = pageableSearchUtilService.configureSearch(searchTerm);

        // no filter explicitly set -> should default to all filters active and show both exercises
        final var resultWithoutFiltersSet = request.getSearchResult(apiPath, HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(resultWithoutFiltersSet.getResultsOnPage()).hasSize(2);

        // both filter explicitly set -> should show both exercises
        final var courseAndExamFilterParams = pageableSearchUtilService.searchMapping(search);
        courseAndExamFilterParams.add("isCourseFilter", "true");
        courseAndExamFilterParams.add("isExamFilter", "true");
        final var resultWithCourseAndExamFiltersActive = request.getSearchResult(apiPath, HttpStatus.OK, TextExerciseListItemDTO.class, courseAndExamFilterParams);
        assertThat(resultWithCourseAndExamFiltersActive.getResultsOnPage()).hasSize(2);

        // both filter explicitly deactivated -> should show no exercises
        final var allFiltersInactiveParams = pageableSearchUtilService.searchMapping(search);
        allFiltersInactiveParams.add("isCourseFilter", "false");
        allFiltersInactiveParams.add("isExamFilter", "false");
        final var resultWithNoFiltersActive = request.getSearchResult(apiPath, HttpStatus.OK, TextExerciseListItemDTO.class, allFiltersInactiveParams);
        assertThat(resultWithNoFiltersActive.getResultsOnPage()).isEmpty();

        // only course filter set -> should show only the course exercise
        final var courseFilterParams = pageableSearchUtilService.searchMapping(search);
        courseFilterParams.add("isCourseFilter", "true");
        courseFilterParams.add("isExamFilter", "false");
        final var resultWithOnlyCoursesFilterActive = request.getSearchResult(apiPath, HttpStatus.OK, TextExerciseListItemDTO.class, courseFilterParams);
        assertThat(resultWithOnlyCoursesFilterActive.getResultsOnPage()).hasSize(1);
        assertThat(resultWithOnlyCoursesFilterActive.getResultsOnPage().getFirst().title()).isEqualTo(searchTerm);

        // only exam filter set -> should show only the exam exercise
        final var examFilterParams = pageableSearchUtilService.searchMapping(search);
        examFilterParams.add("isCourseFilter", "false");
        examFilterParams.add("isExamFilter", "true");
        final var resultWithOnlyExamFilterActive = request.getSearchResult(apiPath, HttpStatus.OK, TextExerciseListItemDTO.class, examFilterParams);
        assertThat(resultWithOnlyExamFilterActive.getResultsOnPage()).hasSize(1);
        assertThat(resultWithOnlyExamFilterActive.getResultsOnPage().getFirst().title()).isEqualTo(searchTerm + "-Morpork");

        var columnNameMap = PageUtil.ColumnMapping.EXERCISE.getColumnNameMap();
        for (var sort : columnNameMap.keySet()) {
            if (sort.equals("PROGRAMMING_LANGUAGE")) {
                continue; // not applicable to text exercises
            }
            for (var order : List.of(SortingOrder.ASCENDING, SortingOrder.DESCENDING)) {
                search = pageableSearchUtilService.configureSearch(searchTerm);
                search.setSortedColumn(sort);
                search.setSortingOrder(order);
                var params = pageableSearchUtilService.searchMapping(search);

                // COURSE_TITLE / EXAM_TITLE navigations only make sense for one exercise category, mirroring the shared
                // helper. With the filter applied each yields a single result here, so sorting holds trivially; the order
                // by course and exam title is checked on several exercises in testSearchSortedByCourseAndExamTitle.
                if (sort.equals("EXAM_TITLE")) {
                    params.add("isCourseFilter", "false");
                }
                else if (sort.equals("COURSE_TITLE")) {
                    params.add("isExamFilter", "false");
                }

                var result = request.getSearchResult(apiPath, HttpStatus.OK, TextExerciseListItemDTO.class, params);

                Comparator<TextExerciseListItemDTO> comparator = getExpectedTextDtoComparator(sort);
                if (order == SortingOrder.DESCENDING) {
                    comparator = comparator.reversed();
                }
                assertThat(result.getResultsOnPage()).as("Sorting by " + sort + " " + order).isSortedAccordingTo(comparator);
            }
        }
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testSearchSortedByCourseAndExamTitle() throws Exception {
        final String searchTerm = "SortedByContainerTitle";
        // The titles are not created in alphabetical order, so that an order by id cannot pass for an order by title.
        final List<String> courseTitles = List.of("Sorting course Mu", "Sorting course Alpha", "Sorting course Zeta");
        final List<String> examTitles = List.of("Sorting exam Kappa", "Sorting exam Beta", "Sorting exam Omega");

        for (int i = 0; i < courseTitles.size(); i++) {
            Course titledCourse = textExerciseUtilService.addCourseWithOneReleasedTextExercise(searchTerm + " course " + i);
            // the course is loaded again, as the one of the helper still holds its exercises
            Course courseToRename = courseRepository.findById(titledCourse.getId()).orElseThrow();
            courseToRename.setTitle(courseTitles.get(i));
            courseRepository.save(courseToRename);
        }
        for (int i = 0; i < examTitles.size(); i++) {
            TextExercise examExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(searchTerm + " exam " + i, TEST_PREFIX);
            var examToRename = examRepository.findById(examExercise.getExerciseGroup().getExam().getId()).orElseThrow();
            examToRename.setTitle(examTitles.get(i));
            examRepository.save(examToRename);
        }

        for (var order : List.of(SortingOrder.ASCENDING, SortingOrder.DESCENDING)) {
            final Comparator<String> titleOrder = order == SortingOrder.ASCENDING ? Comparator.naturalOrder() : Comparator.reverseOrder();

            var courseSearch = pageableSearchUtilService.configureSearch(searchTerm);
            courseSearch.setSortedColumn("COURSE_TITLE");
            courseSearch.setSortingOrder(order);
            var courseParams = pageableSearchUtilService.searchMapping(courseSearch);
            courseParams.add("isExamFilter", "false");
            var courseResult = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, courseParams);
            assertThat(courseResult.getResultsOnPage()).as("Sorting by COURSE_TITLE " + order).extracting(dto -> dto.course().title())
                    .containsExactlyElementsOf(courseTitles.stream().sorted(titleOrder).toList());

            var examSearch = pageableSearchUtilService.configureSearch(searchTerm);
            examSearch.setSortedColumn("EXAM_TITLE");
            examSearch.setSortingOrder(order);
            var examParams = pageableSearchUtilService.searchMapping(examSearch);
            examParams.add("isCourseFilter", "false");
            var examResult = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, examParams);
            assertThat(examResult.getResultsOnPage()).as("Sorting by EXAM_TITLE " + order).extracting(TextExerciseListItemDTO::examTitle)
                    .containsExactlyElementsOf(examTitles.stream().sorted(titleOrder).toList());
        }
    }

    private Comparator<TextExerciseListItemDTO> getExpectedTextDtoComparator(String sort) {
        return switch (sort) {
            case "ID" -> Comparator.comparing(TextExerciseListItemDTO::id);
            case "TITLE" -> Comparator.comparing(TextExerciseListItemDTO::title);
            case "COURSE_TITLE" -> Comparator.comparing(dto -> dto.course() != null ? dto.course().title() : null, Comparator.nullsLast(String::compareTo));
            case "EXAM_TITLE" -> Comparator.comparing(TextExerciseListItemDTO::examTitle);
            default -> throw new IllegalStateException("Unexpected value: " + sort);
        };
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorSearchTermMatchesId() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        testSearchTermMatchesId();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testAdminSearchTermMatchesId() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 1, 1, 0, 1);
        testSearchTermMatchesId();
    }

    private void testSearchTermMatchesId() throws Exception {
        final Course course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        final var now = ZonedDateTime.now();
        TextExercise exercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course);
        exercise.setTitle("LoremIpsum");
        exercise = textExerciseRepository.save(exercise);
        var exerciseId = exercise.getId();

        final var searchTerm = pageableSearchUtilService.configureSearch(exerciseId.toString());
        final var searchResult = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class,
                pageableSearchUtilService.searchMapping(searchTerm));
        assertThat(searchResult.getResultsOnPage().stream().filter(result -> result.id() == exerciseId.longValue())).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructorother1", roles = "USER")
    void testInstructorGetsOnlyResultsFromOwningExams() throws Exception {
        String uniqueTitle = "testInstructorGetsOnlyResultsFromOwningExams-exam";
        examUtilService.addCourseExamExerciseGroupWithOneTextExercise(uniqueTitle);
        final var search = pageableSearchUtilService.configureSearch(uniqueTitle);
        final var result = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testInstructorGetResultsFromOwningExamsNotEmpty() throws Exception {
        String exerciseBaseTitle1 = "testInstructorGetResultsFromOwningExamsNotEmpty 1";
        String exerciseBaseTitle2 = "testInstructorGetResultsFromOwningExamsNotEmpty 2";

        examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(exerciseBaseTitle1, TEST_PREFIX);
        examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(exerciseBaseTitle2 + "Bachelor", TEST_PREFIX);
        examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(exerciseBaseTitle2 + "Master", TEST_PREFIX);

        final var searchText = pageableSearchUtilService.configureSearch(exerciseBaseTitle1);
        final var resultText = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class,
                pageableSearchUtilService.searchMapping(searchText));
        assertThat(resultText.getResultsOnPage()).hasSize(1);

        final var searchEssay = pageableSearchUtilService.configureSearch(exerciseBaseTitle2);
        final var resultEssay = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class,
                pageableSearchUtilService.searchMapping(searchEssay));
        assertThat(resultEssay.getResultsOnPage()).hasSize(2);

        final var searchNon = pageableSearchUtilService.configureSearch("No exam has this name");
        final var resultNon = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(searchNon));
        assertThat(resultNon.getResultsOnPage()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void testAdminGetsResultsFromAllCourses() throws Exception {
        String courseTitle = "testAdminGetsResultsFromAllCourses";

        textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise(courseTitle, TEST_PREFIX);
        textExerciseUtilService.addEnrolledCourseWithOneReleasedTextExercise(courseTitle, TEST_PREFIX);

        final var search = pageableSearchUtilService.configureSearch(courseTitle);
        final var result = request.getSearchResult("/api/text/text-exercises", HttpStatus.OK, TextExerciseListItemDTO.class, pageableSearchUtilService.searchMapping(search));
        assertThat(result.getResultsOnPage()).hasSize(2);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTextExercise_team_modeChange() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise sourceExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        sourceExercise = textExerciseRepository.save(sourceExercise);

        var exerciseToBeImported = new TextExercise();
        exerciseToBeImported.setMode(ExerciseMode.TEAM);

        var teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(1);
        teamAssignmentConfig.setMaxTeamSize(10);
        exerciseToBeImported.setCourse(course2);
        exerciseToBeImported.setMaxPoints(1.0);
        var settings = new ExerciseSettingsDTO(TeamAssignmentConfigDTO.of(teamAssignmentConfig), null, "test-" + UUID.randomUUID().toString().substring(0, 3));

        TextExerciseResponseDTO importedDto = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + sourceExercise.getId(),
                UpdateTextExerciseDTO.of(exerciseToBeImported, settings), TextExerciseResponseDTO.class, HttpStatus.CREATED);
        // Reload the imported exercise and its team settings to assert team-mode wiring not on the response DTO.
        TextExercise importedExercise = textExerciseRepository.findForVersioningById(importedDto.id()).orElseThrow();
        TeamAssignmentConfig importedConfig = exerciseUtilService.teamAssignmentConfigOf(importedDto.id());

        exerciseUtilService.assertHasPermanentConfigurations(importedDto.id());
        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isEqualTo(course2.getId());
        assertThat(importedExercise.getMode()).isEqualTo(ExerciseMode.TEAM);
        assertThat(importedConfig.getMinTeamSize()).isEqualTo(teamAssignmentConfig.getMinTeamSize());
        assertThat(importedConfig.getMaxTeamSize()).isEqualTo(teamAssignmentConfig.getMaxTeamSize());
        assertThat(teamRepository.findAllByExerciseId(importedExercise.getId())).isEmpty();

        sourceExercise = textExerciseRepository.findById(sourceExercise.getId()).orElseThrow();
        assertThat(sourceExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isEqualTo(course1.getId());
        assertThat(sourceExercise.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(teamAssignmentConfigRepository.findByExerciseId(sourceExercise.getId())).as("the import stores no team settings for the source").isEmpty();
        assertThat(teamRepository.findAllByExerciseId(sourceExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTextExercise_individual_modeChange() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        TextExercise sourceExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        sourceExercise.setMode(ExerciseMode.TEAM);
        var teamAssignmentConfig = new TeamAssignmentConfig();
        teamAssignmentConfig.setMinTeamSize(1);
        teamAssignmentConfig.setMaxTeamSize(10);
        sourceExercise.setCourse(course1);

        sourceExercise = textExerciseRepository.save(sourceExercise);
        exerciseUtilService.saveTeamAssignmentConfig(sourceExercise, teamAssignmentConfig);
        var team = new Team();
        team.setShortName("testImportTextExercise_individual_modeChange");
        teamRepository.save(sourceExercise, team);

        var exerciseToBeImported = new TextExercise();
        exerciseToBeImported.setMode(ExerciseMode.INDIVIDUAL);
        exerciseToBeImported.setCourse(course2);
        exerciseToBeImported.setMaxPoints(1.0);

        TextExerciseResponseDTO importedDto = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + sourceExercise.getId(),
                UpdateTextExerciseDTO.of(exerciseToBeImported, channelNamed("test-" + UUID.randomUUID().toString().substring(0, 3))), TextExerciseResponseDTO.class,
                HttpStatus.CREATED);
        // Reload the imported exercise to assert individual-mode wiring not on the response DTO.
        TextExercise importedExercise = textExerciseRepository.findForVersioningById(importedDto.id()).orElseThrow();

        assertThat(importedExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isEqualTo(course2.getId());
        assertThat(importedExercise.getMode()).isEqualTo(ExerciseMode.INDIVIDUAL);
        assertThat(importedDto.teamAssignmentConfig()).isNull();
        assertThat(exerciseUtilService.teamAssignmentConfigOf(importedDto.id()).getMaxTeamSize()).as("an individual exercise does not take over the team sizes").isEqualTo(1);
        assertThat(teamRepository.findAllByExerciseId(importedExercise.getId())).isEmpty();

        sourceExercise = textExerciseRepository.findById(sourceExercise.getId()).orElseThrow();
        assertThat(sourceExercise.getCourseViaExerciseGroupOrCourseMember().getId()).isEqualTo(course1.getId());
        assertThat(sourceExercise.getMode()).isEqualTo(ExerciseMode.TEAM);
        assertThat(teamRepository.findAllByExerciseId(sourceExercise.getId())).hasSize(1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckPlagiarismIdenticalLongTexts() throws Exception {
        var longText = """
                Lorem ipsum dolor sit amet, consectetur adipiscing elit.
                Aenean vitae vestibulum metus.
                Cras id fringilla tellus, sed maximus mi.
                Class aptent taciti sociosqu ad litora torquent per conubia nostra, per inceptos himenaeos.
                Aenean non nulla non ipsum posuere lacinia vel id magna.
                Vestibulum ante ipsum primis in faucibus orci luctus et ultrices posuere cubilia curae; Nulla facilisi.
                Sed in urna vitae est tempus pulvinar.
                Nulla vel lacinia purus, sollicitudin congue libero.
                Nulla maximus finibus sapien vel venenatis.
                Proin a lacus massa. Vivamus nulla libero, commodo nec nibh consectetur, aliquam gravida mauris.
                Etiam condimentum sem id purus feugiat molestie.
                Donec malesuada eu diam sed viverra.
                Morbi interdum massa non purus consequat, quis aliquam quam lacinia.
                Suspendisse sem risus, varius et fermentum sed, cursus in nunc.
                Ut malesuada nulla quam, sed condimentum tellus laoreet vel.
                Ut id leo lobortis velit sollicitudin laoreet.
                Duis quis orci ac est placerat lacinia sit amet ut ipsum.
                Quisque a sapien mollis, tempor est sit amet, volutpat est.
                Cras molestie maximus nisi a porta. Nullam efficitur id odio at posuere.
                Duis id feugiat massa. Duis vitae ultrices velit.
                Aenean congue vestibulum ligula, nec eleifend nulla vestibulum nec.
                Praesent eu convallis neque. Nulla facilisi. Suspendisse mattis nisl ac.
                """;

        textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1"), longText);
        textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student2"), longText);

        var path = "/api/text/text-exercises/" + textExercise.getId() + "/check-plagiarism";
        var result = request.postWithoutBody(path, HttpStatus.OK, PlagiarismResultDTO.class, plagiarismUtilService.getDefaultPlagiarismOptions());
        assertThat(result.plagiarismResult().comparisons()).hasSize(1);
        var plagiarismResult = result.plagiarismResult();

        var comparison = plagiarismResult.comparisons().getFirst();
        // Both submissions compared consist of 4 words (= 4 tokens). JPlag seems to be off by 1
        // when counting the length of a match. This is why it calculates a similarity of 3/4 = 75%
        // instead of 4/4 = 100% (5 words ==> 80%, 100 words ==> 99%, etc.). Therefore, we use a rather
        // high offset here to compensate this issue.
        // TODO: Reduce the offset once this issue is fixed in JPlag
        assertThat(comparison.similarity()).isEqualTo(100.0, Offset.offset(1.0));
        assertThat(comparison.status()).isEqualTo(PlagiarismStatus.NONE);
        assertThat(comparison.matches()).hasSize(1);

        // verify plagiarism result stats
        var stats = result.plagiarismResultStats();
        assertThat(stats.numberOfDetectedSubmissions()).isEqualTo(2);
        assertThat(stats.averageSimilarity()).isEqualTo(100.0, Offset.offset(1.0));
        assertThat(stats.maximalSimilarity()).isEqualTo(100.0, Offset.offset(1.0));

        var plagiarismStatusDto = new PlagiarismComparisonStatusDTO(CONFIRMED);
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + comparison.id() + "/status", plagiarismStatusDto, HttpStatus.OK);
        assertThat(plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(comparison.id()).getStatus()).isEqualTo(PlagiarismStatus.CONFIRMED);

        plagiarismStatusDto = new PlagiarismComparisonStatusDTO(DENIED);
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + comparison.id() + "/status", plagiarismStatusDto, HttpStatus.OK);
        assertThat(plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(comparison.id()).getStatus()).isEqualTo(DENIED);

        plagiarismStatusDto = new PlagiarismComparisonStatusDTO(NONE);
        request.put("/api/plagiarism/courses/" + course.getId() + "/plagiarism-comparisons/" + comparison.id() + "/status", plagiarismStatusDto, HttpStatus.OK);
        assertThat(plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(comparison.id()).getStatus()).isEqualTo(PlagiarismStatus.NONE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckPlagiarismIdenticalShortTexts() throws Exception {
        var shortText = "Lorem Ipsum Foo Bar";
        textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student1"), shortText);
        textExerciseUtilService.createSubmissionForTextExercise(textExercise, userUtilService.getUserByLogin(TEST_PREFIX + "student2"), shortText);

        var path = "/api/text/text-exercises/" + textExercise.getId() + "/check-plagiarism";
        request.postWithoutBody(path, HttpStatus.BAD_REQUEST, String.class, plagiarismUtilService.getPlagiarismOptions(50, 0, 5));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckPlagiarismNoSubmissions() throws Exception {
        var path = "/api/text/text-exercises/" + textExercise.getId() + "/check-plagiarism";
        request.postWithoutBody(path, HttpStatus.BAD_REQUEST, String.class, plagiarismUtilService.getDefaultPlagiarismOptions());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCheckPlagiarism_isNotAtLeastInstructorInCourse_forbidden() throws Exception {
        request.postWithoutBody("/api/text/text-exercises/" + unenrolledTextExercise.getId() + "/check-plagiarism", HttpStatus.FORBIDDEN, PlagiarismResultDTO.class,
                plagiarismUtilService.getDefaultPlagiarismOptions());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismResult() throws Exception {
        PlagiarismResult expectedResult = textExerciseUtilService.createPlagiarismResultForExercise(textExercise);

        var result = request.get("/api/text/text-exercises/" + textExercise.getId() + "/plagiarism-result", HttpStatus.OK, PlagiarismResultDTO.class);
        assertThat(result.plagiarismResult().id()).isEqualTo(expectedResult.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismResultWithoutResult() throws Exception {
        var result = request.get("/api/text/text-exercises/" + textExercise.getId() + "/plagiarism-result", HttpStatus.OK, String.class);
        assertThat(result).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismResultWithoutExercise() throws Exception {
        String result = request.get("/api/text/text-exercises/" + 10000000 + "/plagiarism-result", HttpStatus.FORBIDDEN, String.class);
        assertThat(result).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void shouldReturnNotFoundForPlagiarismResultOfMissingExerciseAsAdmin() throws Exception {
        request.get("/api/text/text-exercises/10000000/plagiarism-result", HttpStatus.NOT_FOUND, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetPlagiarismResult_isNotAtLeastInstructorInCourse_forbidden() throws Exception {
        request.get("/api/text/text-exercises/" + unenrolledTextExercise.getId() + "/plagiarism-result", HttpStatus.FORBIDDEN, String.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateTextExercise() throws Exception {
        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);

        participationUtilService.addAssessmentWithFeedbackWithGradingInstructionsForExercise(textExercise, TEST_PREFIX + "instructor1");

        // change grading instruction score
        GradingCriterion toUpdate = GradingCriterionUtil.findAnyWhere(gradingCriteria, criterion -> !criterion.getStructuredGradingInstructions().isEmpty()).orElseThrow();
        toUpdate.getStructuredGradingInstructions().stream().findFirst().orElseThrow().setCredits(3);
        gradingCriteria.removeIf(criterion -> criterion != toUpdate);
        textExercise.setGradingCriteria(gradingCriteria);

        TextExerciseResponseDTO updatedTextExerciseDto = request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate" + "?deleteFeedback=false",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);
        TextExercise updatedTextExercise = textExerciseRepository.findById(updatedTextExerciseDto.id()).orElseThrow();
        Set<GradingCriterion> updatedCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(updatedTextExercise.getId());
        List<Result> updatedResults = participationUtilService.getResultsForExercise(updatedTextExercise);
        assertThat(GradingCriterionUtil.findAnyInstructionWhere(updatedCriteria, instruction -> instruction.getCredits() == 3)).isPresent();
        assertThat(updatedResults.getFirst().getScore()).isEqualTo(60);
        assertThat(updatedResults.getFirst().getFeedbacks()).extracting(Feedback::getCredits).containsExactly(3.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluateTextExerciseWithCommentOnlyFeedbackDoesNotCrash() throws Exception {
        // Regression test for re-evaluate with a comment-only feedback: re-evaluation recomputes every result's score
        // via ResultRepository.calculateTotalPoints, which summed feedback.getCredits() unguarded. A comment-only text
        // feedback carries no credits (null), so re-evaluation crashed with a 500 (NullPointerException) regardless of
        // the deleteFeedback flag. The exercise has a grading instruction but the result's feedback is a plain comment
        // not linked to it.
        GradingCriterion criterion = de.tum.cit.aet.artemis.exercise.util.ExerciseFactory.generateGradingCriterion("test");
        Set<GradingInstruction> instructions = de.tum.cit.aet.artemis.exercise.util.ExerciseFactory.generateGradingInstructions(criterion, 1, 0);
        GradingInstruction instruction = instructions.iterator().next();
        instruction.setCredits(4);
        instruction.setUsageCount(0);
        criterion.setStructuredGradingInstructions(instructions);
        criterion.setExercise(textExercise);
        textExercise.setGradingCriteria(new HashSet<>(Set.of(criterion)));
        gradingCriterionRepository.save(criterion);

        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("test answer", Language.ENGLISH, true));
        Result result = participationUtilService.addResultToSubmission(participation, submission);

        // A comment-only text feedback with NO credits, not linked to any grading instruction (common in text assessment).
        Feedback feedback = new Feedback();
        feedback.setReference("9803f9f56659f1f54bba6c4c7f41c170f523e88b");
        feedback.setDetailText("test");
        participationUtilService.addFeedbackToResult(feedback, result);

        // Dogus's flow: change the instruction's grade box, then click Re-evaluate.
        instruction.setCredits(3);
        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate?deleteFeedback=false",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluateWithEmptyCompetencyLinksDoesNotCrash() throws Exception {
        textExercise.setReleaseDate(ZonedDateTime.now().minusDays(1));
        textExercise.setStartDate(null);
        textExercise.setDueDate(ZonedDateTime.now().minusHours(2));
        textExercise.setAssessmentDueDate(ZonedDateTime.now().minusHours(1));
        textExercise.setExampleSolutionPublicationDate(null);
        textExerciseRepository.save(textExercise);

        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);
        participationUtilService.addAssessmentWithFeedbackWithGradingInstructionsForExercise(textExercise, TEST_PREFIX + "instructor1");

        TextExercise reloaded = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(textExercise.getId());

        // Re-evaluate applies the request's competencyLinks to the exercise, which is detached (open-in-view is off),
        // so the collection must be eagerly fetched rather than cleared lazily. Send competencyLinks as an explicit []
        // via raw JSON: @JsonInclude(NON_EMPTY) drops an empty set from a serialized DTO, whereas a JsonNode body is
        // written verbatim.
        ObjectNode body = (ObjectNode) request.getObjectMapper().valueToTree(de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(reloaded));
        body.set("competencyLinks", request.getObjectMapper().createArrayNode());

        request.putWithResponseBody("/api/text/text-exercises/" + reloaded.getId() + "/re-evaluate?deleteFeedback=false", body, TextExerciseResponseDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateTextExerciseWithExampleSubmission() throws Exception {
        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);
        textExercise.setGradingCriteria(gradingCriteria);

        // Create example submission
        Set<ExampleParticipation> exampleSubmissionSet = new HashSet<>();
        var exampleSubmission = participationUtilService.generateExampleSubmission("text", textExercise);
        exampleSubmission = participationUtilService.addExampleSubmission(exampleSubmission);
        TextSubmission textSubmission = (TextSubmission) participationUtilService.addResultToSubmission(exampleSubmission.getSubmission(), AssessmentType.MANUAL,
                textExercise.getId());
        Result result = textSubmission.getLatestResult();
        textSubmission.addResult(result);
        textSubmissionRepository.save(textSubmission);
        exampleSubmissionSet.add(exampleSubmission);
        textExercise.setExampleParticipations(exampleSubmissionSet);

        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate" + "?deleteFeedback=false",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateTextExercise_shouldDeleteFeedbacks() throws Exception {
        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);

        participationUtilService.addAssessmentWithFeedbackWithGradingInstructionsForExercise(textExercise, TEST_PREFIX + "instructor1");

        // remove instruction which is associated with feedbacks
        gradingCriteria.removeIf(criterion -> criterion.getTitle() == null);
        textExercise.setGradingCriteria(gradingCriteria);

        TextExerciseResponseDTO updatedTextExerciseDto = request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate" + "?deleteFeedback=true",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.OK);
        TextExercise updatedTextExercise = textExerciseRepository.findById(updatedTextExerciseDto.id()).orElseThrow();
        Set<GradingCriterion> updatedCriteria = gradingCriterionRepository.findByExerciseIdWithEagerGradingCriteria(updatedTextExercise.getId());
        List<Result> updatedResults = participationUtilService.getResultsForExercise(updatedTextExercise);
        assertThat(updatedCriteria).hasSize(2);
        assertThat(updatedResults.getFirst().getScore()).isZero();
        assertThat(updatedResults.getFirst().getFeedbacks()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluationKeepsTheCompletionDate() throws Exception {
        Result result = addAssessedResultWithInstruction(4);
        ZonedDateTime completionDate = resultRepository.findByIdElseThrow(result.getId()).getCompletionDate();

        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate?deleteFeedback=false", UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.OK);

        Result updated = resultRepository.findByIdElseThrow(result.getId());
        assertThat(updated.getScore()).isEqualTo(80);
        assertThat(updated.getCompletionDate()).isEqualTo(completionDate);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluationKeepsDraftsExternalScoresAndAiFeedback() throws Exception {
        Result draft = addAssessedResultWithInstruction(4);
        draft.setCompletionDate(null);
        resultRepository.save(draft);
        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student2");
        var externalSubmission = ParticipationFactory.generateTextSubmission("", Language.ENGLISH, true);
        externalSubmission.setType(SubmissionType.EXTERNAL);
        var submission = participationUtilService.addSubmission(participation, externalSubmission);
        Result external = participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now(), submission, true, true, 70D);
        participationUtilService.addFeedbackToResult(new Feedback().credits(1D), external);
        Result aiFeedback = participationUtilService.addResultToSubmission(AssessmentType.AUTOMATIC_ATHENA, ZonedDateTime.now(), submission, true, true, 50D);

        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate?deleteFeedback=false", UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.OK);

        assertThat(resultRepository.findByIdElseThrow(draft.getId()).getCompletionDate()).as("an unfinished assessment is not submitted").isNull();
        assertThat(resultRepository.findByIdElseThrow(external.getId()).getScore()).as("the instructor entered this score").isEqualTo(70);
        assertThat(resultRepository.findByIdElseThrow(aiFeedback.getId()).isSuccessful()).as("the AI feedback stays visible").isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void reEvaluateWithTooLongGradingScaleChangesNothing() throws Exception {
        Result result = addAssessedResultWithInstruction(4);
        GradingInstruction instruction = textExercise.getGradingCriteria().iterator().next().getStructuredGradingInstructions().iterator().next();
        instruction.setCredits(1);
        instruction.setGradingScale("a".repeat(256));

        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate?deleteFeedback=false", UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(participationUtilService.getResultsForExercise(textExercise)).filteredOn(stored -> stored.getId().equals(result.getId())).singleElement()
                .satisfies(stored -> assertThat(stored.getFeedbacks()).extracting(Feedback::getCredits).containsExactly(4D));
    }

    /** Adds a finished assessment whose feedback has the credits of a grading instruction, but whose stored score is outdated. */
    private Result addAssessedResultWithInstruction(double credits) {
        GradingCriterion criterion = ExerciseFactory.generateGradingCriterion("test");
        criterion.setStructuredGradingInstructions(ExerciseFactory.generateGradingInstructions(criterion, 1, 0));
        GradingInstruction instruction = criterion.getStructuredGradingInstructions().iterator().next();
        instruction.setCredits(credits);
        instruction.setUsageCount(0);
        criterion.setExercise(textExercise);
        textExercise.setGradingCriteria(new HashSet<>(Set.of(gradingCriterionRepository.save(criterion))));

        var participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        var submission = participationUtilService.addSubmission(participation, ParticipationFactory.generateTextSubmission("test", Language.ENGLISH, true));
        Result result = participationUtilService.addResultToSubmission(AssessmentType.MANUAL, ZonedDateTime.now().minusDays(1), submission, false, true, 0D);
        Feedback feedback = new Feedback().credits(credits);
        feedback.setGradingInstruction(textExercise.getGradingCriteria().iterator().next().getStructuredGradingInstructions().iterator().next());
        participationUtilService.addFeedbackToResult(feedback, result);
        return result;
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateTextExercise_isNotAtLeastInstructorInCourse_forbidden() throws Exception {
        request.putWithResponseBody("/api/text/text-exercises/" + unenrolledTextExercise.getId() + "/re-evaluate",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(unenrolledTextExercise), TextExerciseResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateTextExercise_isNotSameGivenExerciseIdInRequestBody_conflict() throws Exception {
        TextExercise textExerciseToBeConflicted = textExerciseRepository.findByCourseIdWithCategories(course.getId()).getFirst();
        textExerciseToBeConflicted.setId(123456789L);

        request.putWithResponseBody("/api/text/text-exercises/" + textExercise.getId() + "/re-evaluate",
                de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExerciseToBeConflicted), TextExerciseResponseDTO.class, HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testReEvaluateAndUpdateTextExercise_notFound() throws Exception {
        request.putWithResponseBody("/api/text/text-exercises/" + 123456789 + "/re-evaluate", de.tum.cit.aet.artemis.text.dto.UpdateTextExerciseDTO.of(textExercise),
                TextExerciseResponseDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_setInvalidExampleSolutionPublicationDate_badRequest() throws Exception {
        final var baseTime = ZonedDateTime.now();
        textExercise.setId(null);
        textExercise.setAssessmentDueDate(null);
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);

        textExercise.setReleaseDate(baseTime.plusHours(1));
        textExercise.setDueDate(baseTime.plusHours(3));
        textExercise.setExampleSolutionPublicationDate(baseTime.plusHours(2));

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        textExercise.setReleaseDate(baseTime.plusHours(1));
        textExercise.setDueDate(baseTime.plusHours(2));
        textExercise.setAssessmentDueDate(baseTime.plusHours(4));
        textExercise.setExampleSolutionPublicationDate(baseTime.plusHours(3));

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        textExercise.setExampleSolutionPublicationDate(textExercise.getAssessmentDueDate());

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        textExercise.setAssessmentDueDate(null);

        textExercise.setIncludedInOverallScore(IncludedInOverallScore.NOT_INCLUDED);
        textExercise.setReleaseDate(baseTime.plusHours(1));
        textExercise.setDueDate(baseTime.plusHours(3));
        textExercise.setExampleSolutionPublicationDate(baseTime.plusHours(2));

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        textExercise.setExampleSolutionPublicationDate(textExercise.getDueDate());

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);

        textExercise.setReleaseDate(baseTime.plusHours(3));
        textExercise.setDueDate(null);
        textExercise.setExampleSolutionPublicationDate(baseTime.plusHours(2));

        request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise), TextExerciseResponseDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void createTextExercise_setValidExampleSolutionPublicationDate() throws Exception {
        final var baseTime = ZonedDateTime.now();
        textExercise.setId(null);
        textExercise.setAssessmentDueDate(baseTime.plusHours(3));
        textExercise.setIncludedInOverallScore(IncludedInOverallScore.INCLUDED_COMPLETELY);

        textExercise.setReleaseDate(baseTime.plusHours(1));
        textExercise.setDueDate(baseTime.plusHours(2));
        var exampleSolutionPublicationDate = baseTime.plusHours(4);
        textExercise.setExampleSolutionPublicationDate(exampleSolutionPublicationDate);

        var result = request.postWithResponseBody("/api/text/text-exercises", UpdateTextExerciseDTO.of(textExercise, channelNamed("test")), TextExerciseResponseDTO.class,
                HttpStatus.CREATED);
        assertThat(result.exampleSolutionPublicationDate()).isEqualTo(exampleSolutionPublicationDate);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testImportTextExercise_setGradingInstructionForCopiedFeedback() throws Exception {
        var now = ZonedDateTime.now();
        Course course1 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Course course2 = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);

        TextExercise textExercise = TextExerciseFactory.generateTextExercise(now.minusDays(1), now.minusHours(2), now.minusHours(1), course1);
        textExercise = textExerciseRepository.save(textExercise);
        Set<GradingCriterion> gradingCriteria = exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        gradingCriterionRepository.saveAll(gradingCriteria);
        GradingInstruction gradingInstruction = GradingCriterionUtil.findAnyInstructionWhere(gradingCriteria, instruction -> instruction.getFeedback() != null).orElseThrow();

        // Create example submission
        var exampleSubmission = participationUtilService.generateExampleSubmission("text", textExercise);
        exampleSubmission = participationUtilService.addExampleSubmission(exampleSubmission);
        participationUtilService.addResultToSubmission(exampleSubmission.getSubmission(), AssessmentType.MANUAL, textExercise.getId());
        var submission = textSubmissionRepository.findByIdWithEagerResultsAndFeedbackAndTextBlocksElseThrow(exampleSubmission.getSubmission().getId());

        Feedback feedback = new Feedback().credits(1D);
        feedback.setGradingInstruction(gradingInstruction);
        var latestResult = submission.getLatestResult();
        assertThat(latestResult).isNotNull();
        latestResult.setScore(20D);
        participationUtilService.addFeedbackToResult(feedback, latestResult);

        // The instructor edits the instruction in the import form. Only the copy should receive three points.
        gradingInstruction.setCredits(3D);
        textExercise.setCourse(course2);
        var importedTextExercise = request.postWithResponseBody("/api/text/text-exercises/import?sourceExerciseId=" + textExercise.getId(),
                UpdateTextExerciseDTO.of(textExercise, channelNamed("test" + UUID.randomUUID().toString().substring(0, 8))), TextExerciseResponseDTO.class, HttpStatus.CREATED);

        var imported = textExerciseRepository.findByIdWithExampleSubmissionsAndResultsAndGradingCriteriaElseThrow(importedTextExercise.id());
        var importedExampleSubmission = imported.getExampleParticipations().iterator().next();
        var importedResult = importedExampleSubmission.getSubmission().getLatestResult();
        assertThat(importedResult.getExerciseId()).isEqualTo(importedTextExercise.id());
        assertThat(importedResult.getId()).isNotEqualTo(latestResult.getId());
        var importedFeedbacks = importedResult.getFeedbacks();
        assertThat(importedFeedbacks).hasSize(1);
        var importedFeedback = importedFeedbacks.iterator().next();
        assertThat(importedFeedback.getCredits()).isEqualTo(3D);
        assertThat(importedResult.getScore()).isEqualTo(60D);
        GradingInstruction importedFeedbackGradingInstruction = importedFeedback.getGradingInstruction();
        assertThat(importedFeedbackGradingInstruction).isNotNull();

        // The copied instruction reflects the import form and has its own ID.
        assertThat(importedFeedbackGradingInstruction.getId()).isNotEqualTo(gradingInstruction.getId());
        assertThat(importedFeedbackGradingInstruction.getFeedback()).isEqualTo(gradingInstruction.getFeedback());
        assertThat(importedFeedbackGradingInstruction.getGradingScale()).isEqualTo(gradingInstruction.getGradingScale());
        assertThat(importedFeedbackGradingInstruction.getInstructionDescription()).isEqualTo(gradingInstruction.getInstructionDescription());
        assertThat(importedFeedbackGradingInstruction.getCredits()).isEqualTo(gradingInstruction.getCredits());
        assertThat(importedFeedbackGradingInstruction.getUsageCount()).isEqualTo(gradingInstruction.getUsageCount());

        Long copiedCriterionId = importedFeedbackGradingInstruction.getGradingCriterion().getId();
        assertThat(copiedCriterionId).isNotEqualTo(gradingInstruction.getGradingCriterion().getId());

        // Re-evaluate the copy. A second save of the same example result would still reference the deleted feedback.
        imported.getGradingCriteria().removeIf(criterion -> copiedCriterionId.equals(criterion.getId()));
        request.putWithResponseBody("/api/text/text-exercises/" + imported.getId() + "/re-evaluate?deleteFeedback=true", UpdateTextExerciseDTO.of(imported),
                TextExerciseResponseDTO.class, HttpStatus.OK);

        var copiedSubmission = textSubmissionRepository.findByIdWithEagerResultsAndFeedbackAndTextBlocksElseThrow(importedExampleSubmission.getSubmission().getId());
        assertThat(copiedSubmission.getLatestResult().getFeedbacks()).isEmpty();
        var sourceSubmission = textSubmissionRepository.findByIdWithEagerResultsAndFeedbackAndTextBlocksElseThrow(submission.getId());
        assertThat(sourceSubmission.getLatestResult().getScore()).isEqualTo(20D);
        assertThat(sourceSubmission.getLatestResult().getFeedbacks()).containsExactly(feedback);
        assertThat(sourceSubmission.getLatestResult().getFeedbacks().iterator().next().getCredits()).isEqualTo(1D);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getTextEditorDataOfExamExerciseOnlyOnceTheExamContentIsAvailable() throws Exception {
        TextExercise examTextExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise(TEST_PREFIX);
        Exam exam = examTextExercise.getExerciseGroup().getExam();
        exam.setVisibleDate(ZonedDateTime.now().minusHours(1));
        exam.setStartDate(ZonedDateTime.now().plusHours(2));
        exam.setEndDate(ZonedDateTime.now().plusHours(3));
        examRepository.save(exam);
        Participation participation = participationUtilService.createAndSaveParticipationForExercise(examTextExercise, TEST_PREFIX + "student1");

        request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.FORBIDDEN, TextParticipationDTO.class);
        request.get("/api/text/text-editor/" + participation.getId(), HttpStatus.FORBIDDEN, TextParticipationDTO.class);

        exam.setStartDate(ZonedDateTime.now().minusMinutes(1));
        examRepository.save(exam);
        request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.OK, TextParticipationDTO.class);

        // once the attempt is handed in, the exercise is withheld until the submission overview is published, like in the conduction
        exam.setExamSummaryPublicationDate(ZonedDateTime.now().plusDays(1));
        examRepository.save(exam);
        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam, TEST_PREFIX + "student1");
        studentExam.setWorkingTime(2 * 3600);
        studentExam.setSubmitted(true);
        studentExamRepository.saveWithStartAndHandIn(studentExam);
        request.get("/api/text/participations/" + participation.getId() + "/text-editor", HttpStatus.FORBIDDEN, TextParticipationDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getTextEditorDataWithNewlyCreatedSubmissionAsStudentWhenNoSubmissionsExist() throws Exception {
        // create a participation with no submissions
        Participation participation = participationUtilService.createAndSaveParticipationForExercise(textExercise, TEST_PREFIX + "student1");
        assertThat(participation.getSubmissions()).isEmpty();

        TextParticipationDTO result = request.get("/api/text/text-editor/" + participation.getId(), HttpStatus.OK, TextParticipationDTO.class);

        // the endpoint should have created a new, unsubmitted submission and return it as part of the participation
        assertThat(result.submissions()).hasSize(1);
        TextSubmissionAssessmentDTO submission = result.submissions().getLast();
        assertThat(submission.submitted()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getTextExercise_routesEnforceKindAndCurrentDatabaseRoles() throws Exception {
        textExercise.setMode(ExerciseMode.TEAM);
        textExercise = textExerciseRepository.save(textExercise);
        teamAssignmentConfigRepository.applyTo(textExercise.getId(), new TeamAssignmentConfigDTO(null, 2, 4));
        var group = examUtilService.addEnrolledExerciseGroupWithExamAndCourse(true, TEST_PREFIX);
        var examExercise = textExerciseUtilService.createTextExerciseForExam(group);
        var examCourse = examExercise.getExerciseGroup().getExam().getCourse();
        String courseUrl = "/api/text/text-exercises/" + textExercise.getId();
        String examUrl = "/api/text/text-exercises/" + examExercise.getId();
        var courseResponse = request.get(courseUrl, HttpStatus.OK, TextExerciseResponseDTO.class);
        assertThat(courseResponse.teamAssignmentConfig().minTeamSize()).isEqualTo(2);
        assertThat(courseResponse.teamAssignmentConfig().maxTeamSize()).isEqualTo(4);
        request.get(courseUrl + "/for-exam", HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
        request.get(examUrl, HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
        request.get(examUrl + "/for-exam", HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);

        var editor = userUtilService.addEditorToCourse(TEST_PREFIX + "tutor1", examCourse);
        request.get(examUrl, HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
        var response = request.get(examUrl + "/for-exam?withPlagiarismDetectionConfig=true", HttpStatus.OK, TextExerciseResponseDTO.class);
        assertThat(response).isNotNull();
        assertThat(response.exerciseGroup().exam().course().id()).isEqualTo(examCourse.getId());
        assertThat(response.course()).isNull();
        assertThat(response.teamAssignmentConfig()).as("individual exam exercises omit the stored team configuration").isNull();
        assertThat(response.plagiarismDetectionConfig()).isNotNull();
        userUtilService.unenrollUserFromCourse(editor, examCourse);
        userUtilService.addEditorToCourse(TEST_PREFIX + "tutor1", textExercise.getCourseViaExerciseGroupOrCourseMember());
        request.get(examUrl, HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
        request.get(examUrl + "/for-exam", HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
        request.get(courseUrl + "/for-exam", HttpStatus.FORBIDDEN, TextExerciseResponseDTO.class);
        request.get(courseUrl, HttpStatus.OK, TextExerciseResponseDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void exportExercise() throws Exception {
        String embeddedFileName = "Markdown_" + UUID.randomUUID() + ".png";
        String secondEmbeddedFileName = "Markdown_" + UUID.randomUUID() + ".png";
        Path embeddedFile = FilePathConverter.getMarkdownFilePath().resolve(embeddedFileName);
        Path secondEmbeddedFile = FilePathConverter.getMarkdownFilePath().resolve(secondEmbeddedFileName);
        FileUtils.writeByteArrayToFile(embeddedFile.toFile(), new byte[] { 1, 2, 3 });
        FileUtils.writeByteArrayToFile(secondEmbeddedFile.toFile(), new byte[] { 4, 5, 6 });
        // Both images on one line, one in Markdown and one in HTML syntax, and a link with a path that must not be followed.
        textExercise.setProblemStatement("Look at ![image](/api/core/files/markdown/" + embeddedFileName + ") and <img src=\"/api/core/files/markdown/" + secondEmbeddedFileName
                + "\" width=\"100\"> but not ![x](/api/core/files/markdown/../../config/application.yml)");
        textExercise.setCategories(Set.of("{\"category\":\"export\"}"));
        textExerciseRepository.save(textExercise);
        gradingCriterionRepository.saveAll(exerciseUtilService.addGradingInstructionsToExercise(textExercise));

        try {
            var export = exerciseUtilService.readExerciseExport(request.getFile("/api/text/text-exercises/" + textExercise.getId() + "/export", HttpStatus.OK));

            assertThat(export.details()).containsEntry("type", "text").containsKey("categories");
            ExerciseUtilService.assertExportedGradingCriteriaWithoutIds(export.details());
            assertThat(export.entries().keySet()).anyMatch(name -> name.startsWith("Problem-Statement-")).contains("files/" + embeddedFileName, "files/" + secondEmbeddedFileName);
            assertThat(export.entries().keySet()).filteredOn(name -> name.startsWith("files/")).hasSize(2);
        }
        finally {
            Files.deleteIfExists(embeddedFile);
            Files.deleteIfExists(secondEmbeddedFile);
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void exportExercise_missingEmbeddedFile_failsInsteadOfExportingAnIncompleteFile() throws Exception {
        textExercise.setProblemStatement("Look at ![image](/api/core/files/markdown/Markdown_" + UUID.randomUUID() + ".png)");
        textExerciseRepository.save(textExercise);

        request.getFile("/api/text/text-exercises/" + textExercise.getId() + "/export", HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void exportExercise_examExercise() throws Exception {
        TextExercise examExercise = examUtilService.addEnrolledCourseExamExerciseGroupWithOneTextExercise("exportExercise_examExercise", TEST_PREFIX);

        var export = exerciseUtilService.readExerciseExport(request.getFile("/api/text/text-exercises/" + examExercise.getId() + "/export", HttpStatus.OK));

        assertThat(export.details()).containsEntry("type", "text");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void exportExercise_asTutor_forbidden() throws Exception {
        request.getFile("/api/text/text-exercises/" + textExercise.getId() + "/export", HttpStatus.FORBIDDEN);
    }
}
