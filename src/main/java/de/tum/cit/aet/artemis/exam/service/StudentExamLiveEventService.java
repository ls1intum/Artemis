package de.tum.cit.aet.artemis.exam.service;

import static java.time.ZonedDateTime.now;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.Optional;

import jakarta.ws.rs.BadRequestException;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.service.messaging.InstanceMessageSendService;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.StudentExam;
import de.tum.cit.aet.artemis.exam.dto.examevent.ExamAttendanceCheckEventDTO;
import de.tum.cit.aet.artemis.exam.repository.StudentExamRepository;
import de.tum.cit.aet.artemis.localci.service.AutomaticAfterDueDateService;

@Conditional(ExamEnabled.class)
@Lazy
@Service
public class StudentExamLiveEventService {

    private final UserRepository userRepository;

    private final StudentExamRepository studentExamRepository;

    private final ExamAccessService examAccessService;

    private final ExamService examService;

    private final ExamLiveEventsService examLiveEventsService;

    private final InstanceMessageSendService instanceMessageSendService;

    private final Optional<AutomaticAfterDueDateService> automaticAfterDueDateService;

    public StudentExamLiveEventService(UserRepository userRepository, StudentExamRepository studentExamRepository, ExamAccessService examAccessService, ExamService examService,
            ExamLiveEventsService examLiveEventsService, InstanceMessageSendService instanceMessageSendService,
            Optional<AutomaticAfterDueDateService> automaticAfterDueDateService) {
        this.userRepository = userRepository;
        this.studentExamRepository = studentExamRepository;
        this.examAccessService = examAccessService;
        this.examService = examService;
        this.examLiveEventsService = examLiveEventsService;
        this.instanceMessageSendService = instanceMessageSendService;
        this.automaticAfterDueDateService = automaticAfterDueDateService;
    }

    /**
     * Updates the working time of a student exam and sends the corresponding live event if the exam is already visible.
     *
     * @param examId        the id of the exam
     * @param studentExamId the id of the student exam
     * @param workingTime   the new working time in seconds
     * @return the updated student exam
     */
    public StudentExam updateWorkingTime(Long examId, Long studentExamId, Integer workingTime) {
        var now = now();
        if (workingTime <= 0) {
            throw new BadRequestException();
        }
        StudentExam studentExam = studentExamRepository.findByIdWithExercisesElseThrow(studentExamId);
        var originalWorkingTime = studentExam.getWorkingTime();

        final Exam exam = examService.findByIdWithExerciseGroupsAndExercisesElseThrow(examId, false);
        // The submission overview must never become visible while this student is still writing, otherwise students who already submitted could use the summary or conduction
        // endpoint to read the exam content while the extended student is still working on it. Reject an individual extension that reaches the configured publication date;
        // the instructor has to move that date first. Test runs and practice exams are exempt, mirroring Exam#isExamSummaryPublished.
        if (!studentExam.isTestRun() && exam.getExamMode().isReal() && exam.getExamSummaryPublicationDate() != null
                && !exam.getStartDate().plusSeconds(workingTime).isBefore(exam.getExamSummaryPublicationDate())) {
            throw new BadRequestAlertException("The working time cannot be extended to or past the submission overview publication date. Move that date first.", "studentExam",
                    "examSummaryPublicationDateConflict");
        }
        // The example solutions must not become visible while this student is still writing either.
        if (!studentExam.isTestRun() && exam.getExamMode().isReal() && exam.getExampleSolutionPublicationDate() != null
                && exam.getStartDate().plusSeconds(workingTime).isAfter(exam.getExampleSolutionPublicationDate())) {
            throw new BadRequestAlertException("The working time cannot be extended past the example solution publication date. Move that date first.", "studentExam",
                    "exampleSolutionPublicationDateConflict");
        }
        final ZonedDateTime originalLatestExamEndDateWithGrace = automaticAfterDueDateService.map(service -> service.getLatestExamEndDateWithGrace(exam)).orElse(null);

        if (studentExamRepository.updateWorkingTime(studentExamId, workingTime, SecurityUtils.getCurrentUserLogin().orElse(Constants.SYSTEM_ACCOUNT), Instant.now()) == 0) {
            throw new EntityNotFoundException("StudentExam", studentExamId);
        }
        studentExam.setWorkingTime(workingTime);

        if (!studentExam.isTestRun()) {
            if (now.isAfter(exam.getVisibleDate())) {
                examLiveEventsService.createAndSendWorkingTimeUpdateEvent(studentExam, workingTime, originalWorkingTime, false);
            }
            if (automaticAfterDueDateService.isPresent()) {
                automaticAfterDueDateService.orElseThrow().updateAndSaveBuildAndTestDateInProgrammingExercisesOfExam(exam, originalLatestExamEndDateWithGrace)
                        .forEach(instanceMessageSendService::sendProgrammingExerciseSchedule);
            }
        }

        return studentExam;
    }

    /**
     * Creates an attendance check event for the student exam of the given student in the exam.
     *
     * @param examId       the id of the exam
     * @param studentLogin the login of the student
     * @param message      the optional message to display to the student
     * @return the created attendance check event
     */
    public ExamAttendanceCheckEventDTO createAttendanceCheckEvent(Long examId, String studentLogin, String message) {
        var student = userRepository.getUserByLoginElseThrow(studentLogin);
        StudentExam studentExam = studentExamRepository.findWithExercisesByUserIdAndExamId(student.getId(), examId, false).orElseThrow();

        examAccessService.checkStudentExamExistsAndBelongsToExamElseThrow(studentExam.getId(), examId);

        var exam = studentExam.getExam();
        if (!exam.isVisibleToStudents()) {
            throw new BadRequestAlertException("Exam is not visible to students", "exam", "examNotVisible");
        }

        var event = examLiveEventsService.createAndSendExamAttendanceCheckEvent(studentExam, message);

        return event.asDTO();
    }
}
