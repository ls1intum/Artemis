package de.tum.cit.aet.artemis.atlas.competency;

import static de.tum.cit.aet.artemis.core.util.TestResourceUtils.HalfSecond;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Fail.fail;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.atlas.AbstractAtlasIntegrationTest;
import de.tum.cit.aet.artemis.atlas.domain.competency.Competency;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyExerciseLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyLectureUnitLink;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyRelation;
import de.tum.cit.aet.artemis.atlas.domain.competency.CompetencyTaxonomy;
import de.tum.cit.aet.artemis.atlas.domain.competency.CourseCompetency;
import de.tum.cit.aet.artemis.atlas.domain.competency.Prerequisite;
import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportOptionsDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyImportResponseDTO;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyWithTailRelationDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyRequestDTO;
import de.tum.cit.aet.artemis.atlas.dto.CourseCompetencyResponseDTO;
import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.domain.TeamAssignmentConfig;
import de.tum.cit.aet.artemis.exercise.util.AsyncDeletionTestUtilService;
import de.tum.cit.aet.artemis.lecture.domain.AttachmentVideoUnit;
import de.tum.cit.aet.artemis.lecture.domain.ExerciseUnit;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureUnit;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.util.TextExerciseFactory;

abstract class AbstractCompetencyPrerequisiteIntegrationTest extends AbstractAtlasIntegrationTest {

    @Autowired
    private AsyncDeletionTestUtilService asyncDeletionTestUtilService;

    /** Stored in {@link #setupTestScenario} so that helper methods can create prefix-matched courses. */
    protected String testPrefix;

    protected String otherPrefix;

    protected Course course;

    protected Course course2;

    protected CourseCompetency courseCompetency;

    protected Lecture lecture;

    protected TextUnit textUnitOfLectureOne;

    protected AttachmentVideoUnit attachmentVideoUnitOfLectureOne;

    protected TextExercise teamTextExercise;

    protected TextExercise textExercise;

    // BeforeEach
    void setupTestScenario(String TEST_PREFIX, String OTHER_PREFIX, Function<Course, CourseCompetency> createCourseCompetencyForCourse) {
        // Store prefix so that helper test methods can create prefix-matched courses.
        testPrefix = TEST_PREFIX;
        otherPrefix = OTHER_PREFIX;

        ZonedDateTime releaseDate = ZonedDateTime.now().minusDays(5);
        ZonedDateTime dueDate = releaseDate.plusHours(1);
        ZonedDateTime assessmentDueDate = dueDate.plusHours(1);
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        course = courseUtilService.createEnrolledCourse(TEST_PREFIX);
        course2 = courseUtilService.createEnrolledCourse(TEST_PREFIX);

        // Add users that are not in the course
        userUtilService.createAndSaveUser(OTHER_PREFIX + "student42");
        userUtilService.createAndSaveUser(OTHER_PREFIX + "instructor42");

        courseCompetency = createCourseCompetencyForCourse.apply(course);
        lecture = createLecture(course);

        textExercise = createTextExercise(releaseDate, dueDate, assessmentDueDate, courseCompetency, false);
        teamTextExercise = createTextExercise(releaseDate, dueDate, assessmentDueDate, courseCompetency, true);

        creatingLectureUnitsOfLecture(courseCompetency);
    }

    CompetencyRelation createRelation(CourseCompetency tail, CourseCompetency head, RelationType type) {
        CompetencyRelation relation = new CompetencyRelation();
        relation.setHeadCompetency(head);
        relation.setTailCompetency(tail);
        relation.setType(type);
        return competencyRelationRepository.save(relation);
    }

    void creatingLectureUnitsOfLecture(CourseCompetency competency) {
        // creating lecture units for lecture one
        textUnitOfLectureOne = new TextUnit();
        textUnitOfLectureOne.setName("TextUnitOfLectureOne");
        textUnitOfLectureOne.setLecture(lecture);
        textUnitOfLectureOne = lectureUnitRepository.save(textUnitOfLectureOne);
        CompetencyLectureUnitLink link = new CompetencyLectureUnitLink(competency, textUnitOfLectureOne, 1);
        link = competencyLectureUnitLinkRepository.save(link);
        textUnitOfLectureOne = (TextUnit) link.getLectureUnit();

        attachmentVideoUnitOfLectureOne = lectureUtilService.createAttachmentVideoUnit(lecture, true);
        attachmentVideoUnitOfLectureOne.setName("AttachmentVideoUnitOfLectureOne");

        link = new CompetencyLectureUnitLink(competency, attachmentVideoUnitOfLectureOne, 1);
        link = competencyLectureUnitLinkRepository.save(link);
        attachmentVideoUnitOfLectureOne = (AttachmentVideoUnit) link.getLectureUnit();

        ExerciseUnit textExerciseUnit = new ExerciseUnit();
        textExerciseUnit.setExercise(textExercise);
        textExerciseUnit.setLecture(lecture);
        textExerciseUnit = exerciseUnitRepository.save(textExerciseUnit);

        ExerciseUnit teamTextExerciseUnit = new ExerciseUnit();
        teamTextExerciseUnit.setLecture(lecture);
        teamTextExerciseUnit.setExercise(teamTextExercise);
        teamTextExerciseUnit = exerciseUnitRepository.save(teamTextExerciseUnit);

        for (LectureUnit lectureUnit : List.of(textUnitOfLectureOne, attachmentVideoUnitOfLectureOne, textExerciseUnit, teamTextExerciseUnit)) {
            if (!lecture.getLectureUnits().contains(lectureUnit)) {
                lecture.addLectureUnit(lectureUnit);
            }
        }

        lecture = lectureRepository.save(lecture);
    }

