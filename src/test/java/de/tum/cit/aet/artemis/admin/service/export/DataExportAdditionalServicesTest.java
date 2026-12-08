package de.tum.cit.aet.artemis.admin.service.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessment;
import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessmentInstance;
import de.tum.cit.aet.artemis.assessment.domain.PresentationAssessmentMode;
import de.tum.cit.aet.artemis.assessment.domain.PresentationGradingMethod;
import de.tum.cit.aet.artemis.assessment.domain.PresentationRubricCriterion;
import de.tum.cit.aet.artemis.assessment.domain.PresentationRubricLevel;
import de.tum.cit.aet.artemis.assessment.domain.PresentationRubricRating;
import de.tum.cit.aet.artemis.assessment.domain.PresentationRubricScale;
import de.tum.cit.aet.artemis.assessment.repository.PresentationAssessmentInstanceRepository;
import de.tum.cit.aet.artemis.assessment.repository.PresentationAssessmentRepository;
import de.tum.cit.aet.artemis.assessment.repository.PresentationRubricCriterionRepository;
import de.tum.cit.aet.artemis.assessment.repository.PresentationRubricLevelRepository;
import de.tum.cit.aet.artemis.assessment.repository.PresentationRubricRatingRepository;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyProgressUtilService;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.profile.util.LearnerProfileUtilService;
import de.tum.cit.aet.artemis.communication.domain.DisplayPriority;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.communication.domain.PostingType;
import de.tum.cit.aet.artemis.communication.domain.SavedPost;
import de.tum.cit.aet.artemis.communication.domain.SavedPostStatus;
import de.tum.cit.aet.artemis.communication.domain.conversation.Channel;
import de.tum.cit.aet.artemis.communication.repository.conversation.ChannelRepository;
import de.tum.cit.aet.artemis.communication.test_repository.PostTestRepository;
import de.tum.cit.aet.artemis.communication.test_repository.SavedPostTestRepository;
import de.tum.cit.aet.artemis.core.service.TempFileUtilService;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.iris.domain.session.IrisTutorSuggestionSession;
import de.tum.cit.aet.artemis.iris.dto.export.IrisChatSessionExportDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisMessageExportDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.iris.util.IrisChatSessionFactory;
import de.tum.cit.aet.artemis.iris.util.IrisChatSessionUtilService;
import de.tum.cit.aet.artemis.notification.domain.GlobalNotificationSetting;
import de.tum.cit.aet.artemis.notification.domain.GlobalNotificationType;
import de.tum.cit.aet.artemis.notification.repository.GlobalNotificationSettingRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorialGroup;
import de.tum.cit.aet.artemis.tutorialgroup.test_repository.TutorialGroupRegistrationTestRepository;
import de.tum.cit.aet.artemis.tutorialgroup.util.TutorialGroupUtilService;

/**
 * Tests for the additional data export services:
 * - DataExportIrisService
 * - DataExportLearnerProfileService
 * - DataExportCompetencyProgressService
 * - DataExportTutorialGroupService
 * - Enhanced DataExportCommunicationDataService (saved posts, notification settings, conversation participations)
 */
class DataExportAdditionalServicesTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "dataexportadditional";

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private DataExportCommunicationDataService dataExportCommunicationDataService;

    @Autowired
    private DataExportLearnerProfileService dataExportLearnerProfileService;

    @Autowired
    private DataExportCompetencyProgressService dataExportCompetencyProgressService;

    @Autowired
    private DataExportIrisService dataExportIrisService;

    @Autowired
    private SavedPostTestRepository savedPostRepository;

    @Autowired
    private GlobalNotificationSettingRepository globalNotificationSettingRepository;

    @Autowired
    private PostTestRepository postRepository;

    @Autowired
    private ChannelRepository channelRepository;

    @Autowired
    private Optional<IrisChatSessionUtilService> irisChatSessionUtilService;

    @Autowired
    private Optional<IrisSessionRepository> irisSessionRepository;

    @Autowired
    private Optional<LearnerProfileUtilService> learnerProfileUtilService;

    @Autowired
    private Optional<CompetencyUtilService> competencyUtilService;

    @Autowired
    private Optional<CompetencyProgressUtilService> competencyProgressUtilService;

    @Autowired
    private DataExportTutorialGroupService dataExportTutorialGroupService;

    @Autowired
    private DataExportPresentationAssessmentService dataExportPresentationAssessmentService;

    @Autowired
    private PresentationAssessmentRepository presentationAssessmentRepository;

    @Autowired
    private PresentationAssessmentInstanceRepository presentationAssessmentInstanceRepository;

    @Autowired
    private PresentationRubricCriterionRepository presentationRubricCriterionRepository;

    @Autowired
    private PresentationRubricLevelRepository presentationRubricLevelRepository;

    @Autowired
    private PresentationRubricRatingRepository presentationRubricRatingRepository;

    @Autowired
    private Optional<TutorialGroupUtilService> tutorialGroupUtilService;

    @Autowired
    private Optional<TutorialGroupRegistrationTestRepository> tutorialGroupRegistrationRepository;

    @Autowired
    private TempFileUtilService tempFileUtilService;

    private Path workingDirectory;

    private User testUser;

    private Course testCourse;

    @BeforeEach
    void setUp() throws IOException {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        testUser = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        testCourse = courseUtilService.createCourse();
        workingDirectory = tempFileUtilService.createTempDirectory("data-export-test");
    }

    @AfterEach
    void tearDown() throws IOException {
        if (workingDirectory != null && Files.exists(workingDirectory)) {
            Files.walk(workingDirectory).sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.delete(path);
                }
                catch (IOException e) {
                    // ignore
                }
            });
        }
    }

    @Nested
    class SavedPostsExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportSavedPosts() throws IOException {
            // Create saved posts
            SavedPost savedPost1 = new SavedPost(testUser, 1L, PostingType.POST, SavedPostStatus.IN_PROGRESS, null);
            SavedPost savedPost2 = new SavedPost(testUser, 2L, PostingType.ANSWER, SavedPostStatus.COMPLETED, null);
            savedPostRepository.save(savedPost1);
            savedPostRepository.save(savedPost2);

            // Run export
            dataExportCommunicationDataService.createCommunicationDataExport(testUser.getId(), workingDirectory);

            // Verify saved posts file exists and contains correct data
            Path savedPostsFile = workingDirectory.resolve("saved_posts.csv");
            assertThat(savedPostsFile).exists();

            try (var reader = Files.newBufferedReader(savedPostsFile);
                    var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                var records = csvParser.getRecords();
                assertThat(records).hasSize(2);
            }
        }

    }

    @Nested
    class NotificationSettingsExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportNotificationSettings() throws IOException {
            // Create notification settings
            GlobalNotificationSetting setting = new GlobalNotificationSetting();
            setting.setUserId(testUser.getId());
            setting.setNotificationType(GlobalNotificationType.NEW_LOGIN);
            setting.setEnabled(false);
            globalNotificationSettingRepository.save(setting);

            // Run export
            dataExportCommunicationDataService.createCommunicationDataExport(testUser.getId(), workingDirectory);

            // Verify notification settings file exists
            Path notificationSettingsFile = workingDirectory.resolve("notification_settings.csv");
            assertThat(notificationSettingsFile).exists();

            try (var reader = Files.newBufferedReader(notificationSettingsFile);
                    var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                var records = csvParser.getRecords();
                assertThat(records).hasSize(1);
                assertThat(records.getFirst().get("notification_type")).isEqualTo("NEW_LOGIN");
                assertThat(records.getFirst().get("enabled")).isEqualTo("false");
            }
        }

    }

    @Nested
    class LearnerProfileExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportLearnerProfiles() throws IOException {
            // Create learner profile with course learner profile
            learnerProfileUtilService.ifPresent(service -> service.createCourseLearnerProfileForUsers(TEST_PREFIX, Set.of(testCourse)));

            // Run export
            dataExportLearnerProfileService.createLearnerProfileExport(testUser.getId(), workingDirectory);

            // Verify learner profiles file exists
            Path learnerProfilesFile = workingDirectory.resolve("learner_profiles.csv");
            if (learnerProfileUtilService.isPresent()) {
                assertThat(learnerProfilesFile).exists();

                try (var reader = Files.newBufferedReader(learnerProfilesFile);
                        var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                    var records = csvParser.getRecords();
                    assertThat(records).isNotEmpty();
                }
            }
        }

    }

    @Nested
    class CompetencyProgressExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportCompetencyProgress() throws IOException {
            // Create competency and progress
            if (competencyUtilService.isPresent() && competencyProgressUtilService.isPresent()) {
                CourseCompetency competency = competencyUtilService.get().createCompetency(testCourse);
                competencyProgressUtilService.get().createCompetencyProgress(competency, testUser, 0.5, 0.7);
            }

            // Run export
            dataExportCompetencyProgressService.createCompetencyProgressExport(testUser.getId(), workingDirectory);

            // Verify competency progress file exists
            Path competencyProgressFile = workingDirectory.resolve("competency_progress.csv");
            if (competencyUtilService.isPresent() && competencyProgressUtilService.isPresent()) {
                assertThat(competencyProgressFile).exists();

                try (var reader = Files.newBufferedReader(competencyProgressFile);
                        var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                    var records = csvParser.getRecords();
                    assertThat(records).hasSize(1);
                    assertThat(records.getFirst().get("progress")).isEqualTo("0.5");
                    assertThat(records.getFirst().get("confidence")).isEqualTo("0.7");
                }
            }
        }

    }

    @Nested
    class IrisExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportIrisChatSessions() throws IOException {
            // Create Iris chat session if Iris is available
            irisChatSessionUtilService.ifPresent(service -> service.createAndSaveCourseChatSessionForUser(testCourse, testUser));

            // Run export
            dataExportIrisService.createIrisExport(testUser.getId(), workingDirectory);

            // Verify Iris chat sessions file exists if Iris is available
            Path irisFile = workingDirectory.resolve("iris_chat_sessions.json");
            if (irisChatSessionUtilService.isPresent()) {
                assertThat(irisFile).exists();

                JsonMapper objectMapper = JsonObjectMapper.get();

                List<IrisChatSessionExportDTO> sessions = objectMapper.readValue(irisFile.toFile(), new TypeReference<>() {
                });
                assertThat(sessions).isNotEmpty();
                assertThat(sessions.getFirst().messages()).isNotEmpty();
                // Verify message content is properly exported (tests the back-reference fix)
                var firstMessage = sessions.getFirst().messages().getFirst();
                assertThat(firstMessage.content()).isNotNull();
                assertThat(firstMessage.content()).isNotEmpty();
                assertThat(firstMessage.sender()).isNotNull();
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportIrisChatSessionsWithMultipleMessages() throws IOException {
            // Create Iris chat session if Iris is available
            irisChatSessionUtilService.ifPresent(service -> service.createAndSaveCourseChatSessionForUser(testCourse, testUser));

            // Run export
            dataExportIrisService.createIrisExport(testUser.getId(), workingDirectory);

            // Verify all messages are exported with content
            Path irisFile = workingDirectory.resolve("iris_chat_sessions.json");
            if (irisChatSessionUtilService.isPresent()) {
                assertThat(irisFile).exists();

                JsonMapper objectMapper = JsonObjectMapper.get();

                List<IrisChatSessionExportDTO> sessions = objectMapper.readValue(irisFile.toFile(), new TypeReference<>() {
                });
                assertThat(sessions).isNotEmpty();
                // Find the session created in this test (the latest one)
                var latestSession = sessions.getLast();
                // The factory creates 2 messages (LLM and USER)
                assertThat(latestSession.messages()).hasSize(2);
                // Verify all messages have content
                for (var message : latestSession.messages()) {
                    assertThat(message.content()).isNotNull();
                    assertThat(message.content()).isNotEmpty();
                    assertThat(message.sender()).isIn("LLM", "USER");
                }
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportIrisChatSessionsNoSessionsCreatesNoFile() throws IOException {
            // Run export without creating any sessions
            dataExportIrisService.createIrisExport(testUser.getId(), workingDirectory);

            // Verify no file is created when there are no sessions
            Path irisFile = workingDirectory.resolve("iris_chat_sessions.json");
            assertThat(irisFile).doesNotExist();
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportIncludesTutorSuggestionSessions() throws IOException {
            Path irisFile = workingDirectory.resolve("iris_chat_sessions.json");
            Assumptions.assumeTrue(irisSessionRepository.isPresent(), "Iris is disabled in this test profile");

            var tutorSuggestionSession = IrisChatSessionFactory.createSessionWithMessages(new IrisTutorSuggestionSession(createPostForTutorSuggestion().getId(), testUser));
            irisSessionRepository.get().save(tutorSuggestionSession);

            dataExportIrisService.createIrisExport(testUser.getId(), workingDirectory);

            JsonMapper objectMapper = JsonObjectMapper.get();
            List<IrisChatSessionExportDTO> sessions = objectMapper.readValue(irisFile.toFile(), new TypeReference<>() {
            });
            assertThat(sessions).extracting(IrisChatSessionExportDTO::sessionId).contains(tutorSuggestionSession.getId());
            var exportedSession = sessions.stream().filter(session -> session.sessionId().equals(tutorSuggestionSession.getId())).findFirst().orElseThrow();
            assertThat(exportedSession.messages()).hasSize(2);
            assertThat(exportedSession.messages()).extracting(IrisMessageExportDTO::content).allSatisfy(content -> assertThat(content).isNotBlank());
        }

    }

    private Post createPostForTutorSuggestion() {
        Channel channel = new Channel();
        channel.setCourse(testCourse);
        channel.setName("ts-" + UUID.randomUUID().toString().substring(0, 8));
        channel = channelRepository.save(channel);

        Post post = new Post();
        post.setAuthor(testUser);
        post.setContent("Test tutor suggestion post");
        post.setConversation(channel);
        post.setDisplayPriority(DisplayPriority.NONE);
        return postRepository.save(post);
    }

    @Nested
    class TutorialGroupExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportTutorialGroupRegistrations() throws IOException {
            Instant before = Instant.now().truncatedTo(ChronoUnit.MILLIS);
            // Create a tutorial group with the student already registered, if tutorial groups are available
            Optional<TutorialGroup> tutorialGroup = tutorialGroupUtilService.map(
                    service -> service.createTutorialGroup(testCourse.getId(), "Test Tutorial Group", "Additional info", 10, false, "Munich", "English", null, Set.of(testUser)));

            // Run export
            dataExportTutorialGroupService.createTutorialGroupExport(testUser.getId(), workingDirectory);

            // Verify tutorial group registrations file exists if tutorial groups are available
            Path tutorialGroupFile = workingDirectory.resolve("tutorial_group_registrations.csv");
            if (tutorialGroupUtilService.isPresent()) {
                assertThat(tutorialGroupFile).exists();

                try (var reader = Files.newBufferedReader(tutorialGroupFile);
                        var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                    var records = csvParser.getRecords();
                    assertThat(records).hasSize(1);
                    assertThat(records.getFirst().get("tutorial_group_title")).isEqualTo("Test Tutorial Group");
                    var registrations = tutorialGroupRegistrationRepository.orElseThrow().findAllByTutorialGroup(tutorialGroup.orElseThrow());
                    assertThat(registrations).hasSize(1);
                    Instant persistedRegistrationDate = registrations.iterator().next().getRegistrationDate();
                    assertThat(persistedRegistrationDate).isBetween(before, Instant.now());
                    assertThat(Instant.parse(records.getFirst().get("registration_date"))).isEqualTo(persistedRegistrationDate);
                }
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportTutorialGroupRegistrationsWithNoData() throws IOException {
            // Run export with no tutorial group registrations
            dataExportTutorialGroupService.createTutorialGroupExport(testUser.getId(), workingDirectory);

            // Verify no file is created when there are no registrations
            Path tutorialGroupFile = workingDirectory.resolve("tutorial_group_registrations.csv");
            assertThat(tutorialGroupFile).doesNotExist();
        }

    }

    @Nested
    class PresentationAssessmentExportTest {

        private final List<PresentationAssessment> createdAssessments = new ArrayList<>();

        @AfterEach
        void deleteCreatedAssessments() {
            // The foreign key removes their instances. The user is shared by all tests of this class, so nothing may be left behind.
            presentationAssessmentRepository.deleteAll(createdAssessments);
            createdAssessments.clear();
        }

        private PresentationAssessmentInstance createInstance(User student, PresentationAssessment assessment, String remark, Double resultPoints) {
            var instance = new PresentationAssessmentInstance();
            instance.setPresentationAssessment(assessment);
            instance.setStudent(student);
            instance.setPresentationDate(ZonedDateTime.parse("2026-01-15T10:30:00Z"));
            instance.setResultPoints(resultPoints);
            instance.setLanguage("en");
            instance.setMode(PresentationAssessmentMode.IN_PERSON);
            instance.setLocation("Room 101");
            instance.setRemark(remark);
            return presentationAssessmentInstanceRepository.save(instance);
        }

        private PresentationAssessment createAssessment(String title) {
            return createAssessment(title, PresentationGradingMethod.SCORE);
        }

        private PresentationAssessment createAssessment(String title, PresentationGradingMethod gradingMethod) {
            var assessment = new PresentationAssessment();
            assessment.setCourse(testCourse);
            assessment.setTitle(title);
            assessment.setGradingMethod(gradingMethod);
            assessment.setMaxPoints(gradingMethod == PresentationGradingMethod.SCORE ? 20.0 : null);
            assessment = presentationAssessmentRepository.save(assessment);
            createdAssessments.add(assessment);
            return assessment;
        }

        /** A rubric with three criteria of different weights and scales: content 50 % on five points, delivery 30 % on three points, slides 20 % on five points. */
        private List<PresentationRubricCriterion> createRubric(PresentationAssessment assessment) {
            return List.of(createCriterion(assessment, 0, "Content", 50, PresentationRubricScale.FIVE_POINT),
                    createCriterion(assessment, 1, "Delivery", 30, PresentationRubricScale.THREE_POINT),
                    createCriterion(assessment, 2, "Slides", 20, PresentationRubricScale.FIVE_POINT));
        }

        private PresentationRubricCriterion createCriterion(PresentationAssessment assessment, int position, String name, int weight, PresentationRubricScale scale) {
            var criterion = new PresentationRubricCriterion();
            criterion.setPresentationAssessment(assessment);
            criterion.setPosition(position);
            criterion.setName(name);
            criterion.setWeight(weight);
            criterion.setScale(scale);
            criterion = presentationRubricCriterionRepository.save(criterion);
            for (int levelPosition = 0; levelPosition < scale.getLevelCount(); levelPosition++) {
                var level = new PresentationRubricLevel();
                level.setCriterion(criterion);
                level.setPosition(levelPosition);
                presentationRubricLevelRepository.save(level);
            }
            return criterion;
        }

        private void rate(PresentationAssessmentInstance instance, PresentationRubricCriterion criterion, int levelPosition, String comment) {
            var rating = new PresentationRubricRating();
            rating.setInstance(instance);
            rating.setCriterion(criterion);
            rating.setLevel(presentationRubricLevelRepository.findAllByCriterionIdInOrderByPosition(List.of(criterion.getId())).get(levelPosition));
            rating.setComment(comment);
            presentationRubricRatingRepository.save(rating);
        }

        private List<CSVRecord> readRecords(String fileName) throws IOException {
            try (var reader = Files.newBufferedReader(workingDirectory.resolve(fileName));
                    var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                return csvParser.getRecords();
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportPresentationAssessments() throws IOException {
            var assessment = createAssessment("Final presentation");
            createInstance(testUser, assessment, "Clear structure, slightly too long", 17.5);

            dataExportPresentationAssessmentService.createPresentationAssessmentExport(testUser.getId(), workingDirectory);

            Path file = workingDirectory.resolve("presentation_assessments.csv");
            assertThat(file).exists();
            try (var reader = Files.newBufferedReader(file); var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                var records = csvParser.getRecords();
                assertThat(records).hasSize(1);
                var record = records.getFirst();
                assertThat(record.get("course_title")).isEqualTo(testCourse.getTitle());
                assertThat(record.get("presentation_title")).isEqualTo("Final presentation");
                assertThat(record.get("presentation_date")).startsWith("2026-01-15T10:30");
                assertThat(record.get("mode")).isEqualTo("IN_PERSON");
                assertThat(record.get("language")).isEqualTo("en");
                assertThat(record.get("location")).isEqualTo("Room 101");
                assertThat(record.get("meeting_link")).isEmpty();
                assertThat(record.get("max_points")).isEqualTo("20.0");
                assertThat(record.get("result_points")).isEqualTo("17.5");
                assertThat(record.get("remark")).isEqualTo("Clear structure, slightly too long");
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportPresentationAssessmentsContainsOnlyOwnRowsAndOpenResults() throws IOException {
            userUtilService.addUsers(TEST_PREFIX + "other", 1, 0, 0, 0);
            User otherUser = userUtilService.getUserByLogin(TEST_PREFIX + "otherstudent1");
            var assessment = createAssessment("Seminar talk");
            createInstance(testUser, assessment, null, null);
            createInstance(otherUser, assessment, "Remark about somebody else", 12.0);

            dataExportPresentationAssessmentService.createPresentationAssessmentExport(testUser.getId(), workingDirectory);

            Path file = workingDirectory.resolve("presentation_assessments.csv");
            assertThat(file).exists();
            assertThat(Files.readString(file)).doesNotContain("Remark about somebody else");
            try (var reader = Files.newBufferedReader(file); var csvParser = CSVParser.parse(reader, CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get())) {
                var records = csvParser.getRecords();
                assertThat(records).hasSize(1);
                assertThat(records.getFirst().get("result_points")).isEmpty();
                assertThat(records.getFirst().get("remark")).isEmpty();
            }
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportPresentationAssessmentsListsTheResultOfEveryGradingMethod() throws IOException {
            var passFailInstance = createInstance(testUser, createAssessment("Pass/fail talk", PresentationGradingMethod.PASS_FAIL), null, null);
            passFailInstance.setPassed(false);
            presentationAssessmentInstanceRepository.save(passFailInstance);
            createInstance(testUser, createAssessment("Score talk", PresentationGradingMethod.SCORE), null, 12.0);
            var rubricInstance = createInstance(testUser, createAssessment("Rubric talk", PresentationGradingMethod.RUBRIC), null, null);
            rubricInstance.setRubricScore(72.5);
            presentationAssessmentInstanceRepository.save(rubricInstance);

            dataExportPresentationAssessmentService.createPresentationAssessmentExport(testUser.getId(), workingDirectory);

            var recordsByTitle = readRecords("presentation_assessments.csv").stream().collect(Collectors.toMap(record -> record.get("presentation_title"), Function.identity()));
            assertThat(recordsByTitle).containsOnlyKeys("Pass/fail talk", "Score talk", "Rubric talk");
            assertResult(recordsByTitle.get("Pass/fail talk"), "PASS_FAIL", "", "", "false", "");
            assertResult(recordsByTitle.get("Score talk"), "SCORE", "20.0", "12.0", "", "");
            assertResult(recordsByTitle.get("Rubric talk"), "RUBRIC", "", "", "", "72.5");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportPresentationRubricRatings() throws IOException {
            userUtilService.addUsers(TEST_PREFIX + "other", 1, 0, 0, 0);
            User otherUser = userUtilService.getUserByLogin(TEST_PREFIX + "otherstudent1");
            var assessment = createAssessment("Rubric talk", PresentationGradingMethod.RUBRIC);
            List<PresentationRubricCriterion> criteria = createRubric(assessment);
            var instance = createInstance(testUser, assessment, null, null);
            // Rated in reverse order, so that the export has to sort them by the rubric
            rate(instance, criteria.get(2), 1, "Too much text");
            rate(instance, criteria.get(1), 2, null);
            rate(instance, criteria.get(0), 3, "Clear structure");
            var otherInstance = createInstance(otherUser, assessment, null, null);
            rate(otherInstance, criteria.get(0), 0, "Comment about somebody else");

            dataExportPresentationAssessmentService.createPresentationAssessmentExport(testUser.getId(), workingDirectory);

            assertThat(Files.readString(workingDirectory.resolve("presentation_rubric_ratings.csv"))).doesNotContain("Comment about somebody else");
            var records = readRecords("presentation_rubric_ratings.csv");
            assertThat(records).extracting(record -> record.get("course_title")).containsOnly(testCourse.getTitle());
            assertThat(records).extracting(record -> record.get("presentation_title")).containsOnly("Rubric talk");
            assertThat(records).extracting(record -> record.get("presentation_date")).allMatch(date -> date.startsWith("2026-01-15T10:30"));
            assertThat(records).extracting(record -> record.get("criterion_name")).containsExactly("Content", "Delivery", "Slides");
            assertThat(records).extracting(record -> record.get("weight")).containsExactly("50", "30", "20");
            assertThat(records).extracting(record -> record.get("scale")).containsExactly("FIVE_POINT", "THREE_POINT", "FIVE_POINT");
            // Levels are stored from position 0 but exported from value 1, as they are shown
            assertThat(records).extracting(record -> record.get("level_value")).containsExactly("4", "3", "2");
            assertThat(records).extracting(record -> record.get("comment")).containsExactly("Clear structure", "", "Too much text");
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportPresentationAssessmentsWithoutRubricRatingsCreatesNoRatingFile() throws IOException {
            createInstance(testUser, createAssessment("Score talk"), null, 12.0);

            dataExportPresentationAssessmentService.createPresentationAssessmentExport(testUser.getId(), workingDirectory);

            assertThat(workingDirectory.resolve("presentation_assessments.csv")).exists();
            assertThat(workingDirectory.resolve("presentation_rubric_ratings.csv")).doesNotExist();
        }

        private void assertResult(CSVRecord record, String gradingMethod, String maxPoints, String resultPoints, String passed, String rubricScore) {
            assertThat(record.get("grading_method")).isEqualTo(gradingMethod);
            assertThat(record.get("max_points")).isEqualTo(maxPoints);
            assertThat(record.get("result_points")).isEqualTo(resultPoints);
            assertThat(record.get("passed")).isEqualTo(passed);
            assertThat(record.get("rubric_score")).isEqualTo(rubricScore);
        }

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportPresentationAssessmentsWithNoData() throws IOException {
            dataExportPresentationAssessmentService.createPresentationAssessmentExport(testUser.getId(), workingDirectory);

            assertThat(workingDirectory.resolve("presentation_assessments.csv")).doesNotExist();
        }
    }

    @Nested
    class ConversationParticipationsExportTest {

        @Test
        @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
        void testExportConversationParticipationsWithNoData() throws IOException {
            // Run export with no conversation participations
            dataExportCommunicationDataService.createCommunicationDataExport(testUser.getId(), workingDirectory);

            // Verify no file is created when there are no conversation participations
            Path conversationFile = workingDirectory.resolve("conversation_participations.csv");
            assertThat(conversationFile).doesNotExist();
        }

    }
}
