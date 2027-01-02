package de.tum.cit.aet.artemis.shared.architecture;

import static de.tum.cit.aet.artemis.shared.architecture.Repositories.isRepository;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import jakarta.persistence.CascadeType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.PostRemove;
import jakarta.persistence.PreRemove;

import org.junit.jupiter.api.Test;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.data.jpa.domain.DeleteSpecification;
import org.springframework.data.jpa.domain.PredicateSpecification;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.Repository;

import com.tngtech.archunit.core.domain.AccessTarget;
import com.tngtech.archunit.core.domain.JavaAccess;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaCodeUnit;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;

import de.tum.cit.aet.artemis.core.repository.base.ArtemisJpaRepository;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.programming.domain.UserSshPublicKey;

/**
 * Deleting rows should not load them first, and queries must not depend on the class loader of the calling thread.
 */
class RepositoryWriteArchitectureTest extends AbstractArchitectureTest {

    private static final String ARTEMIS_PACKAGE = "de.tum.cit.aet.artemis.";

    private static final String GUIDELINE = "See documentation/docs/developer/guidelines/database.mdx#delete-with-a-query.";

    /** The methods of Spring Data that load each entity before they delete it. The methods whose name ends with InBatch do not. */
    private static final Set<String> INHERITED_DELETES = Set.of("delete", "deleteById", "deleteAll", "deleteAllById");

    /** A type in an expression of Spring, such as {@code #{T(java.time.Instant).now()}}. */
    private static final Pattern TYPE_IN_EXPRESSION = Pattern.compile("#\\{[^}]*\\bT\\s*\\(");

    @Test
    void deleteMethodsShouldDeclareTheirQuery() throws IOException {
        new KnownViolations("deletes-without-query.txt").assertNoneAdded(findDeletesWithoutQuery(productionClasses),
                "Spring Data loads all rows for these methods and deletes them one by one, also with @Modifying. Declare the DELETE with @Query. " + GUIDELINE);
    }

    @Test
    void entitiesWithoutCascadeShouldBeDeletedWithAQuery() throws IOException {
        new KnownViolations("inherited-deletes.txt").assertNoneAdded(findInheritedDeletesWithoutCascade(productionClasses),
                "These methods use a delete method of Spring Data that loads each row first, although nothing is cascaded in Java. Use a @Modifying query. " + GUIDELINE);
    }

    @Test
    void queriesShouldNotNameTypesInExpressions() {
        assertThat(findTypesInExpressions(productionClasses)).as("""
                These queries use T(...) in an expression. Threads of the common pool do not find our classes in the packaged server, so the query fails there.
                Use a literal, a constant in JPQL or a parameter.""").isEmpty();
    }

    @Test
    void shouldFindTheViolations() {
        var classes = new ClassFileImporter().importClasses(KeyQueries.class, KeyFragment.class, KeyFragmentImpl.class, KeyRepository.class, RedeclaringKeyRepository.class,
                CourseRepository.class, ExampleService.class);

        assertThat(findDeletesWithoutQuery(classes)).containsExactly("shared KeyQueries.deleteAllByLabel", "shared KeyRepository.deleteAllByUserId",
                "shared RedeclaringKeyRepository.delete");
        assertThat(findInheritedDeletesWithoutCascade(classes)).containsExactly("shared ExampleService.deleteInGenericCode < ArtemisJpaRepository.deleteAllById",
                "shared ExampleService.deleteKey < KeyRepository.deleteById", "shared ExampleService.deleteKeyByReference < KeyRepository.delete",
                "shared ExampleService.deleteRedeclared < RedeclaringKeyRepository.delete", "shared ExampleService.deleteRedeclaredByReference < RedeclaringKeyRepository.delete");
        assertThat(findTypesInExpressions(classes)).containsExactly("shared KeyQueries.countForBotInParent", "shared KeyRepository.countForBot");
    }

    private static SortedSet<String> findDeletesWithoutQuery(JavaClasses classes) {
        return repositoryQueries(classes)
                .filter(method -> !method.isMetaAnnotatedWith(Query.class) && (method.isAnnotatedWith(Modifying.class) || method.getName().matches("(delete|remove).*")))
                .map(RepositoryWriteArchitectureTest::describe).collect(TreeSet::new, TreeSet::add, TreeSet::addAll);
    }

