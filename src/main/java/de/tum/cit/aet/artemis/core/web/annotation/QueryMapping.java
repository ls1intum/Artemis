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
 * Maps HTTP {@code QUERY} requests (RFC 10008) to a handler that only reads but needs a request body, for example for a search with many filters. Like a {@code GET}, such a
 * request must not change anything. Use {@code @GetMapping} if the input fits into the path and the query parameters.
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@RequestMapping(method = RequestMethod.QUERY)
public @interface QueryMapping {

    /**
     * @return the paths of the endpoint, see {@link RequestMapping#value()}
     */
    @AliasFor(annotation = RequestMapping.class)
    String[] value() default {};

    /**
     * @return the media types of the response, see {@link RequestMapping#produces()}
     */
    @AliasFor(annotation = RequestMapping.class)
    String[] produces() default {};
}
