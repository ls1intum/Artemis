package de.tum.cit.aet.artemis.exam.web.supervision;

import java.util.Map;

import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.audit.AuditEvent;
import org.springframework.boot.actuate.audit.AuditEventRepository;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.security.SecurityUtils;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastEditorInCourse;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.featureusage.FeatureUsage;
import de.tum.cit.aet.artemis.core.service.featureusage.UserFeature;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignBoardDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignStatusUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignSyncedRoomsDTO;
import de.tum.cit.aet.artemis.exam.service.ExamAccessService;
import de.tum.cit.aet.artemis.exam.service.supervision.ExamToiletSignService;

/**
 * REST controller for the toilet signs that the rooms of an exam show on their projectors.
 * Every change is pushed to the editors of the course over the toilet signs topic of the exam.
 */
@Conditional(ExamEnabled.class)
@Lazy
@FeatureToggle(Feature.ExamSupervision)
@FeatureUsage(UserFeature.EXAM_SUPERVISION)
@RestController
@RequestMapping("api/exam/")
public class ExamToiletSignResource {

    private static final Logger log = LoggerFactory.getLogger(ExamToiletSignResource.class);

    private final ExamAccessService examAccessService;

    private final ExamToiletSignService examToiletSignService;

    private final AuditEventRepository auditEventRepository;

    public ExamToiletSignResource(ExamAccessService examAccessService, ExamToiletSignService examToiletSignService, AuditEventRepository auditEventRepository) {
        this.examAccessService = examAccessService;
        this.examToiletSignService = examToiletSignService;
        this.auditEventRepository = auditEventRepository;
    }

    /**
     * GET courses/{courseId}/exams/{examId}/supervision/toilet-signs : Gets the toilet signs of all rooms of the exam.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam, which has to belong to the course
     * @return 200 (OK) with the board, which has every room of the exam in exactly one group
     */
    @GetMapping("courses/{courseId}/exams/{examId}/supervision/toilet-signs")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<ExamToiletSignBoardDTO> getToiletSigns(@PathVariable long courseId, @PathVariable long examId) {
        log.debug("REST request to get the toilet signs of exam {}", examId);
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        return ResponseEntity.ok(examToiletSignService.getBoard(examId));
    }

    /**
     * PUT courses/{courseId}/exams/{examId}/supervision/toilet-signs/rooms/{roomId}/status : Sets the state of the toilet signs in the group of a room.
     * The room that sets the toilets to occupied holds the lock, and only that room can free them again.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam, which has to belong to the course
     * @param roomId   the id of the room, which has to be assigned to the exam
     * @param update   the new state
     * @return 200 (OK) with the board, 404 (Not Found) if the room is not assigned to the exam, or 409 (Conflict) if another room holds the lock or
     *         the toilets are closed
     */
    @PutMapping("courses/{courseId}/exams/{examId}/supervision/toilet-signs/rooms/{roomId}/status")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<ExamToiletSignBoardDTO> updateToiletSignStatus(@PathVariable long courseId, @PathVariable long examId, @PathVariable long roomId,
            @Valid @RequestBody ExamToiletSignStatusUpdateDTO update) {
        log.debug("REST request to set the toilet signs of room {} in exam {} to {}", roomId, examId, update.status());
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        return ResponseEntity.ok(examToiletSignService.setStatus(examId, roomId, update.status()));
    }

    /**
     * PUT courses/{courseId}/exams/{examId}/supervision/toilet-signs/rooms/{roomId}/synced-rooms : Sets the rooms that share toilets with a room.
     *
     * @param courseId    the id of the course
     * @param examId      the id of the exam, which has to belong to the course
     * @param roomId      the id of the room, which has to be assigned to the exam
     * @param syncedRooms the other rooms of the group and the version of the board they were chosen on
     * @return 200 (OK) with the board, 400 (Bad Request) if a synced room is not assigned to the exam, 404 (Not Found) if the room is not, or
     *         409 (Conflict) if the toilets of an affected group are not free or the board changed since the rooms were chosen
     */
    @PutMapping("courses/{courseId}/exams/{examId}/supervision/toilet-signs/rooms/{roomId}/synced-rooms")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<ExamToiletSignBoardDTO> updateSyncedRooms(@PathVariable long courseId, @PathVariable long examId, @PathVariable long roomId,
            @Valid @RequestBody ExamToiletSignSyncedRoomsDTO syncedRooms) {
        log.debug("REST request to sync the toilet signs of room {} in exam {} with rooms {}", roomId, examId, syncedRooms.roomIds());
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        return ResponseEntity.ok(examToiletSignService.syncRooms(examId, roomId, syncedRooms.roomIdsOrEmpty(), syncedRooms.generation(), syncedRooms.revision()));
    }

    /**
     * DELETE courses/{courseId}/exams/{examId}/supervision/toilet-signs/rooms/{roomId}/lock : Frees the toilets of a group whose lock a room forgot to
     * release. A release is written to the audit log.
     *
     * @param courseId the id of the course
     * @param examId   the id of the exam, which has to belong to the course
     * @param roomId   the id of any room of the group, which has to be assigned to the exam
     * @return 200 (OK) with the board, or 404 (Not Found) if the room is not assigned to the exam
     */
    @DeleteMapping("courses/{courseId}/exams/{examId}/supervision/toilet-signs/rooms/{roomId}/lock")
    @EnforceAtLeastEditorInCourse
    public ResponseEntity<ExamToiletSignBoardDTO> releaseToiletSignLock(@PathVariable long courseId, @PathVariable long examId, @PathVariable long roomId) {
        log.debug("REST request to release the toilet sign lock of room {} in exam {}", roomId, examId);
        examAccessService.checkExamBelongsToCourseElseThrow(courseId, examId);
        String actor = SecurityUtils.getCurrentUserLogin().orElseThrow(() -> new EntityNotFoundException("No current user login found"));
        // the audit is written before the release is stored, so a failed write keeps the lock and the editor can repeat the release
        ExamToiletSignBoardDTO board = examToiletSignService.releaseLock(examId, roomId, lockHolderRoomId -> {
            Map<String, Object> data = Map.of("courseId", courseId, "examId", examId, "roomId", roomId, "lockHolderRoomId", lockHolderRoomId);
            auditEventRepository.add(new AuditEvent(actor, Constants.RELEASE_EXAM_TOILET_LOCK, data));
        });
        return ResponseEntity.ok(board);
    }
}
