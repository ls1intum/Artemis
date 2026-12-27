package de.tum.cit.aet.artemis.core.util;

import static de.tum.cit.aet.artemis.core.config.ArtemisConstants.SPRING_PROFILE_TEST;

import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import de.tum.cit.aet.artemis.core.test_repository.CourseTestRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.exercise.domain.Exercise;
import de.tum.cit.aet.artemis.exercise.repository.ExerciseTestRepository;
import de.tum.cit.aet.artemis.exercise.service.ExerciseConfigurationService;

/**
 * Stores the courses and exercises of the tests together with the settings rows that every stored course and exercise has.
 * <p>
 * The server commits after each of these rows, so that it never holds a lock across them. That costs several round trips to the database for every row, and nearly every
 * test creates its own course. Nothing else uses the data of a test while it is being set up, so the tests store it in one transaction instead.
 */
@Lazy
@Component
@Profile(SPRING_PROFILE_TEST)
public class TestEntityStore {

    private final TransactionTemplate transaction;

    private final CourseTestRepository courseRepository;

    private final ExerciseTestRepository exerciseRepository;

    private final ExerciseConfigurationService exerciseConfigurationService;

    @Autowired
    public TestEntityStore(PlatformTransactionManager transactionManager, CourseTestRepository courseRepository, ExerciseTestRepository exerciseRepository,
            ExerciseConfigurationService exerciseConfigurationService) {
        this.transaction = new TransactionTemplate(transactionManager);
        this.courseRepository = courseRepository;
        this.exerciseRepository = exerciseRepository;
        this.exerciseConfigurationService = exerciseConfigurationService;
    }

    /**
     * Stores a course and the settings that it does not have yet.
     *
     * @param course the course to store
     * @return the stored course
     */
    public Course store(Course course) {
        return inOneTransaction(() -> courseRepository.saveWithDefaultConfigurations(course));
    }

    /**
     * Stores an exercise and the settings that it does not have yet. Both the given and the returned exercise carry the settings afterwards.
     *
     * @param exercise the exercise to store
     * @param <E>      the type of the exercise
     * @return the stored exercise, which is the given instance if the exercise is new
     */
    public <E extends Exercise> E store(E exercise) {
        return inOneTransaction(() -> {
            E stored = exerciseRepository.save(exercise);
            exerciseConfigurationService.initialize(stored);
            if (stored != exercise) {
                exerciseConfigurationService.carryOver(stored, exercise);
            }
            return stored;
        });
    }

    /**
     * Runs a part of the test setup in one transaction. Use it only for storing new data: queries inside of it return the instances that the setup has just stored
     * and do not read them again.
     *
     * @param setup stores the data
     * @param <T>   the type of the result
     * @return the result of the setup
     */
    public <T> T inOneTransaction(Supplier<T> setup) {
        return transaction.execute(_ -> setup.get());
    }
}