    Lecture createLecture(Course course) {
        Lecture lecture = new Lecture();
        lecture.setTitle("LectureOne");
        lecture.setCourse(course);
        lectureRepository.save(lecture);

        return lecture;
    }

    TextExercise createTextExercise(ZonedDateTime releaseDate, ZonedDateTime dueDate, ZonedDateTime assassmentDueDate, CourseCompetency competency, boolean isTeamExercise) {
        // creating text exercise with Result
        TextExercise textExercise = TextExerciseFactory.generateTextExercise(releaseDate, dueDate, assassmentDueDate, course);
        textExercise.setMaxPoints(10.0);
        textExercise.setBonusPoints(0.0);

        if (isTeamExercise) {
            textExercise.setMode(ExerciseMode.TEAM);
            TeamAssignmentConfig teamAssignmentConfig = new TeamAssignmentConfig();
            teamAssignmentConfig.setMinTeamSize(1);
            teamAssignmentConfig.setMaxTeamSize(2);
            textExercise.setTeamAssignmentConfig(teamAssignmentConfig);
        }
        textExercise = exerciseRepository.save(textExercise);

        CompetencyExerciseLink link = new CompetencyExerciseLink(competency, textExercise, 1);
        return (TextExercise) competencyExerciseLinkRepository.save(link).getExercise();
    }

    private ProgrammingExercise createProgrammingExercise(ZonedDateTime releaseDate, ZonedDateTime dueDate) {
        ProgrammingExercise programmingExercise = ProgrammingExerciseFactory.generateProgrammingExercise(releaseDate, dueDate, course, ProgrammingLanguage.JAVA);
        programmingExercise = exerciseRepository.save(programmingExercise);

        CompetencyExerciseLink link = new CompetencyExerciseLink(courseCompetency, programmingExercise, 1);
        competencyExerciseLinkRepository.save(link);
        return (ProgrammingExercise) link.getExercise();
    }

    static CourseCompetencyRequestDTO toRequestDto(CourseCompetency competency) {
        return new CourseCompetencyRequestDTO(competency.getId(), competency.getTitle(), competency.getDescription(), competency.getSoftDueDate(), competency.getMasteryThreshold(),
                competency.getTaxonomy(), competency.isOptional());
    }

