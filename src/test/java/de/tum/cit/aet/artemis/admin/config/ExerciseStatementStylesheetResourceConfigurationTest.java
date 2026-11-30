package de.tum.cit.aet.artemis.admin.config;

import static de.tum.cit.aet.artemis.core.config.Constants.PROFILE_CORE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.DelegatingWebMvcConfiguration;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.admin.dto.UpdateExerciseStatementStylesheetDTO;
import de.tum.cit.aet.artemis.admin.service.ExerciseStatementStylesheetService;
import de.tum.cit.aet.artemis.admin.web.AdminExerciseStatementStylesheetResource;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;

class ExerciseStatementStylesheetResourceConfigurationTest {

    @Test
    void immediatelyRevalidatesEditsWithIdenticalFileTimestamps(@TempDir Path runDirectory) throws Exception {
        String url = "/public/exercise-statement.css";
        var file = runDirectory.resolve("public/exercise-statement.css");
        var timestamp = FileTime.from(Instant.parse("2026-01-01T12:00:00Z"));
        var service = new ExerciseStatementStylesheetService(runDirectory, new LocalDataProviderService());
        try (var context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.getEnvironment().setActiveProfiles(PROFILE_CORE);
            context.addBeanFactoryPostProcessor(factory -> factory.registerSingleton("stylesheetService", service));
            context.register(DelegatingWebMvcConfiguration.class, ExerciseStatementStylesheetResourceConfiguration.class, AdminExerciseStatementStylesheetResource.class);
            context.refresh();
            var mvc = MockMvcBuilders.webAppContextSetup(context).build();

            var original = service.updateStylesheet(new UpdateExerciseStatementStylesheetDTO("/* old */", service.getStylesheet().revision()));
            Files.setLastModifiedTime(file, timestamp);
            var first = mvc.perform(get(url)).andExpect(status().isOk()).andExpect(content().string(original.css())).andReturn().getResponse();
            String etag = first.getHeader(HttpHeaders.ETAG);
            assertThat(etag).isNotBlank();

            var update = new UpdateExerciseStatementStylesheetDTO("/* new */", original.revision());
            var payload = new JsonMapper().writeValueAsBytes(update);
            String endpoint = "/api/admin/exercise-statement-stylesheet";
            mvc.perform(put(endpoint).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk()).andExpect(jsonPath("$.css").value(update.css()));
            mvc.perform(put(endpoint).contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isConflict());
            assertThat(Files.readString(file)).isEqualTo(update.css());
            Files.setLastModifiedTime(file, timestamp);
            var second = mvc.perform(get(url).header(HttpHeaders.IF_NONE_MATCH, etag)).andExpect(status().isOk()).andExpect(content().string(update.css())).andReturn()
                    .getResponse();
            assertThat(second.getHeader(HttpHeaders.ETAG)).isNotBlank().isNotEqualTo(etag);
            mvc.perform(get(url).header(HttpHeaders.IF_NONE_MATCH, second.getHeader(HttpHeaders.ETAG))).andExpect(status().isNotModified());
        }
    }
}
