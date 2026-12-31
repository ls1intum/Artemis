package de.tum.cit.aet.artemis.core.service.markdown;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.service.markdown.MathFormulaExtractor.Formula;

/**
 * Unit tests for {@link MathFormulaExtractor}, covering the delimiter cases that decide whether a line is display math.
 * <p>
 * These used to be two regular expressions with a repetition over the formula body, which Java's engine turns into one
 * recursive call per repetition. They are scanned now, so the cases below pin both the classification and the absence of
 * that limit.
 */
class MathFormulaExtractorTest {

    private static List<Formula> extract(String markdown, StringBuilder resultOut) {
        List<Formula> formulas = new ArrayList<>();
        resultOut.append(MathFormulaExtractor.extract(markdown, formulas));
        return formulas;
    }

    private static List<Formula> extract(String markdown) {
        return extract(markdown, new StringBuilder());
    }

    // --- Display math ---

    @Test
    void shouldExtractAFormulaThatIsAloneOnItsLine() {
        List<Formula> formulas = extract("before\n$$x^2$$\nafter");

        assertThat(formulas).containsExactly(new Formula("x^2", true));
    }

    @Test
    void shouldKeepSingleDollarSignsInsideTheFormula() {
        // A formula may escape a dollar sign, e.g. for currency, and only a pair of them closes the formula.
        List<Formula> formulas = extract("$$\\text{Price: \\$5}$$");

        assertThat(formulas).containsExactly(new Formula("\\text{Price: \\$5}", true));
    }

    @Test
    void shouldNotExtractWhenTheLineHoldsMoreThanOneFormula() {
        StringBuilder result = new StringBuilder();
        List<Formula> formulas = extract("$$a$$b$$", result);

        // The line is not a single display formula. Like in the web app, the first pair is a formula inside the text.
        assertThat(formulas).containsExactly(new Formula("a", true));
        assertThat(result.toString()).endsWith("b$$");
    }

    @Test
    void shouldLeaveAnEmptyFormulaAsWritten() {
        StringBuilder result = new StringBuilder();
        List<Formula> formulas = extract("$$$$", result);

        assertThat(formulas).isEmpty();
        assertThat(result.toString()).isEqualTo("$$$$");
    }

    @Test
    void shouldExtractFromACarriageReturnLine() {
        // Windows line endings reach the renderer as they were saved, and the formula is the same formula.
        StringBuilder result = new StringBuilder();
        List<Formula> formulas = extract("before\r\n$$x^2$$\r\nafter", result);

        assertThat(formulas).containsExactly(new Formula("x^2", true));
        assertThat(result.toString()).contains("\r\n");
    }

    @Test
    void shouldExtractFromABareCarriageReturnLine() {
        // CommonMark ends a line on a bare CR too, so a formula on such a line is standalone for the renderer downstream
        // and has to be standalone here. The separators are copied back as written.
        StringBuilder result = new StringBuilder();
        List<Formula> formulas = extract("before\r$$x^2$$\rafter", result);

        assertThat(formulas).containsExactly(new Formula("x^2", true));
        assertThat(result.toString()).startsWith("before\r").endsWith("\rafter").doesNotContain("$$");
    }

    @Test
    void shouldExtractAFormulaWithThousandsOfEscapedDollarSigns() {
        // One repetition per escaped dollar sign raised a StackOverflowError while matching, so the request failed instead
        // of rendering. Nothing about this input is pathological other than its length.
        String latex = "a$".repeat(5_000) + "b";

        List<Formula> formulas = extract("$$" + latex + "$$");

        assertThat(formulas).containsExactly(new Formula(latex, true));
    }

    @Test
    void shouldRemoveThousandsOfBlankLinesInsideAFormula() {
        assertThat(extract("$$\na\n" + "  \n".repeat(30_000) + "b\n$$")).containsExactly(new Formula("a\nb", true));
    }

    @Test
    void shouldNotHangOnAnUnclosedFormulaWithThousandsOfDollarSigns() {
        StringBuilder result = new StringBuilder();
        String markdown = "$$" + "a$".repeat(5_000);

        List<Formula> formulas = extract(markdown, result);

        // A formula does not start directly after a letter, so the text stays as written.
        assertThat(formulas).isEmpty();
        assertThat(result.toString()).isEqualTo(markdown);
    }