    private static SortedSet<String> findTypesInExpressions(JavaClasses classes) {
        return repositoryQueries(classes).filter(method -> method.isAnnotatedWith(Query.class)).filter(method -> {
            Query query = method.getAnnotationOfType(Query.class);
            return TYPE_IN_EXPRESSION.matcher(query.value()).find() || TYPE_IN_EXPRESSION.matcher(query.countQuery()).find();
        }).map(RepositoryWriteArchitectureTest::describe).collect(TreeSet::new, TreeSet::add, TreeSet::addAll);
    }

    private static Stream<JavaMethod> repositoryQueries(JavaClasses classes) {
        return classes.stream().filter(Repositories::isRepository).flatMap(repository -> repository.getMethods().stream())
                .filter(method -> method.getModifiers().contains(JavaModifier.ABSTRACT));
    }

    private static SortedSet<String> findInheritedDeletesWithoutCascade(JavaClasses classes) {
        SortedSet<String> violations = new TreeSet<>();
        for (JavaClass javaClass : classes) {
            for (JavaCodeUnit caller : javaClass.getCodeUnits()) {
                // The compiler adds such a method to a repository that declares an inherited method again.
                if (caller.getModifiers().contains(JavaModifier.BRIDGE)) {
                    continue;
                }
                Stream.concat(caller.getMethodCallsFromSelf().stream(), caller.getMethodReferencesFromSelf().stream())
                        .filter(access -> INHERITED_DELETES.contains(access.getName()))
                        .forEach(access -> Repositories.ownersOf(access).stream().filter(repository -> isInheritedDelete(access, repository) && !cascadesDelete(repository))
                                .forEach(repository -> violations.add(describe(caller) + " < " + repository.getSimpleName() + "." + access.getName())));
            }
        }
        return violations;
    }

    /**
     * The implementation of Spring Data for {@link CrudRepository} loads the entity. It is also used if a repository only declares the method again. The methods of other
     * interfaces with the same name, for example {@code JpaSpecificationExecutor.delete}, execute one statement.
     */
    private static boolean isInheritedDelete(JavaAccess<?> access, JavaClass repository) {
        return isRepository(repository) && ((AccessTarget.CodeUnitAccessTarget) access.getTarget()).resolveMember().map(JavaMethod.class::cast)
                .filter(method -> method.getModifiers().contains(JavaModifier.ABSTRACT) && !method.isMetaAnnotatedWith(Query.class)
                        && redeclaresInheritedDelete(method.reflect(), repository.reflect()))
                .isPresent();
    }

    private static boolean redeclaresInheritedDelete(Method method, Class<?> repository) {
        return Arrays.stream(CrudRepository.class.getMethods())
                .anyMatch(inherited -> inherited.getName().equals(method.getName()) && parameterTypes(inherited, repository).equals(parameterTypes(method, repository)));
    }

    private static List<Class<?>> parameterTypes(Method method, Class<?> repository) {
        return IntStream.range(0, method.getParameterCount()).<Class<?>>mapToObj(index -> ResolvableType.forMethodParameter(method, index, repository).resolve(Object.class))
                .toList();
    }

    /** The entity of generic code is unknown. Its deletes count as violations. */
    private static boolean cascadesDelete(JavaClass repository) {
        Class<?> entity = ResolvableType.forClass(repository.reflect()).as(Repository.class).getGeneric(0).resolve();
        if (entity == null) {
            return false;
        }
        Stream<Class<?>> hierarchy = Stream.concat(Stream.<Class<?>>iterate(entity, type -> type != null, Class::getSuperclass),
                productionClasses.stream().filter(type -> type.isAssignableTo(entity)).map(JavaClass::reflect));
        return hierarchy.anyMatch(type -> Arrays.stream(type.getDeclaredFields()).anyMatch(RepositoryWriteArchitectureTest::cascadesDelete)
                || Arrays.stream(type.getDeclaredMethods()).anyMatch(method -> has(method, PreRemove.class) || has(method, PostRemove.class)));
    }

    private static boolean cascadesDelete(AnnotatedElement field) {
        OneToMany oneToMany = field.getAnnotation(OneToMany.class);
        OneToOne oneToOne = field.getAnnotation(OneToOne.class);
        ManyToOne manyToOne = field.getAnnotation(ManyToOne.class);
        ManyToMany manyToMany = field.getAnnotation(ManyToMany.class);
        return oneToMany != null && (oneToMany.orphanRemoval() || includesRemove(oneToMany.cascade()))
                || oneToOne != null && (oneToOne.orphanRemoval() || includesRemove(oneToOne.cascade())) || manyToOne != null && includesRemove(manyToOne.cascade())
                || manyToMany != null && includesRemove(manyToMany.cascade());
    }

