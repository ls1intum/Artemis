package de.tum.cit.aet.artemis.core.aspects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.security.access.AccessDeniedException;

import de.tum.cit.aet.artemis.core.exception.AccessForbiddenException;
import de.tum.cit.aet.artemis.core.security.Role;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceAtLeastInstructorInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceRoleInCourse;
import de.tum.cit.aet.artemis.core.security.annotations.enforceRoleInCourse.EnforceRoleInCourseAspect;
import de.tum.cit.aet.artemis.core.service.AuthorizationCheckService;
import de.tum.cit.aet.artemis.core.service.feature.Feature;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggle;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleAspect;
import de.tum.cit.aet.artemis.core.service.feature.FeatureToggleService;

class RuntimeAnnotationAdvisorTest {

    private final AuthorizationCheckService authorization = mock();

    private final FeatureToggleService features = mock();

    @Retention(RetentionPolicy.RUNTIME)
    @FeatureToggle(Feature.Exports)
    @interface RequiresExports {
    }

    interface Operations {

        @EnforceAtLeastInstructorInCourse(resourceIdFieldName = "id")
        String byInterface(long id);

        String byImplementation(long id);
    }

    static class Implementation implements Operations {

        @Override
        @EnforceRoleInCourse(value = Role.STUDENT, resourceIdFieldName = "id")
        public String byInterface(long id) {
            return "allowed";
        }

        @Override
        @RequiresExports
        public String byImplementation(long id) {
            return "allowed";
        }
    }

    @EnforceRoleInCourse(Role.STUDENT)
    @FeatureToggle(Feature.Science)
    static class Parent {

        @RequiresExports
        @EnforceAtLeastInstructorInCourse(resourceIdFieldName = "id")
        public String combined(long id) {
            return "allowed";
        }

        public String byClass(long courseId) {
            return "allowed";
        }

        public String missingId() {
            return "unreachable";
        }
    }

    static class Child extends Parent {
    }

    private ProxyFactory factory(Object target) {
        ProxyFactory factory = new ProxyFactory(target);
        List<Advisor> advisors = new ArrayList<>(List.of(new EnforceRoleInCourseAspect(() -> authorization), new FeatureToggleAspect(() -> features)));
        AnnotationAwareOrderComparator.sort(advisors);
        advisors.forEach(factory::addAdvisor);
        return factory;
    }

    @Test
    void checksRunBeforeAdvisorsWithoutAnOrderAndFeatureTogglesBeforeRoles() {
        Ordered withoutOrder = () -> Ordered.LOWEST_PRECEDENCE;
        EnforceRoleInCourseAspect roleCheck = new EnforceRoleInCourseAspect(() -> authorization);
        FeatureToggleAspect featureToggle = new FeatureToggleAspect(() -> features);

        List<Object> advisors = new ArrayList<>(List.of(withoutOrder, roleCheck, featureToggle));
        AnnotationAwareOrderComparator.sort(advisors);

        assertThat(advisors).containsExactly(featureToggle, roleCheck, withoutOrder);
    }

    @Test
    void classProxyChecksInheritedMethodsClassAndComposedMethodAnnotations() {
        Child proxy = (Child) factory(new Child()).getProxy();
        when(features.isFeatureEnabled(Feature.Science)).thenReturn(true);
        assertThat(proxy.byClass(7)).isEqualTo("allowed");
        verify(authorization).checkIsAtLeastRoleInCourseElseThrow(Role.STUDENT, 7);

        assertThatThrownBy(() -> proxy.combined(8)).isInstanceOf(AccessForbiddenException.class);
        when(features.isFeatureEnabled(Feature.Exports)).thenReturn(true);
        assertThat(proxy.combined(9)).isEqualTo("allowed");
        verify(authorization).checkIsAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, 9);

        doThrow(new AccessDeniedException("denied")).when(authorization).checkIsAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, 10);
        assertThatThrownBy(() -> proxy.combined(10)).isInstanceOf(AccessDeniedException.class);

        when(features.isFeatureEnabled(Feature.Science)).thenReturn(false);
        assertThatThrownBy(() -> proxy.combined(11)).isInstanceOf(AccessForbiddenException.class);
        verify(authorization, never()).checkIsAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, 11);

        when(features.isFeatureEnabled(Feature.Science)).thenReturn(true);
        assertThatThrownBy(proxy::missingId).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void interfaceProxyChecksBothInterfaceAndImplementationAnnotations() {
        Operations proxy = (Operations) factory(new Implementation()).getProxy();
        doThrow(new AccessDeniedException("denied")).when(authorization).checkIsAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, 8);
        assertThatThrownBy(() -> proxy.byInterface(8)).isInstanceOf(AccessDeniedException.class);
        assertThat(proxy.byInterface(9)).isEqualTo("allowed");
        verify(authorization).checkIsAtLeastRoleInCourseElseThrow(Role.INSTRUCTOR, 9);

        assertThatThrownBy(() -> proxy.byImplementation(9)).isInstanceOf(AccessForbiddenException.class);
        when(features.isFeatureEnabled(Feature.Exports)).thenReturn(true);
        assertThat(proxy.byImplementation(9)).isEqualTo("allowed");
    }
}