    @ParameterizedTest
    @ValueSource(strings = { "- a\n\n  $$\n  x\n  $$", "1. a\n\n    $$\n    x\n    $$\n2. b", "- $$\n  x\n  $$", "> $$\n> x\n> $$", "> - a\n>\n>   $$\n>   x\n>   $$",
            "  $$\n  x\n  $$", "$$ \nx\n$$ ", "$$\n\nx\n\n$$", "text\n$$\nx\n$$\nmore", "text $$\nx\n$$ more", "- a\r\n\r\n  $$\r\n  x\r\n  $$" })
    void shouldExtractADisplayFormulaWhereverItStands(String markdown) {
        assertThat(extract(markdown)).containsExactly(new Formula("x", true));
    }

    @ParameterizedTest
    @ValueSource(strings = { "a $x + y$ b", "a $x +\ny$ b", "> a $x +\n> y$ b", "- a $x +\n  y$ b", "| a |\n|---|\n| $x + y$ |", "($x + y$)", "a $ x + y $ b", "<div>$x + y$</div>",
            "## $x + y$" })
    void shouldExtractAnInlineFormulaWhereverItStands(String markdown) {
        assertThat(extract(markdown)).singleElement().satisfies(formula -> {
            assertThat(formula.displayMode()).isFalse();
            assertThat(formula.latex()).isIn("x + y", "x +\ny");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "Pay $5 and $6", "| 5 $ | 6 $ |\n|---|---|\n| 7 $ | 8 $ |", "- costs $ a\n- costs $ b", "a $x\n\ny$ b", "US$5 and US$6", "\\$x\\$" })
    void shouldLeaveDollarSignsOfThePlainTextAlone(String markdown) {
        assertThat(extract(markdown)).isEmpty();
    }

    // --- Inline convention ---

    @Test
    void shouldRewriteADoubleDollarFormulaThatSharesItsLine() {
        String result = MathFormulaExtractor.applyCompatibility("The area $$x^2$$ is known");

        assertThat(result).isEqualTo("The area $x^2$ is known");
    }

    @Test
    void shouldNotRewriteAFormulaThatIsAloneOnItsLine() {
        String result = MathFormulaExtractor.applyCompatibility("$$x^2$$");

        assertThat(result).isEqualTo("$$x^2$$");
    }

    @Test
    void shouldNotRewriteAFormulaWhoseBodyHoldsADollarSign() {
        // Rewritten to single dollars, the inline pattern would stop at the escaped dollar and the formula would come out
        // cut off. Left as written, the reader sees the source instead of a mangled formula.
        String markdown = "The price $$\\text{\\$5}$$ applies";

        assertThat(MathFormulaExtractor.applyCompatibility(markdown)).isEqualTo(markdown);
    }

    @Test
    void shouldNotRewriteACarriageReturnLineThatIsOnlyAFormula() {
        String result = MathFormulaExtractor.applyCompatibility("$$x^2$$\r\ntext");

        assertThat(result).isEqualTo("$$x^2$$\r\ntext");
    }

    @Test
    void shouldNotTreatTextAcrossABareCarriageReturnAsSurroundingText() {
        // The formula is alone on its bare-CR line, so it is display math, and the compatibility pass must leave it be.
        // Text on the other side of a CR is not "surrounding text": the client's regex says so with `.`, which matches no
        // line terminator, and the display extraction downstream ends a line on a bare CR as well.
        String result = MathFormulaExtractor.applyCompatibility("before\r$$x^2$$\rafter");

        assertThat(result).isEqualTo("before\r$$x^2$$\rafter");
    }

    @Test
    void shouldExtractDisplayMathFromABareCarriageReturnLineThroughTheWholePipeline() {
        // Going through applyCompatibility rather than straight to extract: the compatibility pass runs first in the
        // renderer, so a rewrite there decides what the extraction can still see.
        StringBuilder result = new StringBuilder();
        List<Formula> formulas = extract(MathFormulaExtractor.applyCompatibility("before\r$$x^2$$\rafter"), result);

        assertThat(formulas).containsExactly(new Formula("x^2", true));
        assertThat(result.toString()).startsWith("before\r").endsWith("\rafter");
    }

    @Test
    void shouldStillRewriteAFormulaSharingItsBareCarriageReturnLine() {
        // The mirror image: within one CR-delimited segment the convention still applies, and the whole LF line is
        // rewritten, exactly as the client rewrites the whole line it tested.
        String result = MathFormulaExtractor.applyCompatibility("before\rThe area $$x^2$$ is known\rafter");

        assertThat(result).isEqualTo("before\rThe area $x^2$ is known\rafter");
    }

    // --- Restoring ---

    @Test
    void shouldRestoreEveryPlaceholder() {
        List<Formula> formulas = new ArrayList<>();
        String extracted = MathFormulaExtractor.extract("$$a^2$$\ntext $b^2$ text", formulas);

        String restored = MathFormulaExtractor.restore(extracted, formulas);

        assertThat(restored).contains("data-formula=\"a^2\" data-display-mode=\"true\"").contains("data-formula=\"b^2\" data-display-mode=\"false\"");
        // The placeholders are NUL-delimited, so a leftover one would still be in there.
        assertThat(restored).doesNotContain("\0");
    }

    @Test
    void shouldLeaveTextWithoutPlaceholdersUntouched() {
        assertThat(MathFormulaExtractor.restore("plain text", List.of())).isEqualTo("plain text");
    }

    // --- Splitting and restoring as source ---

    @Test
    void shouldSplitATextAtItsFormulasInOrder() {
        List<Formula> formulas = new ArrayList<>();
        String extracted = MathFormulaExtractor.extract("a $x$ b $y$", formulas);

        var segments = MathFormulaExtractor.splitAtFormulas(extracted, formulas);

        assertThat(segments).containsExactly(new MathFormulaExtractor.Segment.Text("a "), new MathFormulaExtractor.Segment.FormulaAt(new Formula("x", false)),
                new MathFormulaExtractor.Segment.Text(" b "), new MathFormulaExtractor.Segment.FormulaAt(new Formula("y", false)));
    }

    @Test
    void shouldKeepAPlaceholderThatWasNotHandedOutAsText() {
        List<Formula> formulas = new ArrayList<>();
        MathFormulaExtractor.extract("$x$", formulas);

        var segments = MathFormulaExtractor.splitAtFormulas("\u0000MATH_5\u0000 and \u0000MATH_x\u0000", formulas);

        assertThat(segments).containsExactly(new MathFormulaExtractor.Segment.Text("\u0000MATH_5\u0000 and \u0000MATH_x\u0000"));
    }

    @Test
    void shouldReturnNoSegmentsForAnEmptyText() {
        assertThat(MathFormulaExtractor.splitAtFormulas("", new ArrayList<>())).isEmpty();
    }

    @Test
    void shouldRestoreFormulasAsTheSourceTheyWereWrittenAs() {
        List<Formula> formulas = new ArrayList<>();
        String extracted = MathFormulaExtractor.extract("cost $5 + $6\n$$a_i$$\nend", formulas);

        assertThat(MathFormulaExtractor.restoreAsSource(extracted, formulas)).isEqualTo("cost $5 + $6\n$$a_i$$\nend");
    }

    @Test
    void extract_multilineAligned_preservesRows() {
        String body = "\\begin{aligned}\r\na &= b+c \\\\\r\nd &= e\r\n\\end{aligned}";
        assertThat(extract("before\r\n$$\r\n" + body + "\r\n$$\r\nafter")).containsExactly(new Formula(body, true));
        assertThat(extract("$$" + body + "$$")).containsExactly(new Formula(body, true));
        assertThat(extract("$$open\n\ntext\n$$y$$")).containsExactly(new Formula("y", true));
    }

    @Test
    void extract_preservesLiteralDollarsAndInlineEscapes() {
        assertThat(extract("Pay \\$5 and \\$6 for $\\text{\\$5} + x$.")).containsExactly(new Formula("\\text{\\$5} + x", false));
        assertThat(extract("Pay $5 and $6 today.")).isEmpty();
    }
}
