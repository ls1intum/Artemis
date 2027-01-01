package de.tum.cit.aet.artemis.text.service;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.dto.SearchResultPageDTO;
import de.tum.cit.aet.artemis.core.dto.pageablesearch.SearchTermPageableSearchDTO;
import de.tum.cit.aet.artemis.core.service.messaging.InstanceMessageSendService;
import de.tum.cit.aet.artemis.core.util.PageUtil;
import de.tum.cit.aet.artemis.exercise.dto.CourseExerciseListRowDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseDataDTO;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseIdDTO;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDataRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseSpecificationService;
import de.tum.cit.aet.artemis.text.config.TextEnabled;
import de.tum.cit.aet.artemis.text.domain.TextExercise;
import de.tum.cit.aet.artemis.text.dto.TextExerciseGradingRowDTO;
import de.tum.cit.aet.artemis.text.dto.TextExerciseListItemDTO;
import de.tum.cit.aet.artemis.text.repository.TextExerciseRepository;

@Conditional(TextEnabled.class)
@Lazy
@Service
public class TextExerciseService {

    private final ExerciseDataRepository exerciseDataRepository;

    private final TextExerciseRepository textExerciseRepository;

    private final ExerciseSpecificationService exerciseSpecificationService;

    private final InstanceMessageSendService instanceMessageSendService;

    public TextExerciseService(TextExerciseRepository textExerciseRepository, ExerciseSpecificationService exerciseSpecificationService,
            InstanceMessageSendService instanceMessageSendService, ExerciseDataRepository exerciseDataRepository) {
        this.exerciseDataRepository = exerciseDataRepository;
        this.textExerciseRepository = textExerciseRepository;
        this.exerciseSpecificationService = exerciseSpecificationService;
        this.instanceMessageSendService = instanceMessageSendService;
    }

    /**
     * Search for all text exercises fitting a {@link SearchTermPageableSearchDTO search query}. The result is paged,
     * meaning that there is only a predefined portion of the result returned to the user, so that the server doesn't
     * have to send hundreds/thousands of exercises if there are that many in Artemis.
     *
     * @param search         The search query defining the search term and the size of the returned page
     * @param isCourseFilter Whether to search in the courses for exercises
     * @param isExamFilter   Whether to search in the groups for exercises
     * @param user           The user for whom to fetch all available exercises
     * @return A wrapper object containing a list of all found exercises and the total number of pages
     */
    public SearchResultPageDTO<ExerciseDataDTO> getAllOnPageWithSize(final SearchTermPageableSearchDTO<String> search, final boolean isCourseFilter, final boolean isExamFilter,
            final User user) {
        if (!isCourseFilter && !isExamFilter) {
            return new SearchResultPageDTO<>(List.of(), 0);
        }
        final var pageable = PageUtil.createDefaultPageRequest(search, PageUtil.ColumnMapping.EXERCISE);
        final var searchTerm = search.getSearchTerm();
        Specification<TextExercise> specification = exerciseSpecificationService.getExerciseSearchSpecification(searchTerm, isCourseFilter, isExamFilter, user.getId());
        return exerciseDataRepository.findSearchResults(textExerciseRepository.findBy(specification, query -> query.as(ExerciseIdDTO.class).page(pageable)));
    }

    /**
     * Read the ordered rubrics separately to avoid multiplying instructions by categories.
     *
     * @param courseId the course to list
     * @return the course's text exercises with categories and grading criteria
     */
    public List<TextExerciseListItemDTO> getCourseExerciseList(long courseId) {
        var rows = textExerciseRepository.findCourseListRows(courseId);
        if (rows.isEmpty()) {
            return List.of();
        }
        var criteria = TextExerciseGradingRowDTO.byExercise(textExerciseRepository.findCourseGradingRows(courseId));
        return CourseExerciseListRowDTO.mapWithCategories(rows,
                (row, categories) -> TextExerciseListItemDTO.forCourse(row, categories, criteria.getOrDefault(row.id(), List.of())));
    }

    public void cancelScheduledOperations(long exerciseId) {
        instanceMessageSendService.sendTextExerciseScheduleCancel(exerciseId);
    }
}
