package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

/**
 * Pins the default methods of the plagiarism detection configuration repository that need a failing or racing database to
 * reach: the repair after a concurrent insert, the lost row and the batching of the bulk read. The abstract queries are
 * stubbed, the default methods run for real. The behavior against a real database is covered by
 * {@link ExercisePlagiarismDetectionConfigLoadProfileTest}.
 */
class PlagiarismDetectionConfigRepositoryDefaultsTest {

    private static final long EXERCISE_ID = 17L;

    private PlagiarismDetectionConfigRepository repository;

    @BeforeEach
    void setup() {
        repository = mock(PlagiarismDetectionConfigRepository.class, CALLS_REAL_METHODS);
    }

    private static PlagiarismDetectionConfig configOf(long exerciseId, int similarityThreshold) {
        PlagiarismDetectionConfig config = new PlagiarismDetectionConfig();
        config.setSimilarityThreshold(similarityThreshold);
        // the key is read from the database column, so it is set directly
        ReflectionTestUtils.setField(config, "exerciseId", exerciseId);
        return config;
    }

    @Test
    void ensuringARowThatExistsInsertsNothing() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);

        repository.ensureExistsFor(EXERCISE_ID);

        verify(repository, never()).insertDefaultsFor(anyLong());
    }

    @Test
    void ensuringAMissingRowInsertsTheDefaultsOnce() {
        doReturn(false).when(repository).existsByExerciseId(EXERCISE_ID);

        repository.ensureExistsFor(EXERCISE_ID);

        verify(repository, times(1)).insertDefaultsFor(EXERCISE_ID);
    }

    @Test
    void aConcurrentSaveThatInsertedTheRowFirstIsNotAnError() {
        // the first read finds no row, the other save inserts it before this insert, so the unique key rejects ours
        doReturn(false, true).when(repository).existsByExerciseId(EXERCISE_ID);
        doThrow(new DataIntegrityViolationException("duplicate key")).when(repository).insertDefaultsFor(EXERCISE_ID);

        repository.ensureExistsFor(EXERCISE_ID);

        verify(repository, times(1)).insertDefaultsFor(EXERCISE_ID);
        verify(repository, times(2)).existsByExerciseId(EXERCISE_ID);
    }

    @Test
    void anIntegrityViolationThatLeavesNoRowBehindIsRethrown() {
        doReturn(false).when(repository).existsByExerciseId(EXERCISE_ID);
        DataIntegrityViolationException violation = new DataIntegrityViolationException("foreign key violation");
        doThrow(violation).when(repository).insertDefaultsFor(EXERCISE_ID);

        assertThatThrownBy(() -> repository.ensureExistsFor(EXERCISE_ID)).isSameAs(violation);
    }

    @Test
    void applyingRequestedSettingsPassesEveryValueToTheUpdate() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);
        doReturn(1).when(repository).updateSettings(anyLong(), anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyInt(), anyInt());

        repository.applyTo(EXERCISE_ID, new PlagiarismDetectionConfigDTO(null, true, false, 11, 61, 22, 33));

        verify(repository).updateSettings(EXERCISE_ID, true, false, 11, 61, 22, 33);
    }

    @Test
    void applyingNoSettingsKeepsTheStoredOnesWithoutUpdatingThem() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);

        repository.applyTo(EXERCISE_ID, null);

        verify(repository, never()).insertDefaultsFor(anyLong());
        verify(repository, never()).updateSettings(anyLong(), anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void applyingSettingsToARowThatVanishedIsRejected() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);
        // the row was deleted between the check and the update, so no row is updated
        doReturn(0).when(repository).updateSettings(anyLong(), anyBoolean(), anyBoolean(), anyInt(), anyInt(), anyInt(), anyInt());
        PlagiarismDetectionConfigDTO defaults = PlagiarismDetectionConfigDTO.of(PlagiarismDetectionConfig.createDefault());

        assertThatThrownBy(() -> repository.applyTo(EXERCISE_ID, defaults)).isInstanceOf(EntityNotFoundException.class).hasMessageContaining(String.valueOf(EXERCISE_ID));
    }

    @Test
    void loadingSeveralExercisesReadsOneBatchPerThousandAndMatchesByKey() {
        int count = 2 * PlagiarismDetectionConfigRepository.LOAD_BATCH_SIZE + 500;
        List<Long> exerciseIds = LongStream.rangeClosed(1, count).boxed().toList();
        // the stub returns the same two rows for every batch; only the exercise a row belongs to gets it
        doReturn(List.of(configOf(3L, 33), configOf(2001L, 44))).when(repository).findAllByExerciseIdIn(anyCollection());

        Map<Long, PlagiarismDetectionConfigDTO> configurations = repository.loadAllFor(exerciseIds);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> batches = ArgumentCaptor.forClass(Collection.class);
        verify(repository, times(3)).findAllByExerciseIdIn(batches.capture());
        assertThat(batches.getAllValues()).extracting(Collection::size).containsExactlyInAnyOrder(1000, 1000, 500);
        assertThat(batches.getAllValues().stream().flatMap(Collection::stream)).hasSize(count).doesNotHaveDuplicates();
        assertThat(configurations).as("an exercise without a row has no entry").containsOnlyKeys(3L, 2001L);
        assertThat(configurations.get(3L).similarityThreshold()).isEqualTo(33);
        assertThat(configurations.get(2001L).similarityThreshold()).isEqualTo(44);
    }

    @Test
    void loadingNoExercisesReadsNothing() {
        assertThat(repository.loadAllFor(List.of())).isEmpty();

        verify(repository, never()).findAllByExerciseIdIn(anyCollection());
    }
}
