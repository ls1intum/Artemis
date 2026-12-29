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
import de.tum.cit.aet.artemis.plagiarism.domain.PlagiarismDetectionConfig;
import de.tum.cit.aet.artemis.plagiarism.dto.PlagiarismDetectionConfigDTO;

/**
 * Spring Data JPA repository for the {@link PlagiarismDetectionConfig} entity. The configuration holds the key to its
 * exercise and the exercise carries nothing of it, so loading an exercise never reads the configuration. A flow that needs
 * it reads it here with {@link #loadFor(long)} or {@link #loadAllFor(Collection)} and passes it on next to the exercise.
 * Every exercise owns exactly one row, created together with the exercise by {@link #insertDefaultsFor(long)}; a flow that
 * changes the settings updates that row in place with {@link #applyTo(long, PlagiarismDetectionConfigDTO)}.
 */
@Profile(PROFILE_CORE)
@Lazy
@Repository
public interface PlagiarismDetectionConfigRepository extends ArtemisJpaRepository<PlagiarismDetectionConfig, Long> {

    /** The number of exercises whose configurations are read by one query when loading them in bulk. */
    int LOAD_BATCH_SIZE = 1000;

    /**
     * Finds the plagiarism detection configuration of the given exercise, if one exists.
     *
     * @param exerciseId the id of the exercise
     * @return the configuration, or empty when the exercise has none
     */
    @Query("""
            SELECT configuration
            FROM PlagiarismDetectionConfig configuration
            WHERE configuration.exercise.id = :exerciseId
            """)
    Optional<PlagiarismDetectionConfig> findByExerciseId(@Param("exerciseId") long exerciseId);

    /**
     * Reads the configurations of several exercises in one query.
     *
     * @param exerciseIds the ids of the exercises
     * @return the configurations that exist; an exercise without one has no entry, and
     *         {@link PlagiarismDetectionConfig#getExerciseId()} says which exercise each one belongs to
     */
    @Query("""
            SELECT configuration
            FROM PlagiarismDetectionConfig configuration
            WHERE configuration.exercise.id IN :exerciseIds
            """)
    List<PlagiarismDetectionConfig> findAllByExerciseIdIn(@Param("exerciseIds") Collection<Long> exerciseIds);

    /**
     * Creates the plagiarism detection settings of a newly stored exercise with the defaults. A plain insert: callers check
     * {@link #existsByExerciseId(long)} first, so no statement ever locks an index range. The settings are permanent: they exist for every exercise and are only ever updated
     * afterwards.
     *
     * @param exerciseId the id of the exercise
     */
    @Modifying
    @Transactional // ok because of the insert
    @Query(value = """
            INSERT INTO plagiarism_detection_config (exercise_id, continuous_plagiarism_control_enabled, continuous_plagiarism_control_post_due_date_checks_enabled,
                continuous_plagiarism_control_case_student_response_period, similarity_threshold, minimum_score, minimum_size)
                VALUES (:exerciseId, FALSE, FALSE, 7, 90, 0, 50)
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
     * Changes an exercise's permanent plagiarism detection settings in place.
     *
     * @param exerciseId               the id of the exercise
     * @param controlEnabled           whether continuous plagiarism control is enabled
     * @param postDueDateChecksEnabled whether continuous plagiarism control also checks after the due date
     * @param studentResponsePeriod    the days a student has to respond to a plagiarism case
     * @param similarityThreshold      the similarity from which submissions are reported
     * @param minimumScore             the score a submission needs to be considered
     * @param minimumSize              the size a submission needs to be considered
     * @return the number of updated rows: 1, or 0 if the exercise has no settings row
     */
    @Modifying
    @Transactional // ok because of the update
    @Query("""
            UPDATE PlagiarismDetectionConfig configuration
            SET configuration.continuousPlagiarismControlEnabled = :controlEnabled,
                configuration.continuousPlagiarismControlPostDueDateChecksEnabled = :postDueDateChecksEnabled,
                configuration.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod = :studentResponsePeriod,
                configuration.similarityThreshold = :similarityThreshold, configuration.minimumScore = :minimumScore, configuration.minimumSize = :minimumSize
            WHERE configuration.exercise.id = :exerciseId
            """)
    int updateSettings(@Param("exerciseId") long exerciseId, @Param("controlEnabled") boolean controlEnabled, @Param("postDueDateChecksEnabled") boolean postDueDateChecksEnabled,
            @Param("studentResponsePeriod") int studentResponsePeriod, @Param("similarityThreshold") int similarityThreshold, @Param("minimumScore") int minimumScore,
            @Param("minimumSize") int minimumSize);

    /**
     * Reads the plagiarism detection settings of an exercise.
     *
     * @param exerciseId the id of the stored exercise
     * @return the settings, or null if the exercise has none
     */
    @Nullable
    default PlagiarismDetectionConfigDTO loadFor(long exerciseId) {
        return PlagiarismDetectionConfigDTO.of(findByExerciseId(exerciseId).orElse(null));
    }

    /**
     * Reads the plagiarism detection settings of several exercises with one query per {@value #LOAD_BATCH_SIZE} exercises,
     * so that a list of exercises does not read one configuration per exercise.
     *
     * @param exerciseIds the ids of the stored exercises
     * @return the settings by the id of the exercise; an exercise without settings has no entry
     */
    default Map<Long, PlagiarismDetectionConfigDTO> loadAllFor(Collection<Long> exerciseIds) {
        List<Long> distinctIds = exerciseIds.stream().distinct().toList();
        Map<Long, PlagiarismDetectionConfigDTO> configurations = new HashMap<>();
        for (int from = 0; from < distinctIds.size(); from += LOAD_BATCH_SIZE) {
            List<Long> batch = distinctIds.subList(from, Math.min(from + LOAD_BATCH_SIZE, distinctIds.size()));
            findAllByExerciseIdIn(batch).forEach(configuration -> configurations.put(configuration.getExerciseId(), PlagiarismDetectionConfigDTO.of(configuration)));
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
     * Gives a stored exercise its permanent plagiarism detection row if it has none, which a newly stored exercise never has,
     * and applies the requested settings to it. The row is updated in place and never replaced; requesting nothing keeps what
     * is stored, which are the defaults for a new exercise. Calling this again for the same exercise is safe.
     *
     * @param exerciseId the id of the stored exercise
     * @param requested  the settings the exercise should have afterwards, or null to keep the stored ones
     * @throws EntityNotFoundException if the exercise does not exist
     */
    default void applyTo(long exerciseId, @Nullable PlagiarismDetectionConfigDTO requested) {
        ensureExistsFor(exerciseId);
        if (requested != null && updateSettings(exerciseId, requested.continuousPlagiarismControlEnabled(), requested.continuousPlagiarismControlPostDueDateChecksEnabled(),
                requested.continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod(), requested.similarityThreshold(), requested.minimumScore(),
                requested.minimumSize()) != 1) {
            throw new EntityNotFoundException("PlagiarismDetectionConfig", exerciseId);
        }
    }
}
