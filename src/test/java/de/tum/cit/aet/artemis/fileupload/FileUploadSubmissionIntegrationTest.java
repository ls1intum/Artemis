package de.tum.cit.aet.artemis.fileupload;

import static de.tum.cit.aet.artemis.core.config.Constants.ARTEMIS_FILE_PATH_PREFIX;
import static de.tum.cit.aet.artemis.core.util.TestResourceUtils.HalfSecond;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.within;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.domain.CourseRole;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.util.FilePathConverter;
import de.tum.cit.aet.artemis.core.util.PublicFileUrl;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.participation.Participation;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.service.SubmissionDeletionService;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionDTO;
import de.tum.cit.aet.artemis.fileupload.dto.FileUploadSubmissionInputDTO;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;

class FileUploadSubmissionIntegrationTest extends AbstractFileUploadIntegrationTest {

    private static final String TEST_PREFIX = "fileuploadsubmission";

    private FileUploadExercise releasedFileUploadExercise;

    private FileUploadExercise finishedFileUploadExercise;

    private FileUploadExercise assessedFileUploadExercise;

    private FileUploadExercise noDueDateFileUploadExercise;

    private FileUploadSubmission submittedFileUploadSubmission;

    private FileUploadSubmission notSubmittedFileUploadSubmission;

    private FileUploadSubmission lateFileUploadSubmission;

    // Measured baseline for the file upload submit endpoint; upper bound, so a new query fails the build.
    private static final int FILE_UPLOAD_SUBMIT_QUERY_COUNT = 9;

    private final MockMultipartFile validFile = new MockMultipartFile("file", "file.png", "application/json", "some data".getBytes());

    private StudentParticipation participation;

    @Autowired
    private SubmissionDeletionService submissionDeletionService;

