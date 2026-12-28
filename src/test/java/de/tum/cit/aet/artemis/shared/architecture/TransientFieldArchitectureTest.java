package de.tum.cit.aet.artemis.shared.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.Transient;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaField;
import com.tngtech.archunit.core.domain.JavaModifier;

/**
 * Entities have no fields that are not stored.
 * <p>
 * Nothing shows whether such a field is filled: the same getter returns a value after one query and nothing after another. A service returns a value that it calculates or
 * loads in a record, and the DTO factory takes it as an argument.
 */
class TransientFieldArchitectureTest extends AbstractArchitectureTest {

    /**
     * Spring Data asks these entities whether they are new. They have assigned ids, so without this field it would load each row before the insert.
     */
    private static final List<String> NEW_FLAGS = List.of("AssignedIdNotificationEntity.isNew", "UserCourseNotificationSettingSpecification.isNew");

    @Test
    void entitiesStoreEachOfTheirFields() {
        List<String> notStored = productionClasses.stream().filter(TransientFieldArchitectureTest::isMapped).flatMap(type -> type.getFields().stream())
                .filter(TransientFieldArchitectureTest::isNotStored).map(field -> field.getOwner().getSimpleName() + "." + field.getName()).toList();
        assertThat(notStored).as("Return the value from the service in a record and pass it to the DTO factory. See the database guideline.")
                .containsExactlyInAnyOrderElementsOf(NEW_FLAGS);
    }

    private static boolean isMapped(JavaClass type) {
        return type.isAnnotatedWith(Entity.class) || type.isAnnotatedWith(MappedSuperclass.class) || type.isAnnotatedWith(Embeddable.class);
    }

    private static boolean isNotStored(JavaField field) {
        return field.isAnnotatedWith(Transient.class) || field.getModifiers().contains(JavaModifier.TRANSIENT) && !field.getModifiers().contains(JavaModifier.STATIC);
    }
}
