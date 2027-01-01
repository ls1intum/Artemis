package de.tum.cit.aet.artemis.plagiarism.api;

import java.util.Collection;
import java.util.Optional;
import java.util.Set;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;
import de.tum.cit.aet.artemis.plagiarism.service.PlagiarismResultReadService;

@Conditional(PlagiarismEnabled.class)
@Controller
@Lazy
public class PlagiarismResultApi extends AbstractPlagiarismApi {

    private final PlagiarismResultRepository plagiarismResultRepository;

    private final PlagiarismComparisonRepository plagiarismComparisonRepository;

    private final PlagiarismResultReadService plagiarismResultReadService;

    public PlagiarismResultApi(PlagiarismResultRepository plagiarismResultRepository, PlagiarismComparisonRepository plagiarismComparisonRepository,
            PlagiarismResultReadService plagiarismResultReadService) {
        this.plagiarismResultRepository = plagiarismResultRepository;
        this.plagiarismComparisonRepository = plagiarismComparisonRepository;
        this.plagiarismResultReadService = plagiarismResultReadService;
    }

    public void deletePlagiarismResultsByExerciseId(Long exerciseId) {
        plagiarismResultRepository.deletePlagiarismResultsByExerciseId(exerciseId);
    }

    public long countComparisonsByExerciseIds(Collection<Long> exerciseIds) {
        return exerciseIds.isEmpty() ? 0 : plagiarismComparisonRepository.countByExerciseIds(exerciseIds);
    }

    public Optional<PlagiarismResultDTO> findLatestResult(long exerciseId) {
        return plagiarismResultReadService.findLatestResult(exerciseId);
    }

    /**
     * @param exerciseIds the exercises being reset
     * @return the subset with stored results that need cleanup
     */
    public Set<Long> findExerciseIdsWithResults(Collection<Long> exerciseIds) {
        return plagiarismResultRepository.findExerciseIdsWithResults(exerciseIds);
    }
}
