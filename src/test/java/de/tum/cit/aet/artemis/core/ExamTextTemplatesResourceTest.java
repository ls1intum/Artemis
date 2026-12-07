package de.tum.cit.aet.artemis.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

import de.tum.cit.aet.artemis.core.service.ResourceLoaderService;
import de.tum.cit.aet.artemis.core.web.TemplateFileResource;

class ExamTextTemplatesResourceTest {

    @Test
    void readsConfiguredTextsIndependentlyAndLeavesMissingTextsUnset() throws Exception {
        var loader = mock(ResourceLoaderService.class);
        when(loader.getResource(Path.of("templates", "exam", "start.md"))).thenReturn(new ByteArrayResource("Prüfungshinweise".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "end.md"))).thenReturn(new ByteArrayResource("Exam follow-up".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "confirmation-start.md"))).thenReturn(new ByteArrayResource("Start declaration".getBytes(StandardCharsets.UTF_8)));
        when(loader.getResource(Path.of("templates", "exam", "confirmation-end.md"))).thenReturn(new ClassPathResource("missing-exam-template.md"));

        var templates = new TemplateFileResource(loader).getExamTextTemplates(1L);

        assertThat(templates.startText()).isEqualTo("Prüfungshinweise");
        assertThat(templates.endText()).isEqualTo("Exam follow-up");
        assertThat(templates.confirmationStartText()).isEqualTo("Start declaration");
        assertThat(templates.confirmationEndText()).isNull();
    }
}
