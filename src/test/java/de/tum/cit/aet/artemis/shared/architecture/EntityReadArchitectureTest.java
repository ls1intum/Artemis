package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * Code that only reads has to use projections. Entities are for code that changes and saves them.
 */
class EntityReadArchitectureTest extends AbstractArchitectureTest {

    /** The violations that existed when the rule was introduced and still have to be removed. */
    private static final Path KNOWN_VIOLATIONS = Path.of("src/test/resources/architecture/entity-reads-without-write.txt");

    @Test
    void readOnlyCodeShouldUseProjections() throws IOException {
        var violations = new RepositoryCallGraph(productionClasses).findEntityReadsWithoutWrite();
        var knownViolations = new TreeSet<>(Files.readAllLines(KNOWN_VIOLATIONS));

        var newViolations = new TreeSet<>(violations);
        newViolations.removeAll(knownViolations);
        assertThat(newViolations)
                .as("These queries load entities, but no code that calls them writes to the database. Return a DTO projection instead. Do not add them to %s. See %s",
                        KNOWN_VIOLATIONS, "documentation/docs/developer/guidelines/database.mdx#entities-only-for-writes")
                .isEmpty();

        knownViolations.removeAll(violations);
        assertThat(knownViolations).as("These queries no longer violate the rule. Remove their lines from %s", KNOWN_VIOLATIONS).isEmpty();
    }

    @Test
    void shouldReportOnlyEntityReadsThatNeverLeadToAWrite() {
        var classes = new ClassFileImporter().importClasses(ExampleRepository.class, ExampleFragment.class, ExampleFragmentImpl.class, ExampleService.class);

        assertThat(new RepositoryCallGraph(classes).findEntityReadsWithoutWrite()).containsExactly("shared ExampleRepository.findByShortName",
                "shared ExampleRepository.findByTitle");
    }

    private interface ExampleFragment {

        void writeInFragment(Course course);
    }

    private static class ExampleFragmentImpl implements ExampleFragment {

        private ExampleRepository repository;

        @Override
        public void writeInFragment(Course course) {
            repository.save(course);
        }
    }

    private interface ExampleRepository extends ArtemisJpaRepository<Course, Long>, ExampleFragment {

        Optional<Course> findByTitle(String title);

        Optional<Course> findByShortName(String shortName);

        Optional<Course> findByDescription(String description);

        @Query("SELECT course.title FROM Course course WHERE course.id = :courseId")
        Optional<String> findTitle(long courseId);

        @Modifying
        @Query("UPDATE Course course SET course.title = :title WHERE course.id = :courseId")
        void updateTitle(long courseId, String title);

        default Course findByShortNameElseThrow(String shortName) {
            return getValueElseThrow(findByShortName(shortName));
        }
    }

    @SuppressWarnings("unused")
    private static class ExampleService {

        private ExampleRepository repository;

        String readDirectly() {
            return repository.findByTitle("title").map(Course::getTitle).orElseThrow();
        }

        String readThroughDefaultMethod() {
            return repository.findByShortNameElseThrow("name").getTitle();
        }

        String readProjection() {
            return repository.findTitle(1).orElseThrow();
        }

        void writeInCaller() {
            rename(load());
        }

        private Course load() {
            return repository.findByIdElseThrow(1L);
        }

        private void rename(Course course) {
            repository.updateTitle(course.getId(), "title");
        }

        void writeInLambda() {
            repository.findByDescription("description").ifPresent(course -> repository.writeInFragment(course));
        }
    }
}
