package de.tum.cit.aet.artemis.metis.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.eclipse.jgit.diff.RawText;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class MetisLineComparatorTest {

    @ParameterizedTest(name = "{0}: indentation counts {1}")
    @CsvSource({ "src/total.py, true", "scripts/run.PYW, true", "stubs/total.pyi, true", "lib/Types.hs, true", "lib/Notes.lhs, true", "src/Main.java, false",
            "src/py/Main.java, false", "src.py/Main, false", "Makefile, false" })
    void shouldCompareTheIndentationOnlyForALanguageWhoseSyntaxUsesIt(String path, boolean indentationCounts) {
        assertThat(equal(MetisLineComparator.forPath(path), "    return result\n", "        return result\n")).isEqualTo(!indentationCounts);
    }

    @ParameterizedTest
    @ValueSource(strings = { "src/Main.java", "src/total.py" })
    void shouldIgnoreWhitespaceOutsideLiteralsButCompareItInside(String path) {
        MetisLineComparator comparator = MetisLineComparator.forPath(path);

        assertThat(equal(comparator, "x = 1 ;   \n", "x=1;\r\n")).isTrue();
        assertThat(equal(comparator, "s = \"a b\"\n", "s = \"ab\"\n")).isFalse();
        assertThat(equal(comparator, "c = ' '\n", "c = ''\n")).isFalse();
        assertThat(equal(comparator, "s = `a  b`\n", "s = `a b`\n")).isFalse();
        assertThat(equal(comparator, "s = \"a \\\" b\" ;\n", "s = \"a \\\" b\";\n")).as("an escaped quote does not end the literal").isTrue();
        assertThat(equal(comparator, "s = \"a \\\" b\"\n", "s = \"a \\\"  b\"\n")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = { "src/Main.java", "src/total.py" })
    void shouldCompareTheWhitespaceThatKeepsTwoTokensApart(String path) {
        MetisLineComparator comparator = MetisLineComparator.forPath(path);

        assertThat(equal(comparator, "n = a + ++b;\n", "n = a++ + b;\n")).as("the spaces decide which variable is incremented").isFalse();
        assertThat(equal(comparator, "n = a - -b;\n", "n = a --b;\n")).isFalse();
        assertThat(equal(comparator, "int x = 1;\n", "intx = 1;\n")).as("two names are not one").isFalse();
        assertThat(equal(comparator, "s = '' 'x'\n", "s = '''x'\n")).as("two literals are not a triple quote").isFalse();
        assertThat(equal(comparator, "int   x  =  a+ +b;\n", "int x = a + +b;\n")).as("the amount of whitespace between two tokens does not count").isTrue();
        assertThat(equal(comparator, "foo( a, b ) ;\n", "foo(a,b);\n")).as("whitespace next to brackets and separators does not count").isTrue();
    }

    @Test
    void shouldTreatBlankLinesAsEqualWhateverWhitespaceTheyHold() {
        assertThat(equal(MetisLineComparator.forPath("src/total.py"), "        \n", "\n")).isTrue();
        assertThat(equal(MetisLineComparator.forPath("src/Main.java"), "\t \n", "\n")).isTrue();
    }

    /**
     * Compares the first lines of two texts and checks that equal lines hash alike, since the diff matches lines by their hash before it compares them.
     */
    private static boolean equal(MetisLineComparator comparator, String left, String right) {
        RawText a = new RawText(left.getBytes(StandardCharsets.UTF_8));
        RawText b = new RawText(right.getBytes(StandardCharsets.UTF_8));
        boolean equal = comparator.equals(a, 0, b, 0) && comparator.equals(b, 0, a, 0);
        if (equal) {
            assertThat(comparator.hash(a, 0)).as("equal lines hash alike").isEqualTo(comparator.hash(b, 0));
        }
        return equal;
    }
}
