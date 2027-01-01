package de.tum.cit.aet.artemis.exercise.repository;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseMode;
import de.tum.cit.aet.artemis.exercise.domain.TeamAssignmentConfig;
import de.tum.cit.aet.artemis.exercise.dto.ExerciseTeamAssignmentConfigDTO;
import de.tum.cit.aet.artemis.exercise.dto.TeamAssignmentConfigDTO;

/**
 * Spring Data JPA repository for the {@link TeamAssignmentConfig} entity. The configuration holds the key to its exercise
 * and the exercise carries nothing of it, so loading an exercise never reads the configuration. A flow that needs it reads
 * it here with {@link #loadFor(Exercise)} or {@link #loadAllFor(Collection)} and passes it on next to the exercise. Every
 * exercise owns exactly one row, created together with the exercise by {@link #insertDefaultsFor(long)}; a flow that changes
 * the settings updates that row in place with {@link #applyTo(long, TeamAssignmentConfigDTO)}.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface TeamAssignmentConfigRepository extends ArtemisJpaRepository<TeamAssignmentConfig, Long> {

    /** The number of exercises whose configurations are read by one query when loading them in bulk. */
    int LOAD_BATCH_SIZE = 1000;

    /**
     * Finds the team assignment configuration of the given exercise, if one exists.
     *
     * @param exerciseId the id of the exercise
     * @return the configuration, or empty if the exercise was stored without going through a creation path that gives it its row
     */
    @Query("""
            SELECT configuration
            FROM TeamAssignmentConfig configuration
            WHERE configuration.exercise.id = :exerciseId
            """)
    Optional<TeamAssignmentConfig> findByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Reads the configurations of several exercises in one query.
     *
     * @param exerciseIds the ids of the exercises
     * @return the configurations that exist; an exercise without one has no entry
     */
    @Query("""
            SELECT new de.tum.cit.aet.artemis.exercise.dto.ExerciseTeamAssignmentConfigDTO(configuration.exerciseId, configuration.id, configuration.minTeamSize, configuration.maxTeamSize)
            FROM TeamAssignmentConfig configuration
            WHERE configuration.exercise.id IN :exerciseIds
            """)
    List<ExerciseTeamAssignmentConfigDTO> findAllByExerciseIdIn(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Creates the team settings of a newly stored exercise with the defaults. A plain insert: callers check {@link #existsByExerciseId(long)} first, so no statement ever locks an
     * index range. The
     * settings are permanent: they exist for every exercise, whether or not it is in team mode, and are only ever updated
     * afterwards.
     *
     * @param exerciseId the id of the exercise
     */
    @Modifying
    @Transactional // ok because of the insert
    @Query(value = """
            INSERT INTO team_assignment_config (exercise_id, min_team_size, max_team_size)
                VALUES (:exerciseId, 1, 1)
            """, nativeQuery = true)
    void insertDefaultsFor(@Param("exerciseId") long exerciseId);

    /**
     * Whether the exercise already has its permanent settings row. A plain read: it takes no lock.
     *
     * @param exerciseId the id of the exercise
     * @return true if the row exists
     */
    boolean existsByExerciseId(long exerciseId);

    /**
     * Changes the team sizes of an exercise's permanent settings in place.
     *
     * @param exerciseId  the id of the exercise
     * @param minTeamSize the smallest allowed team
     * @param maxTeamSize the largest allowed team
     * @return the number of updated rows: 1, or 0 if the exercise has no settings row
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE TeamAssignmentConfig configuration
            SET configuration.minTeamSize = :minTeamSize, configuration.maxTeamSize = :maxTeamSize
            WHERE configuration.exercise.id = :exerciseId
            """)
    int updateSizes(@Param("exerciseId") long exerciseId, @Param("minTeamSize") Integer minTeamSize, @Param("maxTeamSize") Integer maxTeamSize);

    /**
     * Reads the team settings of an exercise. Every exercise has the row, but only a team exercise uses it, so nothing is
     * read for an individual exercise.
     *
     * @param exercise the stored exercise
     * @return the team settings, or null if the exercise is no team exercise
     */
    @Nullable
    default TeamAssignmentConfigDTO loadFor(Exercise exercise) {
        return loadFor(exercise.getId(), exercise.getMode());
    }

    /**
     * Reads the team settings like {@link #loadFor(Exercise)}, for a caller that does not hold the exercise.
     *
     * @param exerciseId the id of the stored exercise
     * @param mode       the mode of the exercise
     * @return the team settings, or null if the exercise is no team exercise
     */
    @Nullable
    default TeamAssignmentConfigDTO loadFor(Long exerciseId, ExerciseMode mode) {
        return mode == ExerciseMode.TEAM ? TeamAssignmentConfigDTO.of(findByExerciseId(exerciseId).orElse(null)) : null;
    }

    /**
     * Reads the team settings of several exercises with one query per {@value #LOAD_BATCH_SIZE} team exercises, so that a
     * list of exercises does not read one configuration per exercise.
     *
     * @param exercises the stored exercises
     * @return the team settings by the id of the exercise; an individual exercise has no entry
     */
    default Map<Long, TeamAssignmentConfigDTO> loadAllFor(Collection<? extends Exercise> exercises) {
        List<Long> exerciseIds = exercises.stream().filter(Exercise::isTeamMode).map(Exercise::getId).distinct().toList();
        Map<Long, TeamAssignmentConfigDTO> configurations = new HashMap<>();
        for (int from = 0; from < exerciseIds.size(); from += LOAD_BATCH_SIZE) {
            List<Long> batch = exerciseIds.subList(from, Math.min(from + LOAD_BATCH_SIZE, exerciseIds.size()));
            findAllByExerciseIdIn(batch).forEach(configuration -> configurations.put(configuration.exerciseId(), configuration.toConfiguration()));
        }
        return configurations;
    }

    /**
     * Adds the default settings row of an exercise that has none, which is what a creation that failed after storing the
     * exercise leaves behind. Every save of the exercise calls this, so the exercise repairs itself on its next save.
     * <p>
     * It takes no lock and needs no transaction: a missing row is found by a plain read and added by a plain insert. If two
     * saves repair the same exercise at the same moment, the unique key lets one insert win and the other finds the row
     * already there. An existing row is never replaced.
     *
     * @param exerciseId the id of the stored exercise
     */
    default void ensureExistsFor(long exerciseId) {
        if (existsByExerciseId(exerciseId)) {
            return;
        }
        try {
            insertDefaultsFor(exerciseId);
        }
        catch (DataIntegrityViolationException e) {
            // a concurrent save adding the same row first is what was wanted; any other violation is a real failure
            if (!existsByExerciseId(exerciseId)) {
                throw e;
            }
        }
    }

    /**
     * Gives a stored exercise its permanent team settings row if it has none, which a newly stored exercise never has, and
     * applies the requested settings to it. The row is updated in place and never replaced; requesting nothing keeps what is
     * stored, which are the defaults for a new exercise. Calling this again for the same exercise is safe.
     *
     * @param exerciseId the id of the stored exercise
     * @param requested  the settings the exercise should have afterwards, or null to keep the stored ones
     * @throws EntityNotFoundException if the exercise does not exist
     */
    default void applyTo(long exerciseId, @Nullable TeamAssignmentConfigDTO requested) {
        ensureExistsFor(exerciseId);
        if (requested != null && updateSizes(exerciseId, requested.minTeamSize(), requested.maxTeamSize()) != 1) {
            throw new EntityNotFoundException("TeamAssignmentConfig", exerciseId);
        }
    }
}
