package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithMockUser;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

import de.tum.cit.aet.artemis.assessment.domain.CategoryState;
import de.tum.cit.aet.artemis.assessment.domain.Result;
import de.tum.cit.aet.artemis.assessment.domain.ScaFeedback;
import de.tum.cit.aet.artemis.core.config.StaticCodeAnalysisConfigurer;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisCategory;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisDefaultCategory;
import de.tum.cit.aet.artemis.programming.domain.StaticCodeAnalysisTool;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisCategoryDTO;
import de.tum.cit.aet.artemis.programming.util.ProgrammingExerciseFactory;
import de.tum.cit.aet.artemis.programming.util.ProgrammingRequests;
import de.tum.cit.aet.artemis.programming.util.RepositoryExportTestUtil;

class StaticCodeAnalysisIntegrationTest extends AbstractProgrammingIntegrationLocalCILocalVCTest {

    private static final String TEST_PREFIX = "staticcodeanalysis";

    private ProgrammingExercise programmingExerciseSCAEnabled;

    private ProgrammingExercise programmingExercise;

    private Course course;

    @BeforeEach
    void initTestCase() throws Exception {
        userUtilService.addUsers(TEST_PREFIX, 2, 1, 1, 1);
        programmingExerciseSCAEnabled = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(TEST_PREFIX);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExerciseSCAEnabled);
        programmingExerciseSCAEnabled = programmingExerciseRepository.save(programmingExerciseSCAEnabled);
        course = courseRepository.findWithEagerExercisesById(programmingExerciseSCAEnabled.getCourseViaExerciseGroupOrCourseMember().getId());
        var tempProgrammingEx = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now(), ZonedDateTime.now().plusDays(1),
                programmingExerciseSCAEnabled.getCourseViaExerciseGroupOrCourseMember());
        programmingExercise = programmingExerciseRepository.save(tempProgrammingEx);
    }

    private String parameterizeEndpoint(String endpoint, ProgrammingExercise exercise) {
        return endpoint.replace("{exerciseId}", String.valueOf(exercise.getId()));
    }

    private static List<StaticCodeAnalysisCategoryDTO> toDTOs(Collection<StaticCodeAnalysisCategory> categories) {
        return categories.stream().map(StaticCodeAnalysisCategoryDTO::of).toList();
    }

    @Test
    void testCreateDefaultCategories_noConfigurationAvailable() {
        // Haskell does not have a default configuration at the time of creation of this test
        programmingExercise.setProgrammingLanguage(ProgrammingLanguage.HASKELL);
        assertThatDb(() -> {
            staticCodeAnalysisService.createDefaultCategories(programmingExercise);
            return null;
        }).hasBeenCalledTimes(0);
        var categories = staticCodeAnalysisCategoryRepository.findByExerciseId(programmingExercise.getId());
        assertThat(categories).isEmpty();
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStaticCodeAnalysisCategories() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        var categories = assertThatDb(() -> request.get(endpoint, HttpStatus.OK, new TypeReference<List<StaticCodeAnalysisCategoryDTO>>() {
        })).hasBeenCalledAtMostTimes(10);
        assertThat(categories).containsExactlyInAnyOrderElementsOf(toDTOs(programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStaticCodeAnalysisCategories_wireShape() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        var rawCategories = objectMapper.<List<Map<String, Object>>>readValue(request.get(endpoint, HttpStatus.OK, String.class), new TypeReference<>() {
        });

        assertThat(rawCategories).isNotEmpty();
        // the exercise back-reference the entity used to drag along is gone; nothing else changed
        assertThat(rawCategories).allSatisfy(category -> {
            assertThat(category).containsKeys("id", "name", "state");
            assertThat(category.keySet()).isSubsetOf("id", "name", "state", "penalty", "maxPenalty");
        });
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @MethodSource("languagesWithDefaultCategories")
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testCreateDefaultCategories(ProgrammingLanguage programmingLanguage) {
        var testExercise = ProgrammingExerciseFactory.generateProgrammingExercise(ZonedDateTime.now(), ZonedDateTime.now().plusDays(1),
                programmingExerciseSCAEnabled.getCourseViaExerciseGroupOrCourseMember(), programmingLanguage);
        testExercise = programmingExerciseRepository.save(testExercise);
        var storedExercise = testExercise;
        var defaults = StaticCodeAnalysisConfigurer.staticCodeAnalysisConfiguration().get(programmingLanguage);
        // JPA IDENTITY persistence inserts each category once; the cap prevents additional reads/merges, not those required inserts.
        assertThatDb(() -> {
            staticCodeAnalysisService.createDefaultCategories(storedExercise);
            return null;
        }).hasBeenCalledAtMostTimes(defaults.size());
        // Verify every persisted setting, not just the number of category rows.
        var categories = staticCodeAnalysisCategoryRepository.findByExerciseId(testExercise.getId());
        assertThat(categories).hasSize(defaults.size());
        for (var defaultCategory : defaults) {
            assertThat(categories).filteredOn(category -> category.getName().equals(defaultCategory.name())).singleElement().satisfies(category -> {
                assertThat(category.getId()).isNotNull();
                assertThat(category.getExercise().getId()).isEqualTo(storedExercise.getId());
                assertThat(category.getPenalty()).isEqualTo(defaultCategory.penalty());
                assertThat(category.getMaxPenalty()).isEqualTo(defaultCategory.maxPenalty());
                assertThat(category.getState()).isEqualTo(defaultCategory.state());
            });
        }
        if (programmingLanguage == ProgrammingLanguage.PYTHON) {
            assertThat(categories).hasSize(60);
        }
        else if (programmingLanguage == ProgrammingLanguage.SWIFT) {
            assertThat(categories).hasSize(6);
            assertThat(categories.stream().filter(c -> c.getState() == CategoryState.FEEDBACK).count()).isEqualTo(1);
        }
        else if (programmingLanguage == ProgrammingLanguage.JAVA) {
            assertThat(categories).hasSize(11);
            assertThat(categories.stream().filter(c -> c.getState() == CategoryState.FEEDBACK).count()).isEqualTo(7);
        }
        else if (programmingLanguage == ProgrammingLanguage.C) {
            assertThat(categories).hasSize(5);
            assertThat(categories.stream().filter(c -> c.getState() == CategoryState.FEEDBACK).count()).isEqualTo(4);
        }
    }

    private static Stream<ProgrammingLanguage> languagesWithDefaultCategories() {
        return StaticCodeAnalysisConfigurer.staticCodeAnalysisConfiguration().keySet().stream();
    }

    @Test
    void testSaveCategories_preservesNullableMaxPenaltyZeroesAndQuotedNames() {
        var categories = List
                .of(new StaticCodeAnalysisDefaultCategory("O'Reilly — 名称", 0.25, null, CategoryState.INACTIVE, List.of()),
                        new StaticCodeAnalysisDefaultCategory("Feedback", 0.5, -1.5, CategoryState.FEEDBACK, List.of()),
                        new StaticCodeAnalysisDefaultCategory("Graded", 0.0, 0.0, CategoryState.GRADED, List.of()))
                .stream().map(category -> category.toStaticCodeAnalysisCategory(programmingExercise)).toList();
        staticCodeAnalysisCategoryRepository.saveAll(categories);
        assertThat(staticCodeAnalysisCategoryRepository.findByExerciseId(programmingExercise.getId())).extracting(StaticCodeAnalysisCategory::getName,
                StaticCodeAnalysisCategory::getState, StaticCodeAnalysisCategory::getPenalty, StaticCodeAnalysisCategory::getMaxPenalty)
                .containsExactlyInAnyOrder(tuple("O'Reilly — 名称", CategoryState.INACTIVE, 0.25, null), tuple("Feedback", CategoryState.FEEDBACK, 0.5, -1.5),
                        tuple("Graded", CategoryState.GRADED, 0.0, 0.0));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testGetStaticCodeAnalysisCategories_asStudent_forbidden() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        request.getList(endpoint, HttpStatus.FORBIDDEN, StaticCodeAnalysisCategoryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-ta1", roles = "USER")
    void testGetStaticCodeAnalysisCategories_notAtLeastTAInCourse_forbidden() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        userUtilService.addTeachingAssistant(TEST_PREFIX + "other-ta1");
        request.getList(endpoint, HttpStatus.FORBIDDEN, StaticCodeAnalysisCategoryDTO.class);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testGetStaticCodeAnalysisCategories_staticCodeAnalysisNotEnabled_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExercise);
        request.getList(endpoint, HttpStatus.BAD_REQUEST, StaticCodeAnalysisCategoryDTO.class);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @EnumSource(value = ProgrammingLanguage.class, names = { "JAVA", "SWIFT", "C" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories(ProgrammingLanguage programmingLanguage) throws Exception {
        var programmingExSCAEnabled = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExerciseAndStaticCodeAnalysisCategories(programmingLanguage, TEST_PREFIX);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, programmingExSCAEnabled);
        programmingExSCAEnabled = programmingExerciseRepository.save(programmingExSCAEnabled);
        programmingExerciseRepository.findWithTemplateAndSolutionParticipationCategoriesById(programmingExSCAEnabled.getId()).orElseThrow();
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExSCAEnabled);
        // Change the first category
        var categoryIterator = programmingExSCAEnabled.getStaticCodeAnalysisCategories().iterator();
        var firstCategory = categoryIterator.next();
        firstCategory.setState(CategoryState.GRADED);
        firstCategory.setPenalty(33D);
        firstCategory.setMaxPenalty(44D);
        // Remove the second category
        var removedCategory = categoryIterator.next();
        categoryIterator.remove();

        var responseCategories = request.patchWithResponseBody(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExSCAEnabled),
                new TypeReference<List<StaticCodeAnalysisCategoryDTO>>() {
                }, HttpStatus.OK);
        var savedCategories = staticCodeAnalysisCategoryRepository.findByExerciseId(programmingExSCAEnabled.getId());

        // The removed category should not be deleted
        programmingExSCAEnabled.getStaticCodeAnalysisCategories().add(removedCategory);
        assertThat(responseCategories).containsExactlyInAnyOrderElementsOf(toDTOs(savedCategories));
        assertThat(responseCategories).containsExactlyInAnyOrderElementsOf(toDTOs(programmingExSCAEnabled.getStaticCodeAnalysisCategories()));
        assertThat(savedCategories).usingRecursiveFieldByFieldElementComparatorIgnoringFields("exercise")
                .containsExactlyInAnyOrderElementsOf(programmingExSCAEnabled.getStaticCodeAnalysisCategories());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testResetCategories_staticCodeAnalysisNotEnabled_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/reset", programmingExercise);
        request.patch(endpoint, "{}", HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-instructor1", roles = "USER")
    void testResetCategories_instructorInWrongCourse_forbidden() throws Exception {
        userUtilService.addInstructor(TEST_PREFIX + "other-instructor1");
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/reset", programmingExerciseSCAEnabled);
        request.patch(endpoint, "{}", HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest(name = "{displayName} [{index}] {argumentsWithNames}")
    @EnumSource(value = ProgrammingLanguage.class, names = { "JAVA", "SWIFT", "C" })
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testResetCategories(ProgrammingLanguage programmingLanguage) throws Exception {
        // Create a programming exercise with real categories
        var course = programmingExerciseUtilService.addEnrolledCourseWithOneProgrammingExercise(true, programmingLanguage, TEST_PREFIX);
        ProgrammingExercise exercise = programmingExerciseRepository.findWithTemplateAndSolutionParticipationCategoriesById(course.getExercises().iterator().next().getId())
                .orElseThrow();
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, exercise);
        exercise = programmingExerciseRepository.save(exercise);
        staticCodeAnalysisService.createDefaultCategories(exercise);
        var originalCategories = staticCodeAnalysisCategoryRepository.findByExerciseId(exercise.getId());

        // Alter the categories
        var alteredCategories = staticCodeAnalysisCategoryRepository.findByExerciseId(exercise.getId()).stream().peek(category -> {
            category.setPenalty(5D);
            category.setMaxPenalty(15D);
            category.setState(CategoryState.GRADED);
        }).toList();
        staticCodeAnalysisCategoryRepository.saveAll(alteredCategories);

        // Perform the request and assert that the original state was restored
        final var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/reset", exercise);
        final var categoriesResponse = request.patchWithResponseBody(endpoint, "{}", new TypeReference<List<StaticCodeAnalysisCategoryDTO>>() {
        }, HttpStatus.OK);
        final Set<StaticCodeAnalysisCategory> categoriesInDB = staticCodeAnalysisCategoryRepository.findByExerciseId(exercise.getId());
        ProgrammingExercise finalExercise = exercise;
        final Set<StaticCodeAnalysisCategory> expectedCategories = StaticCodeAnalysisConfigurer.staticCodeAnalysisConfiguration().get(exercise.getProgrammingLanguage()).stream()
                .map(c -> c.toStaticCodeAnalysisCategory(finalExercise)).collect(Collectors.toSet());

        assertThat(categoriesResponse).containsExactlyInAnyOrderElementsOf(toDTOs(categoriesInDB));
        assertThat(categoriesInDB).usingRecursiveFieldByFieldElementComparatorIgnoringFields("exercise").containsExactlyInAnyOrderElementsOf(originalCategories);
        assertThat(categoriesInDB).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id", "exercise").containsExactlyInAnyOrderElementsOf(expectedCategories);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_asStudent_forbidden() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "other-ta1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_notAtLeastTAInCourse_forbidden() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        userUtilService.addTeachingAssistant(TEST_PREFIX + "other-ta");
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_staticCodeAnalysisNotEnabled_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExercise);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_categoryIdMissing_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories().iterator().next().setId(null);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_penaltyNullOrNegative_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories().iterator().next().setPenalty(null);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.BAD_REQUEST);
        programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories().iterator().next().setPenalty(-1D);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_maxPenaltySmallerThanPenalty_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        var category = programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories().iterator().next();
        category.setMaxPenalty(3D);
        category.setPenalty(5D);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_stateIsNull_badRequest() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories().iterator().next().setState(null);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "instructor1", roles = "USER")
    void testUpdateStaticCodeAnalysisCategories_exerciseIdsDoNotMatch_conflict() throws Exception {
        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories", programmingExerciseSCAEnabled);
        programmingExerciseSCAEnabled.getStaticCodeAnalysisCategories().iterator().next().setProgrammingExercise(programmingExercise);
        request.patch(endpoint, ProgrammingRequests.staticCodeAnalysisCategories(programmingExerciseSCAEnabled), HttpStatus.CONFLICT);
    }

    @Test
    void testDeletionOfStaticCodeAnalysisCategoriesOnExerciseDeletion() {
        programmingExerciseRepository.delete(programmingExerciseSCAEnabled);
        var categories = staticCodeAnalysisCategoryRepository.findByExerciseId(programmingExerciseSCAEnabled.getId());
        assertThat(categories).isEmpty();
    }

    @Test
    void shouldRemoveFeedbackOfInactiveCategories() {
        var result = new Result();
        var feedbackForInactiveCategory = ProgrammingExerciseFactory.createSCAFeedbackWithInactiveCategory(result);
        var feedbacks = new ArrayList<>(List.of(feedbackForInactiveCategory));
        feedbackCreationService.categorizeScaFeedback(result, feedbacks, programmingExerciseSCAEnabled);
        assertThat(feedbacks).isEmpty();
        assertThat(result.getScaFeedbacks()).isEmpty();
    }

    @Test
    void shouldCategorizeFeedback() throws JacksonException {
        var result = new Result();
        var scaFeedback = new ScaFeedback();
        scaFeedback.setTool(StaticCodeAnalysisTool.SPOTBUGS);
        scaFeedback.setToolCategory("BAD_PRACTICE");
        result.addScaFeedback(scaFeedback);
        var feedbacks = new ArrayList<>(List.of(scaFeedback));
        feedbackCreationService.categorizeScaFeedback(result, feedbacks, programmingExerciseSCAEnabled);
        assertThat(feedbacks).hasSize(1);
        assertThat(result.getScaFeedbacks()).containsExactlyInAnyOrderElementsOf(feedbacks);
        ScaFeedback storedFeedback = result.getScaFeedbacks().iterator().next();
        assertThat(storedFeedback.getCategory()).isEqualTo("Bad Practice");
        assertThat(storedFeedback.getPenalty()).isEqualTo(3.0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testImportCategories() throws Exception {
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course, true);
        RepositoryExportTestUtil.createAndWireBaseRepositories(localVCLocalCITestService, sourceExercise);
        sourceExercise = programmingExerciseRepository.save(sourceExercise);
        staticCodeAnalysisService.createDefaultCategories(sourceExercise);

        var categories = staticCodeAnalysisCategoryRepository.findByExerciseId(sourceExercise.getId());
        for (var category : categories) {
            category.setState(CategoryState.GRADED);
            category.setMaxPenalty(10.0);
            category.setPenalty(5.0);
        }

        staticCodeAnalysisCategoryRepository.saveAll(categories);

        programmingExerciseRepository.findWithTemplateAndSolutionParticipationCategoriesById(programmingExerciseSCAEnabled.getId()).orElseThrow();

        var oldTargetCategoryIds = staticCodeAnalysisCategoryRepository.findByExerciseId(programmingExerciseSCAEnabled.getId()).stream().map(StaticCodeAnalysisCategory::getId)
                .toList();

        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/import", programmingExerciseSCAEnabled);
        var newCategories = request.patchWithResponseBodyList(endpoint + "?sourceExerciseId=" + sourceExercise.getId(), null, StaticCodeAnalysisCategoryDTO.class, HttpStatus.OK);

        // the response is mapped from the saved copies, so every returned category carries a freshly generated id
        assertThat(newCategories).hasSameSizeAs(categories).allSatisfy(category -> assertThat(category.id()).isNotNull());
        assertThat(newCategories).usingRecursiveFieldByFieldElementComparatorIgnoringFields("id").containsExactlyInAnyOrderElementsOf(toDTOs(categories));

        // the previous configuration of the target exercise was replaced, not extended
        var savedCategories = staticCodeAnalysisCategoryRepository.findByExerciseId(programmingExerciseSCAEnabled.getId());
        assertThat(toDTOs(savedCategories)).containsExactlyInAnyOrderElementsOf(newCategories);
        assertThat(savedCategories).extracting(StaticCodeAnalysisCategory::getId).doesNotContainAnyElementsOf(oldTargetCategoryIds);
        assertThat(savedCategories).allSatisfy(category -> assertThat(category.getExercise().getId()).isEqualTo(programmingExerciseSCAEnabled.getId()));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testImportCategories_noSCASource() throws Exception {
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);

        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/import", programmingExerciseSCAEnabled);
        request.patch(endpoint + "?sourceExerciseId=" + sourceExercise.getId(), null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testImportCategories_noSCATarget() throws Exception {
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course, true);
        ProgrammingExercise targetExerciseNoSCA = programmingExerciseUtilService.addProgrammingExerciseToCourse(course, false);

        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/import", targetExerciseNoSCA);
        request.patch(endpoint + "?sourceExerciseId=" + sourceExercise.getId(), null, HttpStatus.BAD_REQUEST);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "tutor1", roles = "USER")
    void testImportCategories_asTutor() throws Exception {
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course);

        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/import", programmingExerciseSCAEnabled);
        request.patch(endpoint + "?sourceExerciseId=" + sourceExercise.getId(), null, HttpStatus.FORBIDDEN);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testImportCategories_differentLanguages() throws Exception {
        ProgrammingExercise sourceExercise = programmingExerciseUtilService.addProgrammingExerciseToCourse(course, true, ProgrammingLanguage.SWIFT);

        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/import", programmingExerciseSCAEnabled);
        request.patch(endpoint + "?sourceExerciseId=" + sourceExercise.getId(), null, HttpStatus.CONFLICT);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "editor1", roles = "USER")
    void testImportCategories_asEditor_wrongCourse() throws Exception {
        Course otherCourse = programmingExerciseUtilService.addCourseWithOneProgrammingExercise(true);
        Exercise sourceExercise = otherCourse.getExercises().iterator().next();

        var endpoint = parameterizeEndpoint("/api/programming/programming-exercises/{exerciseId}/static-code-analysis-categories/import", programmingExerciseSCAEnabled);
        request.patch(endpoint + "?sourceExerciseId=" + sourceExercise.getId(), null, HttpStatus.FORBIDDEN);
    }
}
