package de.tum.cit.aet.artemis.shared.architecture.module;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;

import de.tum.cit.aet.artemis.shared.architecture.AbstractArchitectureTest;

public abstract class AbstractModuleTestArchitectureTest extends AbstractArchitectureTest implements ModuleArchitectureTest {

    protected abstract Set<Class<?>> getAbstractModuleIntegrationTestClasses();

    @Test
    void integrationTestsShouldExtendAbstractModuleIntegrationTest() {
        // allowEmptyShould(true): the rule is "if there are IntegrationTest classes, they must extend X" —
        // a module with no integration tests yet (a freshly extracted module before its tests are added)
        // is still allowed.
        classesOfThisModuleThat().haveSimpleNameEndingWith("IntegrationTest").should().beAssignableTo(isAssignableToAnyAllowedClass(getAbstractModuleIntegrationTestClasses()))
                .allowEmptyShould(true).because("All integration tests should extend any of %s".formatted(getAbstractModuleIntegrationTestClasses())).check(testClasses);
    }

    private static DescribedPredicate<JavaClass> isAssignableToAnyAllowedClass(Iterable<Class<?>> allowedClasses) {
        return new DescribedPredicate<>(stringifyClasses(allowedClasses)) {

            @Override
            public boolean test(JavaClass javaClass) {
                for (Class<?> allowedClass : allowedClasses) {
                    if (javaClass.isAssignableTo(allowedClass)) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    private static String stringifyClasses(Iterable<Class<?>> classes) {
        StringBuilder stringBuilder = new StringBuilder();
        for (Class<?> clazz : classes) {
            stringBuilder.append(clazz.getSimpleName()).append(", ");
        }
        return stringBuilder.substring(0, stringBuilder.length() - 2);
    }
}
