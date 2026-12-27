package de.tum.cit.aet.artemis.atlas.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.atlas.service.practice.selection.PracticeQuestionSelectionStrategy;
import de.tum.cit.aet.artemis.shared.architecture.AbstractArchitectureTest;

/**
 * Keeps the strategies that select practice quiz questions pure.
 * <p>
 * A strategy works only on the input {@code PracticeQuizService} builds for it. The service decides what is loaded, so a strategy that
 * reached for a Spring bean, a repository or the database would bypass that and could no longer be tested or replaced on its own.
 */
class AtlasPracticeSelectionArchitectureTest extends AbstractArchitectureTest {

    private static final String SELECTION_PACKAGE = ARTEMIS_PACKAGE + ".atlas.service.practice.selection..";

    @Test
    void selectionClassesDoNotUseSpringOrPersistence() {
        noClasses().that().resideInAPackage(SELECTION_PACKAGE).should().dependOnClassesThat()
                .resideInAnyPackage("org.springframework..", "jakarta.persistence..", "org.hibernate..", "java.sql..", "javax.sql..", "..repository..")
                .because("practice question selection strategies are pure and receive everything they need in their input").check(productionClasses);
    }

    @Test
    void selectionStrategiesResideInSelectionPackage() {
        classes().that().implement(PracticeQuestionSelectionStrategy.class).should().resideInAPackage(SELECTION_PACKAGE)
                .because("the purity rule only covers the selection package").check(productionClasses);
    }
}
