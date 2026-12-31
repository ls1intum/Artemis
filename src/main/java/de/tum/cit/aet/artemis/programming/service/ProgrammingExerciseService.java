package de.tum.cit.aet.artemis.programming.service;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.assessment.repository.ResultRepository;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.exercise.domain.InitializationState;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseCategoryDTO;
import de.tum.cit.aet.artemis.exercise.service.ExerciseSpecificationService;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExercise;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingLanguage;
import de.tum.cit.aet.artemis.programming.domain.ProjectType;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingExerciseListItemDTO;
import de.tum.cit.aet.artemis.programming.dto.ProgrammingSubmissionWithResultsDTO;
import de.tum.cit.aet.artemis.programming.dto.TemplateSolutionParticipationDTO;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository.CourseListExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository.LatestSubmission;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository.SearchedExercise;
import de.tum.cit.aet.artemis.programming.repository.ProgrammingExerciseRepository.SearchedExerciseId;

@Profile(PROFILE_CORE)
@Lazy
@Service
public class ProgrammingExerciseService {

    private final ExerciseSpecificationService exerciseSpecificationService;

    private final ProgrammingExerciseRepository programmingExerciseRepository;

    private final ResultRepository resultRepository;

    public ProgrammingExerciseService(ProgrammingExerciseRepository programmingExerciseRepository, ResultRepository resultRepository,
            ExerciseSpecificationService exerciseSpecificationService) {
        this.programmingExerciseRepository = programmingExerciseRepository;
        this.resultRepository = resultRepository;
        this.exerciseSpecificationService = exerciseSpecificationService;
    }

    public static Path getProgrammingLanguageProjectTypePath(ProgrammingLanguage programmingLanguage, ProjectType projectType) {
        return getProgrammingLanguageTemplatePath(programmingLanguage).resolve(projectType.name().toLowerCase(Locale.ROOT));
    }

    public static Path getProgrammingLanguageTemplatePath(ProgrammingLanguage programmingLanguage) {
        return Path.of("templates", programmingLanguage.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Checks if the exercise has at least one result (from any participation type).
     * Note: This includes results from template, solution, and student participations.
     * We can't use the resultService here due to a circular dependency issue.
     *
     * @param programmingExercise the exercise to check
     * @return true if there is at least one result for this exercise
     */
    public boolean hasAtLeastOneResult(ProgrammingExercise programmingExercise) {
        return resultRepository.existsByExerciseId(programmingExercise.getId());
    }

    /**
     * Search for all programming exercises fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged,
     * meaning that there is only a predefined portion of the result returned to the user, so that the server doesn't
     * have to send hundreds/thousands of exercises if there are that many in Artemis.
     *
     * @param search         The search query defining the search term and the size of the returned page
     * @param isCourseFilter Whether to search in the courses for exercises
     * @param isExamFilter   Whether to search in the groups for exercises
     * @param user           The user for whom to fetch all available exercises
     * @return A wrapper object containing a list of all found exercises and the total number of pages
     */
    public SearchResultPageDTO<ProgrammingExerciseListItemDTO> getAllOnPageWithSize(final SearchTermPageableSearchDTO<String> search, final boolean isCourseFilter,
            final boolean isExamFilter, final User user) {
        if (!isCourseFilter && !isExamFilter) {
            return new SearchResultPageDTO<>(List.of(), 0);
        }
        String searchTerm = search.getSearchTerm();
        PageRequest pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.EXERCISE);
        Specification<ProgrammingExercise> specification = exerciseSpecificationService.getExerciseSearchSpecification(searchTerm, isCourseFilter, isExamFilter, user.getId());
        return getAllOnPageForSpecification(pageable, specification);
    }

    /**
     * Search for all programming exercises with SCA enabled and with a specific programming language.
     *
     * @param search              The search query defining the search term and the size of the returned page
     * @param isCourseFilter      Whether to search in the courses for exercises
     * @param isExamFilter        Whether to search in the groups for exercises
     * @param user                The user for whom to fetch all available exercises
     * @param programmingLanguage The result will only include exercises in this language
     * @return A wrapper object containing a list of all found exercises and the total number of pages
     */
    public SearchResultPageDTO<ProgrammingExerciseListItemDTO> getAllWithSCAOnPageWithSize(SearchTermPageableSearchDTO<String> search, boolean isCourseFilter, boolean isExamFilter,
            ProgrammingLanguage programmingLanguage, User user) {
        if (!isCourseFilter && !isExamFilter) {
            return new SearchResultPageDTO<>(List.of(), 0);
        }
        String searchTerm = search.getSearchTerm();
        PageRequest pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.EXERCISE);
        Specification<ProgrammingExercise> specification = exerciseSpecificationService.getExerciseSearchSpecification(searchTerm, isCourseFilter, isExamFilter, user.getId());
        specification = specification.and(exerciseSpecificationService.createSCAFilter(programmingLanguage));
        return getAllOnPageForSpecification(pageable, specification);
    }

