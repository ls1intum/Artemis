package de.tum.cit.aet.artemis.exam.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.multipart.MultipartFile;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.domain.Exam;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoomExamAssignment;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategyType;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomLayoutStrategyDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomExamAssignmentRepository;
import de.tum.cit.aet.artemis.exam.test_repository.ExamRoomTestRepository;
import de.tum.cit.aet.artemis.exam.util.ExamRoomZipFiles;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class ExamRoomServiceTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private ExamRoomService examRoomService;

    @Autowired
    private ExamRoomTestRepository examRoomRepository;

    @Autowired
    private ExamRoomExamAssignmentRepository examRoomExamAssignmentRepository;

    @Autowired
    private ExamUtilService examUtilService;

    @AfterEach
    void tearDown() {
        examRoomExamAssignmentRepository.deleteAll();
        examRoomRepository.deleteAll();
    }

    /**
     * Assigns the newest version of a room to a new exam, as distributing students to it does.
     */
    private ExamRoomExamAssignment useNewestVersionInExam(String roomNumber) {
        Course course = courseUtilService.addEmptyCourse();
        Exam exam = examUtilService.addExam(course);
        ExamRoom room = examRoomRepository.findAllNewestExamRoomVersions().stream().filter(examRoom -> examRoom.getRoomNumber().equals(roomNumber)).findFirst().orElseThrow();
        ExamRoomExamAssignment assignment = new ExamRoomExamAssignment();
        assignment.setExam(exam);
        assignment.setExamRoom(room);
        return examRoomExamAssignmentRepository.save(assignment);
    }

    private void testParseAndStoreZipFileAndValidateUploadOverview(MultipartFile zipFile, int expectedNumberOfRooms, int expectedNumberOfSeats, String... expectedRoomNames) {
        var uploadInformation = examRoomService.importExamRoomFiles(List.of(zipFile));

        // first verify the returned upload information is correct
        assertThat(uploadInformation.uploadedFileName()).isEqualTo(zipFile.getOriginalFilename());
        assertThat(uploadInformation.numberOfUploadedRooms()).isEqualTo(expectedNumberOfRooms);
        assertThat(uploadInformation.numberOfUploadedSeats()).isEqualTo(expectedNumberOfSeats);
        assertThat(uploadInformation.uploadedRoomNames()).hasSize(expectedNumberOfRooms);
        assertThat(uploadInformation.uploadedRoomNames()).containsExactlyInAnyOrderElementsOf(Arrays.asList(expectedRoomNames));
    }

    @Test
    void testParseAndStoreZipFileSingleExamRoom() {
        testParseAndStoreZipFileAndValidateUploadOverview(ExamRoomZipFiles.zipFileSingleExamRoom, 1, 528, ExamRoomZipFiles.singleExamRoomName);
    }

    @Test
    void testParseAndStoreZipFileSingleExamRoomRepeated() {
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoomRepeated)));
    }

    @Test
    void testParseAndStoreZipFileSingleExamWithUnrelatedFiles() {
        testParseAndStoreZipFileAndValidateUploadOverview(ExamRoomZipFiles.zipFileSingleExamRoomWithUnrelatedFiles, 1, 528, ExamRoomZipFiles.singleExamRoomName);
    }

    @Test
    void testParseAndStoreZipFileSingleRoomNoLayouts() {
        // Single exam room with no layout strategies
        testParseAndStoreZipFileAndValidateUploadOverview(ExamRoomZipFiles.zipFileSingleRoomNoLayouts, 1, 101, ExamRoomZipFiles.singleExamRoomNoLayoutsName);
    }

    @Test
    void testParseAndStoreZipFileFourExamRooms() {
        testParseAndStoreZipFileAndValidateUploadOverview(ExamRoomZipFiles.zipFileFourExamRooms, 4, 994, ExamRoomZipFiles.fourExamRoomNames);
    }

    @Test
    void testParseAndStoreZipFileIllegalExamRooms() {
        // Illegal exam rooms should throw an exception
        assertThatExceptionOfType(BadRequestAlertException.class).isThrownBy(() -> examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileIllegalExamRooms)));
    }

    @Test
    void testParseAndStoreZipFileRoomsRepository() {
        var uploadInformation = examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileRealisticScenario));

        assertThat(uploadInformation.uploadedFileName()).isEqualTo(ExamRoomZipFiles.zipFileRealisticScenario.getOriginalFilename());
        assertThat(uploadInformation.numberOfUploadedRooms()).isEqualTo(59);
        assertThat(uploadInformation.numberOfUploadedSeats()).isEqualTo(14_589);
        assertThat(uploadInformation.uploadedRoomNames()).hasSize(59);
    }

    @Test
    void testGetExamRoomOverview_empty() {
        var overview = examRoomService.getExamRoomOverview();

        assertThat(overview).isNotNull();
        assertThat(overview.newestUniqueExamRooms()).isEmpty();
    }

    @Test
    void testGetExamRoomOverview_insertSingleVersionOfRoom() {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        var overview = examRoomService.getExamRoomOverview();

        assertThat(overview).isNotNull();
        assertContainsOnlyFriedrichLBauerRoomDTO(overview.newestUniqueExamRooms());
    }

    private static void assertContainsOnlyFriedrichLBauerRoomDTO(Set<ExamRoomDTO> newestUniqueExamRooms) {
        assertThat(newestUniqueExamRooms).hasSize(1);
        var uploadedRoomDTO = newestUniqueExamRooms.iterator().next();

        assertThat(uploadedRoomDTO.roomNumber()).isEqualTo("5602.EG.001");
        assertThat(uploadedRoomDTO.name()).isEqualTo("Friedrich L. Bauer Hörsaal");
        assertThat(uploadedRoomDTO.numberOfSeats()).isEqualTo(528);
        assertThat(uploadedRoomDTO.building()).isEqualTo("MI");

        ExamRoomLayoutStrategyDTO[] expectedLayoutStrategies = new ExamRoomLayoutStrategyDTO[] {
                new ExamRoomLayoutStrategyDTO("default", LayoutStrategyType.RELATIVE_DISTANCE, 136),
                new ExamRoomLayoutStrategyDTO("wide", LayoutStrategyType.RELATIVE_DISTANCE, 90), new ExamRoomLayoutStrategyDTO("narrow", LayoutStrategyType.RELATIVE_DISTANCE, 257),
                new ExamRoomLayoutStrategyDTO("corona", LayoutStrategyType.FIXED_SELECTION, 68) };
        assertThat(uploadedRoomDTO.layoutStrategies()).containsExactlyInAnyOrder(expectedLayoutStrategies);
    }

    @Test
    void testGetExamRoomOverview_insertMultipleVersionsOfRoom() {
        for (int i = 0; i < 3; i++) {
            examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        }

        var overview = examRoomService.getExamRoomOverview();
        assertThat(overview).isNotNull();

        assertContainsOnlyFriedrichLBauerRoomDTO(overview.newestUniqueExamRooms());
    }

    @Test
    void testDeleteAllOutdatedAndUnusedExamRooms_empty() {
        var deletionSummary = examRoomService.deleteAllOutdatedAndUnusedExamRooms();
        assertThat(deletionSummary).isNotNull();
        assertThat(deletionSummary.numberOfDeletedExamRooms()).isZero();
    }

    @Test
    void testDeleteAllOutdatedAndUnusedExamRooms_noDuplicates() {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));

        var deletionSummary = examRoomService.deleteAllOutdatedAndUnusedExamRooms();
        assertThat(deletionSummary).isNotNull();
        assertThat(deletionSummary.numberOfDeletedExamRooms()).isZero();
    }

    @Test
    void testImportKeepsOldVersionsUntilTheyAreDeleted() {
        for (int i = 0; i < 5; i++) {
            examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileFourExamRooms));
        }

        // Each import adds a newer version of the rooms; the older ones stay until they are deleted
        assertThat(examRoomRepository.count()).isEqualTo(20);
        assertThat(examRoomService.getExamRoomOverview().newestUniqueExamRooms()).hasSize(4);
        assertThat(examRoomService.getExamRoomOverview().numberOfOutdatedAndUnusedVersions()).isEqualTo(16);
        assertThat(examRoomService.deleteAllOutdatedAndUnusedExamRooms().numberOfDeletedExamRooms()).isEqualTo(16);
        assertThat(examRoomRepository.count()).isEqualTo(4);
    }

    @Test
    void testImportKeepsVersionsUsedByAnExam() {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        useNewestVersionInExam("5602.EG.001");

        var uploadInformation = examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));

        assertThat(uploadInformation.numberOfReplacedRooms()).isOne();
        assertThat(examRoomRepository.count()).isEqualTo(2);
        // The older version is outdated, but the exam still uses it
        assertThat(examRoomService.deleteAllOutdatedAndUnusedExamRooms().numberOfDeletedExamRooms()).isZero();
        assertThat(examRoomService.getExamRoomOverview().numberOfOutdatedAndUnusedVersions()).isZero();
    }

    @Test
    void testDeleteAllOutdatedAndUnusedExamRooms_versionNoLongerUsed() {
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        ExamRoomExamAssignment assignment = useNewestVersionInExam("5602.EG.001");
        examRoomService.importExamRoomFiles(List.of(ExamRoomZipFiles.zipFileSingleExamRoom));
        examRoomExamAssignmentRepository.delete(assignment);

        assertThat(examRoomService.getExamRoomOverview().numberOfOutdatedAndUnusedVersions()).isOne();
        var deletionSummary = examRoomService.deleteAllOutdatedAndUnusedExamRooms();
        assertThat(deletionSummary.numberOfDeletedExamRooms()).isOne();
        assertThat(examRoomRepository.count()).isOne();
    }
}