    @BeforeEach
    void initTestCase() {
        userUtilService.addUsers(TEST_PREFIX, 3, 1, 0, 1);
        Course course = fileUploadExerciseUtilService.addEnrolledCourseWithFourFileUploadExercise(TEST_PREFIX);
        releasedFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "released");
        finishedFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "finished");
        assessedFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "assessed");
        noDueDateFileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "noDueDate");
        submittedFileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        notSubmittedFileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(false);
        lateFileUploadSubmission = ParticipationFactory.generateLateFileUploadSubmission();
        participationUtilService.createAndSaveParticipationForExercise(releasedFileUploadExercise, TEST_PREFIX + "student3");
        participation = participationUtilService.createAndSaveParticipationForExercise(finishedFileUploadExercise, TEST_PREFIX + "student3");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3")
    void submitFileUploadSubmission() throws Exception {
        submitFile("file.png", "file.png", MediaType.IMAGE_PNG);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3")
    void testRepositoryMethods() {
        assertThatExceptionOfType(EntityNotFoundException.class).isThrownBy(() -> fileUploadSubmissionRepository.findByIdElseThrow(Long.MAX_VALUE));

        assertThatExceptionOfType(EntityNotFoundException.class)
                .isThrownBy(() -> fileUploadSubmissionRepository.findByIdWithEagerResultAndFeedbackAndAssessorAndAssessmentNoteAndParticipationResultsElseThrow(Long.MAX_VALUE));

        assertThatExceptionOfType(EntityNotFoundException.class)
                .isThrownBy(() -> fileUploadSubmissionRepository.findByIdWithEagerResultAndAssessorAndFeedbackElseThrow(Long.MAX_VALUE));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3")
    void submitFileUploadSubmissionWithShortName() throws Exception {
        submitFile(".png", "file.png", MediaType.IMAGE_PNG);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3")
    void submitFileUploadSubmissionWithDoubleBackslash() throws Exception {
        submitFile("file\\file.png", "file.png", MediaType.IMAGE_PNG);
    }

    @ParameterizedTest
    @ValueSource(strings = { "file.png", "renamed.png" })
    @WithMockUser(username = TEST_PREFIX + "student3")
    void replaceFileOnExistingSubmission(String filename) throws Exception {
        long exerciseId = releasedFileUploadExercise.getId();
        var first = performInitialSubmission(exerciseId, submittedFileUploadSubmission, "file.png");
        request.performMvcRequest(get(ARTEMIS_FILE_PATH_PREFIX + first.filePath())).andExpect(status().isOk()).andExpect(content().bytes(validFile.getBytes()));

        var replacement = new MockMultipartFile("file", filename, "image/png", new byte[] { 1, 2, 3 });
        var input = new FileUploadSubmissionInputDTO(first.id(), true, exerciseId);
        var updated = request.postWithMultipartFile("/api/fileupload/exercises/" + exerciseId + "/file-upload-submissions", input, "submission", replacement,
                FileUploadSubmissionDTO.class, HttpStatus.OK);

        assertThat(updated.id()).isEqualTo(first.id());
        assertThat(updated.filePath()).isEqualTo(new PublicFileUrl.FileUploadSubmission(exerciseId, first.id(), filename).clientPath());
        request.performMvcRequest(get(ARTEMIS_FILE_PATH_PREFIX + updated.filePath())).andExpect(status().isOk()).andExpect(content().bytes(replacement.getBytes()));
        if (!updated.filePath().equals(first.filePath())) {
            Path oldFile = FilePathConverter.buildFileUploadSubmissionPath(exerciseId, first.id()).resolve("file.png");
            assertThat(oldFile).doesNotExist();

            var restored = new MockMultipartFile("file", "file.png", "image/png", new byte[] { 4, 5, 6 });
            var restoredSubmission = request.postWithMultipartFile("/api/fileupload/exercises/" + exerciseId + "/file-upload-submissions", input, "submission", restored,
                    FileUploadSubmissionDTO.class, HttpStatus.OK);
            assertThat(restoredSubmission.filePath()).isEqualTo(first.filePath());
            request.performMvcRequest(get(ARTEMIS_FILE_PATH_PREFIX + first.filePath())).andExpect(status().isOk()).andExpect(content().bytes(restored.getBytes()));
        }
    }

    @Test
    @WithMockUser(TEST_PREFIX + "student3")
    void submitFileSpecialExtensions() throws Exception {
        fileUploadExerciseUtilService.updateFilePattern(releasedFileUploadExercise.getId(), "ipynb");
        submitFile("test.ipynb", "test.ipynb", MediaType.APPLICATION_OCTET_STREAM);
    }

    @Test
    @WithMockUser(TEST_PREFIX + "student3")
    void submitFileWithAFilePatternThatRepeatsAnEnding() throws Exception {
        // The exercise validation accepts a pattern that names the same ending twice, so the check on submission has
        // to tolerate the duplicate rather than reject an upload that the pattern allows.
        fileUploadExerciseUtilService.updateFilePattern(releasedFileUploadExercise.getId(), "png,png");

        submitFile("file.png", "file.png", MediaType.IMAGE_PNG);
    }

    private void submitFile(String filename, String expectedFilename, MediaType expectedMediaType) throws Exception {
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(false);
        FileUploadSubmissionDTO returnedSubmission = performInitialSubmission(releasedFileUploadExercise.getId(), submission, filename);
        Path actualFilePath = FilePathConverter.buildFileUploadSubmissionPath(releasedFileUploadExercise.getId(), returnedSubmission.id()).resolve(expectedFilename);

        String publicFilePath = new PublicFileUrl.FileUploadSubmission(releasedFileUploadExercise.getId(), returnedSubmission.id(), actualFilePath.getFileName().toString())
                .clientPath();
        assertThat(returnedSubmission).as("submission correctly posted").isNotNull();
        assertThat(returnedSubmission.filePath()).isEqualTo(publicFilePath);
        assertThat(returnedSubmission.participation().isOwner()).isTrue();
        assertThat(returnedSubmission.results()).isNullOrEmpty();
        var fileBytes = Files.readAllBytes(actualFilePath);
        assertThat(fileBytes.length > 0).as("Stored file has content").isTrue();

        String requestUrl = "%s%s".formatted(ARTEMIS_FILE_PATH_PREFIX, returnedSubmission.filePath());
        MvcResult file = request.performMvcRequest(get(requestUrl)).andExpect(status().isOk()).andExpect(content().contentType(expectedMediaType)).andReturn();
        assertThat(file.getResponse().getContentAsByteArray()).isEqualTo(validFile.getBytes());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void submitFileUploadSubmission_wrongExercise() throws Exception {
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(false);
        var file = new MockMultipartFile("file", "file.png", "application/json", "some data".getBytes());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submission, releasedFileUploadExercise.getId()), "submission", file, FileUploadSubmissionDTO.class, HttpStatus.FAILED_DEPENDENCY);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void submitFileUploadSubmission_withoutParticipation() throws Exception {
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(false);
        var file = new MockMultipartFile("file", "file.png", "application/json", "some data".getBytes());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submission, releasedFileUploadExercise.getId()), "submission", file, FileUploadSubmissionDTO.class, HttpStatus.FAILED_DEPENDENCY);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void practiceExamExerciseSubmission_withoutParticipation() throws Exception {
        var user = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        var course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course = examUtilService.createCourseWithExamAndExerciseGroupAndExercises(course, user);

        var exam = examRepository.findByCourseId(course.getId()).getFirst();
        var fileUploadExercise = examRepository.findAllExercisesWithDetailsByExamId(exam.getId()).stream().filter(ex -> ex instanceof FileUploadExercise).findFirst().orElseThrow();

        StudentExam studentExam = examUtilService.addStudentExamWithUser(exam, user);
        studentExam.addExercise(fileUploadExercise);
        studentExamTestRepository.save(studentExam);

        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(false);
        var file = new MockMultipartFile("file", "file.pdf", "application/json", "some data".getBytes());
        request.postWithMultipartFile("/api/fileupload/exercises/" + fileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submission, fileUploadExercise.getId()), "submission", file, FileUploadSubmissionDTO.class, HttpStatus.FAILED_DEPENDENCY);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3")
    void submitFileUploadSubmission_emptyFileContent() throws Exception {
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(false);
        var file = new MockMultipartFile("file", "file.png", "application/json", (byte[]) null);
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submission, releasedFileUploadExercise.getId()), "submission", file, FileUploadSubmissionDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void setSubmittedFileUploadSubmission_incorrectFileType() throws Exception {
        FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmission(false);
        var file = new MockMultipartFile("file", "file.txt", "application/json", "some data".getBytes());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submission, releasedFileUploadExercise.getId()), "submission", file, FileUploadSubmissionDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getAllSubmissionsOfExercise() throws Exception {
        FileUploadSubmission submission1 = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, notSubmittedFileUploadSubmission,
                TEST_PREFIX + "student1");
        FileUploadSubmission submission2 = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student2");

        List<FileUploadSubmissionDTO> submissions = assertThatDb(
                () -> request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions", HttpStatus.OK, FileUploadSubmissionDTO.class))
                .hasBeenCalledAtMostTimes(9);

        assertThat(submissions).extracting(FileUploadSubmissionDTO::id).containsExactlyInAnyOrder(submission1.getId(), submission2.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void cannotSeeStudentDetailsInSubmissionListAsTutor() throws Exception {
        FileUploadSubmission submission1 = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(releasedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");

        List<FileUploadSubmissionDTO> submissions = request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions/assessed-by-me",
                HttpStatus.OK, FileUploadSubmissionDTO.class);

        assertThat(submissions).as("one file upload submission was found").hasSize(1);
        assertThat(submissions.getFirst().id()).as("correct file upload submission was found").isEqualTo(submission1.getId());
        assertThat(submissions.getFirst().participation().participantName()).as("contains no student details").isNull();
        assertThat(submissions.getFirst().participation().participantIdentifier()).as("contains no student details").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void canSeeStudentDetailsInSubmissionListAsInstructor() throws Exception {
        FileUploadSubmission submission1 = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1");

        List<FileUploadSubmissionDTO> submissions = request.getList(
                "/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions?submittedOnly=true", HttpStatus.OK, FileUploadSubmissionDTO.class);

        assertThat(submissions).as("one file upload submission was found").hasSize(1);
        assertThat(submissions.getFirst().id()).as("correct file upload submission was found").isEqualTo(submission1.getId());
        assertThat(submissions.getFirst().participation().participantIdentifier()).as("contains student details").isEqualTo(TEST_PREFIX + "student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getAllSubmissionsOfExerciseAsStudent() throws Exception {
        fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1");

        request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions", HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getAllSubmittedSubmissionsOfExercise() throws Exception {
        FileUploadSubmission submission1 = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1");
        fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, notSubmittedFileUploadSubmission, TEST_PREFIX + "student2");

        List<FileUploadSubmissionDTO> submissions = request.getList(
                "/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions?submittedOnly=true", HttpStatus.OK, FileUploadSubmissionDTO.class);

        assertThat(submissions).extracting(FileUploadSubmissionDTO::id).containsExactly(submission1.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSubmissionWithoutAssessmentWithoutSubmission() throws Exception {
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        FileUploadSubmissionDTO storedSubmission = assertThatDb(
                () -> request.get("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment", HttpStatus.OK,
                        FileUploadSubmissionDTO.class))
                .hasBeenCalledAtMostTimes(7);

        assertThat(storedSubmission).as("no submission eligible for new assessment").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSubmissionWithoutAssessment() throws Exception {
        FileUploadSubmission submission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1");
        fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, lateFileUploadSubmission, TEST_PREFIX + "student2"); // tests prioritizing in-time
        // submissions over late
        // submissions

        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        assertThat(submittedFileUploadSubmission.getSubmissionDate()).as("first submission is in-time").isBefore(releasedFileUploadExercise.getDueDate());
        assertThat(lateFileUploadSubmission.getSubmissionDate()).as("second submission is late").isAfter(releasedFileUploadExercise.getDueDate());

        FileUploadSubmissionDTO storedSubmission = request.get("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment",
                HttpStatus.OK, FileUploadSubmissionDTO.class);

        assertThat(storedSubmission.id()).as("in-time submission was found").isEqualTo(submission.getId());
        assertThat(storedSubmission.submissionDate()).as("submission date is correct").isCloseTo(submission.getSubmissionDate(), HalfSecond());
        assertThat(storedSubmission.results()).as("result is not set").isNullOrEmpty();
        assertThat(storedSubmission.participation().exercise().exampleSolution()).isEqualTo(releasedFileUploadExercise.getExampleSolution());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getLateSubmissionWithoutAssessment() throws Exception {
        fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1");
        FileUploadSubmission lateSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, lateFileUploadSubmission, TEST_PREFIX + "student1");

        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        assertThat(submittedFileUploadSubmission.getSubmissionDate()).as("first submission is in-time").isBefore(releasedFileUploadExercise.getDueDate());
        assertThat(lateFileUploadSubmission.getSubmissionDate()).as("second submission is late").isAfter(releasedFileUploadExercise.getDueDate());

        FileUploadSubmissionDTO storedSubmission = request.get("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment",
                HttpStatus.OK, FileUploadSubmissionDTO.class);

        assertThat(storedSubmission.id()).as("submission was found").isEqualTo(lateSubmission.getId());
        assertThat(storedSubmission.results()).as("result is not set").isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetLateSubmissionWithoutAssessmentLock() throws Exception {

        fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "tutor1");
        FileUploadSubmission lateSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, lateFileUploadSubmission, TEST_PREFIX + "student1");

        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        assertThat(submittedFileUploadSubmission.getSubmissionDate()).as("first submission is in-time").isBefore(releasedFileUploadExercise.getDueDate());
        assertThat(lateFileUploadSubmission.getSubmissionDate()).as("second submission is late").isAfter(releasedFileUploadExercise.getDueDate());

        FileUploadSubmissionDTO storedSubmission = request.postWithoutBody(
                "/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment/lock", HttpStatus.OK,
                FileUploadSubmissionDTO.class);

        assertThat(storedSubmission.id()).as("submission was found").isEqualTo(lateSubmission.getId());
        assertThat(storedSubmission.results()).as("result is set").isNotEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testGetSubmissionWithoutAssessmentWithoutSubmissionLock() throws Exception {
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        FileUploadSubmissionDTO storedSubmission = request.postWithoutBody(
                "/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment/lock", HttpStatus.NOT_FOUND,
                FileUploadSubmissionDTO.class);

        assertThat(storedSubmission).as("no submission present and therefore none locked").isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getFileUploadSubmissionWithoutAssessment_asStudent_forbidden() throws Exception {
        fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1");
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        request.get("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getFileUploadSubmissionWithoutAssessment_inFuture() throws Exception {
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().plusHours(1));

        request.get("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submission-without-assessment", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getFileUploadSubmissionWithoutAssessment_wrongExerciseType() throws Exception {
        Course course = modelingExerciseUtilService.addEnrolledCourseWithOneModelingExercise("ClassDiagram", TEST_PREFIX);
        ModelingExercise modelingExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");
        request.get("/api/fileupload/exercises/" + modelingExercise.getId() + "/file-upload-submission-without-assessment", HttpStatus.BAD_REQUEST, FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(releasedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", feedbacks);
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + fileUploadSubmission.getParticipation().getId() + "/file-upload-editor", HttpStatus.OK,
                FileUploadSubmissionDTO.class);
        assertThat(submission).isNotNull();
        assertThat(submission.results()).isNullOrEmpty();
        assertThat(submission.submitted()).isTrue();
        assertThat(submission.participation().isOwner()).isTrue();
        assertThat(submission.participation().exercise().isAtLeastTutor()).isFalse();
        assertThat(submission.participation().exercise().isAtLeastEditor()).isFalse();
        assertThat(submission.participation().exercise().isAtLeastInstructor()).isFalse();
        assertThat(submission.participation().exercise().exampleSolution()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_ofExamExerciseOnlyOnceTheExamContentIsAvailable() throws Exception {
        FileUploadExercise notStarted = fileUploadExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneFileUploadExercise(TEST_PREFIX, false);
        Participation early = participationUtilService.createAndSaveParticipationForExercise(notStarted, TEST_PREFIX + "student1");
        request.get("/api/fileupload/participations/" + early.getId() + "/file-upload-editor", HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);

        FileUploadExercise started = fileUploadExerciseUtilService.addEnrolledCourseExamExerciseGroupWithOneFileUploadExercise(TEST_PREFIX, true);
        Participation running = participationUtilService.createAndSaveParticipationForExercise(started, TEST_PREFIX + "student1");
        request.get("/api/fileupload/participations/" + running.getId() + "/file-upload-editor", HttpStatus.OK, FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_latestSubmissionOfParticipationNull() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(finishedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", feedbacks);
        Participation participation = fileUploadSubmission.getParticipation();
        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + participation.getId() + "/file-upload-editor", HttpStatus.OK,
                FileUploadSubmissionDTO.class);
        assertThat(submission).isNotNull();
        assertThat(submission.results()).isNullOrEmpty();
        assertThat(submission.submitted()).isTrue();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_withoutFinishedAssessment() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(finishedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", feedbacks);
        assertThat(fileUploadSubmission.getLatestResult()).isNotNull();
        exerciseUtilService.updateResultCompletionDate(fileUploadSubmission.getLatestResult().getId(), null);

        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + fileUploadSubmission.getParticipation().getId() + "/file-upload-editor", HttpStatus.OK,
                FileUploadSubmissionDTO.class);
        assertThat(submission.results()).isNullOrEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_wrongStudent() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(releasedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student2", TEST_PREFIX + "tutor1", feedbacks);
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));

        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + fileUploadSubmission.getParticipation().getId() + "/file-upload-editor",
                HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
        assertThat(submission).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_wrongExerciseType() throws Exception {
        Course course = modelingExerciseUtilService.addEnrolledCourseWithOneModelingExercise("ClassDiagram", TEST_PREFIX);
        ModelingExercise modelingExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");
        Participation modelingExerciseParticipation = participationUtilService.createAndSaveParticipationForExercise(modelingExercise, TEST_PREFIX + "student1");
        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + modelingExerciseParticipation.getId() + "/file-upload-editor", HttpStatus.BAD_REQUEST,
                FileUploadSubmissionDTO.class);
        assertThat(submission).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_wrongParticipationId() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(releasedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student2", TEST_PREFIX + "tutor1", feedbacks);
        exerciseUtilService.updateExerciseDueDate(releasedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));
        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + (fileUploadSubmission.getParticipation().getId() + 1) + "/file-upload-editor",
                HttpStatus.NOT_FOUND, FileUploadSubmissionDTO.class);
        assertThat(submission).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1")
    void getDataForFileUpload_afterAssessmentDueDate_showsFeedback() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        List<Feedback> feedbacks = ParticipationFactory.generateFeedback();
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", feedbacks);

        FileUploadSubmissionDTO submission = request.get("/api/fileupload/participations/" + fileUploadSubmission.getParticipation().getId() + "/file-upload-editor", HttpStatus.OK,
                FileUploadSubmissionDTO.class);
        assertThat(submission).isNotNull();
        assertThat(submission.results()).hasSize(1);
        assertThat(submission.submitted()).isTrue();
        assertThat(submission.results().getFirst().feedbacks()).hasSameSizeAs(feedbacks);
        assertThat(submission.results().getFirst().assessor()).as("students should not see the assessor information").isNull();

        var course = submission.participation().exercise().course();
        var expectedCourse = assessedFileUploadExercise.getCourseViaExerciseGroupOrCourseMember();
        assertThat(course.id()).isEqualTo(expectedCourse.getId());
        assertThat(course.maxComplaints()).isEqualTo(expectedCourse.getMaxComplaints());
        assertThat(course.maxTeamComplaints()).isEqualTo(expectedCourse.getMaxTeamComplaints());
        assertThat(course.maxComplaintTimeDays()).isEqualTo(expectedCourse.getMaxComplaintTimeDays());
        assertThat(course.maxRequestMoreFeedbackTimeDays()).isEqualTo(expectedCourse.getMaxRequestMoreFeedbackTimeDays());
        assertThat(course.maxComplaintTextLimit()).isEqualTo(expectedCourse.getMaxComplaintTextLimit());
        assertThat(course.maxComplaintResponseTextLimit()).isEqualTo(expectedCourse.getMaxComplaintResponseTextLimit());
        assertThat(course.complaintsEnabled()).isEqualTo(expectedCourse.getComplaintsEnabled());
        assertThat(course.requestMoreFeedbackEnabled()).isEqualTo(expectedCourse.getRequestMoreFeedbackEnabled());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_afterDueDate_forbidden() throws Exception {
        participation.setInitializationDate(ZonedDateTime.now().minusDays(2));
        participationRepository.save(participation);
        request.postWithMultipartFile("/api/fileupload/exercises/" + finishedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, finishedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_existingSubmissionIdFromSameExercise_allowed() throws Exception {
        FileUploadSubmissionDTO submission = performInitialSubmission(releasedFileUploadExercise.getId(), submittedFileUploadSubmission, validFile.getOriginalFilename());
        FileUploadSubmissionInputDTO input = new FileUploadSubmissionInputDTO(submission.id(), submission.submitted(), releasedFileUploadExercise.getId());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions", input, "submission", validFile,
                FileUploadSubmissionDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_bodyExerciseIdDoesNotMatchPath_badRequest() throws Exception {
        FileUploadSubmissionInputDTO input = new FileUploadSubmissionInputDTO(null, submittedFileUploadSubmission.isSubmitted(), finishedFileUploadExercise.getId());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions", input, "submission", validFile,
                FileUploadSubmissionDTO.class, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_existingSubmissionIdFromDifferentExercise_badRequest() throws Exception {
        FileUploadSubmissionDTO submission = performInitialSubmission(releasedFileUploadExercise.getId(), submittedFileUploadSubmission, validFile.getOriginalFilename());
        FileUploadSubmissionInputDTO input = new FileUploadSubmissionInputDTO(submission.id(), submission.submitted(), finishedFileUploadExercise.getId());
        request.postWithMultipartFile("/api/fileupload/exercises/" + finishedFileUploadExercise.getId() + "/file-upload-submissions", input, "submission", validFile,
                FileUploadSubmissionDTO.class, HttpStatus.BAD_REQUEST);

        assertThat(fileUploadSubmissionRepository.findWithTeamStudentsAndParticipationAndExerciseByIdAndExerciseId(submission.id(), releasedFileUploadExercise.getId()))
                .isPresent();
        assertThat(fileUploadSubmissionRepository.findWithTeamStudentsAndParticipationAndExerciseByIdAndExerciseId(submission.id(), finishedFileUploadExercise.getId())).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_existingSubmissionIdFromAnotherStudent_forbiddenBeforeExerciseValidation() throws Exception {
        FileUploadSubmission otherStudentsSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise,
                ParticipationFactory.generateFileUploadSubmission(true), TEST_PREFIX + "student2");
        FileUploadSubmissionInputDTO input = new FileUploadSubmissionInputDTO(otherStudentsSubmission.getId(), otherStudentsSubmission.isSubmitted(),
                finishedFileUploadExercise.getId());

        request.postWithMultipartFile("/api/fileupload/exercises/" + finishedFileUploadExercise.getId() + "/file-upload-submissions", input, "submission", validFile,
                FileUploadSubmissionDTO.class, HttpStatus.FORBIDDEN);
    }

    /**
     * Guards the file upload submit endpoint, which the exam simulation drives once per student per file upload
     * exercise. Measured baseline as an upper bound, so a new query fails the build.
     */
    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void testSubmitFileUploadQueryCount() throws Exception {
        assertThatDb(() -> request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(notSubmittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK))
                .hasBeenCalledAtMostTimes(FILE_UPLOAD_SUBMIT_QUERY_COUNT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_beforeDueDate_allowed() throws Exception {
        FileUploadSubmissionDTO submission = request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(notSubmittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK);

        assertThat(submission.submissionDate()).isCloseTo(ZonedDateTime.now(), within(500, ChronoUnit.MILLIS));
        assertThat(submission.participation().initializationState()).isEqualTo(InitializationState.FINISHED);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_tooLarge() throws Exception {
        char[] charsOK = new char[(int) (Constants.MAX_SUBMISSION_FILE_SIZE)];
        Arrays.fill(charsOK, 'a'); // each letter takes exactly one byte
        final MockMultipartFile okFile = new MockMultipartFile("file", "file.png", "application/json", new String(charsOK).getBytes());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", okFile, FileUploadSubmissionDTO.class, HttpStatus.OK);

        char[] charsTooLarge = new char[(int) (Constants.MAX_SUBMISSION_FILE_SIZE + 1)];
        Arrays.fill(charsTooLarge, 'a'); // each letter takes exactly one byte
        final MockMultipartFile tooLargeFile = new MockMultipartFile("file", "file.png", "application/json", new String(charsTooLarge).getBytes());
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", tooLargeFile, FileUploadSubmissionDTO.class,
                HttpStatus.CONTENT_TOO_LARGE);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_afterDueDate() throws Exception {
        StudentParticipation studentParticipation = participationUtilService.createAndSaveParticipationForExerciseInTheFuture(releasedFileUploadExercise, TEST_PREFIX + "student3");
        submittedFileUploadSubmission.setParticipation(studentParticipation);
        request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_withoutDueDate() throws Exception {
        StudentParticipation studentParticipation = participationUtilService.createAndSaveParticipationForExerciseInTheFuture(noDueDateFileUploadExercise,
                TEST_PREFIX + "student3");
        submittedFileUploadSubmission.setParticipation(studentParticipation);
        request.postWithMultipartFile("/api/fileupload/exercises/" + noDueDateFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, noDueDateFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_afterDueDateWithParticipationStartAfterDueDate_allowed() throws Exception {
        request.postWithMultipartFile("/api/fileupload/exercises/" + finishedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, finishedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void saveExercise_beforeDueDate() throws Exception {
        FileUploadSubmissionDTO storedSubmission = request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(notSubmittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK);
        assertThat(storedSubmission.submitted()).isTrue();

    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void saveExercise_afterDueDateWithParticipationStartAfterDueDate_allowed() throws Exception {
        FileUploadSubmissionDTO storedSubmission = request.postWithMultipartFile("/api/fileupload/exercises/" + finishedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(notSubmittedFileUploadSubmission, finishedFileUploadExercise.getId()), "submission", validFile, FileUploadSubmissionDTO.class, HttpStatus.OK);
        assertThat(storedSubmission.submitted()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student3", roles = "USER")
    void submitExercise_beforeDueDateSecondSubmission_allowed() throws Exception {
        var file = new MockMultipartFile("file", "ffile.png", "application/json", "some data".getBytes());
        FileUploadSubmissionDTO response = request.postWithMultipartFile("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions",
                submissionInput(submittedFileUploadSubmission, releasedFileUploadExercise.getId()), "submission", file, FileUploadSubmissionDTO.class, HttpStatus.OK);

        final var submissionInDb = fileUploadSubmissionRepository.findById(response.id());
        assertThat(submissionInDb).isPresent();
        assertThat(submissionInDb.get().getFilePath()).contains("ffile.png");
    }

    private FileUploadSubmissionDTO performInitialSubmission(Long exerciseId, FileUploadSubmission submission, String originalFilename) throws Exception {
        var file = new MockMultipartFile("file", originalFilename, "application/json", "some data".getBytes());
        return request.postWithMultipartFile("/api/fileupload/exercises/" + exerciseId + "/file-upload-submissions", submissionInput(submission, exerciseId), "submission", file,
                FileUploadSubmissionDTO.class, HttpStatus.OK);
    }

    private FileUploadSubmissionInputDTO submissionInput(FileUploadSubmission submission, Long exerciseId) {
        return new FileUploadSubmissionInputDTO(submission.getId(), submission.isSubmitted(), exerciseId);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSubmissionById_asTA() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");

        long submissionID = fileUploadSubmission.getId();
        FileUploadSubmissionDTO receivedSubmission = request.postWithoutBody("/api/fileupload/file-upload-submissions/" + submissionID + "/lock", HttpStatus.OK,
                FileUploadSubmissionDTO.class);

        assertThat(receivedSubmission.id()).isEqualTo(submissionID);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSubmissionByID_asTA_withResult() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");
        Participation studentParticipation = participationUtilService.createAndSaveParticipationForExercise(releasedFileUploadExercise, TEST_PREFIX + "student1");
        Result result = participationUtilService.addResultToSubmission(studentParticipation, fileUploadSubmission);

        long submissionID = fileUploadSubmission.getId();
        FileUploadSubmissionDTO receivedSubmission = request.postWithoutBody("/api/fileupload/file-upload-submissions/" + submissionID + "/lock", HttpStatus.OK,
                FileUploadSubmissionDTO.class);

        assertThat(receivedSubmission.id()).isEqualTo(submissionID);
        assertThat(receivedSubmission.results()).extracting(resultDTO -> resultDTO.id()).containsExactly(result.getId());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void getSubmissionById_asTA_withResult_wrongResultId() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");
        Participation studentParticipation = participationUtilService.createAndSaveParticipationForExercise(releasedFileUploadExercise, TEST_PREFIX + "student1");
        Result result = participationUtilService.addResultToSubmission(studentParticipation, fileUploadSubmission);

        long submissionID = fileUploadSubmission.getId();
        var params = new LinkedMultiValueMap<String, String>();
        params.add("resultId", String.valueOf(result.getId() + 1));
        FileUploadSubmissionDTO receivedSubmission = request.get("/api/fileupload/file-upload-submissions/" + submissionID, HttpStatus.BAD_REQUEST, FileUploadSubmissionDTO.class,
                params);

        assertThat(receivedSubmission).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void getSubmissionByID_asTA_withResultAndAssessor() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(releasedFileUploadExercise, fileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1");
        long submissionID = fileUploadSubmission.getId();
        FileUploadSubmissionDTO receivedSubmission = request.postWithoutBody("/api/fileupload/file-upload-submissions/" + submissionID + "/lock", HttpStatus.OK,
                FileUploadSubmissionDTO.class);

        assertThat(receivedSubmission.id()).isEqualTo(submissionID);
        assertThat(receivedSubmission.results()).hasSize(1);
        assertThat(receivedSubmission.results().getFirst().assessor().login()).as("latest result has assessor").isEqualTo(TEST_PREFIX + "tutor1");
        assertThat(receivedSubmission.participation().exercise().isAtLeastTutor()).isTrue();
        assertThat(receivedSubmission.participation().exercise().isAtLeastEditor()).isFalse();
        assertThat(receivedSubmission.participation().exercise().isAtLeastInstructor()).isFalse();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void getSubmissionByID_asStudent() throws Exception {
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        fileUploadSubmission = fileUploadExerciseUtilService.addFileUploadSubmission(releasedFileUploadExercise, fileUploadSubmission, TEST_PREFIX + "student1");

        long submissionID = fileUploadSubmission.getId();
        FileUploadSubmissionDTO receivedSubmission = request.postWithoutBody("/api/fileupload/file-upload-submissions/" + submissionID + "/lock", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);

        assertThat(receivedSubmission).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void deletingASubmissionDeletesItsUploadedFile() throws Exception {
        submittedFileUploadSubmission.setFilePath("file-upload-exercises/769/submissions/406062/Pinguin.pdf");
        participationUtilService.addSubmission(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1");
        Path file = submittedFileUploadSubmission.fileLocation().orElseThrow().path();
        FileUtils.writeStringToFile(file.toFile(), "answer", StandardCharsets.UTF_8);

        submissionDeletionService.delete(submittedFileUploadSubmission);

        assertThat(fileUploadSubmissionRepository.findAll()).doesNotContain(submittedFileUploadSubmission);
        await().untilAsserted(() -> assertThat(file).doesNotExist());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void aSubmissionWithoutItsFileCanBeDeleted() {
        submittedFileUploadSubmission.setFilePath("file-upload-exercises/769/submissions/406063/Missing.pdf");
        participationUtilService.addSubmission(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1");

        assertThatNoException().isThrownBy(() -> submissionDeletionService.delete(submittedFileUploadSubmission));

        assertThat(fileUploadSubmissionRepository.findAll()).doesNotContain(submittedFileUploadSubmission);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void submissionList_legacyFilterCannotBypassInstructorAuthorization() throws Exception {
        request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions?assessedByTutor=true", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);
        request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions?assessedByMe=true", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void submissionList_studentCannotAccessOwnAssessments() throws Exception {
        request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions/assessed-by-me", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submissionList_endpointDeterminesIdentityProjection() throws Exception {
        var own = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(releasedFileUploadExercise, submittedFileUploadSubmission, TEST_PREFIX + "student1",
                TEST_PREFIX + "instructor1");
        var other = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessor(releasedFileUploadExercise, ParticipationFactory.generateFileUploadSubmission(true),
                TEST_PREFIX + "student2", TEST_PREFIX + "tutor1");
        participationUtilService.addResultToSubmission(own, AssessmentType.AUTOMATIC_ATHENA);
        var all = request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions", HttpStatus.OK, FileUploadSubmissionDTO.class);
        assertThat(all).extracting(FileUploadSubmissionDTO::id).containsExactlyInAnyOrder(own.getId(), other.getId());

        var identified = request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions?assessedByMe=true", HttpStatus.OK,
                FileUploadSubmissionDTO.class);
        assertThat(identified).extracting(FileUploadSubmissionDTO::id).containsExactly(own.getId());
        assertThat(identified.getFirst().participation().participantIdentifier()).isEqualTo(TEST_PREFIX + "student1");

        var anonymous = request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions/assessed-by-me?assessorId=0", HttpStatus.OK,
                FileUploadSubmissionDTO.class);
        assertThat(anonymous).extracting(FileUploadSubmissionDTO::id).containsExactly(own.getId());
        assertThat(anonymous.getFirst().participation().id()).isEqualTo(identified.getFirst().participation().id());
        assertThat(anonymous.getFirst().results()).isNotEmpty();
        assertThat(anonymous.getFirst().results()).noneMatch(result -> result.assessmentType() == AssessmentType.AUTOMATIC_ATHENA);
        assertThat(identified.getFirst().results()).noneMatch(result -> result.assessmentType() == AssessmentType.AUTOMATIC_ATHENA);
        assertThat(anonymous.getFirst().participation().participantIdentifier()).isNull();
        assertThat(anonymous.getFirst().participation().participantName()).isNull();
    }

    @Test
    @WithMockUser(username = "foreign" + TEST_PREFIX + "tutor1", roles = "USER")
    void submissionList_foreignTutorCannotAccessEitherAudience() throws Exception {
        userUtilService.addUsers("foreign" + TEST_PREFIX, 0, 1, 0, 0);
        request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions", HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
        request.getList("/api/fileupload/exercises/" + releasedFileUploadExercise.getId() + "/file-upload-submissions/assessed-by-me", HttpStatus.FORBIDDEN,
                FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void ownerFileEditorNeverElevatesInstructorProjection() throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "instructor1", TEST_PREFIX + "tutor1", ParticipationFactory.generateFeedback());
        var url = "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-editor";
        var owner = request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class);
        assertThat(owner.results()).hasSize(1);
        assertThat(owner.results().getFirst().assessor()).isNull();
        var staff = request.get(url + "/for-staff", HttpStatus.OK, FileUploadSubmissionDTO.class);
        assertThat(staff.results().getFirst().assessor()).isNotNull();
        assertThat(staff.participation().exercise().isAtLeastInstructor()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(CourseRole.class)
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void fileEditorStaffReadsUseCurrentOwningCourseRole(CourseRole role) throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student2", TEST_PREFIX + "tutor1", ParticipationFactory.generateFeedback());
        var course = assessedFileUploadExercise.getCourseViaExerciseGroupOrCourseMember();
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, course, role);
        var url = "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-editor";
        request.get(url + "/for-staff", role == CourseRole.STUDENT ? HttpStatus.FORBIDDEN : HttpStatus.OK, FileUploadSubmissionDTO.class);
        request.get(url, HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
        userUtilService.unenrollUserFromCourse(caller, course);
        userUtilService.enrollUserInCourse(caller, courseUtilService.addEnrolledEmptyCourse("foreignfileeditor"), CourseRole.INSTRUCTOR);
        request.get(url + "/for-staff", HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileOwnerEditorRemainsAvailableAfterMembershipRevocation() throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "instructor1", TEST_PREFIX + "tutor1", ParticipationFactory.generateFeedback());
        var url = "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-editor";
        request.get(url + "/for-staff", HttpStatus.OK, FileUploadSubmissionDTO.class);
        userUtilService.unenrollUserFromCourse(userUtilService.getUserByLogin(TEST_PREFIX + "instructor1"), assessedFileUploadExercise.getCourseViaExerciseGroupOrCourseMember());
        var owner = request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class);
        assertThat(owner.results().getFirst().assessor()).isNull();
        request.get(url + "/for-staff", HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void fileStaffEditorDoesNotNameTheStudentForTutors() throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", ParticipationFactory.generateFeedback());
        var url = "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-editor/for-staff";
        var dto = request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class);
        assertThat(dto.participation().participantName()).isNull();
        assertThat(dto.participation().participantIdentifier()).isNull();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileStaffEditorNamesTheStudentForInstructors() throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", ParticipationFactory.generateFeedback());
        var url = "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-editor/for-staff";
        var dto = request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class);
        assertThat(dto.participation().participantIdentifier()).isEqualTo(TEST_PREFIX + "student1");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void fileStaffEditorRetainsResultTiming() throws Exception {
        var submission = fileUploadExerciseUtilService.saveFileUploadSubmissionWithResultAndAssessorFeedback(assessedFileUploadExercise, submittedFileUploadSubmission,
                TEST_PREFIX + "student1", TEST_PREFIX + "tutor1", ParticipationFactory.generateFeedback());
        var url = "/api/fileupload/participations/" + submission.getParticipation().getId() + "/file-upload-editor/for-staff";
        exerciseUtilService.updateAssessmentDueDate(assessedFileUploadExercise.getId(), ZonedDateTime.now().plusHours(1));
        assertThat(request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class).results()).isNullOrEmpty();
        exerciseUtilService.updateAssessmentDueDate(assessedFileUploadExercise.getId(), ZonedDateTime.now().minusHours(1));
        assertThat(request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class).results()).hasSize(1);
        var result = resultRepository.findByIdElseThrow(submission.getLatestResult().getId());
        result.setCompletionDate(null);
        resultRepository.save(result);
        assertThat(request.get(url, HttpStatus.OK, FileUploadSubmissionDTO.class).results()).isNullOrEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = CourseRole.class, names = { "STUDENT", "TEACHING_ASSISTANT", "INSTRUCTOR" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void fileStaffEditorAuthorizesOwningCourseBeforeExerciseType(CourseRole role) throws Exception {
        var owningCourse = modelingExerciseUtilService.addEnrolledCourseWithOneModelingExercise("ClassDiagram", TEST_PREFIX);
        var exercise = ExerciseUtilService.findModelingExerciseWithTitle(owningCourse.getExercises(), "ClassDiagram");
        var participation = participationUtilService.createAndSaveParticipationForExercise(exercise, TEST_PREFIX + "student2");
        var caller = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        userUtilService.unenrollUserFromCourse(caller, owningCourse);
        // The instructor case has membership only in another course.
        var membershipCourse = role == CourseRole.INSTRUCTOR ? assessedFileUploadExercise.getCourseViaExerciseGroupOrCourseMember() : owningCourse;
        userUtilService.unenrollUserFromCourse(caller, membershipCourse);
        userUtilService.enrollUserInCourse(caller, membershipCourse, role);
        request.get("/api/fileupload/participations/" + participation.getId() + "/file-upload-editor/for-staff",
                role == CourseRole.TEACHING_ASSISTANT ? HttpStatus.BAD_REQUEST : HttpStatus.FORBIDDEN, FileUploadSubmissionDTO.class);
        assertThat(studentParticipationRepository.findByIdWithSubmissionsElseThrow(participation.getId()).getSubmissions()).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void submissionLists_exerciseOfAnotherType_badRequest() throws Exception {
        Course course = modelingExerciseUtilService.addEnrolledCourseWithOneModelingExercise("ClassDiagram", TEST_PREFIX);
        ModelingExercise modelingExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "ClassDiagram");
        String url = "/api/fileupload/exercises/" + modelingExercise.getId() + "/file-upload-submissions";
        request.getList(url, HttpStatus.BAD_REQUEST, FileUploadSubmissionDTO.class);
        request.getList(url + "/assessed-by-me", HttpStatus.BAD_REQUEST, FileUploadSubmissionDTO.class);
    }
}
