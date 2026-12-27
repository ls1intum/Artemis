package de.tum.cit.aet.artemis.core.util.junit_extensions;

import org.jspecify.annotations.NonNull;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestContext;
import org.springframework.test.context.bean.override.mockito.MockReset;
import org.springframework.test.context.bean.override.mockito.MockitoResetTestExecutionListener;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Resets the beans that {@code @MockitoBean} and {@code @MockitoSpyBean} replaced, without searching for them.
 * <p>
 * Spring keeps a list of these beans. Its own listener additionally looks at every bean of the context, before and after each test, to find mocks that were created in another way.
 * Our contexts have several thousand beans and no such mocks, but the search took five percent of the time of the integration tests.
 */
class TrackedMocksResetListener extends MockitoResetTestExecutionListener {

    /** The list is not public. Without it, because Spring renamed it or because a context replaces no bean, every test of the context fails here. */
    private static final String TRACKED_MOCKS = "org.springframework.test.context.bean.override.mockito.MockBeans";

    @Override
    public void beforeTestMethod(@NonNull TestContext testContext) {
        resetMocks(testContext, MockReset.BEFORE);
    }

    @Override
    public void afterTestMethod(@NonNull TestContext testContext) {
        resetMocks(testContext, MockReset.AFTER);
    }

    private static void resetMocks(TestContext testContext, MockReset reset) {
        ApplicationContext context = testContext.getApplicationContext();
        ReflectionTestUtils.invokeMethod(context.getBean(TRACKED_MOCKS), "resetAll", reset);
    }
}
