package de.tum.cit.aet.artemis.exam;

import static de.tum.cit.aet.artemis.core.util.WebsocketDestinationMatchers.topic;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.admin.repository.ApplicationAuditEventRepository;
import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.core.exception.ConflictException;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.api.lock.DistributedLock;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.supervision.ToiletSignStatus;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignBoardDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignGroupDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignStatusUpdateDTO;
import de.tum.cit.aet.artemis.exam.dto.supervision.ExamToiletSignSyncedRoomsDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomExamAssignmentRepository;
import de.tum.cit.aet.artemis.exam.service.ExamRoomDistributionService;
import de.tum.cit.aet.artemis.exam.service.ExamRoomService;
import de.tum.cit.aet.artemis.exam.service.supervision.ExamToiletSignService;
import de.tum.cit.aet.artemis.exam.test_repository.ExamRoomTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamRoomZipFiles;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class ExamToiletSignIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "examtoiletsign";

    private static final String TUTOR_LOGIN = TEST_PREFIX + "tutor1";

    private static final String EDITOR_LOGIN = TEST_PREFIX + "editor1";

    private static final String INSTRUCTOR_LOGIN = TEST_PREFIX + "instructor1";

    private static final String STUDENT_LOGIN = TEST_PREFIX + "student1";

    private static final List<String> ASSIGNED_ROOMS = List.of("0101.Z1.090", "5602.EG.001", "0101.02.179");

    private static final String UNASSIGNED_ROOM = "0101.01.135";

    @Autowired
    private ExamUtilService examUtilService;

    @Autowired
    private ExamRoomTestRepository examRoomRepository;

    @Autowired
    private ExamRoomService examRoomService;

    @Autowired
    private ExamRoomDistributionService examRoomDistributionService;

    @Autowired
    private ExamToiletSignService examToiletSignService;

    @Autowired
    private ExamRoomExamAssignmentRepository examRoomExamAssignmentRepository;

    @Autowired
    private DistributedDataProvider distributedDataProvider;

    @Autowired
    private ApplicationAuditEventRepository applicationAuditEventRepository;

    @Autowired
    private FeatureToggleService featureToggleService;

    private Course course;

    private Exam exam;

    /**
     * The rooms assigned to the exam, in ascending order of their ids.
     */
    private List<Long> rooms;

    private long roomA;

    private long roomB;

    private long roomC;

    @BeforeEach
    void setup() {
        userUtilService.addUsers(TEST_PREFIX, 3, 1, 1, 1);
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        exam = examUtilService.addExam(course);
        examUtilService.registerUsersForExamAndSaveExam(exam, TEST_PREFIX, 3);
        examRoomService.parseAndStoreExamRoomDataFromZipFile(ExamRoomZipFiles.zipFileFourExamRooms);
        rooms = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.copyOf(ASSIGNED_ROOMS)).stream().sorted().toList();
        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), rooms, true, 0.0);
        roomA = rooms.get(0);
        roomB = rooms.get(1);
        roomC = rooms.get(2);
        featureToggleService.enableFeature(Feature.ExamSupervision);
    }

    @AfterEach
    void tearDown() {
        featureToggleService.disableFeature(Feature.ExamSupervision);
        distributedDataProvider.getExpiringMap("exam-toilet-signs", Duration.ofHours(12)).remove(exam.getId());
        examRoomRepository.deleteAll();
    }

    private String boardUrl(long courseId, long examId) {
        return "/api/exam/courses/" + courseId + "/exams/" + examId + "/supervision/toilet-signs";
    }

    private String boardUrl() {
        return boardUrl(course.getId(), exam.getId());
    }

    private String roomUrl(long roomId, String action) {
        return boardUrl() + "/rooms/" + roomId + "/" + action;
    }

    private ExamToiletSignBoardDTO getBoard() throws Exception {
        return request.get(boardUrl(), HttpStatus.OK, ExamToiletSignBoardDTO.class);
    }

    private ExamToiletSignBoardDTO setStatus(long roomId, ToiletSignStatus status) throws Exception {
        return request.putWithResponseBody(roomUrl(roomId, "status"), new ExamToiletSignStatusUpdateDTO(status), ExamToiletSignBoardDTO.class, HttpStatus.OK);
    }

    private void setStatusExpecting(long roomId, ToiletSignStatus status, HttpStatus expectedStatus) throws Exception {
        request.put(roomUrl(roomId, "status"), new ExamToiletSignStatusUpdateDTO(status), expectedStatus);
    }

    private ExamToiletSignBoardDTO sync(long roomId, Long... syncedRoomIds) throws Exception {
        return request.putWithResponseBody(roomUrl(roomId, "synced-rooms"), syncedRoomsOnCurrentBoard(List.of(syncedRoomIds)), ExamToiletSignBoardDTO.class, HttpStatus.OK);
    }

    private void syncExpecting(long roomId, List<Long> syncedRoomIds, HttpStatus expectedStatus) throws Exception {
        request.put(roomUrl(roomId, "synced-rooms"), syncedRoomsOnCurrentBoard(syncedRoomIds), expectedStatus);
    }

    private ExamToiletSignSyncedRoomsDTO syncedRoomsOnCurrentBoard(List<Long> syncedRoomIds) throws Exception {
        ExamToiletSignBoardDTO board = getBoard();
        return new ExamToiletSignSyncedRoomsDTO(syncedRoomIds, board.generation(), board.revision());
    }

    private static ExamToiletSignGroupDTO groupOf(ExamToiletSignBoardDTO board, long roomId) {
        return board.groups().stream().filter(group -> group.roomIds().contains(roomId)).findFirst().orElseThrow();
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldReturnEveryRoomAsFreeGroupWhenNothingChanged() throws Exception {
        ExamToiletSignBoardDTO board = getBoard();

        assertThat(board.examId()).isEqualTo(exam.getId());
        assertThat(board.revision()).isZero();
        assertThat(board.groups()).extracting(ExamToiletSignGroupDTO::roomIds, ExamToiletSignGroupDTO::status, ExamToiletSignGroupDTO::lockHolderRoomId).containsExactly(
                tuple(List.of(roomA), ToiletSignStatus.FREE, null), tuple(List.of(roomB), ToiletSignStatus.FREE, null), tuple(List.of(roomC), ToiletSignStatus.FREE, null));
    }

    @Test
    @WithMockUser(username = TUTOR_LOGIN, roles = "USER")
    void shouldReturnForbiddenWhenTutorUsesToiletSigns() throws Exception {
        request.get(boardUrl(), HttpStatus.FORBIDDEN, ExamToiletSignBoardDTO.class);
        setStatusExpecting(roomA, ToiletSignStatus.OCCUPIED, HttpStatus.FORBIDDEN);
        request.put(roomUrl(roomA, "synced-rooms"), new ExamToiletSignSyncedRoomsDTO(List.of(roomB), 0L, 0L), HttpStatus.FORBIDDEN);
        request.delete(roomUrl(roomA, "lock"), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = STUDENT_LOGIN, roles = "USER")
    void shouldReturnForbiddenWhenStudentRequestsBoard() throws Exception {
        request.get(boardUrl(), HttpStatus.FORBIDDEN, ExamToiletSignBoardDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldReturnForbiddenWhenToggleIsOff() throws Exception {
        featureToggleService.disableFeature(Feature.ExamSupervision);

        request.get(boardUrl(), HttpStatus.FORBIDDEN, ExamToiletSignBoardDTO.class);
    }

    @Test
    @WithMockUser(username = INSTRUCTOR_LOGIN, roles = "USER")
    void shouldReturnConflictWhenExamBelongsToAnotherCourse() throws Exception {
        Course otherCourse = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        Exam otherExam = examUtilService.addExam(otherCourse);

        request.get(boardUrl(course.getId(), otherExam.getId()), HttpStatus.CONFLICT, ExamToiletSignBoardDTO.class);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnNotFoundWhenRoomIsNotAssignedToExam() throws Exception {
        long unassignedRoom = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of(UNASSIGNED_ROOM)).iterator().next();

        setStatusExpecting(unassignedRoom, ToiletSignStatus.OCCUPIED, HttpStatus.NOT_FOUND);
        syncExpecting(unassignedRoom, List.of(roomA), HttpStatus.NOT_FOUND);
        request.delete(roomUrl(unassignedRoom, "lock"), HttpStatus.NOT_FOUND);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnBadRequestWhenSyncedRoomIsNotAssignedToExam() throws Exception {
        long unassignedRoom = examRoomRepository.findAllIdsOfNewestExamRoomVersionsByRoomNumbers(Set.of(UNASSIGNED_ROOM)).iterator().next();

        syncExpecting(roomA, List.of(roomB, unassignedRoom), HttpStatus.BAD_REQUEST);

        assertThat(getBoard().revision()).isZero();
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnBadRequestWhenStatusIsMissing() throws Exception {
        request.put(roomUrl(roomA, "status"), Map.of(), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldReturnBadRequestWhenBoardVersionOfSyncedRoomsIsMissing() throws Exception {
        request.put(roomUrl(roomA, "synced-rooms"), Map.of("roomIds", List.of(roomB)), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldGiveLockToRoomWhenItSetsOccupied() throws Exception {
        sync(roomA, roomB);

        ExamToiletSignBoardDTO occupied = setStatus(roomA, ToiletSignStatus.OCCUPIED);
        ExamToiletSignBoardDTO again = setStatus(roomA, ToiletSignStatus.OCCUPIED);

        assertThat(groupOf(occupied, roomB)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.OCCUPIED, roomA));
        assertThat(groupOf(occupied, roomC).status()).isEqualTo(ToiletSignStatus.FREE);
        assertThat(occupied.revision()).isEqualTo(2);
        assertThat(again).isEqualTo(occupied);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldRejectOtherRoomWhenLockIsHeld() throws Exception {
        sync(roomA, roomB);
        setStatus(roomA, ToiletSignStatus.OCCUPIED);

        setStatusExpecting(roomB, ToiletSignStatus.OCCUPIED, HttpStatus.CONFLICT);
        setStatusExpecting(roomB, ToiletSignStatus.FREE, HttpStatus.CONFLICT);
        ExamToiletSignBoardDTO freed = setStatus(roomA, ToiletSignStatus.FREE);

        assertThat(groupOf(freed, roomA)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.FREE, null));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldCloseWholeGroupAndClearLockWhenAnyRoomClosesToilets() throws Exception {
        sync(roomA, roomB);
        setStatus(roomA, ToiletSignStatus.OCCUPIED);

        ExamToiletSignBoardDTO closed = setStatus(roomB, ToiletSignStatus.CLOSED);
        setStatusExpecting(roomA, ToiletSignStatus.OCCUPIED, HttpStatus.CONFLICT);
        ExamToiletSignBoardDTO reopened = setStatus(roomB, ToiletSignStatus.FREE);

        assertThat(groupOf(closed, roomA)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.CLOSED, null));
        assertThat(groupOf(reopened, roomA).status()).isEqualTo(ToiletSignStatus.FREE);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldFreeGroupAndWriteAuditEventWhenEditorReleasesLock() throws Exception {
        sync(roomA, roomB);
        setStatus(roomA, ToiletSignStatus.OCCUPIED);
        Instant before = Instant.now().minusSeconds(1);

        request.delete(roomUrl(roomB, "lock"), HttpStatus.OK);
        request.delete(roomUrl(roomB, "lock"), HttpStatus.OK);

        assertThat(groupOf(getBoard(), roomA)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.FREE, null));
        assertThat(applicationAuditEventRepository.findByPrincipalAndAuditEventDateAfterAndAuditEventType(EDITOR_LOGIN, before, Constants.RELEASE_EXAM_TOILET_LOCK)).singleElement()
                .satisfies(event -> assertThat(event.getData()).containsEntry("courseId", course.getId().toString()).containsEntry("examId", exam.getId().toString())
                        .containsEntry("roomId", String.valueOf(roomB)).containsEntry("lockHolderRoomId", String.valueOf(roomA)));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldKeepLockWhenWritingTheReleaseAuditFails() throws Exception {
        setStatus(roomA, ToiletSignStatus.OCCUPIED);

        assertThatThrownBy(() -> examToiletSignService.releaseLock(exam.getId(), roomA, lockHolderRoomId -> {
            throw new IllegalStateException("audit unavailable");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(groupOf(getBoard(), roomA)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA), ToiletSignStatus.OCCUPIED, roomA));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldKeepGenerationAcrossReadsAndChanges() throws Exception {
        long generation = getBoard().generation();

        ExamToiletSignBoardDTO occupied = setStatus(roomA, ToiletSignStatus.OCCUPIED);

        assertThat(generation).isPositive();
        assertThat(occupied.generation()).isEqualTo(generation);
        assertThat(occupied.revision()).isEqualTo(1);
        assertThat(getBoard().generation()).isEqualTo(generation);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldStartNewerGenerationWhenBoardExpired() throws Exception {
        ExamToiletSignBoardDTO occupied = setStatus(roomA, ToiletSignStatus.OCCUPIED);
        await().until(() -> System.currentTimeMillis() > occupied.generation());
        distributedDataProvider.getExpiringMap("exam-toilet-signs", Duration.ofHours(12)).remove(exam.getId());

        ExamToiletSignBoardDTO restarted = getBoard();

        assertThat(restarted.generation()).isGreaterThan(occupied.generation());
        assertThat(restarted.revision()).isZero();
        assertThat(groupOf(restarted, roomA).status()).isEqualTo(ToiletSignStatus.FREE);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldRejectRegroupingChosenOnOutdatedBoard() throws Exception {
        ExamToiletSignBoardDTO seen = getBoard();
        request.put(roomUrl(roomA, "synced-rooms"), new ExamToiletSignSyncedRoomsDTO(List.of(roomB), seen.generation(), seen.revision()), HttpStatus.OK);

        // a second window chose its rooms on the same board and would drop roomB from the group again
        request.put(roomUrl(roomA, "synced-rooms"), new ExamToiletSignSyncedRoomsDTO(List.of(roomC), seen.generation(), seen.revision()), HttpStatus.CONFLICT);

        assertThat(groupOf(getBoard(), roomA).roomIds()).containsExactly(roomA, roomB);
        assertThat(groupOf(getBoard(), roomC).roomIds()).containsExactly(roomC);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldRejectRegroupingWhenAffectedGroupIsNotFree() throws Exception {
        sync(roomA, roomB);
        setStatus(roomA, ToiletSignStatus.OCCUPIED);

        syncExpecting(roomC, List.of(roomA), HttpStatus.CONFLICT);
        syncExpecting(roomB, List.of(), HttpStatus.CONFLICT);

        assertThat(groupOf(getBoard(), roomC).roomIds()).containsExactly(roomC);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldMoveRoomsOutOfTheirGroupsWhenRegrouped() throws Exception {
        ExamToiletSignBoardDTO allTogether = sync(roomA, roomB, roomC);
        ExamToiletSignBoardDTO withoutC = sync(roomC);
        ExamToiletSignBoardDTO pairedWithC = sync(roomB, roomC);

        assertThat(allTogether.groups()).extracting(ExamToiletSignGroupDTO::roomIds).containsExactly(List.of(roomA, roomB, roomC));
        assertThat(withoutC.groups()).extracting(ExamToiletSignGroupDTO::roomIds).containsExactly(List.of(roomA, roomB), List.of(roomC));
        assertThat(pairedWithC.groups()).extracting(ExamToiletSignGroupDTO::roomIds).containsExactly(List.of(roomA), List.of(roomB, roomC));
        assertThat(pairedWithC.revision()).isEqualTo(3);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldPushBoardWhenItChangesAndNothingWhenItDoesNot() throws Exception {
        String toiletSignsTopic = "/topic/exam/" + exam.getId() + "/supervision/toilet-signs";
        getBoard();
        clearInvocations(websocketMessagingService);

        ExamToiletSignBoardDTO occupied = setStatus(roomA, ToiletSignStatus.OCCUPIED);

        ArgumentCaptor<ExamToiletSignBoardDTO> pushed = ArgumentCaptor.forClass(ExamToiletSignBoardDTO.class);
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic(toiletSignsTopic), pushed.capture());
        assertThat(pushed.getValue()).isEqualTo(occupied);

        clearInvocations(websocketMessagingService);
        setStatus(roomA, ToiletSignStatus.OCCUPIED);
        verify(websocketMessagingService, never()).sendMessage(topic(toiletSignsTopic), any(Object.class));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldPushNewGenerationWhenRequestAfterExpiryChangesNothing() throws Exception {
        String toiletSignsTopic = "/topic/exam/" + exam.getId() + "/supervision/toilet-signs";
        ExamToiletSignBoardDTO occupied = setStatus(roomA, ToiletSignStatus.OCCUPIED);
        await().until(() -> System.currentTimeMillis() > occupied.generation());
        distributedDataProvider.getExpiringMap("exam-toilet-signs", Duration.ofHours(12)).remove(exam.getId());
        clearInvocations(websocketMessagingService);

        ExamToiletSignBoardDTO free = setStatus(roomA, ToiletSignStatus.FREE);

        ArgumentCaptor<ExamToiletSignBoardDTO> pushed = ArgumentCaptor.forClass(ExamToiletSignBoardDTO.class);
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic(toiletSignsTopic), pushed.capture());
        assertThat(pushed.getValue()).isEqualTo(free);
        assertThat(free.generation()).isGreaterThan(occupied.generation());
        assertThat(groupOf(free, roomA).status()).isEqualTo(ToiletSignStatus.FREE);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldAnswerServiceUnavailableWhenBoardIsMissingWhileChangeHoldsLock() throws Exception {
        getBoard();
        distributedDataProvider.getExpiringMap("exam-toilet-signs", Duration.ofHours(12)).remove(exam.getId());
        DistributedLock lock = distributedDataProvider.getLock("exam-toilet-signs:" + exam.getId());
        assertThat(lock.tryLock(Duration.ofSeconds(1))).isTrue();
        try {
            CompletableFuture<Throwable> read = CompletableFuture.supplyAsync(() -> {
                try {
                    examToiletSignService.getBoard(exam.getId());
                    return null;
                }
                catch (RuntimeException exception) {
                    return exception;
                }
            });
            assertThat(read.get(30, TimeUnit.SECONDS)).isInstanceOf(ServiceUnavailableAlertException.class);
        }
        finally {
            lock.unlock();
        }

        assertThat(distributedDataProvider.getExpiringMap("exam-toilet-signs", Duration.ofHours(12)).get(exam.getId())).isNull();
        assertThat(getBoard().generation()).isPositive();
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldStoreAndPushNextRevisionWhenRoomsOfExamChange() throws Exception {
        String toiletSignsTopic = "/topic/exam/" + exam.getId() + "/supervision/toilet-signs";
        ExamToiletSignBoardDTO before = getBoard();
        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), List.of(roomA, roomB), true, 0.0);
        clearInvocations(websocketMessagingService);

        ExamToiletSignBoardDTO after = getBoard();

        assertThat(after.generation()).isEqualTo(before.generation());
        assertThat(after.revision()).isEqualTo(before.revision() + 1);
        assertThat(after.groups()).flatExtracting(ExamToiletSignGroupDTO::roomIds).containsExactly(roomA, roomB);
        ArgumentCaptor<ExamToiletSignBoardDTO> pushed = ArgumentCaptor.forClass(ExamToiletSignBoardDTO.class);
        verify(websocketMessagingService, timeout(2000)).sendMessage(topic(toiletSignsTopic), pushed.capture());
        assertThat(pushed.getValue()).isEqualTo(after);
        assertThat(getBoard().revision()).isEqualTo(after.revision());
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldStartReassignedRoomAsFreeGroupOfItsOwn() throws Exception {
        sync(roomA, roomB, roomC);
        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), List.of(roomA, roomB), true, 0.0);
        assertThat(getBoard().groups()).extracting(ExamToiletSignGroupDTO::roomIds).containsExactly(List.of(roomA, roomB));

        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), List.of(roomA, roomB, roomC), true, 0.0);

        assertThat(getBoard().groups()).extracting(ExamToiletSignGroupDTO::roomIds).containsExactly(List.of(roomA, roomB), List.of(roomC));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldFreeGroupWhenLockHolderLeavesExam() throws Exception {
        sync(roomA, roomB, roomC);
        setStatus(roomC, ToiletSignStatus.OCCUPIED);

        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), List.of(roomA, roomB), true, 0.0);

        assertThat(groupOf(getBoard(), roomA)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.FREE, null));
        assertThat(groupOf(setStatus(roomA, ToiletSignStatus.OCCUPIED), roomB).lockHolderRoomId()).isEqualTo(roomA);
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldKeepGroupsWhenBoardIsReadWhileDistributionReplacesAssignments() throws Exception {
        sync(roomA, roomB);
        ExamToiletSignBoardDTO occupied = setStatus(roomA, ToiletSignStatus.OCCUPIED);
        examRoomExamAssignmentRepository.deleteAllByExamId(exam.getId());

        ExamToiletSignBoardDTO duringDistribution = getBoard();
        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), rooms, true, 0.0);
        ExamToiletSignBoardDTO afterDistribution = getBoard();

        assertThat(duringDistribution.revision()).isEqualTo(occupied.revision());
        assertThat(afterDistribution.revision()).isEqualTo(occupied.revision());
        assertThat(groupOf(afterDistribution, roomB)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.OCCUPIED, roomA));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldRefuseChangeWhileDistributionReplacesAssignments() throws Exception {
        sync(roomA, roomB);
        examRoomExamAssignmentRepository.deleteAllByExamId(exam.getId());

        setStatusExpecting(roomA, ToiletSignStatus.CLOSED, HttpStatus.SERVICE_UNAVAILABLE);

        examRoomDistributionService.distributeRegisteredStudents(exam.getId(), rooms, true, 0.0);
        assertThat(groupOf(getBoard(), roomA)).isEqualTo(new ExamToiletSignGroupDTO(List.of(roomA, roomB), ToiletSignStatus.FREE, null));
    }

    @Test
    @WithMockUser(username = EDITOR_LOGIN, roles = "USER")
    void shouldGiveLockToExactlyOneRoomWhenTwoRoomsSetOccupiedAtOnce() throws Exception {
        sync(roomA, roomB);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 10; round++) {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Long>> attempts = new ArrayList<>();
                for (long roomId : List.of(roomA, roomB)) {
                    attempts.add(executor.submit(() -> {
                        start.await();
                        try {
                            examToiletSignService.setStatus(exam.getId(), roomId, ToiletSignStatus.OCCUPIED);
                            return roomId;
                        }
                        catch (ConflictException e) {
                            return null;
                        }
                    }));
                }
                start.countDown();
                List<Long> winners = new ArrayList<>();
                for (Future<Long> attempt : attempts) {
                    Long winner = attempt.get();
                    if (winner != null) {
                        winners.add(winner);
                    }
                }

                assertThat(winners).hasSize(1);
                assertThat(groupOf(examToiletSignService.getBoard(exam.getId()), roomA).lockHolderRoomId()).isEqualTo(winners.getFirst());
                examToiletSignService.setStatus(exam.getId(), winners.getFirst(), ToiletSignStatus.FREE);
            }
        }
    }
}
