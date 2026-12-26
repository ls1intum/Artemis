package de.tum.cit.aet.artemis.core.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory.generateResult;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.Charset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.Organization;
import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.test_repository.UserTestRepository;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.admin.organization.util.OrganizationUtilService;
import de.tum.cit.aet.artemis.assessment.domain.AssessmentType;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.TutorParticipation;
import de.tum.cit.aet.artemis.assessment.test_repository.ExampleSubmissionTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.ResultTestRepository;
import de.tum.cit.aet.artemis.assessment.test_repository.TutorParticipationTestRepository;
import de.tum.cit.aet.artemis.assessment.util.ComplaintUtilService;
import de.tum.cit.aet.artemis.assessment.util.GradingScaleUtilService;
import de.tum.cit.aet.artemis.atlas.competency.util.CompetencyUtilService;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.core.domain.Language;
import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.core.test_repository.UserCourseRoleTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.domain.CourseAthenaConfig;
import de.tum.cit.aet.artemis.course.domain.CourseConfiguration;
import de.tum.cit.aet.artemis.course.domain.CourseInformationSharingConfiguration;
import de.tum.cit.aet.artemis.course.repository.CourseAthenaConfigRepository;
import de.tum.cit.aet.artemis.course.repository.CourseConfigurationRepository;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.repository.ExerciseGroupRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.domain.Submission;
import de.tum.cit.aet.artemis.exercise.domain.SubmissionType;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationFactory;
import de.tum.cit.aet.artemis.exercise.participation.util.ParticipationUtilService;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;
import de.tum.cit.aet.artemis.exercise.test_repository.StudentParticipationTestRepository;
import de.tum.cit.aet.artemis.exercise.test_repository.SubmissionTestRepository;
import de.tum.cit.aet.artemis.exercise.util.ExerciseUtilService;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadExercise;
import de.tum.cit.aet.artemis.fileupload.domain.FileUploadSubmission;
import de.tum.cit.aet.artemis.fileupload.repository.FileUploadSubmissionRepository;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseFactory;
import de.tum.cit.aet.artemis.fileupload.util.FileUploadExerciseUtilService;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureFactory;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.lti.domain.OnlineCourseConfiguration;
import de.tum.cit.aet.artemis.lti.test_repository.OnlineCourseConfigurationTestRepository;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.modeling.domain.ModelingExercise;
import de.tum.cit.aet.artemis.modeling.domain.ModelingSubmission;
import de.tum.cit.aet.artemis.modeling.service.ModelingSubmissionService;
import de.tum.cit.aet.artemis.modeling.test_repository.ModelingSubmissionTestRepository;
import de.tum.cit.aet.artemis.modeling.util.ModelingExerciseFactory;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseBuildConfigRepository;
import de.tum.cit.aet.artemis.programming.test_repository.ProgrammingExerciseTestRepository;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseParticipationUtilService;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseUtilService;
import de.tum.cit.aet.artemis.quiz.domain.QuizExercise;
import de.tum.cit.aet.artemis.quiz.domain.QuizMode;
import de.tum.cit.aet.artemis.quiz.domain.QuizSubmission;
import de.tum.cit.aet.artemis.quiz.util.QuizExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.domain.TextSubmission;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;
import de.tum.cit.aet.artemis.text.test_repository.TextSubmissionTestRepository;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;
import de.tum.cit.aet.artemis.text.util.TextExerciseUtilService;
import de.tum.cit.aet.artemis.tutorialgroup.domain.TutorParticipationStatus;

