package de.tum.cit.aet.artemis.plagiarism.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismComparisonSide;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismComparisonDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismMatchDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismMatchRowDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismResultDetailsDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionDTO;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismSubmissionRowDTO;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismComparisonRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismSubmissionRepository;

/**
 * Reads the plagiarism results that the client shows, with a fixed number of queries for any number of comparisons.
 */
@Conditional(PlagiarismEnabled.class)
@Lazy
@Service
public class PlagiarismResultReadService {

    private final PlagiarismResultRepository plagiarismResultRepository;

    private final PlagiarismComparisonRepository plagiarismComparisonRepository;

    private final PlagiarismSubmissionRepository plagiarismSubmissionRepository;

    public PlagiarismResultReadService(PlagiarismResultRepository plagiarismResultRepository, PlagiarismComparisonRepository plagiarismComparisonRepository,
            PlagiarismSubmissionRepository plagiarismSubmissionRepository) {
        this.plagiarismResultRepository = plagiarismResultRepository;
        this.plagiarismComparisonRepository = plagiarismComparisonRepository;
        this.plagiarismSubmissionRepository = plagiarismSubmissionRepository;
    }

    /**
     * Finds the latest plagiarism result of an exercise with its comparisons. The elements of the submissions are left out.
     *
     * @param exerciseId the exercise
     * @return the result and its statistics, or empty if there is no result yet
     */
    public Optional<PlagiarismResultDTO> findLatestResult(long exerciseId) {
        return plagiarismResultRepository.findLatestRowByExerciseId(exerciseId).map(result -> {
            Map<Long, Set<PlagiarismMatchDTO>> matches = plagiarismComparisonRepository.findMatchesByResultId(result.id()).stream().collect(Collectors.groupingBy(
                    PlagiarismMatchRowDTO::comparisonId, Collectors.mapping(match -> new PlagiarismMatchDTO(match.startA(), match.startB(), match.length()), Collectors.toSet())));
            var submissions = plagiarismSubmissionRepository.findRowsByResultId(result.id());
            var firstSubmissions = submissionsOf(submissions, PlagiarismComparisonSide.FIRST);
            var secondSubmissions = submissionsOf(submissions, PlagiarismComparisonSide.SECOND);
            var comparisons = plagiarismComparisonRepository.findRowsByResultId(result.id()).stream()
                    .map(comparison -> new PlagiarismComparisonDTO(comparison.id(), firstSubmissions.get(comparison.id()), secondSubmissions.get(comparison.id()),
                            matches.getOrDefault(comparison.id(), Set.of()), comparison.similarity(), comparison.status()))
                    .toList();
            var details = new PlagiarismResultDetailsDTO(result.id(), comparisons, result.duration(), plagiarismResultRepository.findSimilarityDistribution(result.id()),
                    result.createdDate());
            return PlagiarismResultDTO.of(details, result.createdBy());
        });
    }

    private static Map<Long, PlagiarismSubmissionDTO> submissionsOf(List<PlagiarismSubmissionRowDTO> submissions, PlagiarismComparisonSide side) {
        return submissions.stream().filter(submission -> submission.side() == side)
                .collect(Collectors.toMap(PlagiarismSubmissionRowDTO::comparisonId, submission -> submission.toResponse(submission.studentLogin(), null)));
    }
}
