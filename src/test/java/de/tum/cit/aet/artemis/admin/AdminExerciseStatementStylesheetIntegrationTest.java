package de.tum.cit.aet.artemis.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentBatchTest;

class AdminExerciseStatementStylesheetIntegrationTest extends AbstractSpringIntegrationIndependentBatchTest {

    private static final String TEST_PREFIX = "exercisestatementstylesheet";

    private static final String ENDPOINT = "/api/admin/exercise-statement-stylesheet";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void publicStylesheetSupportsContentRevalidation() throws Exception {
        String publicPath = "/public/exercise-statement.css";
        var response = mockMvc.perform(get(publicPath)).andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(header().exists(HttpHeaders.ETAG)).andExpect(header().doesNotExist(HttpHeaders.LAST_MODIFIED)).andReturn().getResponse();
        mockMvc.perform(get(publicPath).header(HttpHeaders.IF_NONE_MATCH, response.getHeader(HttpHeaders.ETAG))).andExpect(status().isNotModified())
                .andExpect(content().string(""));
        mockMvc.perform(get("/public/content/github-markdown.css")).andExpect(status().isOk()).andExpect(header().exists(HttpHeaders.LAST_MODIFIED));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void adminCanReadStylesheetAndMustSupplyRevisionToUpdateIt() throws Exception {
        userUtilService.addAdmin(TEST_PREFIX);
        mockMvc.perform(get(ENDPOINT)).andExpect(status().isOk()).andExpect(jsonPath("$.css").isString()).andExpect(jsonPath("$.revision").isString())
                .andExpect(jsonPath("$.writable").isBoolean());
        mockMvc.perform(put(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content("{\"css\":\"\"}")).andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(roles = "INSTRUCTOR")
    void instructorCannotReadOrUpdateStylesheet() throws Exception {
        mockMvc.perform(get(ENDPOINT)).andExpect(status().isForbidden());
        mockMvc.perform(put(ENDPOINT).contentType(MediaType.APPLICATION_JSON).content("{\"css\":\"\",\"revision\":\"old\"}")).andExpect(status().isForbidden());
    }
}
