package de.tum.cit.aet.artemis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class SecurityTxtIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    /**
     * Researchers read the file without an account, so it has to be reachable anonymously, as plain text and at the location the RFC fixes.
     */
    @Test
    void testSecurityTxtIsPublicPlainText() throws Exception {
        var response = request.performMvcRequest(get("/.well-known/security.txt")).andExpect(status().isOk()).andReturn().getResponse();

        assertThat(response.getHeader(HttpHeaders.CONTENT_TYPE)).startsWith("text/plain").containsIgnoringCase("charset=UTF-8");
        assertThat(response.getContentAsString()).contains("Contact: mailto:").contains("Expires: ").contains("Preferred-Languages: en, de");
    }
}
