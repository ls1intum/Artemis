package de.tum.cit.aet.artemis.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;

import de.tum.cit.aet.artemis.core.dto.MarkdownRenderRequestDTO;
import de.tum.cit.aet.artemis.core.dto.MarkdownRenderRequestDTO.MarkdownTextDTO;
import de.tum.cit.aet.artemis.core.dto.RenderedMarkdownDTO;
import de.tum.cit.aet.artemis.core.service.markdown.MarkdownFormat;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class MarkdownRenderingIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "markdownrendering";

    private static final String URL = "/api/core/markdown/render";

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 0);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRenderTextsInTheirOrder() throws Exception {
        var body = new MarkdownRenderRequestDTO(List.of(new MarkdownTextDTO("**a**", MarkdownFormat.STANDARD), new MarkdownTextDTO(" ", MarkdownFormat.STANDARD),
                new MarkdownTextDTO("b\nc", MarkdownFormat.LINE_BREAKS)), false, "de");

        List<RenderedMarkdownDTO> rendered = request.postListWithResponseBody(URL, body, RenderedMarkdownDTO.class, HttpStatus.OK);

        assertThat(rendered).hasSize(3).allMatch(RenderedMarkdownDTO::complete);
        assertThat(rendered.getFirst().html()).isEqualTo("<p><strong>a</strong></p>");
        assertThat(rendered.get(1).html()).isNullOrEmpty();
        assertThat(rendered.getLast().html()).contains("<br>");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void shouldRejectARequestWithoutTexts() throws Exception {
        request.postWithoutLocation(URL, new MarkdownRenderRequestDTO(List.of(), false, "en"), HttpStatus.BAD_REQUEST, null);
    }

    @Test
    @WithAnonymousUser
    void shouldRejectAReaderWhoIsNotSignedIn() throws Exception {
        request.postWithoutLocation(URL, new MarkdownRenderRequestDTO(List.of(new MarkdownTextDTO("a", MarkdownFormat.STANDARD)), false, "en"), HttpStatus.UNAUTHORIZED, null);
    }
}