    abstract CourseCompetencyResponseDTO getCall(long courseId, long competencyId, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldReturnCompetencyForStudent() throws Exception {
        CourseCompetencyResponseDTO response = getCall(course.getId(), courseCompetency.getId(), HttpStatus.OK);
        assertThat(response.id()).isEqualTo(courseCompetency.getId());
    }

    // Test
    void testShouldOnlySendUserSpecificData(String TEST_PREFIX) throws Exception {
        User student1 = userUtilService.getUserByLogin(TEST_PREFIX + "student1");
        competencyProgressUtilService.createCompetencyProgress(courseCompetency, student1, 0, 1);

        User student2 = userUtilService.getUserByLogin(TEST_PREFIX + "student2");
        competencyProgressUtilService.createCompetencyProgress(courseCompetency, student2, 10, 1);

        final var textUnit = textUnitRepository.findById(textUnitOfLectureOne.getId()).get();
        lectureUtilService.completeLectureUnitForUser(textUnit, student2);

        CourseCompetencyResponseDTO response = getCall(course.getId(), courseCompetency.getId(), HttpStatus.OK);
        assertThat(response.id()).isEqualTo(courseCompetency.getId());

        // only progress of student1 is fetched
        assertThat(response.userProgress()).hasSize(1);

        // only student2 has completed the textUnit
        assertThat(response.lectureUnitLinks()).isNotEmpty().allSatisfy(link -> assertThat(link.lectureUnit().completed()).isFalse());
    }

    // Test
    void shouldReturnForbiddenForUserNotInCourse() throws Exception {
        getCall(course.getId(), courseCompetency.getId(), HttpStatus.FORBIDDEN);
    }

    // Test
    void shouldReturnBadRequestForWrongCourse() throws Exception {
        getCall(course2.getId(), courseCompetency.getId(), HttpStatus.BAD_REQUEST);
    }

    abstract List<CourseCompetencyResponseDTO> getAllCall(long courseId, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldReturnCompetenciesForCourse(CourseCompetency newCompetency) throws Exception {
        TextUnit unreleasedLectureUnit = new TextUnit();
        unreleasedLectureUnit.setName("TextUnitOfLectureOne");
        unreleasedLectureUnit.setReleaseDate(ZonedDateTime.now().plusDays(5));
        lecture.addLectureUnit(unreleasedLectureUnit);
        lectureRepository.save(lecture);
        unreleasedLectureUnit = textUnitRepository.save(unreleasedLectureUnit);

        newCompetency.setTitle("Title");
        newCompetency.setDescription("Description");
        newCompetency.setCourse(course);
        courseCompetencyRepository.save(newCompetency);

        newCompetency.setLectureUnitLinks(new HashSet<>(List.of(new CompetencyLectureUnitLink(newCompetency, unreleasedLectureUnit, 1))));
        courseCompetencyRepository.save(newCompetency);

        List<CourseCompetencyResponseDTO> competenciesOfCourse = getAllCall(course.getId(), HttpStatus.OK);

        assertThat(competenciesOfCourse).anyMatch(c -> c.id() == courseCompetency.getId());
        assertThat(competenciesOfCourse.stream().filter(l -> l.id() == newCompetency.getId()).findFirst().orElseThrow().lectureUnitLinks()).isNullOrEmpty();
    }

    abstract List<CourseCompetencyResponseDTO> getAllFilteredCall(long courseId, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldReturnCompetenciesForCourseFiltered(CourseCompetency newCompetency) throws Exception {
        newCompetency.setTitle("Title");
        newCompetency.setDescription("Description");
        newCompetency.setCourse(course);
        courseCompetencyRepository.save(newCompetency);

        List<CourseCompetencyResponseDTO> competenciesOfCourse = getAllFilteredCall(course.getId(), HttpStatus.OK);

        assertThat(competenciesOfCourse).noneMatch(c -> c.id() == newCompetency.getId());
    }

    // Test
    void testShouldReturnForbiddenForStudentNotInCourse() throws Exception {
        getAllCall(course.getId(), HttpStatus.FORBIDDEN);
    }

    abstract void deleteCall(long courseId, long competencyId, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldDeleteCompetencyWhenEditor() throws Exception {
        deleteCall(course.getId(), courseCompetency.getId(), HttpStatus.OK);
        getCall(course.getId(), courseCompetency.getId(), HttpStatus.NOT_FOUND);
    }

    // Test
    void shouldDeleteCompetencyAndRelations(CourseCompetency competency2) throws Exception {
        createRelation(courseCompetency, competency2, RelationType.EXTENDS);

        deleteCall(course.getId(), courseCompetency.getId(), HttpStatus.OK);

        Set<CompetencyRelation> relations = competencyRelationRepository.findAllWithHeadAndTailByCourseId(course.getId());
        assertThat(relations).isEmpty();
    }

    // Test
    void shouldReturnForbiddenForInstructorOfOtherCourseForDelete() throws Exception {
        deleteCall(course.getId(), courseCompetency.getId(), HttpStatus.FORBIDDEN);
    }

    // Test
    void deleteCourseShouldAlsoDeleteCompetencyAndRelations(CourseCompetency competency2) throws Exception {
        CompetencyRelation relation = createRelation(courseCompetency, competency2, RelationType.EXTENDS);
        Prerequisite prerequisite = prerequisiteUtilService.createPrerequisite(course);

        request.delete("/api/admin/courses/" + course.getId(), HttpStatus.ACCEPTED);

        asyncDeletionTestUtilService.awaitCourseDeletion(course.getId());

        assertThat(courseCompetencyRepository.existsById(courseCompetency.getId())).isFalse();
        assertThat(courseCompetencyRepository.existsById(competency2.getId())).isFalse();
        assertThat(competencyRelationRepository.existsById(relation.getId())).isFalse();
        assertThat(prerequisiteRepository.existsById(prerequisite.getId())).isFalse();
    }

    // Test
    void deleteLectureShouldUpdateCompetency() throws Exception {
        request.delete("/api/lecture/lectures/" + lecture.getId(), HttpStatus.OK);

        CourseCompetencyResponseDTO result = getCall(course.getId(), courseCompetency.getId(), HttpStatus.OK);
        assertThat(result.lectureUnitLinks()).isNullOrEmpty();
    }

    // Test
    void deleteLectureUnitShouldUpdateCompetency() throws Exception {
        request.delete("/api/lecture/lectures/" + lecture.getId() + "/lecture-units/" + textUnitOfLectureOne.getId(), HttpStatus.OK);
        CourseCompetencyResponseDTO result = getCall(course.getId(), courseCompetency.getId(), HttpStatus.OK);
        assertThat(result.lectureUnitLinks()).extracting(link -> link.lectureUnit().id()).containsExactly(attachmentVideoUnitOfLectureOne.getId());
    }

    abstract CourseCompetencyResponseDTO updateCall(long courseId, CourseCompetency competency, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldUpdateCompetency() throws Exception {
        courseCompetency.setTitle("Updated");
        courseCompetency.setDescription("Updated Description");

        CourseCompetencyResponseDTO result = updateCall(course.getId(), courseCompetency, HttpStatus.OK);

        assertThat(result.title()).isEqualTo("Updated");
        assertThat(result.description()).isEqualTo("Updated Description");
    }

    // Test
    void shouldReturnBadRequestForCompetencyWithoutId() throws Exception {
        courseCompetency.setId(null);
        updateCall(course.getId(), courseCompetency, HttpStatus.BAD_REQUEST);
    }

    // Test
    void shouldUpdateCompetencyToOptionalWhenSettingOptional(CourseCompetency newCompetency, IncludedInOverallScore includedInOverallScore) throws Exception {
        newCompetency.setTitle("Title");
        newCompetency.setDescription("Description");
        newCompetency.setCourse(course);
        newCompetency.setMasteryThreshold(42);
        newCompetency = courseCompetencyRepository.save(newCompetency);

        TextExercise exercise = TextExerciseFactory.generateTextExercise(ZonedDateTime.now(), ZonedDateTime.now(), ZonedDateTime.now(), course);
        exercise.setMaxPoints(1.0);
        exercise.setIncludedInOverallScore(includedInOverallScore);
        // Save the exercise itself rather than letting the link write it, so the row carries the course the factory set.
        exercise = exerciseRepository.save(exercise);
        CompetencyExerciseLink link = new CompetencyExerciseLink(newCompetency, exercise, 1);
        competencyExerciseLinkRepository.save(link);

        newCompetency.setOptional(true);
        updateCall(course.getId(), newCompetency, HttpStatus.OK);

        CourseCompetency savedCompetency = courseCompetencyRepository.findByIdElseThrow(newCompetency.getId());
        assertThat(savedCompetency.isOptional()).isTrue();
    }

    abstract CourseCompetencyResponseDTO createCall(long courseId, CourseCompetency competency, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldCreateValidCompetency(String collectionPath, String expectedType) throws Exception {
        var payload = new CourseCompetencyRequestDTO(null, "FreshlyCreatedCompetency", "This is an example of a freshly created competency", null, 42, null, false);
        var response = request.postWithoutResponseBody(collectionPath, payload, HttpStatus.CREATED, null);
        var result = readCreatedCourseCompetency(collectionPath, response);
        var json = request.getObjectMapper().readTree(response.getContentAsString());

        assertThat(result.type()).isEqualTo(expectedType);
        assertThat(json.path("optional").isBoolean()).isTrue();
        assertThat(json.path("optional").booleanValue()).isFalse();
        assertThat(json.path("generatedByAi").isBoolean()).isTrue();
        assertThat(json.path("generatedByAi").booleanValue()).isFalse();
    }

    CourseCompetencyResponseDTO readCreatedCourseCompetency(String collectionPath, MockHttpServletResponse response) throws Exception {
        var result = request.getObjectMapper().readValue(response.getContentAsString(), CourseCompetencyResponseDTO.class);
        assertThat(result.id()).isPositive();
        assertThat(response.getHeader(HttpHeaders.LOCATION)).isEqualTo(collectionPath + "/" + result.id());
        return result;
    }

    // Test
    void forCompetencyWithNoTitleForCreate(CourseCompetency competency) throws Exception {
        createCall(course.getId(), competency, HttpStatus.BAD_REQUEST);
    }

    // Test
    void forCompetencyWithEmptyTitleForCreate(CourseCompetency competency) throws Exception {
        competency.setTitle(" "); // empty title
        createCall(course.getId(), competency, HttpStatus.BAD_REQUEST);
    }

    // Test
    void forCompetencyWithIdForCreate(CourseCompetency competency) throws Exception {
        competency.setTitle("Hello");
        competency.setId(5L); // id is set
        createCall(course.getId(), competency, HttpStatus.BAD_REQUEST);
    }

    // Test
    void shouldReturnForbiddenForInstructorOfOtherCourseForCreate(CourseCompetency newCompetency) throws Exception {
        newCompetency.setTitle("Example Title");
        newCompetency.setMasteryThreshold(42);
        createCall(course.getId(), newCompetency, HttpStatus.FORBIDDEN);
    }

    abstract CourseCompetencyResponseDTO importCall(long courseId, CompetencyImportOptionsDTO importOptions, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldImportCompetency() throws Exception {
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(courseCompetency.getId()), Optional.empty(), false, false, false, Optional.empty(), false);
        CourseCompetencyResponseDTO importedCompetency = importCall(course2.getId(), importOptions, HttpStatus.CREATED);

        CourseCompetency savedCompetency = courseCompetencyRepository.findByIdElseThrow(importedCompetency.id());
        assertThat(importedCompetency.title()).isEqualTo(courseCompetency.getTitle());
        assertThat(importedCompetency.description()).isEqualTo(courseCompetency.getDescription());
        assertThat(importedCompetency.masteryThreshold()).isEqualTo(courseCompetency.getMasteryThreshold());
        assertThat(importedCompetency.taxonomy()).isEqualTo(courseCompetency.getTaxonomy());
        assertThat(importedCompetency.exerciseLinks()).isNullOrEmpty();
        assertThat(importedCompetency.lectureUnitLinks()).isNullOrEmpty();
        assertThat(importedCompetency.userProgress()).isNullOrEmpty();
        verify(competencyProgressService, never()).updateProgressByCompetencyAsync(savedCompetency);
    }

    // Test
    void shouldImportExerciseAndLectureWithCompetency() throws Exception {
        ZonedDateTime releaseDate = ZonedDateTime.of(2022, 2, 21, 23, 45, 0, 0, ZoneId.of("UTC"));
        textExercise.setReleaseDate(releaseDate);
        // presentationScoreEnabled has a non-null default, so it can only be preserved if it is copied explicitly onto
        // the fresh target exercise (see LearningObjectImportService); assert that the competency import keeps it.
        textExercise.setPresentationScoreEnabled(true);
        exerciseRepository.save(textExercise);

        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(courseCompetency.getId()), Optional.empty(), false, true, true, Optional.empty(), false);
        importCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getExercises()).hasSize(2);
        // Only the (non-team) text exercise had presentation scoring enabled on the source; it must survive the import.
        assertThat(course2.getExercises()).anyMatch(exercise -> Boolean.TRUE.equals(exercise.getPresentationScoreEnabled()));
        assertThat(course2.getLectures()).hasSize(1);
        assertThat(course2.getLectures().stream().findFirst().get().getLectureUnits()).hasSize(2);
    }

    // Test
    void shouldImportExerciseAndLectureWithCompetencyAndChangeDates() throws Exception {
        competencyExerciseLinkRepository.deleteAllByExerciseId(teamTextExercise.getId());
        competencyLectureUnitLinkRepository.deleteAllByLectureUnitId(attachmentVideoUnitOfLectureOne.getId());

        ZonedDateTime releaseDate = ZonedDateTime.of(2022, 2, 21, 23, 45, 0, 0, ZoneId.of("UTC"));
        textExercise.setReleaseDate(releaseDate);
        exerciseRepository.save(textExercise);

        ZonedDateTime releaseDateTextUnit = ZonedDateTime.of(2022, 7, 10, 20, 0, 0, 0, ZoneId.of("UTC"));
        long releaseDateDiff = releaseDateTextUnit.toEpochSecond() - releaseDate.toEpochSecond();
        textUnitOfLectureOne.setReleaseDate(releaseDateTextUnit);
        textUnitRepository.save(textUnitOfLectureOne);

        ZonedDateTime newReleaseDate = ZonedDateTime.of(2024, 7, 14, 8, 0, 0, 0, ZoneId.of("UTC"));
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(courseCompetency.getId()), Optional.empty(), false, true, true,
                Optional.of(newReleaseDate), true);
        importCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getExercises()).hasSize(1);
        assertThat(course2.getExercises().stream().findFirst().get().getReleaseDate()).isCloseTo(newReleaseDate, HalfSecond());
        assertThat(course2.getLectures()).hasSize(1);
        // Verify that the text unit’s release date was adjusted correctly (find it by name since all lecture units may be imported)
        var importedTextUnit = course2.getLectures().stream().findFirst().get().getLectureUnits().stream().filter(lu -> "TextUnitOfLectureOne".equals(lu.getName())).findFirst()
                .orElseThrow();
        assertThat(importedTextUnit.getReleaseDate()).isCloseTo(newReleaseDate.plusSeconds(releaseDateDiff), HalfSecond());
    }

    // Test
    void shouldReturnForbiddenForInstructorOfOtherCourseForImport() throws Exception {
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(42L), Optional.empty(), false, false, false, Optional.empty(), false);

        importCall(course.getId(), importOptions, HttpStatus.FORBIDDEN);
    }

    abstract List<CourseCompetencyResponseDTO> createBulkCall(long courseId, List<? extends CourseCompetency> competencies, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldCreateCompetencies(CourseCompetency competency1, CourseCompetency competency2) throws Exception {
        competency1.setTitle("Competency1");
        competency1.setDescription("This is an example competency");
        competency1.setTaxonomy(CompetencyTaxonomy.UNDERSTAND);
        competency1.setCourse(course);
        competency1.setMasteryThreshold(42);
        competency2.setTitle("Competency2");
        competency2.setDescription("This is another example competency");
        competency2.setTaxonomy(CompetencyTaxonomy.REMEMBER);
        competency2.setCourse(course);
        competency2.setMasteryThreshold(84);

        var competenciesToCreate = List.of(competency1, competency2);

        var persistedCompetencies = createBulkCall(course.getId(), competenciesToCreate, HttpStatus.CREATED);
        assertThat(persistedCompetencies).usingRecursiveFieldByFieldElementComparatorOnFields("title", "description", "taxonomy").isEqualTo(competenciesToCreate);
        assertThat(persistedCompetencies).allSatisfy(competency -> assertThat(competency.id()).isPositive());
    }

    // Test
    void forCompetencyWithNoTitle(CourseCompetency competency) throws Exception {
        createBulkCall(course.getId(), List.of(competency), HttpStatus.BAD_REQUEST);
    }

    // Test
    void forCompetencyWithEmptyTitle(CourseCompetency competency) throws Exception {
        competency.setTitle(" "); // empty title
        createBulkCall(course.getId(), List.of(competency), HttpStatus.BAD_REQUEST);
    }

    // Test
    void forCompetencyWithId(CourseCompetency competency) throws Exception {
        competency.setTitle("Title");
        competency.setId(1L); // id is set
        createBulkCall(course.getId(), List.of(competency), HttpStatus.BAD_REQUEST);
    }

    // Test
    void shouldReturnForbiddenForInstructorOfOtherCourseForCreateBulk() throws Exception {
        createBulkCall(course.getId(), List.of(), HttpStatus.FORBIDDEN);
    }

    abstract List<CompetencyWithTailRelationDTO> importAllCall(long sourceCourseId, CompetencyImportOptionsDTO importOptions, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldImportAllCompetencies(Function<Course, CourseCompetency> createCourseCompetencyForCourse) throws Exception {
        // Use testPrefix so the editor/instructor users are enrolled in course3 and can import from it.
        // In the UCR-based auth model, the user must be at least EDITOR in the source course.
        var course3 = courseUtilService.createEnrolledCourse(testPrefix);

        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course3.getId()), false, false, false, Optional.empty(), false);
        var competencyDTOList = importAllCall(course.getId(), importOptions, HttpStatus.CREATED);

        assertThat(competencyDTOList).isEmpty();

        CourseCompetency head = createCourseCompetencyForCourse.apply(course3);
        CourseCompetency tail = createCourseCompetencyForCourse.apply(course3);
        createRelation(tail, head, RelationType.ASSUMES);

        importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course3.getId()), true, false, false, Optional.empty(), false);
        competencyDTOList = importAllCall(course.getId(), importOptions, HttpStatus.CREATED);

