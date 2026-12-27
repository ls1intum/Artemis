package de.tum.cit.aet.artemis.exercise.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Locale;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.web.client.RestClient;

import de.tum.cit.aet.artemis.core.service.FileService;
import de.tum.cit.aet.artemis.core.service.markdown.MarkdownRenderingService;
import de.tum.cit.aet.artemis.core.service.markdown.MathRenderingService;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.domain.MathMode;
import de.tum.cit.aet.artemis.programming.service.PlantUmlService;

/** Opt-in test against the local, pinned container. Exercises the actual Spring serialization and SVG validation. */
@EnabledIfEnvironmentVariable(named = "ARTEMIS_MATH_TEST_URL", matches = "http://127\\.0\\.0\\.1:[0-9]+")
class MathRendererContractTest {

    @Test
    void rendersCompleteStatementInBothThemes() {
        var mapper = JsonObjectMapper.get();
        var math = new MathRenderingService(RestClient.builder().build(), mapper, System.getenv("ARTEMIS_MATH_TEST_URL"));
        var messages = new StaticMessageSource();
        messages.addMessage("exercise.problemStatement.noResult", Locale.ENGLISH, "No result");
        var service = new ProblemStatementRenderingService(mock(PlantUmlService.class), mapper, messages, mock(FileService.class), "https://artemis.example.org", "",
                new MarkdownRenderingService(math, messages, "https://artemis.example.org", ""), true);
        String statement = """
                ## Linear transformations

                Apply $A$ to a vector $x$ and find the coordinates of $Ax$.

                $$A=\\begin{pmatrix}1&2\\\\3&4\\end{pmatrix} \\in \\mathbb{R}^{2\\times2}$$

                ### Worked example

                For $x=(1,2)^T$ the two coordinates are

                $$
                \\begin{aligned}
                y_1 &= 1 + 2\\cdot 2 = 5 \\\\
                y_2 &= 3 + 4\\cdot 2 = 11
                \\end{aligned}
                $$

                [task][Implement the transformation](<testid>11</testid>)

                Return the result as `[5, 11]`.
                """;
        for (boolean dark : new boolean[] { false, true }) {
            var result = service.render(statement, null, null, Locale.ENGLISH, dark, false, true, false, MathMode.SERVER_SVG);
            assertThat(result.mathDiagnostics()).isEmpty();
            assertThat(result.html()).contains("artemis-task", "<code>[5, 11]</code>").doesNotContain("katex", "<script");
            assertThat(org.jsoup.Jsoup.parse(result.html()).select(".artemis-math img")).hasSize(6);
        }
    }
}