    private static boolean includesRemove(CascadeType[] cascade) {
        return Arrays.stream(cascade).anyMatch(type -> type == CascadeType.ALL || type == CascadeType.REMOVE);
    }

    private static boolean has(AnnotatedElement element, Class<? extends Annotation> annotation) {
        return AnnotatedElementUtils.hasAnnotation(element, annotation);
    }

    private static String describe(JavaCodeUnit codeUnit) {
        JavaClass owner = codeUnit.getOwner();
        return owner.getName().substring(ARTEMIS_PACKAGE.length()).split("\\.")[0] + " " + owner.getSimpleName() + "." + codeUnit.getName();
    }

    /** Not a repository itself. Spring Data implements its methods in each repository that extends it. */
    private interface KeyQueries {

        void deleteAllByLabel(String label);

        @Query("SELECT COUNT(key) FROM UserSshPublicKey key WHERE key.label = :#{T(de.tum.cit.aet.artemis.account.domain.User).IRIS_BOT_LOGIN}")
        long countForBotInParent();
    }

    /** Implemented by our own code, not by Spring Data. */
    private interface KeyFragment {

        void deleteInFragment(long keyId);
    }

    private static class KeyFragmentImpl implements KeyFragment {

        @Override
        public void deleteInFragment(long keyId) {
        }
    }

    private interface RedeclaringKeyRepository extends ArtemisJpaRepository<UserSshPublicKey, Long>, KeyQueries {

        @Override
        void delete(UserSshPublicKey key);

        @Override
        @Modifying
        @Query("DELETE FROM UserSshPublicKey key WHERE key.id = :keyId")
        void deleteById(Long keyId);

        @Override
        default void deleteAll() {
            deleteAllInBatch();
        }
    }

    private interface KeyRepository extends ArtemisJpaRepository<UserSshPublicKey, Long>, JpaSpecificationExecutor<UserSshPublicKey>, KeyQueries, KeyFragment {

        @Modifying
        void deleteAllByUserId(long userId);

        @Modifying
        @Query("DELETE FROM UserSshPublicKey key WHERE key.id = :keyId")
        void deleteKey(long keyId);

        @Query("SELECT COUNT(key) FROM UserSshPublicKey key WHERE key.label = :#{T(de.tum.cit.aet.artemis.account.domain.User).IRIS_BOT_LOGIN}")
        long countForBot();
    }

    private interface CourseRepository extends ArtemisJpaRepository<Course, Long> {
    }

    @SuppressWarnings("unused")
    private static class ExampleService {

        private KeyRepository keyRepository;

        private RedeclaringKeyRepository redeclaringKeyRepository;

        private CourseRepository courseRepository;

        void deleteKey() {
            keyRepository.deleteById(1L);
        }

        void deleteKeyByReference() {
            keyRepository.findById(1L).ifPresent(keyRepository::delete);
        }

        void deleteKeyWithQuery() {
            keyRepository.deleteKey(1L);
            keyRepository.deleteAllByIdInBatch(Set.of(1L));
        }

        void deleteRedeclared(UserSshPublicKey key) {
            redeclaringKeyRepository.delete(key);
        }

        void deleteRedeclaredByReference() {
            redeclaringKeyRepository.findById(1L).ifPresent(redeclaringKeyRepository::delete);
        }

        void deleteRedeclaredWithQuery() {
            redeclaringKeyRepository.deleteById(1L);
        }

        void deleteWithSpecification(DeleteSpecification<UserSshPublicKey> specification, PredicateSpecification<UserSshPublicKey> predicate) {
            keyRepository.delete(specification);
            keyRepository.delete(predicate);
        }

        void deleteWithDefaultMethod() {
            redeclaringKeyRepository.deleteAll();
        }

        <T> void deleteInGenericCode(ArtemisJpaRepository<T, Long> repository) {
            repository.deleteAllById(Set.of(1L));
        }

        void deleteCourse() {
            courseRepository.deleteById(1L);
        }

        void deleteCourseByReference() {
            courseRepository.findById(1L).ifPresent(courseRepository::delete);
        }
    }
}
