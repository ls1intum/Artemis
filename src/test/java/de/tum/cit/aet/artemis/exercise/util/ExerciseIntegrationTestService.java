package de.tum.cit.aet.artemis.exercise.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.MultiValueMap;

import de.tum.cit.aet.artemis.core.dto.SortingOrder;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.core.util.PageableSearchUtilService;
import de.tum.cit.aet.artemis.core.util.RequestUtilService;
import de.tum.cit.aet.artemis.modeling.dto.ModelingExerciseListItemDTO;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseListItemDTO;
import de.tum.cit.aet.artemis.quiz.dto.exercise.QuizExerciseForSearchDTO;

/**
 * Service responsible for util methods / shared code that is helpful or common for testing all exercise types
 */
@Lazy
@Service
@Profile(SPRING_PROFILE_TEST)
public class ExerciseIntegrationTestService {

    @Autowired
    protected PageableSearchUtilService pageableSearchUtilService;

    @Autowired
    protected RequestUtilService request;

    public void testCourseAndExamFilters(String apiPath, String searchTerm) throws Exception {
        var search = pageableSearchUtilService.configureSearch(searchTerm);

        // no filter explicitly set -> should default to all filters active and show both exercises
        final var resultWithoutFiltersSet = search(apiPath, pageableSearchUtilService.searchMapping(search));
        assertThat(resultWithoutFiltersSet).hasSize(2);

        // both filter explicitly set -> should show both exercises
        final MultiValueMap<String, String> courseAndExamFilterParams = pageableSearchUtilService.searchMapping(search);
        courseAndExamFilterParams.add("isCourseFilter", "true");
        courseAndExamFilterParams.add("isExamFilter", "true");
        final var resultWithCourseAndExamFiltersActive = search(apiPath, courseAndExamFilterParams);
        assertThat(resultWithCourseAndExamFiltersActive).hasSize(2);

        // both filter explicitly deactivated -> should show no exercises
        final MultiValueMap<String, String> allFiltersInactiveParams = pageableSearchUtilService.searchMapping(search);
        allFiltersInactiveParams.add("isCourseFilter", "false");
        allFiltersInactiveParams.add("isExamFilter", "false");
        final var resultWithNoFiltersActive = search(apiPath, allFiltersInactiveParams);
        assertThat(resultWithNoFiltersActive).isEmpty();

        // only course filter set -> should show only the exercise course
        final MultiValueMap<String, String> courseFilterParams = pageableSearchUtilService.searchMapping(search);
        courseFilterParams.add("isCourseFilter", "true");
        courseFilterParams.add("isExamFilter", "false");
        final var resultWithOnlyCoursesFilterActive = search(apiPath, courseFilterParams);
        assertThat(resultWithOnlyCoursesFilterActive).hasSize(1);
        String courseFilterExerciseTitle = resultWithOnlyCoursesFilterActive.getFirst().title();
        assertThat(courseFilterExerciseTitle).isEqualTo(searchTerm);

        // only exam filter set -> should show only the exercise course
        final MultiValueMap<String, String> examFilterParams = pageableSearchUtilService.searchMapping(search);
        examFilterParams.add("isCourseFilter", "false");
        examFilterParams.add("isExamFilter", "true");
        final var resultWithOnlyExamFilterActive = search(apiPath, examFilterParams);
        assertThat(resultWithOnlyExamFilterActive).hasSize(1);
        String examFilterExerciseTitle = resultWithOnlyExamFilterActive.getFirst().title();
        assertThat(examFilterExerciseTitle).isEqualTo(searchTerm + "-Morpork");

        var columnNameMap = PageUtil.ColumnMapping.EXERCISE.getColumnNameMap();

        for (var sort : columnNameMap.keySet()) {
            if (sort.equals("PROGRAMMING_LANGUAGE") && !apiPath.contains("programming")) {
                continue;
            }
            for (var order : List.of(SortingOrder.ASCENDING, SortingOrder.DESCENDING)) {
                search = pageableSearchUtilService.configureSearch(searchTerm);
                search.setSortedColumn(sort);
                search.setSortingOrder(order);
                var params = pageableSearchUtilService.searchMapping(search);

                if (sort.equals("EXAM_TITLE")) {
                    params.add("isCourseFilter", "false");
                }
                else if (sort.equals("COURSE_TITLE")) {
                    params.add("isExamFilter", "false");
                }

                var result = search(apiPath, params);

                var exerciseComparator = getExpectedComparator(sort);
                if (order == SortingOrder.DESCENDING) {
                    exerciseComparator = exerciseComparator.reversed();
                }
                assertThat(result).as("Sorting by " + sort + " " + order).isSortedAccordingTo(exerciseComparator);
            }
        }
    }

    private List<FoundExercise> search(String apiPath, MultiValueMap<String, String> params) throws Exception {
        return switch (apiPath) {
            case "/api/modeling/modeling-exercises" ->
                request.getSearchResult(apiPath, HttpStatus.OK, ModelingExerciseListItemDTO.class, params).getResultsOnPage().stream().map(FoundExercise::of).toList();
            case "/api/programming/programming-exercises" ->
                request.getSearchResult(apiPath, HttpStatus.OK, ProgrammingExerciseListItemDTO.class, params).getResultsOnPage().stream().map(FoundExercise::of).toList();
            case "/api/quiz/quiz-exercises" ->
                request.getSearchResult(apiPath, HttpStatus.OK, QuizExerciseForSearchDTO.class, params).getResultsOnPage().stream().map(FoundExercise::of).toList();
            default -> throw new IllegalStateException("Unexpected value: " + apiPath);
        };
    }

    private Comparator<FoundExercise> getExpectedComparator(String sort) {
        return switch (sort) {
            case "ID" -> Comparator.comparing(FoundExercise::id);
            case "TITLE" -> Comparator.comparing(FoundExercise::title);
            case "COURSE_TITLE" -> Comparator.comparing(FoundExercise::courseTitle);
            case "EXAM_TITLE" -> Comparator.comparing(FoundExercise::examTitle);
            case "PROGRAMMING_LANGUAGE" -> Comparator.comparing(FoundExercise::programmingLanguage);
            default -> throw new IllegalStateException("Unexpected value: " + sort);
        };
    }

    /** The values of a found exercise that the search can sort by. */
    private record FoundExercise(Long id, String title, @Nullable String courseTitle, @Nullable String examTitle, @Nullable ProgrammingLanguage programmingLanguage) {

        private static FoundExercise of(ModelingExerciseListItemDTO exercise) {
            return new FoundExercise(exercise.id(), exercise.title(), exercise.course().title(), exercise.examTitle(), null);
        }

        private static FoundExercise of(ProgrammingExerciseListItemDTO exercise) {
            String courseTitle = exercise.course() == null ? null : exercise.course().title();
            String examTitle = exercise.exerciseGroup() == null ? null : exercise.exerciseGroup().exam().title();
            return new FoundExercise(exercise.id(), exercise.title(), courseTitle, examTitle, exercise.programmingLanguage());
        }

        private static FoundExercise of(QuizExerciseForSearchDTO exercise) {
            String courseTitle = exercise.course() == null ? null : exercise.course().title();
            String examTitle = exercise.exerciseGroup() == null ? null : exercise.exerciseGroup().exam().title();
            return new FoundExercise(exercise.id(), exercise.title(), courseTitle, examTitle, null);
        }
    }
}