    private SearchResultPageDTO<ProgrammingExerciseListItemDTO> getAllOnPageForSpecification(PageRequest pageable, Specification<ProgrammingExercise> specification) {
        Page<Long> idPage = programmingExerciseRepository.findBy(specification, query -> query.as(SearchedExerciseId.class).page(pageable)).map(SearchedExerciseId::id);
        return new SearchResultPageDTO<>(loadSearchedExercises(idPage.getContent()), idPage.getTotalPages());
    }

    /**
     * Load the exercises of one page. A second query is needed, because the query of the search can only be typed to flat fields.
     *
     * @param exerciseIds the exercises on the page, in the order of the search
     * @return the list entries in the same order
     */
    private List<ProgrammingExerciseListItemDTO> loadSearchedExercises(List<Long> exerciseIds) {
        if (exerciseIds.isEmpty()) {
            return List.of();
        }
        var exercises = programmingExerciseRepository.findSearchedExercises(exerciseIds).stream().collect(Collectors.toMap(row -> row.exercise().id(), Function.identity()));
        return exerciseIds.stream().map(exercises::get).filter(Objects::nonNull).map(SearchedExercise::toListItem).toList();
    }

    /**
     * Fetch one row per latest submission separately so the exercise categories cannot multiply the result rows.
     *
     * @param courseId the course to list
     * @return the programming exercises with their latest template and solution results
     */
    public List<ProgrammingExerciseListItemDTO> getCourseExerciseList(long courseId) {
        var exercises = programmingExerciseRepository.findCourseListExercises(courseId);
        if (exercises.isEmpty()) {
            return List.of();
        }
        Map<Long, Set<String>> categories = programmingExerciseRepository.findCategoriesByCourseId(courseId).stream()
                .collect(Collectors.groupingBy(ExerciseCategoryDTO::exerciseId, Collectors.mapping(ExerciseCategoryDTO::category, Collectors.toSet())));
        var ids = exercises.stream().map(CourseListExercise::participations).flatMap(row -> Stream.of(row.templateId(), row.solutionId())).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        var latest = ids.isEmpty() ? List.<LatestSubmission>of() : programmingExerciseRepository.findLatestSubmissions(ids);
        var submissions = latest.stream().collect(Collectors.toMap(LatestSubmission::participationId, LatestSubmission::toDto));
        return exercises.stream().map(exercise -> courseListItem(exercise, categories.getOrDefault(exercise.exercise().id(), Set.of()), submissions)).toList();
    }

    /**
     * The course list omits the already known course and includes only the latest submission per participation.
     *
     * @param exercise   an exercise in the course
     * @param categories the categories of the exercise
     * @param latest     the latest submission per participation
     * @return the list entry for the exercise
     */
    private static ProgrammingExerciseListItemDTO courseListItem(CourseListExercise exercise, Set<String> categories, Map<Long, ProgrammingSubmissionWithResultsDTO> latest) {
        var row = exercise.participations();
        var template = participation(row.templateId(), TemplateSolutionParticipationDTO.TYPE_TEMPLATE, row.templateUri(), row.templatePlan(), row.templateState(), latest);
        var solution = participation(row.solutionId(), TemplateSolutionParticipationDTO.TYPE_SOLUTION, row.solutionUri(), row.solutionPlan(), row.solutionState(), latest);
        var variantGroup = exercise.variantGroup().id() == null ? null : exercise.variantGroup();
        return exercise.exercise().toListItem(categories, null, null, template, solution, variantGroup);
    }

    private static TemplateSolutionParticipationDTO participation(Long id, String type, String uri, String plan, InitializationState state,
            Map<Long, ProgrammingSubmissionWithResultsDTO> latest) {
        if (id == null) {
            return null;
        }
        var submission = latest.get(id);
        return new TemplateSolutionParticipationDTO(id, type, uri, plan, state, submission == null ? null : List.of(submission));
    }

}