        assertThat(competencyDTOList).hasSize(2);
        // assert that only one of the DTOs has the relation connected
        if (competencyDTOList.getFirst().tailRelations() == null) {
            assertThat(competencyDTOList.get(1).tailRelations()).hasSize(1);
        }
        else {
            assertThat(competencyDTOList.get(1).tailRelations()).isNull();
        }

        importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course3.getId()), false, false, false, Optional.empty(), false);
        competencyDTOList = importAllCall(course.getId(), importOptions, HttpStatus.CREATED);
        assertThat(competencyDTOList).hasSize(1);
        // relations should be empty when not importing them
        assertThat(competencyDTOList.getFirst().tailRelations()).isNull();
    }

    // Test
    void shouldImportAllCompetenciesWithSomeExisting(Function<CourseCompetency, CourseCompetency> copyCourseCompetency, int expectedCourseCompetencies) throws Exception {
        competencyUtilService.createCompetencies(course, 2);
        prerequisiteUtilService.createPrerequisites(course, 2);

        CourseCompetency newCompetency = copyCourseCompetency.apply(courseCompetency);
        newCompetency.setCourse(course2);
        newCompetency = courseCompetencyRepository.save(newCompetency);

        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course.getId()), false, false, false, Optional.empty(), false);
        importAllCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getPrerequisites().size() + course2.getCompetencies().size()).isEqualTo(expectedCourseCompetencies);
        switch (newCompetency) {
            case Competency competency -> assertThat(course2.getCompetencies().stream().map(DomainObject::getId)).contains(competency.getId());
            case Prerequisite prerequisite -> assertThat(course2.getPrerequisites().stream().map(DomainObject::getId)).contains(prerequisite.getId());
            default -> fail("Unexpected CourseCompetency subclass");
        }
    }

    // Test
    void shouldImportAllExerciseAndLectureWithCompetency() throws Exception {
        createProgrammingExercise(ZonedDateTime.now(), ZonedDateTime.now());

        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course.getId()), false, true, true, Optional.empty(), false);
        importAllCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getExercises()).hasSize(2);
        assertThat(course2.getLectures()).hasSize(1);
        assertThat(course2.getLectures().stream().findFirst().get().getLectureUnits()).hasSize(2);
    }

    // Test
    void shouldImportAllExerciseAndLectureWithCompetencyAndChangeDates() throws Exception {
        competencyExerciseLinkRepository.deleteAllByExerciseId(teamTextExercise.getId());
        competencyLectureUnitLinkRepository.deleteAllByLectureUnitId(attachmentVideoUnitOfLectureOne.getId());

        ZonedDateTime releaseDate = ZonedDateTime.of(2022, 2, 21, 23, 45, 0, 0, ZoneId.of("UTC"));
        textExercise.setReleaseDate(releaseDate);
        exerciseRepository.save(textExercise);

        ZonedDateTime releaseDateTextUnit = ZonedDateTime.of(2022, 7, 10, 20, 0, 0, 0, ZoneId.of("UTC"));
        long releaseDateDiff = releaseDateTextUnit.toEpochSecond() - releaseDate.toEpochSecond();
        textUnitOfLectureOne.setReleaseDate(releaseDateTextUnit);
        textUnitRepository.save(textUnitOfLectureOne);

        ZonedDateTime newReleaseDate = ZonedDateTime.of(2024, 7, 14, 8, 0, 0, 0, ZoneId.of("UTC"));
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course.getId()), false, true, true, Optional.of(newReleaseDate), true);
        importAllCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getExercises()).hasSize(1);
        assertThat(course2.getExercises().stream().findFirst().get().getReleaseDate()).isCloseTo(newReleaseDate, HalfSecond());
        assertThat(course2.getLectures()).hasSize(1);
        // Verify that the text unit’s release date was adjusted correctly (find it by name since all lecture units may be imported)
        var importedTextUnit = course2.getLectures().stream().findFirst().get().getLectureUnits().stream().filter(lu -> "TextUnitOfLectureOne".equals(lu.getName())).findFirst()
                .orElseThrow();
        assertThat(importedTextUnit.getReleaseDate()).isCloseTo(newReleaseDate.plusSeconds(releaseDateDiff), HalfSecond());
    }

    // Test
    void shouldReturnForbiddenForInstructorNotInCourse() throws Exception {
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course2.getId()), false, false, false, Optional.empty(), false);
        importAllCall(course.getId(), importOptions, HttpStatus.FORBIDDEN);
    }

    // Test
    void shouldReturnBadRequestForImportFromSameCourse() throws Exception {
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.of(course.getId()), false, false, false, Optional.empty(), false);
        importAllCall(course.getId(), importOptions, HttpStatus.BAD_REQUEST);
    }

    abstract List<CompetencyImportResponseDTO> importStandardizedCall(long courseId, List<Long> idList, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldImportStandardizedCompetencies() throws Exception {
        var knowledgeArea = standardizedCompetencyUtilService.saveKnowledgeArea("KnowledgeArea 1", "KA1", "", null);
        var competency1 = standardizedCompetencyUtilService.saveStandardizedCompetency("Competency1", "description 1", CompetencyTaxonomy.ANALYZE, "1.3.1", knowledgeArea, null);
        var competency2 = standardizedCompetencyUtilService.saveStandardizedCompetency("Competency2", "description 2", CompetencyTaxonomy.CREATE, "1.0.0", knowledgeArea, null);

        var idList = List.of(competency1.getId(), competency2.getId());

        var actualCompetencies = importStandardizedCall(course.getId(), idList, HttpStatus.CREATED);

        assertThat(actualCompetencies).hasSize(2);
        var actualCompetency1 = actualCompetencies.getFirst();
        var actualCompetency2 = actualCompetencies.get(1);
        if (!competency1.getId().equals(actualCompetency1.linkedStandardizedCompetencyId())) {
            var tempCompetency = actualCompetency1;
            actualCompetency1 = actualCompetency2;
            actualCompetency2 = tempCompetency;
        }

        assertThat(actualCompetency1).usingRecursiveComparison().comparingOnlyFields("title", "description", "taxonomy").isEqualTo(competency1);
        assertThat(actualCompetency1.linkedStandardizedCompetencyId()).isEqualTo(competency1.getId());
        assertThat(actualCompetency2).usingRecursiveComparison().comparingOnlyFields("title", "description", "taxonomy").isEqualTo(competency2);
        assertThat(actualCompetency2.linkedStandardizedCompetencyId()).isEqualTo(competency2.getId());
    }

    // Test
    void shouldReturnNotFoundForNotExistingIds() throws Exception {
        List<Long> idList = List.of(-1000L, -1001L);
        importStandardizedCall(course.getId(), idList, HttpStatus.NOT_FOUND);
    }

    abstract List<CompetencyWithTailRelationDTO> importBulkCall(long courseId, CompetencyImportOptionsDTO importOptions, HttpStatus expectedStatus) throws Exception;

    // Test
    void shouldReturnForbiddenForInstructorOfOtherCourseForBulkImport() throws Exception {
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(), Optional.empty(), false, false, false, Optional.empty(), false);
        importBulkCall(course.getId(), importOptions, HttpStatus.FORBIDDEN);
    }

    // Test
    void shouldImportCompetencies(Function<Course, CourseCompetency> createCourseCompetencyForCourse) throws Exception {
        CourseCompetency head = createCourseCompetencyForCourse.apply(course2);
        CourseCompetency tail = createCourseCompetencyForCourse.apply(course2);
        createRelation(tail, head, RelationType.ASSUMES);
        Set<Long> competencyIds = Set.of(head.getId(), tail.getId());

        var importOptions = new CompetencyImportOptionsDTO(competencyIds, Optional.empty(), true, false, false, Optional.empty(), false);
        var competencyDTOList = importBulkCall(course.getId(), importOptions, HttpStatus.CREATED);

        assertThat(competencyDTOList).hasSize(2);
        // competency 2 should be the tail of one relation
        if (competencyDTOList.getFirst().tailRelations() != null) {
            assertThat(competencyDTOList.getFirst().tailRelations()).hasSize(1);
            assertThat(competencyDTOList.get(1).tailRelations()).isNull();
        }
        else {
            assertThat(competencyDTOList.getFirst().tailRelations()).isNull();
            assertThat(competencyDTOList.get(1).tailRelations()).hasSize(1);
        }

        importOptions = new CompetencyImportOptionsDTO(competencyIds, Optional.empty(), false, false, false, Optional.empty(), false);
        competencyDTOList = importBulkCall(course.getId(), importOptions, HttpStatus.CREATED);
        assertThat(competencyDTOList).hasSize(1);
        // relations should be empty when not importing them
        assertThat(competencyDTOList.getFirst().tailRelations()).isNull();
    }

    // Test
    void shouldImportCompetenciesExerciseAndLectureWithCompetency() throws Exception {
        courseCompetency.setGeneratedByAi(true);
        courseCompetencyRepository.save(courseCompetency);
        var sourceExerciseLinks = competencyExerciseLinkRepository.findAllByCompetencyId(courseCompetency.getId());
        sourceExerciseLinks.forEach(link -> link.setGeneratedByAi(true));
        competencyExerciseLinkRepository.saveAll(sourceExerciseLinks);
        var sourceLectureUnitLinks = competencyLectureUnitLinkRepository.findAll().stream().filter(link -> link.getCompetency().getId().equals(courseCompetency.getId())).toList();
        sourceLectureUnitLinks.forEach(link -> link.setGeneratedByAi(true));
        competencyLectureUnitLinkRepository.saveAll(sourceLectureUnitLinks);

        ZonedDateTime releaseDate = ZonedDateTime.of(2022, 2, 21, 23, 45, 0, 0, ZoneId.of("UTC"));
        textExercise.setReleaseDate(releaseDate);
        exerciseRepository.save(textExercise);

        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(courseCompetency.getId()), Optional.empty(), false, true, true, Optional.empty(), false);
        importBulkCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getExercises()).hasSize(2);
        assertThat(course2.getLectures()).hasSize(1);
        assertThat(course2.getLectures().stream().findFirst().get().getLectureUnits()).hasSize(2);

        CourseCompetency importedCompetency = courseCompetencyRepository.findByCourseIdOrderById(course2.getId()).getFirst();
        assertThat(importedCompetency.isGeneratedByAi()).isTrue();
        assertThat(competencyExerciseLinkRepository.findAllByCompetencyId(importedCompetency.getId())).isNotEmpty().allMatch(CompetencyExerciseLink::isGeneratedByAi);
        assertThat(competencyLectureUnitLinkRepository.findAll().stream().filter(link -> link.getCompetency().getId().equals(importedCompetency.getId()))).isNotEmpty()
                .allMatch(CompetencyLectureUnitLink::isGeneratedByAi);
    }

    // Test
    void shouldImportCompetenciesExerciseAndLectureWithCompetencyAndChangeDates() throws Exception {
        competencyExerciseLinkRepository.deleteAllByExerciseId(teamTextExercise.getId());
        competencyLectureUnitLinkRepository.deleteAllByLectureUnitId(attachmentVideoUnitOfLectureOne.getId());

        ZonedDateTime releaseDate = ZonedDateTime.of(2022, 2, 21, 23, 45, 0, 0, ZoneId.of("UTC"));
        textExercise.setReleaseDate(releaseDate);
        exerciseRepository.save(textExercise);

        ZonedDateTime releaseDateTextUnit = ZonedDateTime.of(2022, 7, 10, 20, 0, 0, 0, ZoneId.of("UTC"));
        long releaseDateDiff = releaseDateTextUnit.toEpochSecond() - releaseDate.toEpochSecond();
        textUnitOfLectureOne.setReleaseDate(releaseDateTextUnit);
        textUnitRepository.save(textUnitOfLectureOne);

        ZonedDateTime newReleaseDate = ZonedDateTime.of(2024, 7, 14, 8, 0, 0, 0, ZoneId.of("UTC"));
        CompetencyImportOptionsDTO importOptions = new CompetencyImportOptionsDTO(Set.of(courseCompetency.getId()), Optional.empty(), false, true, true,
                Optional.of(newReleaseDate), true);
        importBulkCall(course2.getId(), importOptions, HttpStatus.CREATED);

        course2 = courseRepository.findByIdWithExercisesAndLecturesAndLectureUnitsAndCompetenciesElseThrow(course2.getId());
        assertThat(course2.getExercises()).hasSize(1);
        assertThat(course2.getExercises().stream().findFirst().get().getReleaseDate()).isCloseTo(newReleaseDate, HalfSecond());
        assertThat(course2.getLectures()).hasSize(1);
        // Verify that the text unit’s release date was adjusted correctly (find it by name since all lecture units may be imported)
        var importedTextUnit = course2.getLectures().stream().findFirst().get().getLectureUnits().stream().filter(lu -> "TextUnitOfLectureOne".equals(lu.getName())).findFirst()
                .orElseThrow();
        assertThat(importedTextUnit.getReleaseDate()).isCloseTo(newReleaseDate.plusSeconds(releaseDateDiff), HalfSecond());
    }
}
