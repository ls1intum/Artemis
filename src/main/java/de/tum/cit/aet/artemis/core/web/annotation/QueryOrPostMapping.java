package de.tum.cit.aet.artemis.core.web.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.core.annotation.AliasFor;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

/**
 * Maps {@code QUERY} requests like {@link QueryMapping}, and also {@code POST} for released versions of the mobile apps and the VS Code extension that do not know {@code QUERY}
 * yet. Replace it with {@link QueryMapping} as soon as these versions are no longer supported. Do not use it for new endpoints.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@RequestMapping(method = { RequestMethod.QUERY, RequestMethod.POST })
public @interface QueryOrPostMapping {

    @AliasFor(annotation = RequestMapping.class)
    String[] value() default {};

    @AliasFor(annotation = RequestMapping.class)
    String[] produces() default {};
}
