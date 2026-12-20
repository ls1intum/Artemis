package de.tum.cit.aet.artemis.shared.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.describe;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClass;

import de.tum.cit.aet.artemis.buildagent.service.BuildJobContainerService;
import de.tum.cit.aet.artemis.buildagent.service.runner.KubernetesBuildArchiveService;
import de.tum.cit.aet.artemis.hyperion.service.worker.toolchain.javagradle.workspace.WorkspaceArchive;

class TarArchiveArchitectureTest extends AbstractArchitectureTest {

    // Archive behavior is covered by BuildJobContainerServiceTest, KubernetesBuildArchiveServiceTest and WorkspaceArchiveTest, respectively.
    private static final List<Class<?>> ARCHIVE_WRITERS = List.of(BuildJobContainerService.class, KubernetesBuildArchiveService.class, WorkspaceArchive.class);

    @Test
    void onlyReviewedArchiveWritersUseTarOutput() {
        noClasses().that(describe("are outside the reviewed archive writers", TarArchiveArchitectureTest::isOutsideReviewedWriters)).should().dependOnClassesThat()
                .haveFullyQualifiedName(TarArchiveOutputStream.class.getName())
                .because("new TAR archive writers need a security review and a regression test that checks for contents from outside the source directory")
                .check(productionClasses);
    }

    private static boolean isOutsideReviewedWriters(JavaClass javaClass) {
        return ARCHIVE_WRITERS.stream().noneMatch(writer -> isWriterOrNestedClass(javaClass.getName(), writer));
    }

    @Test
    void everyAllowedWriterStillUsesTarOutput() {
        for (Class<?> writer : ARCHIVE_WRITERS) {
            assertThat(productionClasses.contain(writer)).as("%s is an Artemis production class", writer.getName()).isTrue();
            boolean usesTarOutput = productionClasses.stream().filter(javaClass -> isWriterOrNestedClass(javaClass.getName(), writer))
                    .flatMap(javaClass -> javaClass.getDirectDependenciesFromSelf().stream())
                    .anyMatch(dependency -> dependency.getTargetClass().isEquivalentTo(TarArchiveOutputStream.class));
            assertThat(usesTarOutput).as("%s still needs its TAR output allowance", writer.getName()).isTrue();
        }
    }

    private static boolean isWriterOrNestedClass(String className, Class<?> writer) {
        return className.equals(writer.getName()) || className.startsWith(writer.getName() + "$");
    }
}
