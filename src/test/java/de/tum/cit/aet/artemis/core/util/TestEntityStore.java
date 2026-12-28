package de.tum.cit.aet.artemis.core.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.course.repository.CourseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseDefaultConfigurationsRepository;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.repository.PlagiarismDetectionConfigRepository;
import de.tum.cit.aet.artemis.exercise.repository.TeamAssignmentConfigRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;

/**
 * Stores the courses and exercises of the tests together with the settings rows that every stored course and exercise has.
 * <p>
 * The server commits after each of these rows, so that it never holds a lock across them. That costs several round trips to the database for every row, and nearly every
 * test creates its own course. Nothing else uses the data of a test while it is being set up, so the tests store it in one transaction instead. The server also checks for each
 * of these rows whether it is already there. A new course or exercise has none of them, so the store adds all of them in one batch, with the statements of the server.
 */
@Lazy
@Component
@Profile(SPRING_PROFILE_TEST)
public class TestEntityStore {

    private static final List<String> COURSE_SETTINGS = nativeInserts(CourseDefaultConfigurationsRepository.class);

    private static final List<String> EXERCISE_SETTINGS = nativeInserts(TeamAssignmentConfigRepository.class, PlagiarismDetectionConfigRepository.class);

    private static final Pattern OWNER_ID = Pattern.compile(":(courseId|exerciseId)\\b");

    private final TransactionTemplate transaction;

    private final JdbcTemplate jdbcTemplate;

    private final CourseTestRepository courseRepository;

    private final ExerciseTestRepository exerciseRepository;

    private final ExerciseConfigurationService exerciseConfigurationService;

    private final ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository;

    @Autowired
    public TestEntityStore(PlatformTransactionManager transactionManager, JdbcTemplate jdbcTemplate, CourseTestRepository courseRepository,
            ExerciseTestRepository exerciseRepository, ExerciseConfigurationService exerciseConfigurationService,
            ExerciseDefaultConfigurationsRepository exerciseDefaultConfigurationsRepository) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.jdbcTemplate = jdbcTemplate;
        this.courseRepository = courseRepository;
        this.exerciseRepository = exerciseRepository;
        this.exerciseConfigurationService = exerciseConfigurationService;
        this.exerciseDefaultConfigurationsRepository = exerciseDefaultConfigurationsRepository;
    }

    /**
     * Stores a course and the settings that it does not have yet.
     *
     * @param course the course to store
     * @return the stored course
     */
    public Course store(Course course) {
        if (course.getId() != null) {
            return inOneTransaction(() -> courseRepository.saveWithDefaultConfigurations(course));
        }
        return inOneTransaction(() -> {
            Course stored = courseRepository.save(course);
            insertSettings(COURSE_SETTINGS, stored.getId());
            courseRepository.applyRequestedConfigurations(course, stored.getId());
            return stored;
        });
    }

    /**
     * Stores an exercise and the settings that it does not have yet. Both the given and the returned exercise carry the settings afterwards.
     *
     * @param exercise the exercise to store
     * @param <E>      the type of the exercise
     * @return the stored exercise, which is the given instance if the exercise is new
     */
    public <E extends Exercise> E store(E exercise) {
        boolean newExercise = exercise.getId() == null;
        return inOneTransaction(() -> {
            E stored = exerciseRepository.save(exercise);
            if (newExercise) {
                // the same rows that ExerciseConfigurationService.initialize gives a new exercise
                insertSettings(EXERCISE_SETTINGS, stored.getId());
                exerciseConfigurationService.attachTeamAssignmentConfig(stored);
                exerciseConfigurationService.attachPlagiarismDetectionConfig(stored);
                exerciseDefaultConfigurationsRepository.ensureDefaultConfigurations(stored);
            }
            else {
                exerciseConfigurationService.initialize(stored);
            }
            if (stored != exercise) {
                exerciseConfigurationService.carryOver(stored, exercise);
            }
            return stored;
        });
    }

    /**
     * Runs a part of the test setup in one transaction. Queries inside of it return the instances that are already loaded, with the values that they have in memory.
     * Never use it for the operation under test, which needs the transactions that it has in production.
     *
     * @param setup stores the data
     * @param <T>   the type of the result
     * @return the result of the setup
     */
    public <T> T inOneTransaction(Supplier<T> setup) {
        return transaction.execute(_ -> setup.get());
    }

    private void insertSettings(List<String> inserts, long ownerId) {
        jdbcTemplate.batchUpdate(inserts.stream().map(insert -> OWNER_ID.matcher(insert).replaceAll(Long.toString(ownerId))).toArray(String[]::new));
    }

    private static List<String> nativeInserts(Class<?>... repositories) {
        return Arrays.stream(repositories).flatMap(repository -> Arrays.stream(repository.getDeclaredMethods())).map(method -> method.getAnnotation(Query.class))
                .filter(query -> query != null && query.nativeQuery() && query.value().startsWith("INSERT")).map(Query::value).toList();
    }
}
