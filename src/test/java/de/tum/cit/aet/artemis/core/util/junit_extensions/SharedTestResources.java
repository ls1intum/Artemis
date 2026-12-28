package de.tum.cit.aet.artemis.core.util.junit_extensions;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.eclipse.jgit.util.FS;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.TestPlan;

import de.tum.cit.aet.artemis.shared.TestDatabaseServer;
import de.tum.cit.aet.artemis.shared.WeaviateTestContainerFactory;
import de.tum.cit.aet.artemis.shared.base.AbstractArtemisIntegrationTest;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationJenkinsLocalVCTestBase;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationLocalCILocalVCTestBase;

/**
 * Prepares what the integration tests of a run share, while the first Spring context is still starting. Whoever needs one of these resources first would otherwise wait for it.
 */
final class SharedTestResources {

    private static final List<Class<?>> TESTS_WITH_WEAVIATE = List.of(AbstractSpringIntegrationIndependentTest.class, AbstractSpringIntegrationJenkinsLocalVCTestBase.class,
            AbstractSpringIntegrationLocalCILocalVCTestBase.class);

    private SharedTestResources() {
    }

    /**
     * Starts the preparation in the background. Runs without integration tests, such as those of single unit tests, need nothing and start nothing.
     *
     * @param testPlan the tests that are about to run
     */
    static void prepareInBackground(TestPlan testPlan) {
        List<Class<?>> integrationTests = testPlan.getRoots().stream().flatMap(root -> testPlan.getDescendants(root).stream()).<Class<?>>mapMulti((identifier, integrationTest) -> {
            if (identifier.getSource().orElse(null) instanceof ClassSource source && AbstractArtemisIntegrationTest.class.isAssignableFrom(source.getJavaClass())) {
                integrationTest.accept(source.getJavaClass());
            }
        }).toList();
        if (integrationTests.isEmpty()) {
            return;
        }
        TestDatabaseServer.start(TestDatabaseServer.Type.valueOf(System.getProperty(TestDatabaseServer.TYPE_PROPERTY, TestDatabaseServer.Type.POSTGRES.name())));
        if (integrationTests.stream().anyMatch(testClass -> TESTS_WITH_WEAVIATE.stream().anyMatch(base -> base.isAssignableFrom(testClass)))) {
            CompletableFuture.runAsync(WeaviateTestContainerFactory::getContainer);
        }
        // JGit measures the resolution of the file timestamps before its first operation on a disk, which takes three seconds. Temporary folders can be on another disk.
        for (Path folder : List.of(Path.of("build").toAbsolutePath(), Path.of(System.getProperty("java.io.tmpdir")))) {
            CompletableFuture.runAsync(() -> FS.getFileStoreAttributes(folder));
        }
    }
}
