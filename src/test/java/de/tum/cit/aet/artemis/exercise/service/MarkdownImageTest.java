package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.exercise.service.ProblemStatementRenderingService.MarkdownImage;

class MarkdownImageTest {

    @Test
    void comparesBytesAndMediaTypeWithoutPrintingTheImage() {
        var image = new MarkdownImage("image/png", new byte[] { 1, 2 });
        var copy = new MarkdownImage("image/png", image.content().clone());

        assertThat(image).isEqualTo(copy).hasSameHashCodeAs(copy).hasToString("MarkdownImage[mime=image/png, content=2 bytes]");
        assertThat(image).isNotEqualTo(new MarkdownImage("image/png", new byte[] { 1, 3 })).isNotEqualTo(new MarkdownImage("image/jpeg", image.content()));
    }
}
