package de.tum.cit.aet.artemis.buildagent.service;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Shortens the waits of 5, 15 and 30 seconds between two attempts of the build agent to clone a repository.
 * <p>
 * A build can still run when its test ends and the repositories of the test are deleted. With the real waits, its attempts to clone them would occupy the only build slot of
 * the context for almost a minute, and a later test that waits for its own build would run into its timeout.
 */
public class ShortCloneRetryWaits implements BeanPostProcessor {

    private static final int DIVISOR = 100;

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof BuildJobExecutionService) {
            ReflectionTestUtils.setField(bean, "cloneRetryWait", (BuildJobExecutionService.CloneRetryWait) delay -> Thread.sleep(delay.dividedBy(DIVISOR)));
        }
        return bean;
    }
}
