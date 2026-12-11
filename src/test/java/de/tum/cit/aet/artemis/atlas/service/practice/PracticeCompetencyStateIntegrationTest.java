package de.tum.cit.aet.artemis.atlas.service.practice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.StudentScore;
import de.tum.cit.aet.artemis.assessment.test_repository.StudentScoreTestRepository;
import de.tum.cit.aet.artemis.atlas.AbstractAtlasIntegrationTest;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeCompetencyState;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SelectionInputType;
import de.tum.cit.aet.artemis.atlas.service.practice.selection.SignalSource;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

class PracticeCompetencyStateIntegrationTest extends AbstractAtlasIntegrationTest {

    private static final String TEST_PREFIX = "practicecompetencystate";

    private static final ZonedDateTime NOW = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS);

    private Course course;

    private Lecture lecture;

    private User student;

    private User otherStudent;

    @Autowired
    private StudentScoreTestRepository studentScoreRepository;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 2, 0, 0, 0);
        student = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        otherStudent = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        course = courseUtilService.addEnrolledEmptyCourse(TEST_PREFIX);
        lecture = lectureUtilService.createLecture(course);
    }

    private Map<Long, PracticeCompetencyState> loadStates(SignalSource signalSource, boolean withSignals) {
        return loadStates(signalSource, withSignals ? Set.of(SelectionInputType.COMPETENCY_SIGNALS) : Set.of());
    }

    private Map<Long, PracticeCompetencyState> loadStates(SignalSource signalSource, Set<SelectionInputType> requestedInputs) {
        return practiceCompetencyStateService.loadCompetencyStates(course.getId(), student, signalSource, requestedInputs).stream()
                .collect(Collectors.toMap(PracticeCompetencyState::competencyId, Function.identity()));
    }

    private TextUnit createTextUnit(ZonedDateTime releaseDate) {
        TextUnit unit = lectureUtilService.createTextUnit(lecture);
        unit.setReleaseDate(releaseDate);
        return textUnitRepository.save(unit);
    }

    private Exercise createLinkedExercise(Competency competency) {
        Exercise exercise = textExerciseUtilService.createIndividualTextExercise(course, NOW.minusDays(2), NOW.plusDays(2), NOW.plusDays(3));
        return competencyUtilService.linkExerciseToCompetency(competency, exercise);
    }

    @Test
    void testMasteryAndProgressSignals() {
        Competency withProgress = competencyUtilService.updateMasteryThreshold(competencyUtilService.createCompetency(course, "with progress"), 80);
        Competency withoutProgress = competencyUtilService.createCompetency(course, "without progress");
        competencyProgressUtilService.createCompetencyProgress(withProgress, student, 50, 1);

        Map<Long, PracticeCompetencyState> mastery = loadStates(SignalSource.MASTERY, true);
        assertThat(mastery.get(withProgress.getId()).signal()).isCloseTo(0.625, within(1e-9));
        assertThat(mastery.get(withoutProgress.getId()).signal()).isZero();

        Map<Long, PracticeCompetencyState> progress = loadStates(SignalSource.PROGRESS, true);
        assertThat(progress.get(withProgress.getId()).signal()).isCloseTo(0.5, within(1e-9));
        assertThat(progress.get(withoutProgress.getId()).signal()).isZero();
    }

    @Test
    void testSignalsAreZeroWhenNotRequested() {
        Competency competency = competencyUtilService.createCompetency(course, "with progress");
        competencyProgressUtilService.createCompetencyProgress(competency, student, 90, 1);

        for (SignalSource signalSource : SignalSource.values()) {
            assertThat(loadStates(signalSource, false).values()).extracting(PracticeCompetencyState::signal).containsOnly(0.0);
        }
    }

    @Test
    void testLoadsOnlyTheCompetencyInfoWithoutSignals() throws Exception {
        Competency competency = competencyUtilService.createCompetency(course, "with data");
        competencyProgressUtilService.createCompetencyProgress(competency, student, 90, 1);
        studentScoreUtilService.createStudentScore(createLinkedExercise(competency), student, 80);

        for (SignalSource signalSource : SignalSource.values()) {
            assertThatDb(() -> loadStates(signalSource, false)).hasBeenCalledTimes(1);
        }
    }

    @Test
    void testLoadsOneQueryPerSignalSource() throws Exception {
        Competency competency = competencyUtilService.createCompetency(course, "with data");
        competencyProgressUtilService.createCompetencyProgress(competency, student, 90, 1);
        studentScoreUtilService.createStudentScore(createLinkedExercise(competency), student, 80);

        // The competency info, then the progress or the exercise scores
        for (SignalSource signalSource : SignalSource.values()) {
            assertThatDb(() -> loadStates(signalSource, true)).hasBeenCalledTimes(2);
        }
    }

    @Test
    void testReleaseDateResolution() {
        ZonedDateTime earlier = NOW.minusDays(10);
        ZonedDateTime later = NOW.plusDays(10);

        Competency withUndatedUnit = competencyUtilService.createCompetencyWithSoftDueDate(course, later);
        competencyUtilService.linkLectureUnitToCompetency(withUndatedUnit, createTextUnit(null));
        competencyUtilService.linkLectureUnitToCompetency(withUndatedUnit, createTextUnit(earlier));

        Competency withDatedUnits = competencyUtilService.createCompetencyWithSoftDueDate(course, NOW);
        competencyUtilService.linkLectureUnitToCompetency(withDatedUnits, createTextUnit(later));
        competencyUtilService.linkLectureUnitToCompetency(withDatedUnits, createTextUnit(earlier));

        Competency withSoftDueDateOnly = competencyUtilService.createCompetencyWithSoftDueDate(course, later);
        Competency withoutDates = competencyUtilService.createCompetency(course, "without dates");

        Map<Long, PracticeCompetencyState> states = loadStates(SignalSource.MASTERY, false);

        assertThat(states.get(withUndatedUnit.getId()).releaseDate()).isEqualTo(Instant.EPOCH);
        assertThat(states.get(withDatedUnits.getId()).releaseDate()).isEqualTo(earlier.toInstant());
        assertThat(states.get(withSoftDueDateOnly.getId()).releaseDate()).isEqualTo(later.toInstant());
        assertThat(states.get(withoutDates.getId()).releaseDate()).isNull();
    }

    @Test
    void testAttachmentUnitWithoutOwnDateUsesTheDateOfItsAttachment() {
        AttachmentVideoUnit withDatedAttachment = lectureUtilService.createAttachmentVideoUnit(lecture, false);
        Instant attachmentDate = withDatedAttachment.getAttachment().getReleaseDate().toInstant();
        withDatedAttachment.setReleaseDate(null);
        attachmentVideoUnitRepository.save(withDatedAttachment);
        Competency withAttachmentUnit = competencyUtilService.createCompetency(course, "with attachment unit");
        competencyUtilService.linkLectureUnitToCompetency(withAttachmentUnit, withDatedAttachment);

        AttachmentVideoUnit withoutAttachment = lectureUtilService.createAttachmentVideoUnitWithoutAttachment(lecture);
        Competency withUndatedUnit = competencyUtilService.createCompetency(course, "with undated unit");
        competencyUtilService.linkLectureUnitToCompetency(withUndatedUnit, withoutAttachment);

        Map<Long, PracticeCompetencyState> states = loadStates(SignalSource.MASTERY, false);

        assertThat(states.get(withAttachmentUnit.getId()).releaseDate()).isCloseTo(attachmentDate, within(1, ChronoUnit.SECONDS));
        // Neither the unit nor an attachment has a date, so the unit is visible from the start
        assertThat(states.get(withUndatedUnit.getId()).releaseDate()).isEqualTo(Instant.EPOCH);
    }

    @Test
    void testRecentScoreSignal() {
        Competency competency = competencyUtilService.createCompetency(course, "with scores");
        Competency withoutScores = competencyUtilService.createCompetency(course, "without scores");
        Exercise older = createLinkedExercise(competency);
        Exercise newer = createLinkedExercise(competency);
        Exercise withoutStudentScore = createLinkedExercise(competency);
        createLinkedExercise(withoutScores);

        studentScoreUtilService.createStudentScore(older, student, 40);
        studentScoreUtilService.createStudentScore(newer, student, 90);
        // Scores of other students do not count
        studentScoreUtilService.createStudentScore(withoutStudentScore, otherStudent, 0);

        Map<Long, PracticeCompetencyState> states = loadStates(SignalSource.RECENT_SCORE, true);

        // 0.4, then 0.4 + 0.5 · (0.9 − 0.4) = 0.65
        assertThat(states.get(competency.getId()).signal()).isCloseTo(0.65, within(1e-9));
        assertThat(states.get(withoutScores.getId()).signal()).isZero();
    }

    @Test
    void testRecentScoreOrdersByTheCompletionDateOfTheResults() {
        Competency competency = competencyUtilService.createCompetency(course, "with results");
        Exercise oldest = createLinkedExercise(competency);
        Exercise middle = createLinkedExercise(competency);
        Exercise newest = createLinkedExercise(competency);
        // The scores are stored newest result first, so their modification dates run against the completion dates of their results
        createScoreWithResult(newest, 0, NOW.minusDays(1));
        createScoreWithResult(middle, 0, NOW.minusDays(5));
        createScoreWithResult(oldest, 100, NOW.minusDays(10));

        Map<Long, PracticeCompetencyState> states = loadStates(SignalSource.RECENT_SCORE, true);

        // By completion date 1.0, 0.0, 0.0 gives 0.25; by modification date the 100 would be newest and give 0.5
        assertThat(states.get(competency.getId()).signal()).isCloseTo(0.25, within(1e-9));
    }

    private void createScoreWithResult(Exercise exercise, long score, ZonedDateTime completionDate) {
        Result result = participationUtilService.createParticipationSubmissionAndResult(exercise.getId(), student, exercise.getMaxPoints(), exercise.getBonusPoints(), score, true);
        result.setCompletionDate(completionDate);
        resultRepository.save(result);
        studentScoreUtilService.createStudentScore(exercise, student, result);
    }

    @Test
    void testLastActivityIsTheLatestScoreChangeInLinkedExercises() {
        Competency competency = competencyUtilService.createCompetency(course, "with scores");
        Competency withoutScores = competencyUtilService.createCompetency(course, "without scores");
        Exercise older = createLinkedExercise(competency);
        Exercise newer = createLinkedExercise(competency);
        Exercise ofOtherStudent = createLinkedExercise(withoutScores);
        studentScoreUtilService.createStudentScore(older, student, 40);
        studentScoreUtilService.createStudentScore(newer, student, 90);
        studentScoreUtilService.createStudentScore(ofOtherStudent, otherStudent, 70);
        Instant latestChange = Stream.of(older, newer).map(exercise -> studentScoreRepository.findByExercise_IdAndUser_Id(exercise.getId(), student.getId()).orElseThrow())
                .map(StudentScore::getLastModifiedDate).max(Comparator.naturalOrder()).orElseThrow();

        Map<Long, PracticeCompetencyState> states = loadStates(SignalSource.MASTERY, Set.of(SelectionInputType.LAST_ACTIVITY));

        assertThat(states.get(competency.getId()).lastActivity()).isEqualTo(latestChange);
        assertThat(states.get(withoutScores.getId()).lastActivity()).isNull();
        assertThat(loadStates(SignalSource.MASTERY, true).get(competency.getId()).lastActivity()).isNull();
    }

    @Test
    void testReturnsOnlyCompetenciesOfTheCourse() {
        Competency ownCompetency = competencyUtilService.createCompetency(course, "own");
        Course otherCourse = courseUtilService.createCourse();
        Competency otherCompetency = competencyUtilService.createCompetency(otherCourse, "other");
        competencyProgressUtilService.createCompetencyProgress(otherCompetency, student, 80, 1);

        List<PracticeCompetencyState> states = practiceCompetencyStateService.loadCompetencyStates(course.getId(), student, SignalSource.MASTERY,
                Set.of(SelectionInputType.COMPETENCY_SIGNALS));

        assertThat(states).extracting(PracticeCompetencyState::competencyId).containsExactly(ownCompetency.getId());
    }
}
