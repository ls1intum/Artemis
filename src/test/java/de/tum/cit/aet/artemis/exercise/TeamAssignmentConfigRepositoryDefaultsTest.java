package de.tum.cit.aet.artemis.exercise;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.TeamAssignmentConfig;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.text.domain.TextExercise;

/**
 * Pins the default methods of the team assignment configuration repository that need a failing or racing database to
 * reach: the repair after a concurrent insert, the lost row and the batching of the bulk read. The abstract queries are
 * stubbed, the default methods run for real. The behavior against a real database is covered by
 * {@link ExerciseConfigurationLoadProfileTest}.
 */
class TeamAssignmentConfigRepositoryDefaultsTest {

    private static final long EXERCISE_ID = 17L;

    private TeamAssignmentConfigRepository repository;

    @BeforeEach
    void setup() {
        repository = mock(TeamAssignmentConfigRepository.class, CALLS_REAL_METHODS);
    }

    private static TextExercise teamExerciseWithId(long id) {
        TextExercise result = new TextExercise();
        result.setId(id);
        result.setMode(ExerciseMode.TEAM);
        return result;
    }

    private static TeamAssignmentConfig configOf(long exerciseId, int minTeamSize, int maxTeamSize) {
        TeamAssignmentConfig config = new TeamAssignmentConfig();
        config.setMinTeamSize(minTeamSize);
        config.setMaxTeamSize(maxTeamSize);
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
    void applyingRequestedSizesPassesBothValuesToTheUpdate() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);
        doReturn(1).when(repository).updateSizes(anyLong(), anyInt(), anyInt());

        repository.applyTo(EXERCISE_ID, new TeamAssignmentConfigDTO(null, 2, 5));

        verify(repository).updateSizes(EXERCISE_ID, 2, 5);
    }

    @Test
    void applyingNoSizesKeepsTheStoredOnesWithoutUpdatingThem() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);

        repository.applyTo(EXERCISE_ID, null);

        verify(repository, never()).insertDefaultsFor(anyLong());
        verify(repository, never()).updateSizes(anyLong(), anyInt(), anyInt());
    }

    @Test
    void applyingSizesToARowThatVanishedIsRejected() {
        doReturn(true).when(repository).existsByExerciseId(EXERCISE_ID);
        // the row was deleted between the check and the update, so no row is updated
        doReturn(0).when(repository).updateSizes(anyLong(), anyInt(), anyInt());

        assertThatThrownBy(() -> repository.applyTo(EXERCISE_ID, new TeamAssignmentConfigDTO(null, 2, 3))).isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining(String.valueOf(EXERCISE_ID));
    }

    @Test
    void loadingSeveralExercisesReadsOneBatchPerThousandAndMatchesByKey() {
        int count = 2 * TeamAssignmentConfigRepository.LOAD_BATCH_SIZE + 500;
        List<Exercise> exercises = new ArrayList<>();
        for (long id = 1; id <= count; id++) {
            exercises.add(teamExerciseWithId(id));
        }
        // an individual exercise does not take part in the read
        TextExercise individualExercise = new TextExercise();
        individualExercise.setId(count + 1L);
        exercises.add(individualExercise);
        // the stub returns the same two rows for every batch; only the exercise a row belongs to gets it
        doReturn(List.of(configOf(3L, 2, 3), configOf(2001L, 4, 5))).when(repository).findAllByExerciseIdIn(anyCollection());

        Map<Long, TeamAssignmentConfigDTO> configurations = repository.loadAllFor(exercises);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Collection<Long>> batches = ArgumentCaptor.forClass(Collection.class);
        verify(repository, times(3)).findAllByExerciseIdIn(batches.capture());
        assertThat(batches.getAllValues()).extracting(Collection::size).containsExactlyInAnyOrder(1000, 1000, 500);
        assertThat(batches.getAllValues().stream().flatMap(Collection::stream)).hasSize(count).doesNotHaveDuplicates().doesNotContain(individualExercise.getId());
        assertThat(configurations).as("an exercise without a row has no entry").containsOnlyKeys(3L, 2001L);
        assertThat(configurations.get(3L).minTeamSize()).isEqualTo(2);
        assertThat(configurations.get(2001L).maxTeamSize()).isEqualTo(5);
    }

    @Test
    void loadingNoExercisesReadsNothing() {
        assertThat(repository.loadAllFor(List.of())).isEmpty();

        verify(repository, never()).findAllByExerciseIdIn(anyCollection());
    }
}