/**
 * Service responsible for initializing the database with specific testdata related to courses for use in integration tests.
 */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class CourseUtilService {

    private static final ZonedDateTime PAST_TIMESTAMP = ZonedDateTime.now().minusDays(1);

    private static final ZonedDateTime FUTURE_TIMESTAMP = ZonedDateTime.now().plusDays(1);

    private static final ZonedDateTime FUTURE_FUTURE_TIMESTAMP = ZonedDateTime.now().plusDays(2);

    @Autowired
    private ExerciseConfigurationService exerciseConfigurationService;

    @Autowired
    private CourseTestRepository courseRepo;

    @Autowired
    private CourseAthenaConfigRepository courseAthenaConfigRepository;

    @Autowired
    private CourseConfigurationRepository courseConfigurationRepository;

    @Autowired
    private OnlineCourseConfigurationTestRepository onlineCourseConfigurationRepository;

    @Autowired
    private LectureTestRepository lectureRepo;

    @Autowired
    private ExerciseTestRepository exerciseRepository;

    @Autowired
    private TutorParticipationTestRepository tutorParticipationRepo;

    @Autowired
    private ExampleSubmissionTestRepository exampleSubmissionRepo;

    @Autowired
    private StudentParticipationTestRepository studentParticipationRepo;

    @Autowired
    private SubmissionTestRepository submissionRepository;

    @Autowired
    private ResultTestRepository resultRepo;

    @Autowired
    private UserTestRepository userRepo;

    @Autowired
    private ProgrammingExerciseTestRepository programmingExerciseRepository;

    @Autowired
    private ProgrammingExerciseBuildConfigRepository programmingExerciseBuildConfigRepository;

    @Autowired
    private ModelingSubmissionTestRepository modelingSubmissionRepo;

    @Autowired
    private TextSubmissionTestRepository textSubmissionRepo;

    @Autowired
    private FileUploadSubmissionRepository fileUploadSubmissionRepo;

    @Autowired
    private ExerciseGroupRepository exerciseGroupRepository;

    @Autowired
    private ExamTestRepository examRepository;

    @Autowired
    private OrganizationUtilService organizationTestService;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private Optional<CompetencyUtilService> competencyUtilService; // Optional because it is not used in all tests

    @Autowired
    private ExerciseUtilService exerciseUtilService;

    @Autowired
    private UserUtilService userUtilService;

    @Autowired
    private ParticipationUtilService participationUtilService;

    @Autowired
    private ProgrammingExerciseUtilService programmingExerciseUtilService;

    @Autowired
    private ModelingSubmissionService modelSubmissionService;

    @Autowired
    private TextExerciseUtilService textExerciseUtilService;

    @Autowired
    private FileUploadExerciseUtilService fileUploadExerciseUtilService;

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ComplaintUtilService complaintUtilService;

    @Autowired
    private GradingScaleUtilService gradingScaleUtilService;

    @Autowired
    private TextExerciseRepository textExerciseRepository;

    @Autowired
    private ProgrammingExerciseParticipationUtilService programmingExerciseParticipationUtilService;

    @Autowired
    private UserCourseRoleTestRepository userCourseRoleTestRepository;

    /**
     * Creates and saves a course (`id` is automatically generated).
     *
     * @return The created course.
     */
    /**
     * Writes a build configuration for an exercise a fixture just stored, unless it already has one. The exercise does
     * not carry it: the configuration is a row of its own that names the exercise.
     *
     * @param programmingExercise the stored exercise the configuration belongs to
     */
    private void saveBuildConfigIfMissing(ProgrammingExercise programmingExercise) {
        if (programmingExerciseBuildConfigRepository.findByProgrammingExerciseId(programmingExercise.getId()).isEmpty()) {
            programmingExerciseBuildConfigRepository.saveForExercise(ProgrammingExerciseFactory.generateDefaultBuildConfig(), programmingExercise);
        }
    }

    public Course createCourse() {
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_TIMESTAMP, new HashSet<>());
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves a course (`id` is automatically generated) and enrolls users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The created course.
     */
    public Course createEnrolledCourse(String userPrefix) {
        Course course = createCourse();
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with messaging enabled.
     *
     * @return The newly created course.
     */
    public Course createCourseWithMessagingEnabled() {
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_TIMESTAMP, new HashSet<>(), true);
        course.setCourseInformationSharingMessagingCodeOfConduct("Code of Conduct");
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves a course with messaging enabled and enrolls users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The newly created course.
     */
    public Course createEnrolledCourseWithMessagingEnabled(String userPrefix) {
        Course course = createCourseWithMessagingEnabled();
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course whose short name starts with the given prefix.
     *
     * @param shortName The short name prefix of the course.
     * @return The new course.
     */
    public Course createCourseWithShortName(String shortName) {
        Course course = CourseFactory.generateCourse(null, shortName, PAST_TIMESTAMP, FUTURE_TIMESTAMP, new HashSet<>(), 3, 3, 7, 500, 500, true, true, 7);
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves a course whose short name starts with the given prefix, enrolling users by login prefix.
     *
     * @param shortName  The short name prefix of the course.
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The new course.
     */
    public Course createEnrolledCourseWithShortName(String shortName, String userPrefix) {
        Course course = createCourseWithShortName(shortName);
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with a programming exercise, lecture, and competency with default values.
     *
     * @return The created course.
     */
    public Course createCourseWithExercisesAndLecturesAndCompetencies() {
        Course course = createCourse();

        ProgrammingExercise programmingExercise = programmingExerciseUtilService.createSampleProgrammingExercise(course);
        course.addExercises(programmingExercise);

        Lecture lecture = lectureUtilService.createLecture(course);
        course.addLectures(lecture);

        CompetencyUtilService service = competencyUtilService.orElseThrow();
        Competency competency = service.createCompetency(course);
        course.setCompetencies(Set.of(competency));

        lectureRepo.save(lecture);
        exerciseRepository.save(programmingExercise);
        exerciseConfigurationService.initialize(programmingExercise);
        saveBuildConfigIfMissing(programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId()));

        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves a course with a programming exercise, lecture, and competency with default values, enrolling users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The created course.
     */
    public Course createEnrolledCourseWithExercisesAndLecturesAndCompetencies(String userPrefix) {
        Course course = createCourseWithExercisesAndLecturesAndCompetencies();
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with organizations.
     *
     * @param name         The name of the organization.
     * @param shortName    The short name of the organization.
     * @param url          The url of the organization.
     * @param description  The description of the organization.
     * @param logoUrl      The url of the logo.
     * @param emailPattern The email pattern of the organization.
     * @return The new course.
     */
    public Course createCourseWithOrganizations(String name, String shortName, String url, String description, String logoUrl, String emailPattern) {
        Course course = createCourse();
        Set<Organization> organizations = new HashSet<>();
        Organization organization = organizationTestService.createOrganization(name, shortName, url, description, logoUrl, emailPattern);
        organizations.add(organization);
        course.setOrganizations(organizations);
        course.setEnrollmentEnabled(true);
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves with organizations using default values.
     *
     * @return The new course.
     */
    public Course createCourseWithOrganizations() {
        return createCourseWithOrganizations("organization1", "org1", "org.org", "This is organization1", null, "^.*@matching.*$");
    }

    /**
     * Creates and saves two courses with exercises, lectures, lecture units and competencies.
     *
     * @param userPrefix                  The login prefix of the course's test users.
     * @param withParticipations          True, if 5 participations by student1 should be added to the course exercises. If false, no participations are added.
     * @param withFiles                   True, if lecture unit attachments with files should be generated. If false, attachments without files are generated.
     * @param numberOfTutorParticipations The number of tutor participations to add to the modeling exercise. "withParticipations" should be set to true for this to have an effect.
     * @return The list of created and saved courses.
     * @throws IOException If a file cannot be loaded from resources.
     */
    public List<Course> createEnrolledCoursesWithExercisesAndLecturesAndLectureUnitsAndCompetencies(String userPrefix, boolean withParticipations, boolean withFiles,
            int numberOfTutorParticipations) throws IOException {
        List<Course> courses = createEnrolledCoursesWithExercisesAndLecturesAndLectureUnits(userPrefix, withParticipations, withFiles, numberOfTutorParticipations);
        return courses.stream().peek(course -> {
            List<Lecture> lectures = new ArrayList<>(course.getLectures());
            var competency = competencyUtilService.orElseThrow().createCompetency(course);
            lectures.replaceAll(lecture -> lectureUtilService.addCompetencyToLectureUnits(lecture, Set.of(competency)));
            course.setLectures(new HashSet<>(lectures));
        }).toList();
    }

    /**
     * Creates and saves two Courses with Exercises of each type and two Lectures. For each Lecture, a LectureUnit of each type is added.
     *
     * @param userPrefix                  The login prefix of the course's test users
     * @param withParticipations          True, if 5 participations by student1 should be added for the Course's Exercises
     * @param withFiles                   True, if the LectureUnit of type AttachmentVideoUnit should contain an Attachment with a link to an image file
     * @param numberOfTutorParticipations The number of tutor participations to add to the ModelingExercise ("withParticipations" must be true for this to have an effect)
     * @return A List of the created Courses
     * @throws IOException If a file cannot be loaded from resources
     */
    public List<Course> createEnrolledCoursesWithExercisesAndLecturesAndLectureUnits(String userPrefix, boolean withParticipations, boolean withFiles,
            int numberOfTutorParticipations) throws IOException {
        List<Course> courses = createEnrolledCoursesWithExercisesAndLectures(userPrefix, withParticipations, numberOfTutorParticipations);
        return courses.stream().peek(course -> {
            List<Lecture> lectures = new ArrayList<>(course.getLectures());
            for (int i = 0; i < lectures.size(); i++) {
                TextExercise textExercise = textExerciseRepository.findByCourseIdWithCategories(course.getId()).stream().findFirst().orElseThrow();
                TextUnit textUnit = lectureUtilService.createTextUnit(lectures.get(i));
                AttachmentVideoUnit attachmentVideoUnit = lectureUtilService.createAttachmentVideoUnit(lectures.get(i), withFiles);
                ExerciseUnit exerciseUnit = lectureUtilService.createExerciseUnit(textExercise, lectures.get(i));
                lectures.set(i, lectureUtilService.addLectureUnitsToLecture(lectures.get(i), List.of(textUnit, attachmentVideoUnit, exerciseUnit)));
            }
            course.setLectures(new HashSet<>(lectures));
        }).toList();
    }

    /**
     * Creates and saves two courses with exercises and lectures. Requires at least two students.
     *
     * @param userPrefix                  The login prefix of the course's test users.
     * @param withParticipations          True, if 5 participations by student1 should be added to the course exercises. If false, no participations are added.
     * @param numberOfTutorParticipations The number of tutor participations to add to the modeling exercise. "withParticipations" should be set to true for this to have an effect.
     * @return The list of created and saved courses.
     * @throws IOException If a file cannot be loaded from resources.
     */
    public List<Course> createEnrolledCoursesWithExercisesAndLectures(String userPrefix, boolean withParticipations, int numberOfTutorParticipations) throws IOException {
        ZonedDateTime pastTimestamp = ZonedDateTime.now().minusDays(5);
        ZonedDateTime futureTimestamp = ZonedDateTime.now().plusDays(5);
        ZonedDateTime futureFutureTimestamp = ZonedDateTime.now().plusDays(8);

        Course course1 = CourseFactory.generateCourse(null, pastTimestamp, futureTimestamp, new HashSet<>());
        Course course2 = CourseFactory.generateCourse(null, ZonedDateTime.now().minusDays(8), pastTimestamp, new HashSet<>());

        ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(pastTimestamp, futureTimestamp, futureFutureTimestamp, DiagramType.ClassDiagram,
                course1);
        modelingExercise.setGradingInstructions("some grading instructions");
        modelingExercise.setExampleSolutionModel("Example solution model");
        modelingExercise.setExampleSolutionExplanation("Example Solution");
        exerciseUtilService.addGradingInstructionsToExercise(modelingExercise);
        modelingExercise.getCategories().add("Modeling");
        course1.addExercises(modelingExercise);

        TextExercise textExercise = TextExerciseFactory.generateTextExercise(pastTimestamp, futureTimestamp, futureFutureTimestamp, course1);
        textExercise.setGradingInstructions("some grading instructions");
        textExercise.setExampleSolution("Example Solution");
        exerciseUtilService.addGradingInstructionsToExercise(textExercise);
        textExercise.getCategories().add("Text");
        course1.addExercises(textExercise);

        FileUploadExercise fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(pastTimestamp, futureTimestamp, futureFutureTimestamp, "png", course1);
        fileUploadExercise.setGradingInstructions("some grading instructions");
        fileUploadExercise.setExampleSolution("Example Solution");
        exerciseUtilService.addGradingInstructionsToExercise(fileUploadExercise);
        fileUploadExercise.getCategories().add("File");
        course1.addExercises(fileUploadExercise);

        ProgrammingExercise programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(pastTimestamp, futureTimestamp, course1);
        programmingExercise.setGradingInstructions("some grading instructions");
        exerciseUtilService.addGradingInstructionsToExercise(programmingExercise);
        programmingExercise.getCategories().add("Programming");
        course1.addExercises(programmingExercise);

        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(pastTimestamp, futureTimestamp, QuizMode.SYNCHRONIZED, course1);
        programmingExercise.getCategories().add("Quiz");
        course1.addExercises(quizExercise);

        // A lecture row names its course, so the lectures are built here and written after the course exists, below.
        ZonedDateTime lecture1Start = ZonedDateTime.now().minusDays(1);
        ZonedDateTime lecture1End = lecture1Start.plusHours(2);
        Lecture lecture1 = LectureFactory.generateLecture(lecture1Start, lecture1End, course1);
        course1.addLectures(lecture1);

        ZonedDateTime lecture2Start = lecture1Start.plusWeeks(1);
        ZonedDateTime lecture2End = lecture2Start.plusHours(2);
        Lecture lecture2 = LectureFactory.generateLecture(lecture2Start, lecture2End, course1);
        course1.addLectures(lecture2);

        course1 = courseRepo.saveWithDefaultConfigurations(course1);
        lecture1.setCourse(course1);
        lecture2.setCourse(course1);
        userUtilService.enrollPrefixedUsersInCourse(course1, userPrefix);
        course2 = courseRepo.saveWithDefaultConfigurations(course2);
        userUtilService.enrollPrefixedUsersInCourse(course2, userPrefix);

        lectureRepo.save(lecture1);
        lectureRepo.save(lecture2);

        modelingExercise = exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        textExercise = exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        exerciseRepository.save(programmingExercise);
        exerciseConfigurationService.initialize(programmingExercise);
        saveBuildConfigIfMissing(programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId()));
        exerciseRepository.save(quizExercise);
        exerciseConfigurationService.initialize(quizExercise);

        if (withParticipations) {

            // create "numberOfTutorParticipations" tutor participations and example submissions. Connect all of them (to test the many-to-many relationship).
            Set<TutorParticipation> tutorParticipations = new HashSet<>();
            for (int i = 1; i < numberOfTutorParticipations + 1; i++) {
                var tutorParticipation = new TutorParticipation().tutor(userUtilService.getUserByLogin(userPrefix + "tutor" + i)).status(TutorParticipationStatus.NOT_PARTICIPATED)
                        .assessedExercise(modelingExercise);
                tutorParticipationRepo.save(tutorParticipation);
                tutorParticipations.add(tutorParticipation);
            }

            for (int i = 1; i < numberOfTutorParticipations + 1; i++) {
                String validModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/model.54727.json");
                var exampleSubmission = participationUtilService.addExampleSubmission(participationUtilService.generateExampleSubmission(validModel, modelingExercise, true));
                exampleSubmission.assessmentExplanation("exp");
                exampleSubmission.setTutorParticipations(tutorParticipations);
                exampleSubmissionRepo.save(exampleSubmission);
            }

            User user = userUtilService.getUserByLogin(userPrefix + "student1");
            StudentParticipation participation1 = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, modelingExercise, user);
            StudentParticipation participation2 = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, textExercise, user);
            StudentParticipation participation4 = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.FINISHED, programmingExercise, user);
            StudentParticipation participation5 = ParticipationFactory.generateProgrammingExerciseStudentParticipation(InitializationState.INITIALIZED, programmingExercise, user);
            participation5.setPracticeMode(true);
            participation5.setAttempt(1);

            User user2 = userUtilService.getUserByLogin(userPrefix + "student2");
            StudentParticipation participation3 = ParticipationFactory.generateStudentParticipation(InitializationState.UNINITIALIZED, modelingExercise, user2);

            Submission modelingSubmission1 = ParticipationFactory.generateModelingSubmission("model1", true);
            Submission modelingSubmission2 = ParticipationFactory.generateModelingSubmission("model2", true);
            Submission textSubmission = ParticipationFactory.generateTextSubmission("text", Language.ENGLISH, true);
            Submission programmingSubmission1 = ParticipationFactory.generateProgrammingSubmission(true, "1234", SubmissionType.MANUAL);
            Submission programmingSubmission2 = ParticipationFactory.generateProgrammingSubmission(true, "5678", SubmissionType.MANUAL);

            Result result1 = generateResult(true, 10D);
            Result result2 = generateResult(true, 12D);
            Result result3 = generateResult(false, 0D);
            Result result4 = generateResult(true, 12D);
            Result result5 = generateResult(false, 42D);
            result1.setExerciseId(modelingExercise.getId());
            result2.setExerciseId(modelingExercise.getId());
            result3.setExerciseId(textExercise.getId());
            result4.setExerciseId(programmingExercise.getId());
            result5.setExerciseId(programmingExercise.getId());

            participation1 = studentParticipationRepo.save(participation1);
            participation2 = studentParticipationRepo.save(participation2);
            participation3 = studentParticipationRepo.save(participation3);
            participation4 = studentParticipationRepo.save(participation4);
            participation5 = studentParticipationRepo.save(participation5);

            submissionRepository.save(modelingSubmission1);
            submissionRepository.save(modelingSubmission2);
            submissionRepository.save(textSubmission);
            submissionRepository.save(programmingSubmission1);
            submissionRepository.save(programmingSubmission2);

            modelingSubmission1.setParticipation(participation1);
            textSubmission.setParticipation(participation2);
            modelingSubmission2.setParticipation(participation3);
            programmingSubmission1.setParticipation(participation4);
            programmingSubmission2.setParticipation(participation5);

            result1.setSubmission(modelingSubmission1);
            result2.setSubmission(modelingSubmission2);
            result3.setSubmission(textSubmission);
            result4.setSubmission(programmingSubmission1);
            result5.setSubmission(programmingSubmission2);

            result1 = resultRepo.save(result1);
            result2 = resultRepo.save(result2);
            result3 = resultRepo.save(result3);
            result4 = resultRepo.save(result4);
            result5 = resultRepo.save(result5);

            modelingSubmission1.addResult(result1);
            modelingSubmission2.addResult(result2);
            textSubmission.addResult(result3);
            programmingSubmission1.addResult(result4);
            programmingSubmission2.addResult(result5);

            submissionRepository.save(modelingSubmission1);
            submissionRepository.save(modelingSubmission2);
            submissionRepository.save(textSubmission);
            submissionRepository.save(programmingSubmission1);
            submissionRepository.save(programmingSubmission2);
        }

        return Arrays.asList(course1, course2);
    }

    /**
     * Creates and saves course with all exercise types. Also creates participations together with submissions and results.
     *
     * @param userPrefix                 The login prefix of the course's test users.
     * @param hasAssessmentDueDatePassed True, if the assessment due date of the exercises has passed.
     * @return The created course.
     */
    public Course createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResults(String userPrefix, boolean hasAssessmentDueDatePassed) {
        var assessmentTimestamp = hasAssessmentDueDatePassed ? ZonedDateTime.now().minusMinutes(10L) : ZonedDateTime.now().plusMinutes(10L);
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_TIMESTAMP, new HashSet<>());

        ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, DiagramType.ClassDiagram,
                course);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, course);
        FileUploadExercise fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, "png", course);
        ProgrammingExercise programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, course);
        QuizExercise quizExercise = QuizExerciseFactory.generateQuizExercise(PAST_TIMESTAMP, assessmentTimestamp, QuizMode.SYNCHRONIZED, course);

        // Set assessment due dates
        modelingExercise.setAssessmentDueDate(assessmentTimestamp);
        textExercise.setAssessmentDueDate(assessmentTimestamp);
        fileUploadExercise.setAssessmentDueDate(assessmentTimestamp);
        programmingExercise.setAssessmentDueDate(assessmentTimestamp);

        // Add exercises to course
        course.addExercises(modelingExercise);
        course.addExercises(textExercise);
        course.addExercises(fileUploadExercise);
        course.addExercises(programmingExercise);
        course.addExercises(quizExercise);

        // Save course and exercises to database
        Course courseSaved = courseRepo.saveWithDefaultConfigurations(course);
        userUtilService.enrollPrefixedUsersInCourse(courseSaved, userPrefix);
        modelingExercise = exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        textExercise = exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        fileUploadExercise = exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        exerciseConfigurationService.initialize(programmingExercise);
        saveBuildConfigIfMissing(programmingExercise);
        quizExercise = exerciseRepository.save(quizExercise);
        exerciseConfigurationService.initialize(quizExercise);

        // Get user and setup participations
        User user = (userRepo.findOneByLogin(userPrefix + "student1")).orElseThrow();
        StudentParticipation participationModeling = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, modelingExercise, user);
        StudentParticipation participationText = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, textExercise, user);
        StudentParticipation participationFileUpload = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, fileUploadExercise, user);
        StudentParticipation participationQuiz = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, quizExercise, user);
        StudentParticipation participationProgramming = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, programmingExercise, user);

        // Save participations
        participationModeling = studentParticipationRepo.save(participationModeling);
        participationText = studentParticipationRepo.save(participationText);
        participationFileUpload = studentParticipationRepo.save(participationFileUpload);
        participationQuiz = studentParticipationRepo.save(participationQuiz);
        participationProgramming = studentParticipationRepo.save(participationProgramming);

        // Setup results
        Result resultModeling = generateResult(true, 100D);
        resultModeling.setAssessmentType(AssessmentType.MANUAL);
        resultModeling.setExerciseId(modelingExercise.getId());
        resultModeling.setCompletionDate(ZonedDateTime.now());

        Result resultText = generateResult(true, 12D);
        resultText.setExerciseId(textExercise.getId());
        resultText.setAssessmentType(AssessmentType.MANUAL);
        resultText.setCompletionDate(ZonedDateTime.now());

        Result resultFileUpload = generateResult(true, 0D);
        resultFileUpload.setExerciseId(fileUploadExercise.getId());
        resultFileUpload.setAssessmentType(AssessmentType.MANUAL);
        resultFileUpload.setCompletionDate(ZonedDateTime.now());

        Result resultQuiz = generateResult(true, 0D);
        resultQuiz.setExerciseId(quizExercise.getId());
        resultQuiz.setAssessmentType(AssessmentType.AUTOMATIC);
        resultQuiz.setCompletionDate(ZonedDateTime.now());

        Result resultProgramming = generateResult(true, 20D);
        resultProgramming.setExerciseId(programmingExercise.getId());
        resultProgramming.setAssessmentType(AssessmentType.AUTOMATIC);
        resultProgramming.setCompletionDate(ZonedDateTime.now());

        // Save participations
        participationModeling = studentParticipationRepo.save(participationModeling);
        participationText = studentParticipationRepo.save(participationText);
        participationFileUpload = studentParticipationRepo.save(participationFileUpload);
        participationQuiz = studentParticipationRepo.save(participationQuiz);
        participationProgramming = studentParticipationRepo.save(participationProgramming);

        // Connect exercises with participations
        modelingExercise.addParticipation(participationModeling);
        textExercise.addParticipation(participationText);
        fileUploadExercise.addParticipation(participationFileUpload);
        quizExercise.addParticipation(participationQuiz);
        programmingExercise.addParticipation(participationProgramming);

        // Setup submissions and connect with participations
        ModelingSubmission modelingSubmission = ParticipationFactory.generateModelingSubmission("model1", true);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("text of text submission", Language.ENGLISH, true);
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        QuizSubmission quizSubmission = ParticipationFactory.generateQuizSubmission(true);
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);

        // Save submissions
        modelingSubmission = submissionRepository.save(modelingSubmission);
        textSubmission = submissionRepository.save(textSubmission);
        fileUploadSubmission = submissionRepository.save(fileUploadSubmission);
        quizSubmission = submissionRepository.save(quizSubmission);
        programmingSubmission = submissionRepository.save(programmingSubmission);

        modelingSubmission.setParticipation(participationModeling);
        modelingSubmission.addResult(resultModeling);
        resultModeling.setSubmission(modelingSubmission);
        textSubmission.setParticipation(participationText);
        textSubmission.addResult(resultText);
        resultText.setSubmission(textSubmission);
        fileUploadSubmission.setParticipation(participationFileUpload);
        fileUploadSubmission.addResult(resultFileUpload);
        resultFileUpload.setSubmission(fileUploadSubmission);
        quizSubmission.setParticipation(participationQuiz);
        quizSubmission.addResult(resultQuiz);
        resultQuiz.setSubmission(quizSubmission);
        programmingSubmission.setParticipation(participationProgramming);
        programmingSubmission.addResult(resultProgramming);
        resultProgramming.setSubmission(programmingSubmission);

        // Save the results before the submissions. A result owns the foreign key to its submission, so saving it here
        // is what creates the row. Saving the submission first would create it through the cascade on its results
        // instead, and because a merge does not write the generated id back to the detached result, the save below
        // would then insert a second copy of every result.
        resultModeling = resultRepo.save(resultModeling);
        resultText = resultRepo.save(resultText);
        resultFileUpload = resultRepo.save(resultFileUpload);
        resultQuiz = resultRepo.save(resultQuiz);
        resultProgramming = resultRepo.save(resultProgramming);

        // Save submissions
        modelingSubmission = submissionRepository.save(modelingSubmission);
        textSubmission = submissionRepository.save(textSubmission);
        fileUploadSubmission = submissionRepository.save(fileUploadSubmission);
        quizSubmission = submissionRepository.save(quizSubmission);
        programmingSubmission = submissionRepository.save(programmingSubmission);

        resultModeling.setSubmission(modelingSubmission);
        resultText.setSubmission(textSubmission);
        resultFileUpload.setSubmission(fileUploadSubmission);
        resultQuiz.setSubmission(quizSubmission);
        resultProgramming.setSubmission(programmingSubmission);

        // Save exercises
        exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        exerciseRepository.save(programmingExercise);
        exerciseConfigurationService.initialize(programmingExercise);
        saveBuildConfigIfMissing(programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId()));
        exerciseRepository.save(quizExercise);
        exerciseConfigurationService.initialize(quizExercise);

        // Connect participations with submissions
        participationModeling.setSubmissions(new HashSet<>(Set.of(modelingSubmission)));
        participationText.setSubmissions(new HashSet<>(Set.of(textSubmission)));
        participationFileUpload.setSubmissions(new HashSet<>(Set.of(fileUploadSubmission)));
        participationQuiz.setSubmissions(new HashSet<>(Set.of(quizSubmission)));
        participationProgramming.setSubmissions(new HashSet<>(Set.of(programmingSubmission)));

        // Save participations
        studentParticipationRepo.save(participationModeling);
        studentParticipationRepo.save(participationText);
        studentParticipationRepo.save(participationFileUpload);
        studentParticipationRepo.save(participationQuiz);
        studentParticipationRepo.save(participationProgramming);

        return courseSaved;
    }

    /**
     * Creates and saves course with all exercise types. Also creates participations together with submissions and results.
     * including test Runs and Late Submissions
     *
     * @param userPrefix                 The login prefix of the course's test users.
     * @param hasAssessmentDueDatePassed True, if the assessment due date of the exercises has passed.
     * @return The created course.
     */
    public Course createCourseWithAllExerciseTypesAndParticipationsAndSubmissionsAndResultsAndTestRunsAndTwoUsers(String userPrefix, boolean hasAssessmentDueDatePassed) {
        var assessmentTimestamp = hasAssessmentDueDatePassed ? ZonedDateTime.now().minusMinutes(10L) : ZonedDateTime.now().plusMinutes(10L);
        var course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_TIMESTAMP, new HashSet<>());

        var modelingExercise = ModelingExerciseFactory.generateModelingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, DiagramType.ClassDiagram, course);
        var textExercise = TextExerciseFactory.generateTextExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, course);
        var fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, "png", course);
        var programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, course);
        var quizExercise = QuizExerciseFactory.generateQuizExercise(PAST_TIMESTAMP, assessmentTimestamp, QuizMode.SYNCHRONIZED, course);

        // Set assessment due dates
        modelingExercise.setAssessmentDueDate(assessmentTimestamp);
        textExercise.setAssessmentDueDate(assessmentTimestamp);
        fileUploadExercise.setAssessmentDueDate(assessmentTimestamp);
        programmingExercise.setAssessmentDueDate(assessmentTimestamp);

        // Add exercises to course
        course.addExercises(modelingExercise);
        course.addExercises(textExercise);
        course.addExercises(fileUploadExercise);
        course.addExercises(programmingExercise);
        course.addExercises(quizExercise);

        // Save course and exercises to database
        Course courseSaved = courseRepo.saveWithDefaultConfigurations(course);
        userUtilService.enrollPrefixedUsersInCourse(courseSaved, userPrefix);
        modelingExercise = exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        textExercise = exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        fileUploadExercise = exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        programmingExercise = exerciseRepository.save(programmingExercise);
        exerciseConfigurationService.initialize(programmingExercise);
        saveBuildConfigIfMissing(programmingExercise);
        quizExercise = exerciseRepository.save(quizExercise);
        exerciseConfigurationService.initialize(quizExercise);

        // Get user and setup participations
        User user = (userRepo.findOneByLogin(userPrefix + "student1")).orElseThrow();
        User user2 = (userRepo.findOneByLogin(userPrefix + "student2")).orElseThrow();

        StudentParticipation participationModeling = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, modelingExercise, user);
        StudentParticipation participationText = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, textExercise, user);
        participationText.setTestRun(true);
        StudentParticipation participationText2 = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, textExercise, user2);
        StudentParticipation participationFileUpload = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, fileUploadExercise, user);
        StudentParticipation participationQuiz = ParticipationFactory.generateStudentParticipation(InitializationState.FINISHED, quizExercise, user);
        StudentParticipation participationProgramming = ParticipationFactory.generateStudentParticipation(InitializationState.INITIALIZED, programmingExercise, user);

        // Save participations
        participationModeling = studentParticipationRepo.save(participationModeling);
        participationText = studentParticipationRepo.save(participationText);
        participationText2 = studentParticipationRepo.save(participationText2);
        participationFileUpload = studentParticipationRepo.save(participationFileUpload);
        participationQuiz = studentParticipationRepo.save(participationQuiz);
        participationProgramming = studentParticipationRepo.save(participationProgramming);

        // Setup results
        Result resultModeling = generateResult(true, 10D);
        resultModeling.setExerciseId(modelingExercise.getId());
        resultModeling.setAssessmentType(AssessmentType.MANUAL);
        resultModeling.setCompletionDate(ZonedDateTime.now());

        Result resultText = generateResult(true, 12D);
        resultText.setExerciseId(textExercise.getId());
        resultText.setAssessmentType(AssessmentType.MANUAL);
        resultText.setCompletionDate(ZonedDateTime.now());

        Result resultFileUpload = generateResult(true, 0D);
        resultFileUpload.setExerciseId(fileUploadExercise.getId());
        resultFileUpload.setAssessmentType(AssessmentType.MANUAL);
        resultFileUpload.setCompletionDate(ZonedDateTime.now());

        Result resultQuiz = generateResult(true, 0D);
        resultQuiz.setExerciseId(quizExercise.getId());
        resultQuiz.setAssessmentType(AssessmentType.AUTOMATIC);
        resultQuiz.setCompletionDate(ZonedDateTime.now());

        Result resultProgramming = generateResult(true, 20D);
        resultProgramming.setExerciseId(programmingExercise.getId());
        resultProgramming.setAssessmentType(AssessmentType.AUTOMATIC);
        resultProgramming.setCompletionDate(ZonedDateTime.now());

        // Save participations
        participationModeling = studentParticipationRepo.save(participationModeling);
        participationText = studentParticipationRepo.save(participationText);
        participationText2 = studentParticipationRepo.save(participationText2);
        participationFileUpload = studentParticipationRepo.save(participationFileUpload);
        participationQuiz = studentParticipationRepo.save(participationQuiz);
        participationProgramming = studentParticipationRepo.save(participationProgramming);

        // Connect exercises with participations
        modelingExercise.addParticipation(participationModeling);
        textExercise.addParticipation(participationText);
        textExercise.addParticipation(participationText2);
        fileUploadExercise.addParticipation(participationFileUpload);
        quizExercise.addParticipation(participationQuiz);
        programmingExercise.addParticipation(participationProgramming);

        // Setup submissions and connect with participations
        ModelingSubmission modelingSubmission = ParticipationFactory.generateModelingSubmission("model1", true);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("text of text submission", Language.ENGLISH, true);
        TextSubmission lateTextSubmission = ParticipationFactory.generateLateTextSubmission("text of late  text submission", Language.ENGLISH);
        TextSubmission textSubmission2 = ParticipationFactory.generateTextSubmission("text of text submission", Language.ENGLISH, true);
        FileUploadSubmission fileUploadSubmission = ParticipationFactory.generateFileUploadSubmission(true);
        QuizSubmission quizSubmission = ParticipationFactory.generateQuizSubmission(true);
        ProgrammingSubmission programmingSubmission = ParticipationFactory.generateProgrammingSubmission(true);

        // Save submissions
        modelingSubmission = submissionRepository.save(modelingSubmission);
        textSubmission = submissionRepository.save(textSubmission);
        textSubmission2 = submissionRepository.save(textSubmission2);
        lateTextSubmission = submissionRepository.save(lateTextSubmission);
        fileUploadSubmission = submissionRepository.save(fileUploadSubmission);
        quizSubmission = submissionRepository.save(quizSubmission);
        programmingSubmission = submissionRepository.save(programmingSubmission);

        textSubmission2.setParticipation(participationText2);
        lateTextSubmission.setParticipation(participationText);
        modelingSubmission.setParticipation(participationModeling);
        modelingSubmission.addResult(resultModeling);
        resultModeling.setSubmission(modelingSubmission);
        textSubmission.setParticipation(participationText);
        textSubmission.addResult(resultText);
        resultText.setSubmission(textSubmission);
        fileUploadSubmission.setParticipation(participationFileUpload);
        fileUploadSubmission.addResult(resultFileUpload);
        resultFileUpload.setSubmission(fileUploadSubmission);
        quizSubmission.setParticipation(participationQuiz);
        quizSubmission.addResult(resultQuiz);
        resultQuiz.setSubmission(quizSubmission);
        programmingSubmission.setParticipation(participationProgramming);
        programmingSubmission.addResult(resultProgramming);
        resultProgramming.setSubmission(programmingSubmission);

        // Save results
        resultRepo.save(resultModeling);
        resultRepo.save(resultText);
        resultRepo.save(resultFileUpload);
        resultRepo.save(resultQuiz);
        resultRepo.save(resultProgramming);

        // Save submissions
        textSubmission2 = submissionRepository.save(textSubmission2);
        lateTextSubmission = submissionRepository.save(lateTextSubmission);
        modelingSubmission = submissionRepository.save(modelingSubmission);
        textSubmission = submissionRepository.save(textSubmission);
        fileUploadSubmission = submissionRepository.save(fileUploadSubmission);
        quizSubmission = submissionRepository.save(quizSubmission);
        programmingSubmission = submissionRepository.save(programmingSubmission);

        // Save exercises
        exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        exerciseRepository.save(programmingExercise);
        exerciseConfigurationService.initialize(programmingExercise);
        saveBuildConfigIfMissing(programmingExerciseRepository.findByIdElseThrow(programmingExercise.getId()));
        exerciseRepository.save(quizExercise);
        exerciseConfigurationService.initialize(quizExercise);

        // Connect participations with submissions
        participationModeling.setSubmissions(Set.of(modelingSubmission));
        participationText.setSubmissions(Set.of(textSubmission));
        participationText2.setSubmissions(Set.of(textSubmission2));
        participationFileUpload.setSubmissions(Set.of(fileUploadSubmission));
        participationQuiz.setSubmissions(Set.of(quizSubmission));
        participationProgramming.setSubmissions(Set.of(programmingSubmission));

        // Save participations
        studentParticipationRepo.save(participationModeling);
        studentParticipationRepo.save(participationText);
        studentParticipationRepo.save(participationText2);
        studentParticipationRepo.save(participationFileUpload);
        studentParticipationRepo.save(participationQuiz);
        studentParticipationRepo.save(participationProgramming);

        return courseSaved;
    }

    /**
     * Saves a course together with the Athena configuration and the course configuration it holds in its slots. Every course
     * owns permanent rows for both, created together with it, so a new course gets them from
     * {@code CourseRepository.saveWithDefaultConfigurations} and the configurations in the slots are applied to those rows in
     * place. The returned course carries them again, as the one a test builds its exercises from needs.
     *
     * @param course the course, with its configurations set on it
     * @return the saved course, carrying the saved configurations
     */
    public Course saveWithConfigurations(Course course) {
        CourseAthenaConfig athenaConfig = course.getAthenaConfig();
        CourseConfiguration courseConfiguration = course.getCourseConfiguration();
        Course saved = course.getId() == null ? courseRepo.saveWithDefaultConfigurations(course) : courseRepo.save(course);
        if (athenaConfig != null) {
            athenaConfig.setCourse(saved);
            courseAthenaConfigRepository.findByCourseId(saved.getId()).ifPresent(stored -> athenaConfig.setId(stored.getId()));
            saved.setAthenaConfig(courseAthenaConfigRepository.save(athenaConfig));
        }
        if (courseConfiguration != null) {
            courseConfiguration.setCourse(saved);
            courseConfigurationRepository.findByCourseId(saved.getId()).ifPresent(stored -> courseConfiguration.setId(stored.getId()));
            saved.setCourseConfiguration(courseConfigurationRepository.save(courseConfiguration));
        }
        return saved;
    }

    /**
     * Adds online configuration to a course.
     *
     * @param course The course to which online configuration should be added.
     */
    public void addOnlineCourseConfigurationToCourse(Course course) {
        Course savedCourse = courseRepo.saveWithDefaultConfigurations(course);
        OnlineCourseConfiguration onlineCourseConfiguration = onlineCourseConfigurationRepository.findStoredByCourseId(savedCourse.getId()).orElseThrow();
        onlineCourseConfiguration.setUserPrefix("prefix");
        onlineCourseConfigurationRepository.save(onlineCourseConfiguration);
    }

    /**
     * Creates and saves an active empty course.
     *
     * @return An empty course.
     */
    public Course addEmptyCourse() {
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, new HashSet<>());
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves an active empty course and enrolls users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return An empty course with the prefix users enrolled.
     */
    public Course addEnrolledEmptyCourse(String userPrefix) {
        Course course = addEmptyCourse();
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with the corresponding exercise.
     *
     * @param title The title of the exercise to be added to the course (e.g. "Programming", "Text", "ClassDiagram")
     * @return The newly created course.
     */
    public Course addCourseWithExercise(String title) {
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, new HashSet<>());
        if ("Programming".equals(title)) {
            course = courseRepo.saveWithDefaultConfigurations(course);

            var programmingExercise = (ProgrammingExercise) new ProgrammingExercise().course(course);
            ProgrammingExerciseFactory.populateUnreleasedProgrammingExercise(programmingExercise, "TSTEXC", "Programming", false);
            programmingExercise.setPresentationScoreEnabled(course.getPresentationScore() != 0);

            programmingExercise = programmingExerciseRepository.save(programmingExercise);
            exerciseConfigurationService.initialize(programmingExercise);
            saveBuildConfigIfMissing(programmingExercise);
            course.addExercises(programmingExercise);
            programmingExercise = programmingExerciseParticipationUtilService.addSolutionParticipationForProgrammingExercise(programmingExercise);
            programmingExercise = programmingExerciseParticipationUtilService.addTemplateParticipationForProgrammingExercise(programmingExercise);

            assertThat(programmingExercise.getPresentationScoreEnabled()).as("presentation score is enabled").isTrue();
        }
        else if ("Text".equals(title)) {
            TextExercise textExercise = TextExerciseFactory.generateTextExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, course);
            textExercise.setTitle("Text");
            course.addExercises(textExercise);
            course = courseRepo.saveWithDefaultConfigurations(course);
            exerciseRepository.save(textExercise);
            exerciseConfigurationService.initialize(textExercise);
        }
        else if (title.startsWith("ClassDiagram")) {
            ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP,
                    DiagramType.ClassDiagram, course);
            modelingExercise.setTitle(title);
            course.addExercises(modelingExercise);
            course = courseRepo.saveWithDefaultConfigurations(course);
            exerciseRepository.save(modelingExercise);
            exerciseConfigurationService.initialize(modelingExercise);
        }

        return course;
    }

    /**
     * Creates and saves a course with the corresponding exercise, enrolling users by login prefix.
     *
     * @param title      The title reflect the type of exercise to be added to the course
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The newly created course with prefix users enrolled.
     */
    public Course addEnrolledCourseWithExercise(String title, String userPrefix) {
        Course course = addCourseWithExercise(title);
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with both modeling and text exercise.
     *
     * @return The created course.
     */
    public Course addCourseWithModelingAndTextExercise() {
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, new HashSet<>());
        ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, DiagramType.ClassDiagram,
                course);
        modelingExercise.setTitle("Modeling");
        course.addExercises(modelingExercise);
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, course);
        textExercise.setTitle("Text");
        course.addExercises(textExercise);
        course = courseRepo.saveWithDefaultConfigurations(course);
        exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        return course;
    }

    /**
     * Creates and saves a course with both modeling and text exercise, enrolling users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The created course with prefix users enrolled.
     */
    public Course addEnrolledCourseWithModelingAndTextExercise(String userPrefix) {
        Course course = addCourseWithModelingAndTextExercise();
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with one modeling, one text, and one file upload exercise.
     *
     * @return The created course.
     */
    public Course addCourseWithModelingAndTextAndFileUploadExercise() {
        Course course = CourseFactory.generateCourse(null, PAST_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, new HashSet<>());

        ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, DiagramType.ClassDiagram,
                course);
        modelingExercise.setTitle("Modeling");
        course.addExercises(modelingExercise);

        TextExercise textExercise = TextExerciseFactory.generateTextExercise(PAST_TIMESTAMP, FUTURE_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, course);
        textExercise.setTitle("Text");
        course.addExercises(textExercise);

        FileUploadExercise fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(PAST_TIMESTAMP, PAST_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, "png,pdf", course);
        fileUploadExercise.setTitle("FileUpload");
        course.addExercises(fileUploadExercise);

        course = courseRepo.saveWithDefaultConfigurations(course);
        exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        return course;
    }

    /**
     * Creates and saves a course with one modeling, one text, and one file upload exercise, enrolling users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @return The created course with prefix users enrolled.
     */
    public Course addEnrolledCourseWithModelingAndTextAndFileUploadExercise(String userPrefix) {
        Course course = addCourseWithModelingAndTextAndFileUploadExercise();
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Creates and saves a course with exercises and submissions. We can specify the number of exercises. To not only test one type, this method generates modeling, file-upload and
     * text exercises in a cyclic manner.
     *
     * @param numberOfExercises             Number of generated exercises. E.g. if you set it to 4, 2 modeling exercises, one text and one file-upload exercise will be generated.
     *                                          (that's why there is the %3 check)
     * @param numberOfSubmissionPerExercise For each exercise this number of submissions will be generated. E.g. if you have 2 exercises, and set this to 4, in total 8
     *                                          submissions will be created.
     * @param numberOfAssessments           Generates the assessments for a submission of an exercise. Example from above, 2 exercises, 4 submissions each. If you set
     *                                          numberOfAssessments to 2, for each exercise 2 assessments will be created. In total there will be 4 assessments then. (by two
     *                                          different tutors, as each exercise is assessed by an individual tutor. There are 4 tutors that create assessments)
     * @param numberOfComplaints            Generates the complaints for assessments, in the same way as results are created.
     * @param typeComplaint                 True: complaintType==COMPLAINT | false: complaintType==MORE_FEEDBACK
     * @param numberComplaintResponses      Generates responses for the complaint/feedback request (as above)
     * @param validModel                    Model for the modeling submission
     * @return The generated course
     */
    public Course addEnrolledCourseWithExercisesAndSubmissions(String userPrefix, String suffix, int numberOfExercises, int numberOfSubmissionPerExercise, int numberOfAssessments,
            int numberOfComplaints, boolean typeComplaint, int numberComplaintResponses, String validModel) throws IOException {
        return addEnrolledCourseWithExercisesAndSubmissions("short", userPrefix, suffix, numberOfExercises, numberOfSubmissionPerExercise, numberOfAssessments, numberOfComplaints,
                typeComplaint, numberComplaintResponses, validModel, true);
    }

    /**
     * Creates and saves a course with exercises and submissions. We can specify the number of exercises. To not only test one type, this method generates modeling, file-upload and
     * text exercises in a cyclic manner.
     *
     * @param shortName                     The short name of the course.
     * @param userPrefix                    The login prefix of the course's test users.
     * @param suffix                        Not used.
     * @param numberOfExercises             Number of generated exercises. E.g. if you set it to 4, 2 modeling exercises, one text and one file-upload exercise will be generated.
     *                                          (that's why there is the %3 check)
     * @param numberOfSubmissionPerExercise For each exercise this number of submissions will be generated. E.g. if you have 2 exercises, and set this to 4, in total 8
     *                                          submissions will be created.
     * @param numberOfAssessments           Generates the assessments for a submission of an exercise. Example from above, 2 exercises, 4 submissions each. If you set
     *                                          numberOfAssessments to 2, for each exercise 2 assessments will be created. In total there will be 4 assessments then. (by two
     *                                          different tutors, as each exercise is assessed by an individual tutor. There are 4 tutors that create assessments)
     * @param numberOfComplaints            Generates the complaints for assessments, in the same way as results are created.
     * @param typeComplaint                 True: complaintType==COMPLAINT | false: complaintType==MORE_FEEDBACK
     * @param numberComplaintResponses      Generates responses for the complaint/feedback request (as above).
     * @param validModel                    Model for the modeling submission.
     * @return The generated course.
     */
    public Course addEnrolledCourseWithExercisesAndSubmissionsWithAssessmentDueDatesInTheFuture(String shortName, String userPrefix, String suffix, int numberOfExercises,
            int numberOfSubmissionPerExercise, int numberOfAssessments, int numberOfComplaints, boolean typeComplaint, int numberComplaintResponses, String validModel)
            throws IOException {
        return addEnrolledCourseWithExercisesAndSubmissions(shortName, userPrefix, suffix, numberOfExercises, numberOfSubmissionPerExercise, numberOfAssessments,
                numberOfComplaints, typeComplaint, numberComplaintResponses, validModel, false);
    }

    /**
     * Creates and saves a course with exercises and submissions. We can specify the number of exercises. To not only test one type, this method generates modeling, file-upload and
     * text exercises in a cyclic manner.
     *
     * @param courseShortName               The short name of the course.
     * @param userPrefix                    The login prefix of the course's test users.
     * @param suffix                        Not used.
     * @param numberOfExercises             Number of generated exercises. E.g. if you set it to 4, 2 modeling exercises, one text and one file-upload exercise will be generated.
     *                                          (that's why there is the %3 check)
     * @param numberOfSubmissionPerExercise For each exercise this number of submissions will be generated. E.g. if you have 2 exercises, and set this to 4, in total 8
     *                                          submissions will be created.
     * @param numberOfAssessments           Generates the assessments for a submission of an exercise. Example from above, 2 exercises, 4 submissions each. If you set
     *                                          numberOfAssessments to 2, for each exercise 2 assessments will be created. In total there will be 4 assessments then. (by two
     *                                          different tutors, as each exercise is assessed by an individual tutor. There are 4 tutors that create assessments)
     * @param numberOfComplaints            Generates the complaints for assessments, in the same way as results are created.
     * @param typeComplaint                 True: complaintType==COMPLAINT | false: complaintType==MORE_FEEDBACK
     * @param numberComplaintResponses      Generates responses for the complaint/feedback request (as above).
     * @param validModel                    Model for the modeling submission.
     * @param assessmentDueDateInThePast    If the assessment due date of all exercises is in the past (true) or not (false).
     * @return The generated course.
     */
    public Course addEnrolledCourseWithExercisesAndSubmissions(String courseShortName, String userPrefix, String suffix, int numberOfExercises, int numberOfSubmissionPerExercise,
            int numberOfAssessments, int numberOfComplaints, boolean typeComplaint, int numberComplaintResponses, String validModel, boolean assessmentDueDateInThePast)
            throws IOException {
        Course course = CourseFactory.generateCourse(null, courseShortName, PAST_TIMESTAMP, FUTURE_FUTURE_TIMESTAMP, new HashSet<>());
        ZonedDateTime assessmentDueDate;
        ZonedDateTime releaseDate = PAST_TIMESTAMP;
        ZonedDateTime dueDate = PAST_TIMESTAMP.plusHours(1);
        if (assessmentDueDateInThePast) {
            assessmentDueDate = PAST_TIMESTAMP.plusHours(2);
        }
        else {
            assessmentDueDate = FUTURE_TIMESTAMP.plusHours(2);

        }
        course = courseRepo.saveWithDefaultConfigurations(course);
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        // getTutors must be called AFTER the course is saved AND users are enrolled so that
        // the UCR table has entries and the query returns the expected tutors.
        var tutors = userRepo.getTutors(course).stream().sorted(Comparator.comparing(User::getId)).toList();
        course.setExercises(new HashSet<>()); // avoid lazy init issue
        for (int i = 0; i < numberOfExercises; i++) {
            var currentUser = tutors.get(i % 4);

            if ((i % 3) == 0) {
                ModelingExercise modelingExercise = ModelingExerciseFactory.generateModelingExercise(releaseDate, dueDate, assessmentDueDate, DiagramType.ClassDiagram, course);
                modelingExercise.setAssessmentType(AssessmentType.MANUAL);
                modelingExercise.setTitle("Modeling" + i);
                modelingExercise.setCourse(course);
                modelingExercise = exerciseRepository.save(modelingExercise);
                exerciseConfigurationService.initialize(modelingExercise);
                course.addExercises(modelingExercise);
                for (int j = 1; j <= numberOfSubmissionPerExercise; j++) {
                    StudentParticipation participation = participationUtilService.createAndSaveParticipationForExercise(modelingExercise, userPrefix + "student" + j);
                    ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(validModel, true);
                    var user = userUtilService.getUserByLogin(userPrefix + "student" + j);
                    submission = modelSubmissionService.handleModelingSubmission(submission, modelingExercise, user, null).submission();
                    // the save wrote the foreign key from an id; this utility holds the participation itself and reads it below
                    submission.setParticipation(participation);
                    studentParticipationRepo.save(participation);
                    if (numberOfAssessments >= j) {
                        Result result = participationUtilService.generateResultWithScore(submission, currentUser, 3.0);
                        submission.addResult(result);
                        studentParticipationRepo.save(participation);
                        modelingSubmissionRepo.save(submission);
                        complaintUtilService.generateComplaintAndResponses(userPrefix, j, numberOfComplaints, numberComplaintResponses, typeComplaint, result, currentUser);
                    }
                }

            }
            else if ((i % 3) == 1) {
                TextExercise textExercise = TextExerciseFactory.generateTextExercise(releaseDate, dueDate, assessmentDueDate, course);
                textExercise.setTitle("Text" + i);
                textExercise.setAssessmentType(AssessmentType.MANUAL);
                textExercise.setCourse(course);
                textExercise = exerciseRepository.save(textExercise);
                exerciseConfigurationService.initialize(textExercise);
                course.addExercises(textExercise);
                for (int j = 1; j <= numberOfSubmissionPerExercise; j++) {
                    TextSubmission submission = ParticipationFactory.generateTextSubmission("submissionText", Language.ENGLISH, true);
                    submission = textExerciseUtilService.saveTextSubmission(textExercise, submission, userPrefix + "student" + j);
                    if (numberOfAssessments >= j) {
                        Result result = participationUtilService.generateResultWithScore(submission, currentUser, 3.0);
                        submission.addResult(result);
                        participationUtilService.saveResultInParticipation(submission, result);
                        textSubmissionRepo.save(submission);
                        complaintUtilService.generateComplaintAndResponses(userPrefix, j, numberOfComplaints, numberComplaintResponses, typeComplaint, result, currentUser);
                    }
                }
            }
            else { // i.e. (i % 3) == 2
                FileUploadExercise fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExercise(releaseDate, dueDate, assessmentDueDate, "png,pdf", course);
                fileUploadExercise.setTitle("FileUpload" + i);
                fileUploadExercise.setAssessmentType(AssessmentType.MANUAL);
                fileUploadExercise.setCourse(course);
                fileUploadExercise = exerciseRepository.save(fileUploadExercise);
                exerciseConfigurationService.initialize(fileUploadExercise);
                course.addExercises(fileUploadExercise);
                for (int j = 1; j <= numberOfSubmissionPerExercise; j++) {
                    FileUploadSubmission submission = ParticipationFactory.generateFileUploadSubmissionWithFile(true, null);
                    var savedSubmission = fileUploadExerciseUtilService.saveFileUploadSubmission(fileUploadExercise, submission, userPrefix + "student" + j);
                    var filePath = FilePathConverter.buildFileUploadSubmissionPath(fileUploadExercise.getId(), savedSubmission.getId()).resolve("file.pdf");
                    FileUtils.write(filePath.toFile(), "test content", Charset.defaultCharset());
                    savedSubmission.setFilePath(new PublicFileUrl.FileUploadSubmission(fileUploadExercise.getId(), savedSubmission.getId(), "file.pdf").clientPath());
                    fileUploadSubmissionRepo.save(savedSubmission);
                    if (numberOfAssessments >= j) {
                        Result result = participationUtilService.generateResultWithScore(submission, currentUser, 3.0);
                        participationUtilService.saveResultInParticipation(submission, result);
                        fileUploadSubmissionRepo.save(submission);
                        complaintUtilService.generateComplaintAndResponses(userPrefix, j, numberOfComplaints, numberComplaintResponses, typeComplaint, result, currentUser);
                    }
                }
            }
        }
        return course;
    }

    /**
     * Creates and saves a course with one text, one modeling, and one file upload exercise. It also generates a submission for each exercise.
     *
     * @param userPrefix The login prefix of the course's test users.
     * @return The created course.
     * @throws IOException If a file cannot be loaded from resources.
     */
    public Course createEnrolledCourseWithTextModelingAndFileUploadExercisesAndSubmissions(String userPrefix) throws IOException {
        Course course = addEnrolledCourseWithModelingAndTextAndFileUploadExercise(userPrefix);
        course.setEndDate(ZonedDateTime.now().minusMinutes(5));
        course = courseRepo.saveWithDefaultConfigurations(course);

        var fileUploadExercise = ExerciseUtilService.findFileUploadExerciseWithTitle(course.getExercises(), "FileUpload");
        fileUploadExerciseUtilService.createFileUploadSubmissionWithFile(userPrefix, fileUploadExercise, "uploaded-file.png");

        var textExercise = ExerciseUtilService.findTextExerciseWithTitle(course.getExercises(), "Text");
        var textSubmission = ParticipationFactory.generateTextSubmission("example text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, userPrefix + "student1");

        var modelingExercise = ExerciseUtilService.findModelingExerciseWithTitle(course.getExercises(), "Modeling");
        participationUtilService.createAndSaveParticipationForExercise(modelingExercise, userPrefix + "student1");
        String emptyActivityModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/empty-activity-diagram.json");
        ModelingSubmission submission = ParticipationFactory.generateModelingSubmission(emptyActivityModel, true);
        participationUtilService.addSubmission(modelingExercise, submission, userPrefix + "student1");

        return course;
    }

    /**
     * Creates and saves a course with exam and submissions. The exam includes one file upload, one text and one modeling exercise.
     *
     * @param userPrefix The login prefix of the course's test users.
     * @return The created course.
     * @throws IOException If a file cannot be loaded from resources.
     */
    public Course createEnrolledCourseWithExamExercisesAndSubmissions(String userPrefix) throws IOException {
        var course = addEnrolledEmptyCourse(userPrefix);

        // The exam comes first: an exercise group belongs to an exam, and it is the exam's own collection that writes
        // both the foreign key and the order column, so the groups are stored through the exam and not on their own.
        Exam exam = examUtilService.addExam(course);
        exam.setEndDate(ZonedDateTime.now().minusMinutes(5));
        exam.addExerciseGroup(new ExerciseGroup());
        exam.addExerciseGroup(new ExerciseGroup());
        exam = examRepository.save(exam);
        var exerciseGroup1 = exam.getExerciseGroups().get(0);
        var exerciseGroup2 = exam.getExerciseGroups().get(1);

        // Create a file upload exercise with a dummy submission file
        var fileUploadExercise = FileUploadExerciseFactory.generateFileUploadExerciseForExam(".png", exerciseGroup1);
        fileUploadExercise = exerciseRepository.save(fileUploadExercise);
        exerciseConfigurationService.initialize(fileUploadExercise);
        fileUploadExerciseUtilService.createFileUploadSubmissionWithFile(userPrefix, fileUploadExercise, "uploaded-file.png");
        exerciseGroup1.addExercise(fileUploadExercise);

        // Create a text exercise with a dummy submission file
        var textExercise = TextExerciseFactory.generateTextExerciseForExam(exerciseGroup2);
        textExercise = exerciseRepository.save(textExercise);
        exerciseConfigurationService.initialize(textExercise);
        var textSubmission = ParticipationFactory.generateTextSubmission("example text", Language.ENGLISH, true);
        textExerciseUtilService.saveTextSubmission(textExercise, textSubmission, userPrefix + "student1");
        exerciseGroup2.addExercise(textExercise);

        // Create a modeling exercise with a dummy submission file. It has always belonged to the second group: the
        // exercise carries the group, and it was generated for exerciseGroup2. There used to be a third group here that
        // the modeling exercise never actually ended up in and that was never added to the exam, so it is gone.
        var modelingExercise = ModelingExerciseFactory.generateModelingExerciseForExam(DiagramType.ClassDiagram, exerciseGroup2);
        modelingExercise = exerciseRepository.save(modelingExercise);
        exerciseConfigurationService.initialize(modelingExercise);
        String emptyActivityModel = TestResourceUtils.loadFileFromResources("test-data/model-submission/empty-activity-diagram.json");
        var modelingSubmission = ParticipationFactory.generateModelingSubmission(emptyActivityModel, true);
        participationUtilService.addSubmission(modelingExercise, modelingSubmission, userPrefix + "student1");
        exerciseGroup2.addExercise(modelingExercise);

        return course;
    }

    /**
     * Saves the passed course to the repository.
     *
     * @param course The course to be saved.
     */
    public void saveCourse(Course course) {
        courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Changes and persists the communication configuration of a course fixture.
     *
     * @param course        the existing course
     * @param configuration the communication and messaging features to enable
     */
    public void setCourseInformationSharingConfiguration(Course course, CourseInformationSharingConfiguration configuration) {
        course.setCourseInformationSharingConfiguration(configuration);
        courseRepo.save(course);
    }

    public void enableMessagingForCourse(Course course) {
        CourseInformationSharingConfiguration currentConfig = course.getCourseInformationSharingConfiguration();
        if (currentConfig == CourseInformationSharingConfiguration.COMMUNICATION_ONLY) {
            course.setCourseInformationSharingConfiguration(CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING);
            courseRepo.saveWithDefaultConfigurations(course);
        }
    }

    /**
     * Switches the presentation assessments of a course on or off, as the course settings do.
     *
     * @param course  the course whose setting changes
     * @param enabled whether instructors and tutors can manage presentations in the course
     */
    public void setPresentationAssessmentsEnabled(Course course, boolean enabled) {
        CourseConfiguration courseConfiguration = courseConfigurationRepository.findByCourseId(course.getId()).orElseThrow();
        courseConfiguration.setPresentationAssessmentsEnabled(enabled);
        course.setCourseConfiguration(courseConfigurationRepository.save(courseConfiguration));
    }

    /**
     * Creates and saves a course with text exercise and a tutor, enrolling users by login prefix.
     *
     * @param userPrefix The login prefix of the test users to enroll (e.g. "examint").
     * @param tutorLogin The login of the tutor to be created.
     * @return The created course.
     */
    public Course createEnrolledCourseWithTextExercise(String userPrefix) {
        Course course = this.createCourse();
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, PAST_TIMESTAMP, PAST_TIMESTAMP, PAST_TIMESTAMP);
        StudentParticipation participation = ParticipationFactory.generateStudentParticipationWithoutUser(InitializationState.INITIALIZED, textExercise);
        studentParticipationRepo.save(participation);
        TextSubmission textSubmission = ParticipationFactory.generateTextSubmission("some text", Language.ENGLISH, true);
        textSubmission.setParticipation(participation);
        textSubmissionRepo.saveAndFlush(textSubmission);
        course.addExercises(textExercise);

        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    public Course createEnrolledCourseWith2ProgrammingExercisesTextExerciseTutorAndEditor(String userPrefix) {
        Course course = this.createCourse();
        TextExercise textExercise = textExerciseUtilService.createIndividualTextExercise(course, PAST_TIMESTAMP, PAST_TIMESTAMP, PAST_TIMESTAMP);
        ProgrammingExercise programmingExercise1 = programmingExerciseUtilService.createSampleProgrammingExercise(course);
        ProgrammingExercise programmingExercise2 = programmingExerciseUtilService.createSampleProgrammingExercise(course, "Title1", "shortnameone");

        course.addExercises(textExercise);
        course.addExercises(programmingExercise1);
        course.addExercises(programmingExercise2);

        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }

    /**
     * Updates the max complaint text limit of the course.
     *
     * @param course             Course which is updated
     * @param complaintTextLimit New complaint text limit
     * @return The updated course.
     */
    public Course updateCourseComplaintTextLimit(Course course, int complaintTextLimit) {
        course.setMaxComplaintTextLimit(complaintTextLimit);
        assertThat(course.getMaxComplaintTextLimit()).as("course contains the correct complaint text limit").isEqualTo(complaintTextLimit);
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Updates the max complaint response text limit of the course.
     *
     * @param course                     Course which is updated.
     * @param complaintResponseTextLimit The new complaint response text limit.
     * @return The updated course.
     */
    public Course updateCourseComplaintResponseTextLimit(Course course, int complaintResponseTextLimit) {
        course.setMaxComplaintResponseTextLimit(complaintResponseTextLimit);
        assertThat(course.getMaxComplaintResponseTextLimit()).as("course contains the correct complaint response text limit").isEqualTo(complaintResponseTextLimit);
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves a course with an exam, exercise groups, and grading scale.
     *
     * @param user                     The student to be added to the exam.
     * @param shortName                The short name prefix of the course.
     * @param withProgrammingExercise  True, if the exam should include programming exercises. False, if the exam does not include programming exercises.
     * @param withAllQuizQuestionTypes True, if the exam should include all quiz question types. False, if they are not needed.
     * @return The created course.
     */
    public Course createCourseWithExamAndExerciseGroupsAndGradingScale(User user, String shortName, boolean withProgrammingExercise, boolean withAllQuizQuestionTypes) {
        Course course = createCourseWithShortName(shortName);
        Exam exam = examUtilService.addExam(course, user, ZonedDateTime.now().minusMinutes(10), ZonedDateTime.now().minusMinutes(5), ZonedDateTime.now().minusMinutes(2),
                ZonedDateTime.now().minusMinutes(1));
        gradingScaleUtilService.generateAndSaveGradingScale(2, new double[] { 0, 50, 100 }, true, 1, Optional.empty(), exam);
        course.addExam(exam);
        examUtilService.addExerciseGroupsAndExercisesToExam(exam, withProgrammingExercise, withAllQuizQuestionTypes);
        return courseRepo.saveWithDefaultConfigurations(course);
    }

    /**
     * Creates and saves a course with an exam, exercise groups, and grading scale, enrolling users by login prefix.
     *
     * @param user                     The student to be added to the exam.
     * @param shortName                The short name prefix of the course.
     * @param withProgrammingExercise  True, if the exam should include programming exercises.
     * @param withAllQuizQuestionTypes True, if the exam should include all quiz question types.
     * @param userPrefix               The login prefix of the test users to enroll (e.g. "examint").
     * @return The created course.
     */
    public Course createEnrolledCourseWithExamAndExerciseGroupsAndGradingScale(User user, String shortName, boolean withProgrammingExercise, boolean withAllQuizQuestionTypes,
            String userPrefix) {
        Course course = createCourseWithExamAndExerciseGroupsAndGradingScale(user, shortName, withProgrammingExercise, withAllQuizQuestionTypes);
        userUtilService.enrollPrefixedUsersInCourse(course, userPrefix);
        return course;
    }
}
