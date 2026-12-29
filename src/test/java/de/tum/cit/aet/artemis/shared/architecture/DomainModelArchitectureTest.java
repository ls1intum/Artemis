package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Type;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMember;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;

/**
 * Keeps the domain model to what is stored. A value that is calculated or loaded for one response, and the shape of that response, belong to a record outside of the model.
 * <p>
 * The domain model consists of all entities and of all classes in a {@code domain} package.
 */
class DomainModelArchitectureTest extends AbstractArchitectureTest {

    /** An enum names its values once for every DTO and JSON column that contains it. */
    private static final Set<String> ANNOTATIONS_FOR_ENUM_VALUES = Set.of("JsonProperty", "JsonValue", "JsonCreator");

    @Test
    void theDomainModelHasNoTransientFields() {
        assertThat(transientMembers(productionClasses)).as("Return the value from the service in a record and pass it to the DTO factory. See the database guideline.").isEmpty();
    }

    @Test
    void theDomainModelHasNoJsonAnnotations() {
        assertThat(typesWithJsonAnnotations(productionClasses)).as(
                "Put the annotations on the DTO, and a class that is only sent or received into a dto package. Only the content of a JSON column and enum values may have them.")
                .isEmpty();
    }

    @Test
    void theRulesFindEveryViolationInTheExamples() {
        JavaClasses examples = new ClassFileImporter().importClasses(ExampleEntity.class, ExampleEnum.class, ExampleEnumWithNames.class);
        assertThat(transientMembers(examples)).containsExactlyInAnyOrder("ExampleEntity.annotatedField", "ExampleEntity.fieldWithKeyword", "ExampleEntity.annotatedGetter");
        assertThat(typesWithJsonAnnotations(examples)).containsExactlyInAnyOrder("ExampleEntity", "ExampleEnum");
    }

    /** The annotation is forbidden everywhere. The Java keyword also has a meaning outside of the domain model, for example in an exception. */
    private static List<String> transientMembers(JavaClasses classes) {
        return classes.stream().flatMap(type -> type.getMembers().stream())
                .filter(member -> isAnnotatedAsTransient(member) || member.getModifiers().contains(JavaModifier.TRANSIENT) && isInDomainModel(member.getOwner()))
                .map(member -> member.getOwner().getSimpleName() + "." + member.getName()).toList();
    }

    private static boolean isAnnotatedAsTransient(JavaMember member) {
        return member.isAnnotatedWith(Transient.class) || member.isAnnotatedWith("org.springframework.data.annotation.Transient");
    }

    private static List<String> typesWithJsonAnnotations(JavaClasses classes) {
        Set<Class<?>> typesInJsonColumns = typesInJsonColumns();
        return classes.stream().filter(DomainModelArchitectureTest::isInDomainModel).filter(type -> isMapped(type) || !typesInJsonColumns.contains(type.reflect()))
                .filter(type -> !(type.isEnum() ? ANNOTATIONS_FOR_ENUM_VALUES : Set.of()).containsAll(jsonAnnotations(type))).map(JavaClass::getSimpleName).toList();
    }

    private static Set<String> jsonAnnotations(JavaClass type) {
        return type.getDirectDependenciesFromSelf().stream().map(dependency -> dependency.getTargetClass()).filter(JavaClass::isAnnotation)
                .filter(target -> target.getPackageName().matches("com\\.fasterxml\\.jackson\\.annotation|tools\\.jackson\\.databind\\.annotation")).map(JavaClass::getSimpleName)
                .collect(Collectors.toSet());
    }

    private static boolean isInDomainModel(JavaClass type) {
        return isMapped(type) || List.of(type.getPackageName().split("\\.")).contains("domain");
    }

    private static boolean isMapped(JavaClass type) {
        return type.isAnnotatedWith(Entity.class) || type.isAnnotatedWith(MappedSuperclass.class) || type.isAnnotatedWith(Embeddable.class);
    }

    /** All types that are part of the JSON in a column, including the implementations of an interface. */
    private static Set<Class<?>> typesInJsonColumns() {
        Set<Class<?>> types = new HashSet<>();
        Deque<Type> toVisit = new ArrayDeque<>(JsonColumnCompatibilityArchitectureTest.jsonColumnTypes().toList());
        while (!toVisit.isEmpty()) {
            JsonColumnCompatibilityArchitectureTest.rawTypesOf(toVisit.pop()).filter(type -> productionClasses.contain(type)).filter(types::add).forEach(type -> {
                Stream<Type> subtypes = productionClasses.get(type).getAllSubclasses().stream().map(JavaClass::reflect);
                Stream.concat(JsonColumnCompatibilityArchitectureTest.componentTypesOf(type), subtypes).forEach(toVisit::add);
            });
        }
        return types;
    }

    @MappedSuperclass
    private abstract static class ExampleEntity {

        @Transient
        private String annotatedField;

        private transient String fieldWithKeyword;

        @JsonProperty
        private String storedField;

        @Transient
        abstract String annotatedGetter();
    }

    @Embeddable
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    private enum ExampleEnum {
        FIRST
    }

    @Embeddable
    private enum ExampleEnumWithNames {
        @JsonProperty("first")
        FIRST
    }
}
