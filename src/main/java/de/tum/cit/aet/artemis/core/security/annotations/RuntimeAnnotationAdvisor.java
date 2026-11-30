package de.tum.cit.aet.artemis.core.security.annotations;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

import org.springframework.aop.MethodBeforeAdvice;
import org.springframework.aop.Pointcut;
import org.springframework.aop.PointcutAdvisor;
import org.springframework.aop.support.AopUtils;
import org.springframework.aop.support.StaticMethodMatcherPointcut;

/**
 * Checks a runtime annotation on the declaring class or method, including a composed method annotation.
 * AspectJ's wildcard annotation expression reads class files to also find annotations with CLASS retention.
 * These checks read their annotation values through reflection, so only runtime annotations apply.
 */
public abstract class RuntimeAnnotationAdvisor extends StaticMethodMatcherPointcut implements PointcutAdvisor {

    private final Class<? extends Annotation> annotationType;

    private final MethodBeforeAdvice advice;

    protected RuntimeAnnotationAdvisor(Class<? extends Annotation> annotationType) {
        this.annotationType = annotationType;
        this.advice = (method, arguments, target) -> {
            // A JDK proxy supplies its interface method. Preserve its declared constraint when both declarations are annotated.
            Method annotatedMethod = matchesDeclaration(method) ? method : AopUtils.getMostSpecificMethod(method, target.getClass());
            check(annotatedMethod, arguments);
        };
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
