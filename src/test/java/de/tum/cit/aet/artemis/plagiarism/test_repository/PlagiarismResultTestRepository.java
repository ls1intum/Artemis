package de.tum.cit.aet.artemis.plagiarism.test_repository;

import static org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.stereotype.Repository;

import de.tum.cit.aet.artemis.plagiarism.config.PlagiarismEnabled;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismResult;
import de.tum.cit.aet.artemis.plagiarism.repository.PlagiarismResultRepository;

@Conditional(PlagiarismEnabled.class)
@Lazy
@Repository
@Primary
public interface PlagiarismResultTestRepository extends PlagiarismResultRepository {

    @EntityGraph(type = LOAD, attributePaths = { "comparisons", "comparisons.submissions" })
    PlagiarismResult findPlagiarismResultById(long plagiarismResultId);

    @Nullable
    default PlagiarismResult findFirstWithComparisonsByExerciseIdOrderByLastModifiedDateDescOrNull(long exerciseId) {
        var plagiarismResultIdOrEmpty = findFirstByExerciseIdOrderByLastModifiedDateDesc(exerciseId);
        if (plagiarismResultIdOrEmpty.isEmpty()) {
            return null;
        }
        var id = plagiarismResultIdOrEmpty.get().getId();
        return findPlagiarismResultById(id);
    }
}
