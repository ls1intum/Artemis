package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class DatabaseConfigurationTest extends AbstractSpringIntegrationIndependentTest {

    @Autowired
    private ApplicationContext applicationContext;

    @Test
    void repositoryFactoriesCanResolveTheSameQueryEnhancerSelectorByType() {
        var selectorType = DatabaseConfiguration.class.getAnnotation(EnableJpaRepositories.class).queryEnhancerSelector();
        var selectors = applicationContext.getBeanProvider(selectorType);
        assertThat(selectors.getIfAvailable()).isInstanceOf(StaticQueryEnhancerSelector.class).isSameAs(selectors.getObject());
    }
}
