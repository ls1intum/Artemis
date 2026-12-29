package de.tum.cit.aet.artemis.admin.service.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.admin.domain.DataExport;
import de.tum.cit.aet.artemis.admin.domain.DataExportState;
import de.tum.cit.aet.artemis.admin.domain.LLMServiceType;
import de.tum.cit.aet.artemis.admin.dto.LLMRequestDTO;
import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.util.CourseUtilService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.fileupload.util.ZipFileTestUtilService;
import de.tum.cit.aet.artemis.iris.domain.message.IrisMessageSender;
import de.tum.cit.aet.artemis.iris.domain.message.IrisTextMessageContent;
import de.tum.cit.aet.artemis.iris.domain.session.IrisChatSession;
import de.tum.cit.aet.artemis.iris.dto.export.IrisChatSessionExportDTO;
import de.tum.cit.aet.artemis.iris.dto.export.IrisMessageExportDTO;
import de.tum.cit.aet.artemis.iris.repository.IrisSessionRepository;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class CourseExamExportServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "exam_export";

    @Value("${artemis.submission-export-path}")
    private Path submissionExportPath;

    @Autowired
    private CourseUtilService courseUtilService;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private CourseExamExportService courseExamExportService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private IrisSessionRepository irisSessionRepository;

    @Autowired
    private LLMTokenUsageService llmTokenUsageService;

    @Autowired
    private ZipFileTestUtilService zipFileTestUtilService;

    @Autowired
    private DataExportCreationService dataExportCreationService;

    @BeforeEach
    void setup() {
        // setup users
        userUtilService.addUsers(TEST_PREFIX, 2, 3, 0, 1);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportCourseForArchiveExams() throws IOException {
        var course = courseUtilService.createEnrolledCourseWithExamExercisesAndSubmissions(TEST_PREFIX);
        var exam = examRepository.findByCourseId(course.getId()).stream().findFirst().orElseThrow();
        List<String> exportErrors = new ArrayList<>();
        assertThatNoException().isThrownBy(() -> courseExamExportService.exportExam(exam, submissionExportPath, exportErrors));

        assertThat(exportErrors).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testExportCourseForArchive() throws IOException {
        // Add tutor for complaint response — created before course so prefix enrollment picks them up
        userUtilService.createAndSaveUser(TEST_PREFIX + "tutor5");

        var course = courseUtilService.createEnrolledCourseWithExamExercisesAndSubmissions(TEST_PREFIX);
        var courseWithExercises = courseUtilService.addEnrolledCourseWithExercisesAndSubmissions(TEST_PREFIX, "", 3, 2, 1, 1, true, 1, "");
        var exercises = courseWithExercises.getExercises();
        exercises.forEach(exercise -> {
            exercise.setCourse(course);
        });
        exerciseRepository.saveAll(exercises);
        course.setExercises(courseWithExercises.getExercises());
        courseRepository.save(course);

        List<String> exportErrors = new ArrayList<>();
        assertThatNoException().isThrownBy(() -> courseExamExportService.exportCourseForArchive(course, submissionExportPath, exportErrors, Map.of()));

        assertThat(exportErrors).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void irisConversationsStayInThePersonalExportOnly(@TempDir Path outputDirectory) throws IOException {
        var course = courseUtilService.createEnrolledCourseWithTextExercise(TEST_PREFIX);
        var student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var session = new IrisChatSession(course, student);
        session.setTitle("Private Iris session title");
        String questionText = "Private student question";
        String replyText = "Private Iris reply";
        var question = session.newMessage();
        question.setSender(IrisMessageSender.USER);
        question.addContent(new IrisTextMessageContent(questionText));
        var reply = session.newMessage();
        reply.setSender(IrisMessageSender.LLM);
        reply.addContent(new IrisTextMessageContent(replyText));
        session.setMessages(List.of(question, reply));
        irisSessionRepository.save(session);
        var request = new LLMRequestDTO("test-model", 100, 20, "IRIS_CHAT_COURSE_MESSAGE");
        llmTokenUsageService.saveLLMTokenUsage(List.of(request), LLMServiceType.IRIS, builder -> builder.withCourse(course.getId()));

        var errors = new ArrayList<String>();
        var archive = courseExamExportService.exportCourseForArchive(course, outputDirectory, errors, Map.of()).orElseThrow();
        assertThat(errors).isEmpty();
        var extracted = zipFileTestUtilService.extractZipFileRecursively(archive.toString());
        try (var paths = Files.walk(extracted)) {
            var files = paths.filter(Files::isRegularFile).toList();
            assertThat(files).extracting(path -> path.getFileName().toString()).contains("participation-results.csv", "llm-token-usage.csv").doesNotContain("iris-sessions.json",
                    "iris_chat_sessions.json");
            var usage = files.stream().filter(file -> file.endsWith("student-data/llm-token-usage.csv")).findFirst().orElseThrow();
            assertThat(Files.readString(usage)).contains("IRIS_CHAT_COURSE_MESSAGE,100,20");
            for (var file : files) {
                assertThat(Files.readString(file)).as(file.toString()).doesNotContain(session.getTitle(), questionText, replyText, "\"sessionId\"");
            }
        }

        var personalExport = new DataExport();
        personalExport.setUser(student);
        personalExport.setDataExportState(DataExportState.REQUESTED);
        assertThat(dataExportCreationService.createDataExport(personalExport)).isTrue();
        try (var zip = new ZipFile(personalExport.getFilePath())) {
            var irisFile = zip.getEntry("iris_chat_sessions.json");
            assertThat(irisFile).isNotNull();
            var sessions = JsonObjectMapper.get().readValue(zip.getInputStream(irisFile), IrisChatSessionExportDTO[].class);
            assertThat(sessions).filteredOn(chat -> chat.sessionId().equals(session.getId())).singleElement().satisfies(chat -> {
                assertThat(chat.userId()).isEqualTo(student.getId());
                assertThat(chat.messages()).extracting(IrisMessageExportDTO::content).containsExactly(questionText, replyText);
            });
        }
        finally {
            Files.deleteIfExists(Path.of(personalExport.getFilePath()));
        }
    }
}
