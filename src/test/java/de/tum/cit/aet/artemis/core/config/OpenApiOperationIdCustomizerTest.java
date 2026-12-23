package de.tum.cit.aet.artemis.core.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.OperationCustomizer;

import de.tum.cit.aet.artemis.OpenAPIConfiguration;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;

class OpenApiOperationIdCustomizerTest {

    private final OpenAPIConfiguration configuration = new OpenAPIConfiguration();

    private final OperationCustomizer customizer = configuration.apiClassOperationIdCustomizer();

    @Test
    void prefixesTheOperationIdWithTheApiClassOfItsTag() {
        Operation operation = new Operation().operationId("create").addTagsItem("tutorial-group-free-period-resource");

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("TutorialGroupFreePeriod_create");
    }

    @Test
    void takesTheApiClassFromTheWordsOfACustomTag() {
        Operation operation = new Operation().operationId("search").addTagsItem("Global Search Resource");

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("GlobalSearch_search");
    }

    @Test
    void prefixesAnOperationOnlyOnceWhenSeveralHandlersShareIt() {
        // springdoc runs the customizer once for each handler of the same path and HTTP method, on one operation.
        Operation operation = new Operation().operationId("create").addTagsItem("tutorial-group-free-period-resource");
        customizer.customize(operation, null);

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("TutorialGroupFreePeriod_create");
    }

    @Test
    void leavesAnOperationWithoutTagUnchanged() {
        assertThat(customizer.customize(new Operation().operationId("create"), null).getOperationId()).isEqualTo("create");
        assertThat(customizer.customize(new Operation().operationId("create").tags(new ArrayList<>()), null).getOperationId()).isEqualTo("create");
    }

    @Test
    void leavesAnOperationWhoseTagIsTooShortForTheResourceSuffixUnchanged() {
        Operation operation = new Operation().operationId("create").addTagsItem("faq");

        assertThat(customizer.customize(operation, null).getOperationId()).isEqualTo("create");
    }

    @Test
    void namesTheOperationAfterTheTagLeftInTheSpecification() {
        Operation operation = new Operation().operationId("create").addTagsItem("tutorial-group-free-period-resource");
        OpenAPI openApi = new OpenAPI().paths(new Paths().addPathItem("/api/tutorialgroup/free-periods", new PathItem().post(operation)));

        customizer.customize(operation, null);
        configuration.schemaCustomizer().customise(openApi);

        // The generator names the client class TutorialGroupFreePeriodApi after the tag and drops the prefix from the method name.
        assertThat(operation.getTags()).isEqualTo(List.of("tutorial-group-free-period"));
        assertThat(operation.getOperationId()).isEqualTo("TutorialGroupFreePeriod_create");
    }
}
