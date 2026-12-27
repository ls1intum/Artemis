package de.tum.cit.aet.artemis.core.util.junit_extensions;

import java.util.List;

import org.jspecify.annotations.NonNull;
import org.springframework.boot.test.context.SpringBootTestContextBootstrapper;
import org.springframework.test.context.TestExecutionListener;
import org.springframework.test.context.bean.override.mockito.MockitoResetTestExecutionListener;

/**
 * Prepares the tests like {@link SpringBootTestContextBootstrapper}, but lets {@link TrackedMocksResetListener} reset the mocks.
 */
public class TrackedMocksBootstrapper extends SpringBootTestContextBootstrapper {

    @Override
    protected @NonNull List<TestExecutionListener> getDefaultTestExecutionListeners() {
        return super.getDefaultTestExecutionListeners().stream().map(listener -> listener instanceof MockitoResetTestExecutionListener ? new TrackedMocksResetListener() : listener)
                .toList();
    }
}
