package de.tum.cit.aet.artemis.plagiarism.service;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.repository.UserRepository;
import de.tum.cit.aet.artemis.communication.domain.Post;
import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.notification.service.notifications.SingleUserNotificationService;
import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismCase;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparison;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismSubmission;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismVerdict;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismCaseInfoDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismVerdictRequestDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismCaseRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismSubmissionRepository;

@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class PlagiarismCaseService {

    private static final Logger log = LoggerFactory.getLogger(PlagiarismCaseService.class);

    private static final String ENTITY_NAME = "plagiarismCase";

    private final PlagiarismCaseRepository plagiarismCaseRepository;

    private final PlagiarismComparisonRepository plagiarismComparisonRepository;

    private final UserRepository userRepository;

    private final SingleUserNotificationService singleUserNotificationService;

    private final PlagiarismSubmissionRepository plagiarismSubmissionRepository;

    public PlagiarismCaseService(PlagiarismCaseRepository plagiarismCaseRepository, PlagiarismComparisonRepository plagiarismComparisonRepository, UserRepository userRepository,
            SingleUserNotificationService singleUserNotificationService, PlagiarismSubmissionRepository plagiarismSubmissionRepository) {
        this.plagiarismCaseRepository = plagiarismCaseRepository;
        this.plagiarismComparisonRepository = plagiarismComparisonRepository;
        this.userRepository = userRepository;
        this.singleUserNotificationService = singleUserNotificationService;
        this.plagiarismSubmissionRepository = plagiarismSubmissionRepository;
    }

    /**
     * Save the verdict for a plagiarism case.
     * <ul>
     * <li>If the verdict is a point deduction additionally save the point deduction.</li>
     * <li>If the verdict is a warning additionally save the warning message.</li>
     * </ul>
     * A verdict can only be determined once and only after the student was notified about the case. Determining the same verdict again keeps it
     * and notifies the student again, so that an instructor can recover if notifying the student failed after the verdict was saved.
     *
     * @param plagiarismCaseId     the ID of the plagiarism case for which to save the verdict
     * @param plagiarismVerdictDTO the verdict to be saved
     * @return the plagiarism case with the verdict
     * @throws BadRequestAlertException if the student was not notified about the case
     * @throws ConflictException        if the case already has a different verdict, or no confirmed comparison as evidence, e.g. because a new plagiarism check removed it
     */
    public PlagiarismCase updatePlagiarismCaseVerdict(long plagiarismCaseId, PlagiarismVerdictRequestDTO plagiarismVerdictDTO) {
        PlagiarismCase plagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCaseId);
        PlagiarismVerdict verdict = plagiarismVerdictDTO.verdict();
        String verdictMessage = verdict == PlagiarismVerdict.WARNING ? plagiarismVerdictDTO.verdictMessage() : null;
        int verdictPointDeduction = verdict == PlagiarismVerdict.POINT_DEDUCTION ? plagiarismVerdictDTO.verdictPointDeduction() : 0;
        ZonedDateTime verdictDate = ZonedDateTime.now(ZoneId.systemDefault());
        User user = userRepository.getUserWithAuthorities();

        int updatedCases = plagiarismCaseRepository.setVerdictIfAbsentLocked(plagiarismCaseId, verdict, verdictMessage, verdictPointDeduction, verdictDate, user);
        if (updatedCases == 0) {
            PlagiarismCase currentPlagiarismCase = plagiarismCaseRepository.findByIdElseThrow(plagiarismCaseId);
            if (currentPlagiarismCase.getVerdict() == null) {
                if (currentPlagiarismCase.getPost() != null) {
                    throw new ConflictException("The plagiarism case contains no confirmed comparison that a verdict could be based on", ENTITY_NAME, "caseWithoutComparison");
                }
                throw new BadRequestAlertException("The student has to be notified before a verdict can be determined", ENTITY_NAME, "studentNotNotified");
            }
            // Earlier versions kept the message and the percentage of a former verdict, so only those that belong to the verdict are compared
            if (currentPlagiarismCase.getVerdict() != verdict
                    || (verdict == PlagiarismVerdict.WARNING && !Objects.equals(currentPlagiarismCase.getVerdictMessage(), verdictMessage))
                    || currentPlagiarismCase.pointDeductionOfVerdict() != verdictPointDeduction) {
                throw new ConflictException("The verdict of this plagiarism case has already been determined", ENTITY_NAME, "verdictAlreadyDetermined");
            }
            // The same verdict was determined again, for instance because notifying the student failed after the verdict was saved.
            // The verdict stays as it is, and the student is notified again.
            singleUserNotificationService.notifyUserAboutPlagiarismCaseVerdict(currentPlagiarismCase, currentPlagiarismCase.getStudent());
            return currentPlagiarismCase;
        }

        plagiarismCase.setVerdict(verdict);
        plagiarismCase.setVerdictMessage(verdictMessage);
        plagiarismCase.setVerdictPointDeduction(verdictPointDeduction);
        plagiarismCase.setVerdictDate(verdictDate);
        plagiarismCase.setVerdictBy(user);
        // Notify the student about the verdict
        singleUserNotificationService.notifyUserAboutPlagiarismCaseVerdict(plagiarismCase, plagiarismCase.getStudent());
        return plagiarismCase;
    }

    /**
     * Notify the student about the plagiarism case and its post, which was already saved.
     *
     * @param plagiarismCaseId the ID of the plagiarism case the post belongs to
     * @param post             the saved post of the plagiarism case
     */
    public void savePostForPlagiarismCaseAndNotifyStudent(long plagiarismCaseId, Post post) {
        PlagiarismCase plagiarismCase = plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(plagiarismCaseId);
        // The post is already saved and links the case, so the case is not saved again: saving this copy could overwrite a verdict
        // set in the meantime. The post is only set here so that the notification shows the post that was just created.
        plagiarismCase.setPost(post);
        singleUserNotificationService.notifyUserAboutNewPlagiarismCase(plagiarismCase, plagiarismCase.getStudent());
    }

    /**
     * Notify the student about the plagiarism case and its post, which was already saved.
     *
     * @param plagiarismCaseId the ID of the plagiarism case the post belongs to
     * @param post             the saved post of the plagiarism case
     */
    public void saveAnonymousPostForPlagiarismCaseAndNotifyStudent(long plagiarismCaseId, Post post) {
        PlagiarismCase plagiarismCase = plagiarismCaseRepository.findByIdWithPlagiarismSubmissionsElseThrow(plagiarismCaseId);
        // The post is already saved and links the case, so the case is not saved again: saving this copy could overwrite a verdict
        // set in the meantime. The post is only set here so that the notification shows the post that was just created.
        plagiarismCase.setPost(post);
        singleUserNotificationService.notifyUserAboutNewContinuousPlagiarismControlPlagiarismCase(plagiarismCase, plagiarismCase.getStudent());
    }

    /**
     * Create or add to plagiarism cases for both students involved in a plagiarism comparison if it is determined to be plagiarism.
     *
     * @param plagiarismComparisonId the ID of the plagiarism comparison
     */
    public void createOrAddToPlagiarismCasesForComparison(long plagiarismComparisonId) {
        var plagiarismComparison = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparisonId);
        // handle student A
        createOrAddToPlagiarismCaseForStudent(plagiarismComparison, plagiarismComparison.getSubmissionAElseThrow(), false);
        // handle student B
        createOrAddToPlagiarismCaseForStudent(plagiarismComparison, plagiarismComparison.getSubmissionBElseThrow(), false);
    }

    /**
     * Get the plagiarism case for a student and exercise.
     *
     * @param exerciseId the ID of the exercise
     * @param userId     the ID of the student
     * @return the plagiarism case for the student and exercise if it exists
     */
    public Optional<PlagiarismCaseInfoDTO> getPlagiarismCaseInfoForExerciseAndUser(long exerciseId, long userId) {
        return plagiarismCaseRepository.findByStudentIdAndExerciseIdWithPost(userId, exerciseId)
                // the student was notified if the plagiarism case is available (due to the nature of the query above)
                // the following line is already checked in the SQL statement, but we want to ensure it 100%
                .filter((plagiarismCase) -> plagiarismCase.getPost() != null).map((plagiarismCase) -> {
                    // Note: we only return the ID and verdict to tell the client there is a confirmed plagiarism case with student notification (post)
                    // and to support navigating to the detail page
                    // all other information might be irrelevant or sensitive and could lead to longer loading times
                    return new PlagiarismCaseInfoDTO(plagiarismCase.getId(), plagiarismCase.getVerdict(), plagiarismCase.isCreatedByContinuousPlagiarismControl());
                });
    }

    /**
     * Create or add to a plagiarism case for a student defined via the submission involved in a plagiarism comparison.
     * The following logic applies:
     *
     * <ul>
     * <li>Create a new plagiarism case if the student isn't already part of a plagiarism case in the exercise</li>
     * <li>Add the submission of the student to existing plagiarism case otherwise</li>
     * </ul>
     *
     * @param plagiarismComparison                 the plagiarism comparison for which to create the plagiarism case
     * @param plagiarismSubmission                 the plagiarism submission of the student for which to create the plagiarism case
     * @param createdByContinuousPlagiarismControl true is the plagiarism comparison was created by the continuous plagiarism control
     * @return the created or updated plagiarism case
     */
    public PlagiarismCase createOrAddToPlagiarismCaseForStudent(PlagiarismComparison plagiarismComparison, PlagiarismSubmission plagiarismSubmission,
            boolean createdByContinuousPlagiarismControl) {
        var plagiarismCase = plagiarismCaseRepository.findByStudentLoginAndExerciseIdWithPlagiarismSubmissions(plagiarismSubmission.getStudentLogin(),
                plagiarismComparison.getPlagiarismResult().getExercise().getId());
        if (plagiarismCase.isPresent()) {
            // add submission to existing PlagiarismCase for student
            plagiarismSubmission.setPlagiarismCase(plagiarismCase.get());
            // we do not save plagiarism comparison or plagiarism submission directly because due to issues with Cascade_All, it will automatically delete matches and re-add them
            // we actually use a custom modifying query to avoid all issues with Cascade ALL
            plagiarismSubmissionRepository.updatePlagiarismCase(plagiarismSubmission.getId(), plagiarismCase.get());
            return plagiarismCase.get();
        }
        else {
            // create new PlagiarismCase for student
            var student = userRepository.getUserByLoginElseThrow(plagiarismSubmission.getStudentLogin());
            PlagiarismCase newPlagiarismCase = new PlagiarismCase();
            newPlagiarismCase.setExercise(plagiarismComparison.getPlagiarismResult().getExercise());
            newPlagiarismCase.setStudent(student);
            newPlagiarismCase.setCreatedByContinuousPlagiarismControl(createdByContinuousPlagiarismControl);
            var savedPlagiarismCase = plagiarismCaseRepository.save(newPlagiarismCase);
            plagiarismSubmission.setPlagiarismCase(savedPlagiarismCase);
            // we do not save plagiarism comparison or plagiarism submission directly because due to issues with Cascade_All, it will automatically delete matches and re-add them
            // we actually use a custom modifying query to avoid all issues with Cascade ALL
            plagiarismSubmissionRepository.updatePlagiarismCase(plagiarismSubmission.getId(), savedPlagiarismCase);
            return savedPlagiarismCase;
        }
    }

    /**
     * Denies the plagiarism comparison and removes its plagiarism submissions from the plagiarism cases of both students involved in it.
     * Deletes the plagiarism case of either student if it doesn't contain any submissions afterwards.
     * If the case of either student has a verdict, nothing changes, because the comparison is the evidence for the verdict, which cannot be reverted.
     *
     * @param plagiarismComparisonId the ID of the plagiarism comparison
     * @throws ConflictException if the case of either student has a verdict
     */
    public void denyComparisonAndRemoveSubmissionsFromCases(long plagiarismComparisonId) {
        if (!plagiarismCaseRepository.denyPlagiarismComparisonIfCasesHaveNoVerdict(plagiarismComparisonId, findPlagiarismSubmissionIds(plagiarismComparisonId))) {
            throw new ConflictException("The comparison belongs to a plagiarism case with a verdict", ENTITY_NAME, "comparisonOfCaseWithVerdict");
        }
    }

    /**
     * Resets the status of the plagiarism comparison to none, unless the case of either student has a verdict, because the comparison is the evidence
     * for the verdict, which cannot be reverted.
     *
     * @param plagiarismComparisonId the ID of the plagiarism comparison
     * @throws ConflictException if the case of either student has a verdict
     */
    public void resetComparisonStatus(long plagiarismComparisonId) {
        if (!plagiarismCaseRepository.resetPlagiarismComparisonStatusIfCasesHaveNoVerdict(plagiarismComparisonId, findPlagiarismSubmissionIds(plagiarismComparisonId))) {
            throw new ConflictException("The comparison belongs to a plagiarism case with a verdict", ENTITY_NAME, "comparisonOfCaseWithVerdict");
        }
    }

    private List<Long> findPlagiarismSubmissionIds(long plagiarismComparisonId) {
        var plagiarismComparison = plagiarismComparisonRepository.findByIdWithSubmissionsStudentsElseThrow(plagiarismComparisonId);
        return List.of(plagiarismComparison.getSubmissionAElseThrow().getId(), plagiarismComparison.getSubmissionBElseThrow().getId());
    }

    /**
     * Deletes all plagiarism cases of course exercises whose course ended before the given date, for the data-privacy
     * retention cleanup. For each case the plagiarism-case reference on its submissions is cleared first (that foreign
     * key is RESTRICT), then the case is deleted (which cascades to its notification post).
     *
     * @param endDateBefore only cases of courses that ended strictly before this are deleted
     * @return the number of deleted plagiarism cases
     */
    public int deletePlagiarismCasesOfCoursesEndedBefore(ZonedDateTime endDateBefore) {
        List<PlagiarismCase> plagiarismCases = plagiarismCaseRepository.findWithSubmissionsByCourseEndDateBefore(endDateBefore);
        int deleted = 0;
        for (PlagiarismCase plagiarismCase : plagiarismCases) {
            // Isolate failures per case so one bad case cannot abort the whole batch (consistent with the other
            // data-privacy cleanups). The count reflects what was actually deleted.
            try {
                plagiarismCase.getPlagiarismSubmissions().forEach(submission -> plagiarismSubmissionRepository.updatePlagiarismCase(submission.getId(), null));
                plagiarismCaseRepository.delete(plagiarismCase);
                deleted++;
            }
            catch (Exception e) {
                log.error("Failed to delete plagiarism case {} during data-privacy cleanup", plagiarismCase.getId(), e);
            }
        }
        return deleted;
    }

    /**
     * Counts the plagiarism cases of course exercises whose course ended before the given date.
     *
     * @param endDateBefore only cases of courses that ended strictly before this are counted
     * @return the number of matching plagiarism cases
     */
    public int countPlagiarismCasesOfCoursesEndedBefore(ZonedDateTime endDateBefore) {
        return plagiarismCaseRepository.countByCourseEndDateBefore(endDateBefore);
    }
}
