package de.tum.cit.aet.artemis.exam.domain;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import org.jspecify.annotations.NonNull;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.domain.AbstractAuditingEntity;
import de.tum.cit.aet.artemis.core.domain.Parent;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.participation.StudentParticipation;

@Entity
@Table(name = "student_exam")
public class StudentExam extends AbstractAuditingEntity {

    // The columns with the start and the hand-in are written only by queries of the repository. Saving a student exam that was loaded earlier must not reset them.
    @Column(name = "submitted", updatable = false)
    private Boolean submitted;

    /**
     * The individual working time per student in seconds
     * The default working time of an exam is stored in exam.workingTime
     */
    @Column(name = "working_time")
    private Integer workingTime;

    @Column(name = "started", updatable = false)
    private Boolean started;

    @Column(name = "started_date", updatable = false)
    private ZonedDateTime startedDate;

    @Column(name = "submission_date", updatable = false)
    private ZonedDateTime submissionDate;

    // The unique index on real attempts needs the mode on this row. The composite foreign key verifies it against the exam.
    @Enumerated(EnumType.STRING)
    @Column(name = "exam_mode", nullable = false, updatable = false, length = 50)
    private ExamMode examMode;

    @Column(name = "test_run")
    private Boolean testRun;

    /**
     * When this practice-exam attempt reserved its slot against the cross-attempt Athena feedback request cap (see
     * {@link de.tum.cit.aet.artemis.exam.service.StudentExamAthenaFeedbackService}). Null means the attempt has not requested
     * Athena feedback yet.
     */
    @Column(name = "athena_feedback_requested_date")
    private ZonedDateTime athenaFeedbackRequestedDate;

    @ManyToOne
    @JoinColumn(name = "exam_id", nullable = false)
    @Parent
    private Exam exam;

    @ManyToOne
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToMany
    @JoinTable(name = "student_exam_exercise", joinColumns = @JoinColumn(name = "student_exam_id", referencedColumnName = "id"), inverseJoinColumns = @JoinColumn(name = "exercise_id", referencedColumnName = "id"))
    @OrderColumn(name = "exercise_order")
    private List<Exercise> exercises = new ArrayList<>();

