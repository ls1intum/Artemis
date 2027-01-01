package de.tum.cit.aet.artemis.lecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.ZonedDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.account.util.UserUtilService;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnitCompletion;
import de.tum.cit.aet.artemis.lecture.service.LectureUnitService;
import de.tum.cit.aet.artemis.lecture.test_repository.LectureUnitCompletionTestRepository;
import de.tum.cit.aet.artemis.lecture.util.LectureUtilService;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class LectureUnitServiceTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "lecuniservtst";

    @Autowired
    private LectureUnitService lectureUnitService;

    @Autowired
    private LectureUnitCompletionTestRepository lectureUnitCompletionRepository;

    @Autowired
    private LectureUtilService lectureUtilService;

    @Autowired
    private UserUtilService userUtilService;

    private LectureUnit unit1;

    private LectureUnit unit2;

    private User student1;

    @BeforeEach
    void init() {
        Lecture lecture = lectureUtilService.createCourseWithLecture(true);
        unit1 = lectureUtilService.createAttachmentVideoUnit(lecture, false);
        unit2 = lectureUtilService.createTextUnit(lecture);
        lectureUtilService.addLectureUnitsToLecture(lecture, List.of(unit1, unit2));
        student1 = userUtilService.createAndSaveUser(TEST_PREFIX + "student1");
    }

    @Test
    void testCompleteAllLectureUnits() {
        lectureUnitService.setCompletedForAllLectureUnits(List.of(unit1, unit2), student1, true);

        assertThat(lectureUnitCompletionRepository.findByLectureUnitIdAndUserId(unit1.getId(), student1.getId())).isPresent();
        assertThat(lectureUnitCompletionRepository.findByLectureUnitIdAndUserId(unit2.getId(), student1.getId())).isPresent();
    }

    @Test
    void testCompleteAllUnitsAlreadyCompleted() {
        LectureUnitCompletion completion = new LectureUnitCompletion();
        completion.setLectureUnit(unit1);
        completion.setUser(student1);
        completion.setCompletedAt(ZonedDateTime.now().minusDays(2));
        lectureUnitCompletionRepository.save(completion);

        lectureUnitService.setCompletedForAllLectureUnits(List.of(unit1, unit2), student1, true);

        assertThat(lectureUnitCompletionRepository.findByLectureUnitIdAndUserId(unit1.getId(), student1.getId())).isPresent();
        assertThat(lectureUnitCompletionRepository.findByLectureUnitIdAndUserId(unit2.getId(), student1.getId())).isPresent();
    }

    @Test
    void testUncompleteAllUnits() {
        LectureUnitCompletion completion = new LectureUnitCompletion();
        completion.setLectureUnit(unit1);
        completion.setUser(student1);
        completion.setCompletedAt(ZonedDateTime.now().minusDays(2));
        lectureUnitCompletionRepository.save(completion);

        lectureUnitService.setCompletedForAllLectureUnits(List.of(unit1, unit2), student1, false);

        assertThat(lectureUnitCompletionRepository.findByLectureUnitIdAndUserId(unit1.getId(), student1.getId())).isEmpty();
        assertThat(lectureUnitCompletionRepository.findByLectureUnitIdAndUserId(unit2.getId(), student1.getId())).isEmpty();
    }

    @Test
    void testSaveWithCompetencyLinksWithNullLinks() {
        AttachmentVideoUnit lectureUnit = new AttachmentVideoUnit();
        lectureUnit.setCompetencyLinks(null);

        LectureUnit savedLectureUnit = lectureUnitService.saveWithCompetencyLinks(lectureUnit, unit -> {
            unit.setId(1L);
            return unit;
        });

        assertThat(savedLectureUnit).isNotNull();
        assertThat(savedLectureUnit.getCompetencyLinks()).isEmpty();
    }
}
