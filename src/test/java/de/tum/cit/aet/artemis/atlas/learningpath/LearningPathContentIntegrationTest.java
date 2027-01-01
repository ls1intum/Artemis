package de.tum.cit.aet.artemis.atlas.learningpath;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.AbstractAtlasIntegrationTest;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRelation;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyNameDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathCompetencyGraphDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationObjectDTO;
import de.tum.cit.aet.artemis.atlas.dto.LearningPathNavigationOverviewDTO;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exam.util.ExamUtilService;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

/**
 * Pins the complete learning path of several learners, so that a change to how the data is read cannot change what is recommended.
 */
class LearningPathContentIntegrationTest extends AbstractAtlasIntegrationTest {

    private static final String TEST_PREFIX = "learningpathcontent";

    private static final String STUDENT = TEST_PREFIX + "student1";

    @Autowired
    private ExamUtilService examUtilService;

    private final Map<Long, String> competencyTitles = new HashMap<>();

    private final Map<String, Exercise> exercises = new HashMap<>();

    private final Map<String, TextUnit> units = new HashMap<>();

    private final List<CourseCompetency> path = new ArrayList<>();

    private Course course;

    private Lecture lecture;

    private User student;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 1);
        learnerProfileUtilService.createLearnerProfilesForUsers(TEST_PREFIX);
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        student = userTestRepository.findOneByLogin(STUDENT).orElseThrow();
        lecture = lectureUtilService.createLecture(course);
        var lectureWithEnd = lectureUtilService.createLecture(course);
        lectureWithEnd.setEndDate(ZonedDateTime.now().plusDays(5));
        lectureWithEnd = lectureRepository.save(lectureWithEnd);

        var basics = createCompetency(new Prerequisite(), "Basics", 60, null);
        var loops = createCompetency(new Competency(), "Loops", 70, 10);
        var arrays = createCompetency(new Competency(), "Arrays", 80, null);
        arrays.setOptional(true);
        arrays = courseCompetencyRepository.save(arrays);
        var lists = createCompetency(new Competency(), "Lists", 80, null);
        var sorting = createCompetency(new Competency(), "Sorting", 90, -5);
        createCompetency(new Competency(), "Empty", 50, 40);
        createRelation(loops, RelationType.EXTENDS, basics);
        createRelation(arrays, RelationType.ASSUMES, loops);
        createRelation(lists, RelationType.MATCHES, arrays);
        createRelation(sorting, RelationType.EXTENDS, lists);

        createUnit(basics, lecture, "Basics text", 1, null);
        createExercise(basics, "Basics easy", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY, 1, -3, 21);
        createUnit(loops, lecture, "Loops text", 0.5, null);
        createUnit(loops, lecture, "Loops summary", 1, -1);
        createUnit(loops, lecture, "Loops unreleased text", 1, 2);
        createExercise(loops, "Loops easy", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY, 1, -3, 17);
        createExercise(loops, "Loops bonus", DifficultyLevel.MEDIUM, IncludedInOverallScore.INCLUDED_AS_BONUS, 0.5, -3, 18);
        createExercise(loops, "Loops hard", DifficultyLevel.HARD, IncludedInOverallScore.INCLUDED_COMPLETELY, 0.5, -3, 19);
        createExercise(loops, "Loops unreleased", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY, 1, 3, 20);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(loops, lectureUtilService.createExerciseUnit(exercises.get("Loops easy"), lecture), 1));
        createUnit(arrays, lectureWithEnd, "Arrays text", 1, null);
        createExercise(arrays, "Arrays without difficulty", null, IncludedInOverallScore.NOT_INCLUDED, 0.5, -3, 30);
        createUnit(lists, lecture, "Lists text", 1, null);
        createExercise(lists, "Lists medium", DifficultyLevel.MEDIUM, IncludedInOverallScore.INCLUDED_COMPLETELY, 1, -3, 12);
        createExercise(sorting, "Sorting medium", DifficultyLevel.MEDIUM, IncludedInOverallScore.INCLUDED_COMPLETELY, 1, -3, 25);
        createExercise(sorting, "Sorting easy", DifficultyLevel.EASY, IncludedInOverallScore.INCLUDED_COMPLETELY, 0.5, -3, 26);
        var examExercise = examUtilService.addCourseExamExerciseGroupWithOneTextExercise();
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(sorting, examExercise, 1));

        course = learningPathUtilService.enableAndGenerateLearningPathsForCourse(course);
    }

    private static Stream<Arguments> learners() {
        return Stream.of(
                Arguments.of("without progress", 3,
                        """
                                competencies: Basics 0.0, Loops 0.0, Empty 0.0, Arrays 0.0, Sorting 0.0
                                graph: Arrays 0.0, Basics 0.0, Empty 0.0, Lists 0.0, Loops 0.0, Sorting 0.0
                                navigation: - < Basics text < Basics easy (42 %)
                                overview: Basics text, Basics easy, Loops summary, Loops text, Loops easy, Loops bonus, Loops hard, Arrays text, Arrays without difficulty, Sorting easy, Sorting medium
                                - < Basics text < Basics easy (42 %)
                                Sorting medium < Basics text again < Basics easy (42 %)
                                Basics text < Basics easy < Loops summary (42 %)
                                Sorting medium < Basics easy again < Loops summary (42 %)
                                Basics easy < Loops summary < Loops text (42 %)
                                Sorting medium < Loops summary again < Loops text (42 %)
                                Loops summary < Loops text < Loops easy (42 %)
                                Sorting medium < Loops text again < Loops easy (42 %)
                                Loops text < Loops easy < Loops hard (42 %)
                                Sorting medium < Loops easy again < Loops hard (42 %)
                                Loops easy < Loops bonus < - (42 %)
                                Sorting medium < Loops bonus again < - (42 %)
                                Loops bonus < Loops hard < Arrays text (42 %)
                                Sorting medium < Loops hard again < Arrays text (42 %)
                                Loops hard < Arrays text < Arrays without difficulty (42 %)
                                Sorting medium < Arrays text again < Arrays without difficulty (42 %)
                                Arrays text < Arrays without difficulty < Sorting easy (42 %)
                                Sorting medium < Arrays without difficulty again < Sorting easy (42 %)
                                Arrays without difficulty < Sorting easy < Sorting medium (42 %)
                                Sorting medium < Sorting easy again < Sorting medium (42 %)
                                Sorting easy < Sorting medium < - (42 %)
                                Sorting medium < Sorting medium again < - (42 %)"""),
                Arguments.of("partly mastered", 3,
                        """
                                competencies: Basics 1.0, Loops 0.5142857142857142, Empty 0.0, Arrays 0.0, Sorting 0.0
                                graph: Arrays 0.0, Basics 100.0, Empty 0.0, Lists 12.0, Loops 51.0, Sorting 0.0
                                navigation: Loops easy done < Loops summary < Loops hard (42 %)
                                overview: Basics text done, Basics easy done, Loops text done, Loops easy done, Loops summary, Loops hard, Arrays text, Arrays without difficulty, Sorting easy, Sorting medium
                                - < Basics text done < Basics easy done (42 %)
                                Sorting medium < Basics text done again < - (42 %)
                                Basics text done < Basics easy done < Loops text done (42 %)
                                Sorting medium < Basics easy done again < - (42 %)
                                Basics easy done < Loops text done < Loops easy done (42 %)
                                Sorting medium < Loops text done again < Loops easy done (42 %)
                                Loops text done < Loops easy done < Loops summary (42 %)
                                Sorting medium < Loops easy done again < Loops summary (42 %)
                                Loops easy done < Loops summary < Loops hard (42 %)
                                Sorting medium < Loops summary again < Loops hard (42 %)
                                Loops summary < Loops hard < Arrays text (42 %)
                                Sorting medium < Loops hard again < Arrays text (42 %)
                                Loops hard < Arrays text < Arrays without difficulty (42 %)
                                Sorting medium < Arrays text again < Arrays without difficulty (42 %)
                                Arrays text < Arrays without difficulty < Sorting easy (42 %)
                                Sorting medium < Arrays without difficulty again < Sorting easy (42 %)
                                Arrays without difficulty < Sorting easy < Sorting medium (42 %)
                                Sorting medium < Sorting easy again < Sorting medium (42 %)
                                Sorting easy < Sorting medium < - (42 %)
                                Sorting medium < Sorting medium again < - (42 %)"""),
                Arguments.of("partly mastered, ambitious", 5,
                        """
                                competencies: Basics 1.0, Loops 0.5142857142857142, Empty 0.0, Arrays 0.0, Sorting 0.0
                                graph: Arrays 0.0, Basics 100.0, Empty 0.0, Lists 12.0, Loops 51.0, Sorting 0.0
                                navigation: Loops easy done < Loops summary < Loops bonus (42 %)
                                overview: Basics text done, Basics easy done, Loops text done, Loops easy done, Loops summary, Loops bonus, Loops hard, Arrays text, Arrays without difficulty, Sorting easy, Sorting medium
                                - < Basics text done < Basics easy done (42 %)
                                Sorting medium < Basics text done again < - (42 %)
                                Basics text done < Basics easy done < Loops text done (42 %)
                                Sorting medium < Basics easy done again < - (42 %)
                                Basics easy done < Loops text done < Loops easy done (42 %)
                                Sorting medium < Loops text done again < Loops easy done (42 %)
                                Loops text done < Loops easy done < Loops summary (42 %)
                                Sorting medium < Loops easy done again < Loops summary (42 %)
                                Loops easy done < Loops summary < Loops bonus (42 %)
                                Sorting medium < Loops summary again < Loops bonus (42 %)
                                Loops summary < Loops bonus < Loops hard (42 %)
                                Sorting medium < Loops bonus again < Loops hard (42 %)
                                Loops bonus < Loops hard < Arrays text (42 %)
                                Sorting medium < Loops hard again < Arrays text (42 %)
                                Loops hard < Arrays text < Arrays without difficulty (42 %)
                                Sorting medium < Arrays text again < Arrays without difficulty (42 %)
                                Arrays text < Arrays without difficulty < Sorting easy (42 %)
                                Sorting medium < Arrays without difficulty again < Sorting easy (42 %)
                                Arrays without difficulty < Sorting easy < Sorting medium (42 %)
                                Sorting medium < Sorting easy again < Sorting medium (42 %)
                                Sorting easy < Sorting medium < - (42 %)
                                Sorting medium < Sorting medium again < - (42 %)"""),
                Arguments.of("everything mastered", 3,
                        """
                                competencies: Basics 1.0, Sorting 1.0, Loops 1.0, Empty 1.0, Arrays 1.0
                                graph: Arrays 100.0, Basics 100.0, Empty 100.0, Lists 100.0, Loops 100.0, Sorting 100.0
                                navigation: Arrays without difficulty < Sorting medium again < Lists medium again (42 %)
                                overview: Basics text done, Basics easy done, Sorting easy done, Sorting medium, Loops text done, Loops easy done, Loops summary, Loops hard, Arrays text done, Arrays without difficulty
                                - < Basics text done < Basics easy done (42 %)
                                Arrays without difficulty < Basics text done again < Basics easy done again (42 %)
                                Basics text done < Basics easy done < Sorting easy done (42 %)
                                Arrays without difficulty < Basics easy done again < - (42 %)
                                Basics easy done < Sorting easy done < Sorting medium (42 %)
                                Arrays without difficulty < Sorting easy done again < Sorting medium again (42 %)
                                Sorting easy done < Sorting medium < Loops summary (42 %)
                                Arrays without difficulty < Sorting medium again < Lists medium again (42 %)
                                Sorting medium < Loops text done < Loops easy done (42 %)
                                Arrays without difficulty < Loops text done again < Loops easy done again (42 %)
                                Loops text done < Loops easy done < Loops summary (42 %)
                                Arrays without difficulty < Loops easy done again < Loops summary again (42 %)
                                Loops easy done < Loops summary < Loops hard (42 %)
                                Arrays without difficulty < Loops summary again < Loops hard again (42 %)
                                Loops summary < Loops hard < Arrays without difficulty (42 %)
                                Arrays without difficulty < Loops hard again < - (42 %)
                                Loops hard < Arrays text done < Arrays without difficulty (42 %)
                                Arrays without difficulty < Arrays text done again < Arrays without difficulty again (42 %)
                                Arrays text done < Arrays without difficulty < - (42 %)
                                Arrays without difficulty < Arrays without difficulty again < Loops summary again (42 %)"""));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("learners")
    @WithMockUser(username = STUDENT, roles = "USER")
    void learningPath_hasTheExpectedContent(String learner, int preference, String expected) throws Exception {
        var profile = courseLearnerProfileRepository.findByUserIdAndCourseId(student.getId(), course.getId()).orElseThrow();
        profile.setAimForGradeOrBonus(preference);
        profile.setRepetitionIntensity(preference);
        profile.setTimeInvestment(preference);
        courseLearnerProfileRepository.save(profile);
        if (learner.startsWith("partly")) {
            complete("Basics text", "Basics easy");
            createProgress("Basics", 100, 1, 30);
            complete("Loops text", "Loops easy");
            createProgress("Loops", 40, 0.9, 1);
            createProgress("Lists", 20, 0.5, 1);
        }
        else if (learner.startsWith("everything")) {
            complete("Basics text", "Basics easy", "Loops text", "Loops easy", "Arrays text", "Lists text", "Sorting easy");
            for (int i = 0; i < path.size(); i++) {
                createProgress(path.get(i).getTitle(), 100, 1, 10 + i);
            }
        }

        var learningPath = learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId());
        learningPath.setProgress(42);
        learningPathRepository.save(learningPath);

        assertThat(describeLearningPath()).isEqualTo(expected);
    }

    private String describeLearningPath() throws Exception {
        String url = "/api/atlas/learning-paths/" + learningPathRepository.findByCourseIdAndUserIdElseThrow(course.getId(), student.getId()).getId();
        List<String> lines = new ArrayList<>();
        lines.add("competencies: " + request.getList(url + "/competencies", HttpStatus.OK, CompetencyNameDTO.class).stream()
                .map(competency -> competency.title() + " " + competency.masteryProgress()).collect(Collectors.joining(", ")));
        lines.add("graph: " + request.get(url + "/competency-graph", HttpStatus.OK, LearningPathCompetencyGraphDTO.class).nodes().stream()
                .map(node -> node.label() + " " + node.value()).sorted().collect(Collectors.joining(", ")));
        lines.add("navigation: " + describe(request.get(url + "/navigation", HttpStatus.OK, LearningPathNavigationDTO.class)));
        var overview = request.get(url + "/navigation-overview", HttpStatus.OK, LearningPathNavigationOverviewDTO.class).learningObjects();
        lines.add("overview: " + overview.stream().map(this::describe).collect(Collectors.joining(", ")));
        for (var object : overview) {
            for (boolean repeatedTest : new boolean[] { false, true }) {
                var navigation = request.get(url + "/relative-navigation?learningObjectId=" + object.id() + "&learningObjectType=" + object.type() + "&competencyId="
                        + object.competencyId() + "&repeatedTest=" + repeatedTest, HttpStatus.OK, LearningPathNavigationDTO.class);
                lines.add(describe(navigation));
            }
        }
        return String.join("\n", lines);
    }

    private String describe(LearningPathNavigationDTO navigation) {
        return Stream.of(navigation.predecessorLearningObject(), navigation.currentLearningObject(), navigation.successorLearningObject()).map(this::describe)
                .collect(Collectors.joining(" < ")) + " (" + navigation.progress() + " %)";
    }

    private String describe(@Nullable LearningPathNavigationObjectDTO object) {
        if (object == null) {
            return "-";
        }
        String competency = competencyTitles.get(object.competencyId());
        return (object.name().startsWith(competency) ? object.name() : competency + ": " + object.name()) + (object.completed() ? " done" : "")
                + (object.repeatedTest() ? " again" : "") + (object.unreleased() ? " unreleased" : "");
    }

    private CourseCompetency createCompetency(CourseCompetency competency, String title, int masteryThreshold, @Nullable Integer dueInDays) {
        competency.setTitle(title);
        competency.setMasteryThreshold(masteryThreshold);
        competency.setSoftDueDate(dueInDays == null ? null : ZonedDateTime.now().plusDays(dueInDays));
        competency.setCourse(course);
        competency = courseCompetencyRepository.save(competency);
        competencyTitles.put(competency.getId(), title);
        path.add(competency);
        return competency;
    }

    private void createRelation(CourseCompetency tail, RelationType type, CourseCompetency head) {
        var relation = new CompetencyRelation();
        relation.setTailCompetency(tail);
        relation.setHeadCompetency(head);
        relation.setType(type);
        competencyRelationRepository.save(relation);
    }

    private void createUnit(CourseCompetency competency, Lecture lecture, String name, double weight, @Nullable Integer releasedInDays) {
        var unit = lectureUtilService.createTextUnit(lecture);
        unit.setName(name);
        unit.setReleaseDate(releasedInDays == null ? null : ZonedDateTime.now().plusDays(releasedInDays));
        unit = textUnitRepository.save(unit);
        competencyLectureUnitLinkRepository.save(new CompetencyLectureUnitLink(competency, unit, weight));
        units.put(name, unit);
    }

    private void createExercise(CourseCompetency competency, String title, @Nullable DifficultyLevel difficulty, IncludedInOverallScore includedInOverallScore, double weight,
            int releasedInDays, int dueInDays) {
        var now = ZonedDateTime.now();
        Exercise exercise = textExerciseUtilService.createIndividualTextExercise(course, now.plusDays(releasedInDays), now.plusDays(dueInDays), now.plusDays(dueInDays + 1));
        exercise.setTitle(title);
        exercise.setDifficulty(difficulty);
        exercise.setIncludedInOverallScore(includedInOverallScore);
        exercise = exerciseRepository.save(exercise);
        competencyExerciseLinkRepository.save(new CompetencyExerciseLink(competency, exercise, weight));
        exercises.put(title, exercise);
    }

    private void complete(String... names) {
        for (String name : names) {
            if (units.containsKey(name)) {
                lectureUnitService.setLectureUnitCompletion(units.get(name).getId(), student.getId(), true);
            }
            else {
                var participation = participationUtilService.createAndSaveParticipationForExercise(exercises.get(name), STUDENT);
                participationUtilService.createSubmissionAndResult(participation, 90, true);
            }
        }
    }

    private void createProgress(String competencyTitle, double progress, double confidence, int modifiedDaysAgo) {
        var competency = path.stream().filter(candidate -> candidate.getTitle().equals(competencyTitle)).findFirst().orElseThrow();
        competencyProgressUtilService.createCompetencyProgress(competency, student, progress, confidence);
        competencyProgressRepository.updateLastModifiedDate(competency.getId(), student.getId(), Instant.now().minus(modifiedDaysAgo, ChronoUnit.DAYS));
    }
}
