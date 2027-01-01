package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;

import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.aet.artemis.account.domain.User;
import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;

/**
 * Code that only reads has to use projections. Entities are for code that changes and saves them.
 */
class EntityReadArchitectureTest extends AbstractArchitectureTest {

    private static final String GUIDELINE = "See documentation/docs/developer/guidelines/database.mdx#entities-only-for-writes.";

    @Test
    void readOnlyCodeShouldUseProjections() throws IOException {
        var graph = new RepositoryCallGraph(productionClasses);

        assertThat(graph.findEntityReadsWithoutWrite())
                .as("These queries load entities, but no code that calls them writes to the database. Return a DTO projection instead. %s", GUIDELINE).isEmpty();

        new KnownViolations("entity-reads-by-caller.txt").assertNoneAdded(graph.findCallersThatReadEntitiesWithoutWrite(),
                "These methods load entities, but neither they nor their callers write to the database. Use an ID, an EXISTS query or a DTO projection. " + GUIDELINE);
    }

    @Test
    void shouldReportOnlyEntityReadsThatNeverLeadToAWrite() {
        var classes = new ClassFileImporter().importClasses(ExampleRepository.class, ExampleFragment.class, ExampleFragmentImpl.class, ExampleService.class);

        assertThat(new RepositoryCallGraph(classes).findEntityReadsWithoutWrite()).containsExactly("shared ExampleRepository.findByShortName",
                "shared ExampleRepository.findByTitle");
    }

    @Test
    void shouldReportEachCallerThatOnlyReads() {
        var classes = new ClassFileImporter().importClasses(ExampleRepository.class, ExampleFragment.class, ExampleFragmentImpl.class, ExampleService.class);

        assertThat(new RepositoryCallGraph(classes).findCallersThatReadEntitiesWithoutWrite()).containsExactly(
                "shared ExampleService.checkAccess < ExampleRepository.findByIdElseThrow", "shared ExampleService.readDirectly < ExampleRepository.findByTitle",
                "shared ExampleService.readThroughDefaultMethod < ExampleRepository.findByShortNameElseThrow");
    }

    @Test
    void shouldReportFluentQueriesOnlyIfTheyReturnTheEntity() {
        var projection = new ClassFileImporter().importClasses(ExampleRepository.class, FluentProjectionService.class);
        var entity = new ClassFileImporter().importClasses(ExampleRepository.class, FluentEntityService.class);

        assertThat(new RepositoryCallGraph(projection).findEntityReadsWithoutWrite()).doesNotContain("shared ExampleRepository.findBy");
        assertThat(new RepositoryCallGraph(entity).findEntityReadsWithoutWrite()).contains("shared ExampleRepository.findBy");
    }

    @Test
    void shouldReportReadsThroughMethodReferencesLikeCalls() {
        var graph = new RepositoryCallGraph(new ClassFileImporter().importClasses(CourseUpdates.class, ReferencedRepository.class, UserRepository.class, ReferenceService.class));

        assertThat(graph.findCallersThatReadEntitiesWithoutWrite()).containsExactly("shared ReferenceService.readByCall < ReferencedRepository.findById",
                "shared ReferenceService.readByIdElseThrow < ReferencedRepository.findByIdElseThrow", "shared ReferenceService.readByReference < ReferencedRepository.findById",
                "shared ReferenceService.readTwoEntities < ReferencedRepository.findById", "shared ReferenceService.readTwoEntities < UserRepository.findById",
                "shared ReferenceService.readWithoutInstance < ReferencedRepository.findById");
        assertThat(graph.findEntityReadsWithoutWrite()).containsExactly("shared UserRepository.findById");
    }

    /** Not a repository itself. Spring Data implements its methods in each repository that extends it. */
    private interface CourseUpdates {

        @Modifying
        @Query("UPDATE Course course SET course.title = :title WHERE course.id = :courseId")
        void updateTitle(long courseId, String title);
    }

    private interface ReferencedRepository extends ArtemisJpaRepository<Course, Long>, CourseUpdates {

        @Query("SELECT course.title FROM Course course WHERE course.id = :courseId")
        Optional<String> findTitle(long courseId);
    }

    private interface UserRepository extends ArtemisJpaRepository<User, Long> {
    }

    @SuppressWarnings("unused")
    private static class ReferenceService {

        private ReferencedRepository repository;

        private UserRepository userRepository;

        Optional<String> readByReference(Optional<Long> courseId) {
            return courseId.flatMap(repository::findById).map(Course::getTitle);
        }

        Optional<String> readByCall(Optional<Long> courseId) {
            return courseId.flatMap(id -> repository.findById(id)).map(Course::getTitle);
        }

        Optional<String> readByIdElseThrow(Optional<Long> courseId) {
            return courseId.map(repository::findByIdElseThrow).map(Course::getTitle);
        }

        BiFunction<ReferencedRepository, Long, Optional<Course>> readWithoutInstance() {
            return ReferencedRepository::findById;
        }

        boolean readTwoEntities(Optional<Long> id) {
            return id.flatMap(repository::findById).isPresent() && id.flatMap(userRepository::findById).isPresent();
        }

        Optional<String> readProjection(Optional<Long> courseId) {
            return courseId.flatMap(repository::findTitle);
        }

        void saveAfterReference(Optional<Long> courseId) {
            courseId.flatMap(repository::findById).ifPresent(repository::save);
        }

        void updateAfterReference(Optional<Long> courseId) {
            courseId.map(repository::findByIdElseThrow).ifPresent(course -> repository.updateTitle(course.getId(), "title"));
        }
    }

    private record CourseTitle(String title) {
    }

    @SuppressWarnings("unused")
    private static class FluentProjectionService {

        private ExampleRepository repository;

        List<CourseTitle> readProjection() {
            return repository.findBy(Specification.unrestricted(), query -> query.as(CourseTitle.class).all());
        }
    }

    @SuppressWarnings("unused")
    private static class FluentEntityService {

        private ExampleRepository repository;

        List<Course> readSelectedProperties() {
            return repository.findBy(Specification.unrestricted(), query -> query.project("title").all());
        }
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

    private interface ExampleRepository extends ArtemisJpaRepository<Course, Long>, JpaSpecificationExecutor<Course>, ExampleFragment {

        Optional<Course> findByTitle(String title);

        Optional<Course> findByShortName(String shortName);

        Optional<Course> findByDescription(String description);

        @Query("SELECT course.title FROM Course course WHERE course.id = :courseId")
        Optional<String> findTitle(long courseId);

        @Modifying
        @Query("UPDATE Course course SET course.title = :title WHERE course.id = :courseId")
        void updateTitle(long courseId, String title);

        default List<Course> filterByTitle(List<Course> courses, String title) {
            return courses.stream().filter(course -> title.equals(course.getTitle())).toList();
        }

        default Course findByShortNameElseThrow(String shortName) {
            return getValueElseThrow(findByShortName(shortName));
        }
    }

    @SuppressWarnings("unused")
    private static class ExampleService {

        private ExampleRepository repository;

        int countMatchingCourses(List<Course> courses) {
            return repository.filterByTitle(courses, "title").size();
        }

        String readDirectly() {
            return repository.findByTitle("title").map(Course::getTitle).orElseThrow();
        }

        String readThroughDefaultMethod() {
            return repository.findByShortNameElseThrow("name").getTitle();
        }

        String readProjection() {
            return repository.findTitle(1).orElseThrow();
        }

        long checkAccess() {
            return repository.findByIdElseThrow(1L).getId();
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
