package de.tum.cit.aet.artemis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;

import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.core.web.TemplateFileResource;

class ExamTextTemplatesResourceTest {

    @Test
    void readsConfiguredTextsIndependentlyAndLeavesMissingTextsUnset() {
        var loader = mock(ResourceLoaderService.class);
        when(loader.getResource(Path.of("templates", "exam", "start.md"))).thenReturn(new ByteArrayResource("Prüfungshinweise".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "end.md"))).thenReturn(new ByteArrayResource("Exam follow-up".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "confirmation-start.md"))).thenReturn(new ByteArrayResource("Start declaration".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "confirmation-end.md"))).thenReturn(new ClassPathResource("missing-exam-template.md"));

        var response = new TemplateFileResource(loader).getExamTextTemplates(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var templates = response.getBody();
        assertThat(templates).isNotNull();
        assertThat(templates.startText()).isEqualTo("Prüfungshinweise");
        assertThat(templates.endText()).isEqualTo("Exam follow-up");
        assertThat(templates.confirmationStartText()).isEqualTo("Start declaration");
        assertThat(templates.confirmationEndText()).isNull();
    }

    @Test
    void stillReturnsReadableTemplatesWhenOneFails() throws IOException {
        var loader = mock(ResourceLoaderService.class);
        var unreadable = mock(Resource.class);
        when(unreadable.exists()).thenReturn(true);
        when(unreadable.getInputStream()).thenThrow(new IOException("Could not open template"));
        when(loader.getResource(Path.of("templates", "exam", "start.md"))).thenReturn(unreadable);
        when(loader.getResource(Path.of("templates", "exam", "end.md"))).thenReturn(new ByteArrayResource("Exam follow-up".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "confirmation-start.md"))).thenReturn(new ClassPathResource("missing-exam-template.md"));
        when(loader.getResource(Path.of("templates", "exam", "confirmation-end.md"))).thenReturn(new ByteArrayResource("End declaration".getBytes(StandardCharsets.UTF_8)));

        var response = new TemplateFileResource(loader).getExamTextTemplates(1L);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        var templates = response.getBody();
        assertThat(templates).isNotNull();
        assertThat(templates.startText()).isNull();
        assertThat(templates.endText()).isEqualTo("Exam follow-up");
        assertThat(templates.confirmationStartText()).isNull();
        assertThat(templates.confirmationEndText()).isEqualTo("End declaration");
    }
}
