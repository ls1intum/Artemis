package de.tum.cit.aet.artemis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.dto.health.ServiceHealthDTO;
import de.tum.cit.aet.artemis.core.dto.health.SystemHealthOverviewDTO;
import de.tum.cit.aet.artemis.core.service.health.SystemHealthService;
import de.tum.cit.aet.artemis.core.web.admin.AdminHealthResource;
import de.tum.cit.aet.artemis.shared.base.AbstractSpringIntegrationIndependentTest;

class AdminHealthIntegrationTest extends AbstractSpringIntegrationIndependentTest {

    private static final String TEST_PREFIX = "adminhealth";

    private static final String HEALTH_ENDPOINT = "/api/core/admin/health";

    @Autowired
    private JsonMapper jsonMapper;

    @BeforeEach
    void setUp() {
        userUtilService.addUsers(TEST_PREFIX, 1, 0, 0, 1);
        // the admin endpoints resolve the authenticated login against the database
        userUtilService.addAdmin(TEST_PREFIX);
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void administratorGetsTheGroupedOverviewWithTheDatabaseIdentified() throws Exception {
        SystemHealthOverviewDTO overview = request.get(HEALTH_ENDPOINT, HttpStatus.OK, SystemHealthOverviewDTO.class);

        assertThat(overview.status()).isIn("UP", "DEGRADED", "DOWN");
        assertThat(overview.serviceCount()).isEqualTo(overview.groups().stream().mapToInt(group -> group.services().size()).sum());
        ServiceHealthDTO database = overview.groups().stream().flatMap(group -> group.services().stream()).filter(service -> service.key().equals("db")).findFirst().orElseThrow();
        assertThat(database.group()).isEqualTo("infrastructure");
        assertThat(database.product()).isNotBlank();
        assertThat(database.version()).isNotBlank();
        assertThat(database.history()).hasSize(30);
        // what the database reports is shown in dedicated fields and not once more in the raw details
        assertThat(database.details()).doesNotContainKeys("product", "version", "url");
        // a JDBC URL carries its parameters, and with them possibly a password
        assertThat(database.url()).doesNotContain("?").doesNotContain("password");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void theOverviewIsNeverCached() throws Exception {
        var response = request.performMvcRequest(get(HEALTH_ENDPOINT)).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void theDefaultRequestIsServedFromTheStoredCheckAndTheLiveParameterIsAccepted() throws Exception {
        SystemHealthOverviewDTO live = request.get(HEALTH_ENDPOINT + "?live=true", HttpStatus.OK, SystemHealthOverviewDTO.class);
        SystemHealthOverviewDTO stored = request.get(HEALTH_ENDPOINT, HttpStatus.OK, SystemHealthOverviewDTO.class);

        assertThat(live.ageSeconds()).isZero();
        // the stored check keeps the time of the live check that wrote it, in milliseconds
        assertThat(stored.checkedAt().toEpochMilli()).isEqualTo(live.checkedAt().toEpochMilli());
        assertThat(stored.serviceCount()).isEqualTo(live.serviceCount());
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "admin", roles = "ADMIN")
    void theLiveCheckIsNeverCachedEither() throws Exception {
        var response = request.performMvcRequest(get(HEALTH_ENDPOINT).param("live", "true")).andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
        assertThat(response.getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    void theCountsAndTheAgeAreSentWhenTheyAreZero() throws Exception {
        // The health page shows these numbers without a fallback for a missing one.
        SystemHealthService healthService = mock(SystemHealthService.class);
        when(healthService.getOverview(true)).thenReturn(new SystemHealthOverviewDTO("UP", 1, 0, 0, 0, Instant.EPOCH, 60, List.of(), 0));
        var mockMvc = MockMvcBuilders.standaloneSetup(new AdminHealthResource(healthService)).setMessageConverters(new JacksonJsonHttpMessageConverter(jsonMapper)).build();

        mockMvc.perform(get(HEALTH_ENDPOINT).param("live", "true")).andExpect(jsonPath("$.degradedCount").value(0)).andExpect(jsonPath("$.downCount").value(0))
                .andExpect(jsonPath("$.unknownCount").value(0)).andExpect(jsonPath("$.ageSeconds").value(0));
    }

    @Test
    @WithMockUser(username = TEST_PREFIX + "student1", roles = "USER")
    void studentsAreRefused() throws Exception {
        request.get(HEALTH_ENDPOINT, HttpStatus.FORBIDDEN, SystemHealthOverviewDTO.class);
    }
}
