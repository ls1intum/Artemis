package de.tum.cit.aet.artemis.communication.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests that the markdown content of a posting is reduced to the text that the client displays, without markup and without mentions that look like links.
 */
class PostingPlainTextConverterTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            **bold** and *italic*                      | bold and italic
            __bold__ and _italic_                      | bold and italic
            ~~struck~~ text                            | struck text
            `inline code` stays                        | inline code stays
            # A heading                                | A heading
            [a label](https://example.org/path)        | a label
            ![the alt text](https://example.org/a.png) | the alt text
            https://example.org/path                   | https://example.org/path
            <ins>underlined</ins> text                 | underlined text
            <b>Question</b> and more                   | Question and more
            """)
    void formattingIsDroppedAndItsTextKept(String markdown, String expected) {
        assertThat(PostingPlainTextConverter.toPlainText(markdown)).isEqualTo(expected);
    }

    @Test
    void userAndChannelMentionsAreReducedToTheirName() {
        assertThat(PostingPlainTextConverter.toPlainText("Hi [user]Max Muster(max_muster)[/user], see [channel]exercises(42)[/channel]!"))
                .isEqualTo("Hi @Max Muster, see #exercises!");
    }

    @Test
    void otherReferencesAreReducedToTheirLabel() {
        assertThat(PostingPlainTextConverter.toPlainText("Read [lecture]Lecture 1(7)[/lecture] and [slide]Slide 3(/api/x/3)[/slide]")).isEqualTo("Read Lecture 1 and Slide 3");
    }

    @Test
    void referenceLabelWithSpecialCharactersIsKeptLiterally() {
        assertThat(PostingPlainTextConverter.toPlainText("[user]Cost $1 \\ ok(login)[/user]")).isEqualTo("@Cost $1 \\ ok");
    }

    @Test
    void referenceLabelIsNotParsedAsMarkdown() {
        assertThat(PostingPlainTextConverter.toPlainText("[lecture]**Intro**(7)[/lecture] and [user]_name_(login)[/user]")).isEqualTo("**Intro** and @_name_");
    }

    @Test
    void referenceInCodeStaysLiteral() {
        assertThat(PostingPlainTextConverter.toPlainText("`[user]Anna(anna)[/user]`")).isEqualTo("[user]Anna(anna)[/user]");
        assertThat(PostingPlainTextConverter.toPlainText("```\n[user]Anna(anna)[/user]\n```")).isEqualTo("[user]Anna(anna)[/user]");
        assertThat(PostingPlainTextConverter.toPlainText("    [channel]news(3)[/channel]")).isEqualTo("[channel]news(3)[/channel]");
    }

    @Test
    void escapedReferenceStaysLiteral() {
        assertThat(PostingPlainTextConverter.toPlainText("\\[user]Anna(anna)[/user]")).isEqualTo("[user]Anna(anna)[/user]");
        assertThat(PostingPlainTextConverter.toPlainText("\\\\[user]Anna(anna)[/user]")).isEqualTo("\\@Anna");
    }

    @Test
    void placeholderCharactersOfTheContentAreNotTakenForAReference() {
        assertThat(PostingPlainTextConverter.toPlainText("\uE0000\uE001 text")).isEqualTo("0 text");
    }

    @Test
    void decodedPlaceholderCharactersWithoutReferenceDoNotFail() {
        assertThat(PostingPlainTextConverter.toPlainText("&#57344;0&#57345; text")).endsWith("text");
        assertThat(PostingPlainTextConverter.toPlainText("[user]Anna(anna)[/user] &#57344;5&#57345; text")).startsWith("@Anna").endsWith("text");
    }

    @Test
    void htmlLineBreakIsSeparatedBySpace() {
        assertThat(PostingPlainTextConverter.toPlainText("first<br>second<BR/>third<br />fourth")).isEqualTo("first second third fourth");
    }

    @Test
    void referenceCutOffAtTheEndOfTheContentKeepsItsLabel() {
        assertThat(PostingPlainTextConverter.toPlainText("Hello [user]Max Muster(max_mus", true)).isEqualTo("Hello @Max Muster");
        assertThat(PostingPlainTextConverter.toPlainText("Hello [channel]exerci", true)).isEqualTo("Hello #exerci");
    }

    @Test
    void unfinishedReferenceOfCompleteContentIsOrdinaryText() {
        assertThat(PostingPlainTextConverter.toPlainText("Click the [text] button")).isEqualTo("Click the [text] button");
        assertThat(PostingPlainTextConverter.toPlainText("a [user]b")).isEqualTo("a [user]b");
    }

    @Test
    void blocksAndLineBreaksAreSeparatedBySingleSpaces() {
        assertThat(PostingPlainTextConverter.toPlainText("First line\nsecond line\n\n- item one\n- item two\n\n> quoted\n\n```\ncode\n```\nlast"))
                .isEqualTo("First line second line item one item two quoted code last");
    }

    @Test
    void tableCellsAreSeparatedBySpaces() {
        assertThat(PostingPlainTextConverter.toPlainText("| a | b |\n|---|---|\n| c | d |")).isEqualTo("a b c d");
    }

    @Test
    void htmlBlockKeepsOnlyItsText() {
        assertThat(PostingPlainTextConverter.toPlainText("<p>Some <b>text</b></p>\n\nafter")).isEqualTo("Some text after");
    }

    @Test
    void emptyOrBlankContentGivesAnEmptyString() {
        assertThat(PostingPlainTextConverter.toPlainText(null)).isEmpty();
        assertThat(PostingPlainTextConverter.toPlainText("  \n ")).isEmpty();
    }

    @Test
    @Timeout(5)
    void contentThatTriesToBacktrackIsConvertedInLinearTime() {
        String content = "[user]" + "a(".repeat(2500) + "[user]" + "b(".repeat(500);
        assertThat(PostingPlainTextConverter.toPlainText(content)).isNotNull();
    }
}
