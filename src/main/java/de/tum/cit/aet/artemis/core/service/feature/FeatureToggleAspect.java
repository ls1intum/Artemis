package de.tum.cit.aet.artemis.core.service.feature;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static de.tum.cit.aet.artemis.core.security.annotations.AnnotationUtils.getAnnotations;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.beans.factory.ObjectFactory;
import org.springframework.context.annotation.Lazy;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.annotations.RuntimeAnnotationAdvisor;

@Profile(PROFILE_CORE)
@Component
@Lazy
public class FeatureToggleAspect extends RuntimeAnnotationAdvisor {

    private final ObjectFactory<FeatureToggleService> featureToggleService;

    public FeatureToggleAspect(ObjectFactory<FeatureToggleService> featureToggleService) {
        super(FeatureToggle.class, FEATURE_TOGGLE_ORDER);
        this.featureToggleService = featureToggleService;
    }

    @Override
    protected void check(Method method, Object[] arguments) {
        List<FeatureToggle> featureToggleAnnotations = getAnnotations(FeatureToggle.class, method);
        Stream<Feature> features = featureToggleAnnotations.stream().flatMap(featureToggle -> Arrays.stream(featureToggle.value()));
        if (!features.allMatch(featureToggleService.getObject()::isFeatureEnabled)) {
            throw new AccessForbiddenException();
        }
    }
}
