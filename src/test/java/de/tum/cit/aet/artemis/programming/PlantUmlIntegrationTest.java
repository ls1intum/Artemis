package de.tum.cit.aet.artemis.programming;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.util.LinkedMultiValueMap;

import de.tum.cit.aet.artemis.core.connector.MockRestClientServers;

class PlantUmlIntegrationTest extends AbstractProgrammingIntegrationIndependentTest {

    private static final String TEST_PREFIX = "plantumlintegration";

    private static final String SOURCE = "@startuml\nAlice -> Bob: Hello\n@enduml";

    @Autowired
    private MockRestClientServers servers;

    private MockRestServiceServer renderer;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
        renderer = servers.serverOf("plantUmlRestClient");
    }

    @AfterEach
    void verifyRendererCalls() {
        try {
            renderer.verify();
        }
        finally {
            renderer.reset();
        }
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void generatePng_asStudent_success() throws Exception {
        byte[] png = { (byte) 0x89, 'P', 'N', 'G' };
        renderer.expect(requestTo("http://plantuml.invalid/render/png")).andExpect(method(HttpMethod.POST)).andExpect(jsonPath("$.source").value(SOURCE))
                .andExpect(jsonPath("$.dark").value(false)).andRespond(withSuccess(png, MediaType.IMAGE_PNG));

        var params = new LinkedMultiValueMap<String, String>();
        params.set("plantuml", SOURCE);
        assertThat(request.getPng("/api/programming/plantuml/png", HttpStatus.OK, params)).isEqualTo(png);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void generateSvg_asStudent_success() throws Exception {
        String svg = "<svg><text>Grüße</text></svg>";
        renderer.expect(requestTo("http://plantuml.invalid/render/svg")).andExpect(method(HttpMethod.POST)).andExpect(jsonPath("$.source").value(SOURCE))
                .andExpect(jsonPath("$.dark").value(true)).andRespond(withSuccess(svg, MediaType.parseMediaType("image/svg+xml;charset=UTF-8")));

        var params = new LinkedMultiValueMap<String, String>();
        params.set("plantuml", SOURCE);
        params.set("useDarkTheme", "true");
        assertThat(request.get("/api/programming/plantuml/svg", HttpStatus.OK, String.class, params)).isEqualTo(svg);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void generateSvg_asStudent_error() throws Exception {
        var params = new LinkedMultiValueMap<String, String>();
        params.set("plantuml", "");
        request.get("/api/programming/plantuml/svg", HttpStatus.INTERNAL_SERVER_ERROR, String.class, params);

        params.set("plantuml", "a".repeat(10_001));
        request.get("/api/programming/plantuml/svg", HttpStatus.INTERNAL_SERVER_ERROR, String.class, params);
    }

    @ParameterizedTest
    @ValueSource(strings = { "!$count = 3", "  !while $count > 0", "!procedure $draw()", "!function $name()", "!foreach $item in $items", "!include other.puml",
            "!define NAME value", "!IF %true()", "/'c'/!$count = 3", "/' a\n comment '/ !$count = 3", "\u00A0!$count = 3", "Alice -> Bob : /'\n!$count = 3\n'/", "/'/ !$count = 3",
            "Alice -> Bob : /' x\n/' y '/ !$count = 3", "'/\n/'/ !$count = 3" })
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void generateSvg_withUnsupportedDirective_isRefused(String directive) throws Exception {
        var params = new LinkedMultiValueMap<String, String>();
        params.set("plantuml", "@startuml\n" + directive + "\nclass Person\n@enduml");
        request.get("/api/programming/plantuml/svg", HttpStatus.BAD_REQUEST, String.class, params);
        request.get("/api/programming/plantuml/png", HttpStatus.BAD_REQUEST, byte[].class, params);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void generateSvg_withPragmaAndExclamationMarkInText_isRendered() throws Exception {
        String source = "@startuml\n!pragma layout smetana\n/' a comment '/\nclass Person\nnote right of Person : Hello!\n@enduml";
        String svg = "<svg><text>Person</text></svg>";
        renderer.expect(requestTo("http://plantuml.invalid/render/svg")).andExpect(method(HttpMethod.POST)).andExpect(jsonPath("$.source").value(source))
                .andRespond(withSuccess(svg, MediaType.parseMediaType("image/svg+xml;charset=UTF-8")));

        var params = new LinkedMultiValueMap<String, String>();
        params.set("plantuml", source);
        assertThat(request.get("/api/programming/plantuml/svg", HttpStatus.OK, String.class, params)).isEqualTo(svg);
    }
}
