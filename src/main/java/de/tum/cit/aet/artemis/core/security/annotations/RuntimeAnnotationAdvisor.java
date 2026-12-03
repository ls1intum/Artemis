package de.tum.cit.aet.artemis.core.security.annotations;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import org.springframework.aop.MethodBeforeAdvice;
import org.springframework.aop.Pointcut;
import org.springframework.aop.PointcutAdvisor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcut;
import org.springframework.core.Ordered;

/**
 * Checks a runtime annotation on the declaring class or method, including a composed method annotation.
 * AspectJ's wildcard annotation expression reads class files to also find annotations with CLASS retention.
 * These checks read their annotation values through reflection, so only runtime annotations apply.
 * <p>
 * Advisors without an order, such as the remaining {@code @Aspect} classes, run at {@link Ordered#LOWEST_PRECEDENCE}, and equal precedence leaves their relative order
 * undefined. Every check therefore declares an order that places it after Spring Security's method security and before those advisors: the in-memory feature toggle
 * runs first, then the role check that queries the database.
 */
public abstract class RuntimeAnnotationAdvisor extends StaticMethodMatcherPointcut implements PointcutAdvisor, Ordered {

    /**
     * Order of the feature toggle check.
     */
    public static final int FEATURE_TOGGLE_ORDER = Ordered.LOWEST_PRECEDENCE - 1000;

    /**
     * Order of the role checks. They run after the feature toggle check, which needs no database access.
     */
    public static final int ROLE_CHECK_ORDER = FEATURE_TOGGLE_ORDER + 1;

    private final Class<? extends Annotation> annotationType;

    private final MethodBeforeAdvice advice;

    private final int order;

    protected RuntimeAnnotationAdvisor(Class<? extends Annotation> annotationType, int order) {
        this.annotationType = annotationType;
        this.order = order;
        this.advice = (method, arguments, target) -> {
            // A JDK proxy supplies its interface method. Preserve its declared constraint when both declarations are annotated.
            Method annotatedMethod = matchesDeclaration(method) ? method : AopUtils.getMostSpecificMethod(method, target.getClass());
            check(annotatedMethod, arguments);
        };
    }

    @Override
    public int getOrder() {
        return order;
    }

    @Override
    public Pointcut getPointcut() {
        return this;
    }

    @Override
    public MethodBeforeAdvice getAdvice() {
        return advice;
    }

    @Override
    public boolean matches(Method method, Class<?> targetClass) {
        if (matchesDeclaration(method)) {
            return true;
        }
        Method specificMethod = AopUtils.getMostSpecificMethod(method, targetClass);
        return !specificMethod.equals(method) && matchesDeclaration(specificMethod);
    }

    private boolean matchesDeclaration(Method method) {
        if (method.isAnnotationPresent(annotationType) || method.getDeclaringClass().isAnnotationPresent(annotationType)) {
            return true;
        }
        for (Annotation declared : method.getDeclaredAnnotations()) {
            if (declared.annotationType().isAnnotationPresent(annotationType)) {
                return true;
            }
        }
        return false;
    }

    protected abstract void check(Method method, Object[] arguments);
}
