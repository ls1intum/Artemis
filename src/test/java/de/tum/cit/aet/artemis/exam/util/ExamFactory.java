package de.tum.cit.aet.artemis.exam.util;

import static java.time.ZonedDateTime.now;

import java.time.ZonedDateTime;

import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExerciseGroup;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.ExamImportDTO;
import de.tum.cit.aet.artemis.exam.dto.ExamUpdateDTO;

/**
 * Factory for creating Exams and related objects.
 */
public class ExamFactory {

    /**
     * Creates an Exam with student review dates set [now; now + 60min]
     *
     * @param course The associated course
     * @return The newly created Exam
     */
    public static Exam generateExamWithStudentReviewDates(Course course) {
        Exam exam = generateExamHelper(course, false);
        ZonedDateTime currentTime = now();
        exam.setNumberOfExercisesInExam(1);
        exam.setRandomizeExerciseOrder(false);
        exam.setExamStudentReviewStart(currentTime);
        exam.setExamStudentReviewEnd(currentTime.plusMinutes(60));
        return exam;
    }

    /**
     * Creates an Exam without student review dates set
     *
     * @param course The associated course
     * @return The newly created Exam
     */
    public static Exam generateExam(Course course) {
        return generateExamHelper(course, false);
    }

    /**
     * Creates an Exam
     *
     * @param course       The associated course
     * @param visibleDate  The visible date of the Exam
     * @param startDate    The start date of the Exam
     * @param endDate      The end date of the Exam
     * @param practiceExam True, if the Exam is a test exam
     * @return The newly created Exam
     */
    public static Exam generateExam(Course course, ZonedDateTime visibleDate, ZonedDateTime startDate, ZonedDateTime endDate, boolean practiceExam) {
        Exam exam = new Exam();
        exam.setTitle((practiceExam ? "Test" : "Real") + " exam 1");
        exam.setExamMode(practiceExam ? ExamMode.PRACTICE : ExamMode.REAL);
        exam.setVisibleDate(visibleDate);
        exam.setStartDate(startDate);
        exam.setEndDate(endDate);
        exam.setWorkingTime(3000);
        exam.setStartText("Start Text");
        exam.setEndText("End Text");
        exam.setConfirmationStartText("Confirmation Start Text");
        exam.setConfirmationEndText("Confirmation End Text");
        exam.setExamMaxPoints(90);
        exam.setNumberOfExercisesInExam(1);
        exam.setRandomizeExerciseOrder(false);
        exam.setNumberOfCorrectionRoundsInExam(practiceExam ? 0 : 1);
        exam.setCourse(course);
        return exam;
    }

    /**
     * Creates the request that creates or updates an Exam and gives its Channel a name
     *
     * @param exam        The Exam with the values to send
     * @param channelName The name of the Channel
     * @return The request
     */
    public static ExamUpdateDTO createRequest(Exam exam, String channelName) {
        var values = ExamUpdateDTO.of(exam);
        return new ExamUpdateDTO(values.id(), values.title(), values.examMode(), values.examWithAttendanceCheck(), values.visibleDate(), values.startDate(), values.endDate(),
                values.publishResultsDate(), values.examStudentReviewStart(), values.examStudentReviewEnd(), values.gracePeriod(), values.workingTime(), values.startText(),
                values.endText(), values.confirmationStartText(), values.confirmationEndText(), values.examMaxPoints(), values.randomizeExerciseOrder(),
                values.numberOfExercisesInExam(), values.numberOfCorrectionRoundsInExam(), values.examiner(), values.moduleNumber(), values.courseName(),
                values.exampleSolutionPublicationDate(), values.examSummaryPublicationDate(), channelName, values.exampleSolutionsVisibleToTutors());
    }

    /**
     * Creates the request that imports an Exam and gives the Channel of the new Exam a name
     *
     * @param exam        The Exam to import
     * @param course      The course that receives the new Exam
     * @param channelName The name of the Channel
     * @return The request
     */
    public static ExamImportDTO createImportRequest(Exam exam, Course course, String channelName) {
        return new ExamImportDTO(createRequest(exam, channelName).withoutId(), course.getId(), ExamImportDTO.of(exam, course.getId()).exerciseGroups());
    }

    /**
     * Creates a test Exam (test exams have no student review dates)
     *
     * @param course The associated course
     * @return The newly created Exam
     */
    public static Exam generatePracticeExam(Course course) {
        return generateExamHelper(course, true);
    }

    /**
     * Creates an Exam
     *
     * @param course       The associated course
     * @param practiceExam True, if the Exam is a test exam
     * @return The newly created Exam
     */
    private static Exam generateExamHelper(Course course, boolean practiceExam) {
        ZonedDateTime currentTime = now();
        return generateExam(course, currentTime, currentTime.plusMinutes(10), currentTime.plusMinutes(practiceExam ? 80 : 60), practiceExam);
    }

    /**
     * Creates an ExerciseGroup and adds it to the given exam
     *
     * @param mandatory True, if the exercise group is mandatory
     * @param exam      The exam that this exercise group should be added to
     * @return The newly created ExerciseGroup
     */
    public static ExerciseGroup generateExerciseGroup(boolean mandatory, Exam exam) {
        return generateExerciseGroupWithTitle(mandatory, exam, "Exercise group title");
    }

    /**
     * Creates an ExerciseGroup for an Exam
     *
     * @param mandatory True, if the exercise group is mandatory
     * @param exam      The exam that this exercise group should be added to
     * @param title     The title of the exercise group
     * @return The newly created ExerciseGroup
     */
    public static ExerciseGroup generateExerciseGroupWithTitle(boolean mandatory, Exam exam, String title) {
        ExerciseGroup exerciseGroup = new ExerciseGroup();
        exerciseGroup.setTitle(title);
        exerciseGroup.setIsMandatory(mandatory);
        exam.addExerciseGroup(exerciseGroup);
        return exerciseGroup;
    }

    /**
     * Creates a StudentExam that is linked to the given exam
     *
     * @param exam The exam to be linked to the studentExam
     * @return The newly created StudentExam
     */
    public static StudentExam generateStudentExam(Exam exam) {
        StudentExam studentExam = new StudentExam();
        studentExam.setExam(exam);
        studentExam.setTestRun(false);
        return studentExam;
    }

    /**
     * Creates a StudentExam for a test exam
     *
     * @param exam The exam to be linked to the studentExam
     * @return The newly created StudentExam
     */
    public static StudentExam generateStudentExamForPracticeExam(Exam exam) {
        StudentExam studentExam = new StudentExam();
        studentExam.setExam(exam);
        studentExam.setWorkingTime(exam.getWorkingTime());
        studentExam.setTestRun(false);
        return studentExam;
    }

    /**
     * Creates a StudentExam that is linked to the given exam and is a test run
     *
     * @param exam The exam to be linked to the studentExam
     * @return The newly created StudentExam
     */
    public static StudentExam generateExamTestRun(Exam exam) {
        StudentExam studentExam = new StudentExam();
        studentExam.setExam(exam);
        studentExam.setTestRun(true);
        return studentExam;
    }

    /**
     * Creates an Exam with an ExerciseGroup
     *
     * @param course    The associated course
     * @param mandatory True, if the exercise group is mandatory
     * @return The newly created Exam
     */
    public static Exam generateExamWithExerciseGroup(Course course, boolean mandatory) {
        Exam exam = generateExam(course);
        generateExerciseGroup(mandatory, exam);

        return exam;
    }
}
