package de.tum.cit.aet.artemis.core.config.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springdoc.core.fn.RouterOperation;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;

import de.tum.cit.aet.artemis.core.web.annotation.QueryMapping;
import de.tum.cit.aet.artemis.core.web.annotation.QueryOrPostMapping;
import io.swagger.v3.oas.models.Operation;

class QueryMethodCustomizerTest {

    private final QueryMethodCustomizer customizer = new QueryMethodCustomizer();

    @Test
    void shouldDocumentQueryAsPostWithExtension() throws NoSuchMethodException {
        for (String handler : new String[] { "query", "queryOrPost" }) {
            assertThat(documentedMethods(handler, RequestMethod.QUERY)).containsExactly(RequestMethod.POST);
            assertThat(customizer.customize(new Operation(), handlerMethod(handler)).getExtensions()).containsEntry("x-http-method", "QUERY");
        }
    }

    @Test
    void shouldNotChangeOtherMethods() throws NoSuchMethodException {
        assertThat(documentedMethods("post", RequestMethod.POST)).containsExactly(RequestMethod.POST);
        assertThat(customizer.customize(new Operation(), handlerMethod("post")).getExtensions()).isNull();
    }

    private RequestMethod[] documentedMethods(String handler, RequestMethod method) throws NoSuchMethodException {
        RouterOperation routerOperation = new RouterOperation("/example", new RequestMethod[] { method }, null, null, null, null, null);
        return customizer.customize(routerOperation, handlerMethod(handler)).getMethods();
    }

    private static HandlerMethod handlerMethod(String name) throws NoSuchMethodException {
        return new HandlerMethod(new ExampleResource(), name);
    }

    private static class ExampleResource {

        @QueryMapping("query")
        public void query() {
        }

        @QueryOrPostMapping("query-or-post")
        public void queryOrPost() {
        }

        @PostMapping("post")
        public void post() {
        }
    }
}