    @OneToMany(mappedBy = "studentExam", cascade = CascadeType.REMOVE, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<ExamSession> examSessions = new HashSet<>();

    /**
     * The participations of a practice attempt. Each attempt has its own, so a participation belongs to at most one student exam. The link is in its own table, because
     * participations of courses have no student exam. Only practice attempts use it.
     */
    @OneToMany
    @JoinTable(name = "student_exam_participation", joinColumns = @JoinColumn(name = "student_exam_id", referencedColumnName = "id"), inverseJoinColumns = @JoinColumn(name = "participation_id", referencedColumnName = "id", unique = true))
    private Set<StudentParticipation> studentParticipations = new HashSet<>();

    public Boolean isSubmitted() {
        return submitted;
    }

    public boolean isTestRun() {
        return Boolean.TRUE.equals(testRun);
    }

    public ExamMode getExamMode() {
        return examMode;
    }

    public void setTestRun(boolean testRun) {
        this.testRun = testRun;
    }

    public void setSubmitted(Boolean submitted) {
        this.submitted = submitted;
    }

    public Integer getWorkingTime() {
        return workingTime;
    }

    public void setWorkingTime(Integer workingTime) {
        this.workingTime = workingTime;
    }

    public Boolean isStarted() {
        return started;
    }

    /**
     * Sets the started flag to true and sets the startedDate to the current date
     *
     * @param startedDate the date when the exam was started
     */
    public void setStartedAndStartDate(ZonedDateTime startedDate) {
        this.started = true;
        this.startedDate = startedDate;
    }

    public ZonedDateTime getStartedDate() {
        return startedDate;
    }

    public ZonedDateTime getSubmissionDate() {
        return submissionDate;
    }

    public void setSubmissionDate(ZonedDateTime submissionDate) {
        this.submissionDate = submissionDate;
    }

    public ZonedDateTime getAthenaFeedbackRequestedDate() {
        return athenaFeedbackRequestedDate;
    }

    public void setAthenaFeedbackRequestedDate(ZonedDateTime athenaFeedbackRequestedDate) {
        this.athenaFeedbackRequestedDate = athenaFeedbackRequestedDate;
    }

    @NonNull
    public Exam getExam() {
        return exam;
    }

    public void setExam(Exam exam) {
        this.exam = exam;
        this.examMode = exam == null ? null : exam.getExamMode();
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public List<Exercise> getExercises() {
        return exercises;
    }

    public void setExercises(List<Exercise> exercises) {
        this.exercises = exercises;
    }

    public StudentExam addExercise(Exercise exercise) {
        this.exercises.add(exercise);
        return this;
    }

    public StudentExam removeExercise(Exercise exercise) {
        this.exercises.remove(exercise);
        return this;
    }

    public Set<ExamSession> getExamSessions() {
        return examSessions;
    }

    public Set<StudentParticipation> getStudentParticipations() {
        return studentParticipations;
    }

    public void setStudentParticipations(Set<StudentParticipation> studentParticipations) {
        this.studentParticipations = studentParticipations;
    }

    /**
     * Adds the given exam session to the student exam
     *
     * @param examSession the exam session to add
     * @return the student exam with the added exam session
     */
    public StudentExam addExamSession(ExamSession examSession) {
        this.examSessions.add(examSession);
        examSession.setStudentExam(this);
        return this;
    }

    /**
     * check if the individual student exam has ended (based on the working time)
     * For practice exams, we cannot use exam.startTime, but need to use the student.startedDate. If this is not yet set,
     * the studentExams has not yet started and therefore cannot be ended.
     *
     * @return true if the exam has finished, otherwise false, null if this cannot be determined
     */
    public Boolean isEnded() {
        return isEnded(exam, testRun, started, startedDate, workingTime);
    }

    /**
     * Scalar form of {@link #isEnded()} for callers that read those five values as a projection rather than loading the
     * student exam, which drags its eager exam, that exam's course and the course configuration behind it. Shared so
     * the two cannot drift apart.
     *
     * @param exam        the exam the student exam belongs to
     * @param testRun     whether the student exam is an instructor test run
     * @param started     whether the student has started the exam
     * @param startedDate when the student started, only relevant for practice exams
     * @param workingTime the working time in seconds
     * @return true if the exam has finished, false if not, null if this cannot be determined
     */
    public static Boolean isEnded(Exam exam, Boolean testRun, Boolean started, ZonedDateTime startedDate, Integer workingTime) {
        return exam == null ? null : isEnded(exam.getExamMode(), exam.getStartDate(), exam.getWorkingTime(), testRun, started, startedDate, workingTime);
    }

    /**
     * Form of {@link #isEnded()} for callers that read the exam as a projection, too.
     *
     * @param examMode        the exam mode
     * @param examStartDate   the start date of the exam
     * @param examWorkingTime the working time of the exam in seconds, which is the length of a supervised session
     * @param testRun         whether the student exam is an instructor test run
     * @param started         whether the student has started the exam
     * @param startedDate     when the student started, only relevant for practice exams
     * @param workingTime     the working time of the student in seconds
     * @return true if the exam has finished, false if not, null if this cannot be determined
     */
    public static Boolean isEnded(ExamMode examMode, ZonedDateTime examStartDate, int examWorkingTime, Boolean testRun, Boolean started, ZonedDateTime startedDate,
            Integer workingTime) {
        if (examStartDate == null || workingTime == null) {
            return null;
        }
        if (Boolean.TRUE.equals(testRun)) {
            return false;
        }
        if (!examMode.isReal() && !Boolean.TRUE.equals(started) && startedDate == null) {
            return false;
        }
        return ZonedDateTime.now().isAfter(individualEndDate(examMode, Exam.supervisedSessionEndDate(examStartDate, examWorkingTime), examStartDate, startedDate, workingTime));
    }

    /**
     * Check if the individual student exam is finished
     * A student exam is finished if it's started and either submitted or the time has passed
     *
     * @return true if the exam is finished, otherwise false
     */
    public boolean isFinished() {
        return isFinished(isStarted(), isEnded(), isSubmitted());
    }

    public static boolean isFinished(Boolean started, Boolean ended, Boolean submitted) {
        return Boolean.TRUE.equals(started) && (Boolean.TRUE.equals(ended) || Boolean.TRUE.equals(submitted));
    }

    /**
     * Returns the individual exam end date taking the working time of this student exam into account.
     * For practice exams, the startedDate needs to be defined as this is not equal to exam.startDate
     *
     * @return the ZonedDateTime that marks the exam end for this student (excluding grace period), or null for practice exams with undefined startedDate
     */
    public ZonedDateTime getIndividualEndDate() {
        return individualEndDate(exam, startedDate, workingTime);
    }

    /**
     * Returns the individual exam end date for the given exam, start date and working time, without needing a
     * {@link StudentExam} instance. Callers that only read a projection of those three values (rather than loading the
     * whole student exam) share this computation so it cannot drift from {@link #getIndividualEndDate()}.
     *
     * @param exam        the exam the student exam belongs to
     * @param startedDate the date the student started the exam, only relevant for practice exams
     * @param workingTime the working time of the student exam in seconds
     * @return the ZonedDateTime that marks the exam end for this student (excluding grace period), or null for practice exams with undefined startedDate
     */
    public static ZonedDateTime individualEndDate(Exam exam, ZonedDateTime startedDate, int workingTime) {
        return individualEndDate(exam.getExamMode(), exam.getExamMode() == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION ? exam.getSupervisedSessionEndDate() : null,
                exam.getStartDate(), startedDate, workingTime);
    }

    /**
     * Scalar form of {@link #individualEndDate(Exam, ZonedDateTime, int)} for callers that read the exam as a
     * projection rather than loading the entity.
     *
     * @param examMode                 the exam mode
     * @param supervisedSessionEndDate the end of the supervised session
     * @param examStartDate            the start date of the exam
     * @param startedDate              the date the student started the exam, only relevant for practice exams
     * @param workingTime              the working time of the student exam in seconds
     * @return the ZonedDateTime that marks the exam end for this student (excluding grace period), or null for practice exams with undefined startedDate
     */
    public static ZonedDateTime individualEndDate(ExamMode examMode, ZonedDateTime supervisedSessionEndDate, ZonedDateTime examStartDate, ZonedDateTime startedDate,
            int workingTime) {
        if (examMode == ExamMode.PRACTICE || examMode == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION && startedDate != null && !startedDate.isBefore(supervisedSessionEndDate)) {
            if (startedDate == null) {
                return null;
            }
            return startedDate.plusSeconds(workingTime);
        }
        return examStartDate.plusSeconds(workingTime);
    }

    /**
     * Whether the content of the exam is currently withheld from the student: in a real exam with a later date for the submission overview, an attempt that was handed in, or
     * whose working time including the grace period is over, shows its content again only once the overview is visible.
     *
     * @return true if the content is withheld until the submission overview is visible
     */
    public boolean isContentWithheldUntilSummary() {
        return exam != null && isContentWithheldUntilSummary(testRun, submitted, workingTime, exam.getExamMode(), exam.isExamSummaryPublished(), exam.getStartDate(),
                exam.getGracePeriod(), startedDate);
    }

    /**
     * Scalar form of {@link #isContentWithheldUntilSummary()} for callers that read the student exam as a projection.
     *
     * @param testRun          whether the student exam is an instructor test run
     * @param submitted        whether the student has handed the exam in
     * @param workingTime      the working time of the student exam in seconds, may be null
     * @param examMode         the exam mode
     * @param summaryPublished whether the summary of the exam is published
     * @param examStartDate    the start date of the exam
     * @param gracePeriod      the grace period of the exam in seconds, may be null
     * @param startedDate      the date the student started the exam
     * @return true if the content is withheld until the submission overview is visible
     */
    public static boolean isContentWithheldUntilSummary(Boolean testRun, Boolean submitted, Integer workingTime, ExamMode examMode, boolean summaryPublished,
            ZonedDateTime examStartDate, Integer gracePeriod, ZonedDateTime startedDate) {
        if (Boolean.TRUE.equals(testRun) || !examMode.isReal() || summaryPublished) {
            return false;
        }
        if (Boolean.TRUE.equals(submitted)) {
            return true;
        }
        // Only a real exam gets here, and its end does not depend on a supervised session.
        return workingTime != null && ZonedDateTime.now().isAfter(individualEndDateWithGracePeriod(examMode, null, examStartDate, gracePeriod, startedDate, workingTime));
    }

    /**
     * Returns the individual exam end date taking the working time of this student exam into account and the grace period set for this exam
     *
     * @return the ZonedDateTime that marks the exam end for this student, including the exam's grace period, or null for practice exams with undefined startedDate
     */
    public ZonedDateTime getIndividualEndDateWithGracePeriod() {
        return individualEndDateWithGracePeriod(exam, startedDate, workingTime);
    }

    /**
     * Returns the individual exam end date including the exam's grace period, without needing a {@link StudentExam}
     * instance. See {@link #individualEndDate(Exam, ZonedDateTime, int)} for why this is static.
     *
     * @param exam        the exam the student exam belongs to
     * @param startedDate the date the student started the exam, only relevant for practice exams
     * @param workingTime the working time of the student exam in seconds
     * @return the ZonedDateTime that marks the exam end for this student including the grace period, or null for practice exams with undefined startedDate
     */
    public static ZonedDateTime individualEndDateWithGracePeriod(Exam exam, ZonedDateTime startedDate, int workingTime) {
        return individualEndDateWithGracePeriod(exam.getExamMode(), exam.getExamMode() == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION ? exam.getSupervisedSessionEndDate() : null,
                exam.getStartDate(), exam.getGracePeriod(), startedDate, workingTime);
    }

    /**
     * Scalar form of {@link #individualEndDateWithGracePeriod(Exam, ZonedDateTime, int)} for callers that read the exam
     * as a projection rather than loading the entity.
     *
     * @param examMode                 the exam mode
     * @param supervisedSessionEndDate the end of the supervised session
     * @param examStartDate            the start date of the exam
     * @param gracePeriod              the grace period of the exam in seconds, may be null
     * @param startedDate              the date the student started the exam, only relevant for practice exams
     * @param workingTime              the working time of the student exam in seconds
     * @return the ZonedDateTime that marks the exam end for this student including the grace period, or null for practice exams with undefined startedDate
     */
    public static ZonedDateTime individualEndDateWithGracePeriod(ExamMode examMode, ZonedDateTime supervisedSessionEndDate, ZonedDateTime examStartDate, Integer gracePeriod,
            ZonedDateTime startedDate, int workingTime) {
        int gracePeriodInSeconds = Objects.requireNonNullElse(gracePeriod, 0);
        if (examMode == ExamMode.PRACTICE || examMode == ExamMode.PRACTICE_WITH_SUPERVISED_SESSION && startedDate != null && !startedDate.isBefore(supervisedSessionEndDate)) {
            if (startedDate == null) {
                return null;
            }
            return startedDate.plusSeconds((long) workingTime + gracePeriodInSeconds);
        }
        return examStartDate.plusSeconds((long) workingTime + gracePeriodInSeconds);
    }

    /**
     * Determines if the Results of an Exam are already published
     * For a practice exam, the Results are automatically published once the studentExam was submitted
     * For real exams, {@link Exam#resultsPublished()} is called
     *
     * @return true the results are published
     */
    public boolean areResultsPublishedYet() {
        return areResultsPublishedYet(exam.getExamMode(), submitted, exam.getPublishResultsDate());
    }

    private static boolean areResultsPublishedYet(ExamMode examMode, Boolean submitted, ZonedDateTime publishResultsDate) {
        return examMode.isReal() ? Exam.resultsPublished(publishResultsDate) : Boolean.TRUE.equals(submitted);
    }

    /**
     * The single gate for whether quiz solutions may go on the wire for this student exam: test runs are exempt from
     * masking (the instructor testing the exam already knows the solutions), otherwise solutions are revealed only
     * once the results are published (see {@link #areResultsPublishedYet()}).
     *
     * @return true if quiz solutions may be revealed
     */
    public boolean shouldRevealQuizSolutions() {
        return isTestRun() || areResultsPublishedYet();
    }

    /**
     * Scalar form of {@link #shouldRevealQuizSolutions()} for callers that read the student exam as a projection.
     *
     * @param testRun            whether the student exam is an instructor test run
     * @param examMode           the mode of the exam
     * @param submitted          whether the student has handed the exam in
     * @param publishResultsDate when the results of the exam are published
     * @return true if quiz solutions may be revealed
     */
    public static boolean shouldRevealQuizSolutions(boolean testRun, ExamMode examMode, Boolean submitted, ZonedDateTime publishResultsDate) {
        return testRun || areResultsPublishedYet(examMode, submitted, publishResultsDate);
    }

}
