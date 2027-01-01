package de.tum.cit.aet.artemis.core.config.openapi;

import java.util.Arrays;

import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.customizers.RouterOperationCustomizer;
import org.springdoc.core.fn.RouterOperation;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;

import io.swagger.v3.oas.models.Operation;

/**
 * Documents handlers of the HTTP method {@code QUERY}, which OpenAPI 3.1 cannot describe and springdoc therefore leaves out. The operation is listed as {@code post}, the only
 * other method with a body that fits, and carries {@code x-http-method: QUERY}. The generator of the client reads this extension and sends {@code QUERY}.
 */
public class QueryMethodCustomizer implements RouterOperationCustomizer, OperationCustomizer {

    /** The extension that names the HTTP method a client has to send. */
    public static final String HTTP_METHOD_EXTENSION = "x-http-method";

    @Override
    public RouterOperation customize(RouterOperation routerOperation, HandlerMethod handlerMethod) {
        if (acceptsQuery(handlerMethod)) {
            routerOperation.setMethods(new RequestMethod[] { RequestMethod.POST });
        }
        return routerOperation;
    }

    @Override
    public Operation customize(Operation operation, HandlerMethod handlerMethod) {
        if (acceptsQuery(handlerMethod)) {
            operation.addExtension(HTTP_METHOD_EXTENSION, RequestMethod.QUERY.name());
        }
        return operation;
    }

    private static boolean acceptsQuery(HandlerMethod handlerMethod) {
        RequestMapping mapping = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getMethod(), RequestMapping.class);
        return mapping != null && Arrays.asList(mapping.method()).contains(RequestMethod.QUERY);
    }
}
