package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Category;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionPoolScreening.Range;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.MaterialLine;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolMaterial.Part;
import de.tum.cit.aet.artemis.lecture.domain.Lecture;
import de.tum.cit.aet.artemis.lecture.domain.LectureTranscriptionSegment;
import de.tum.cit.aet.artemis.lecture.domain.TextUnit;

class HyperionQuizQuestionPoolMaterialTest {

    @Test
    void numberSlides_numbersTheKeptLinesOfEveryPageAndDropsBoilerplate() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Testing Patterns I\n  Why we test  \n1\n© TUM 2026\n",
                "Arrange, act, assert\n{\n￼\n\n2\n©  TUM 2026", "Test doubles\nStubs return canned answers\n3 / 4\n© TUM 2026", "￼\n4"));

        assertThat(lines).extracting(MaterialLine::id, MaterialLine::page, MaterialLine::text).containsExactly(tuple("p1.1", 1, "Testing Patterns I"),
                tuple("p1.2", 1, "Why we test"), tuple("p2.1", 2, "Arrange, act, assert"), tuple("p2.2", 2, "{"), tuple("p3.1", 3, "Test doubles"),
                tuple("p3.2", 3, "Stubs return canned answers"));
        assertThat(lines).allSatisfy(line -> assertThat(line.part()).isEqualTo(Part.SLIDES));
    }

    @Test
    void numberSlides_keepsRepeatedLinesOfADeckShorterThanThreePages() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Duality\nFooter", "Weak duality\nFooter"));

        assertThat(lines).extracting(MaterialLine::id).containsExactly("p1.1", "p1.2", "p2.1", "p2.2");
    }

    @Test
    void numberSlides_dropsAFooterThatEndsWithThePageNumber() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\n© 2025 Course - W08 Testing Patterns I ￼1",
                "Stubs\n© 2025 Course - W08 Testing Patterns I ￼2", "Spies\n© 2025 Course - W08 Testing Patterns I ￼3"));

        assertThat(lines).extracting(MaterialLine::text).containsExactly("Mocks", "Stubs", "Spies");
    }

    @Test
    void numberSlides_keepsNumberedTitlesThatAreNotOnAlmostEveryPage() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Example 1\n© Course 1", "Example 2\n© Course 2", "Example 3\n© Course 3", "Summary\n© Course 4", "Questions\n© Course 5"));

        assertThat(lines).extracting(MaterialLine::text).containsExactly("Example 1", "Example 2", "Example 3", "Summary", "Questions");
    }

    @Test
    void numberSlides_keepsABlockThatTwoSlidesOfAShortDeckShareForTheRepeatsToKeepOneCopy() {
        String code = "for (int i = 0; i < arr.length; i++) {\nif (arr[i] == target) {\nreturn i;";
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Linear search\n" + code, "Linear search\n" + code + "\nreturn -1;", "Binary search halves the range"));

        assertThat(lines).filteredOn(line -> line.text().equals("return i;")).extracting(MaterialLine::id).containsExactly("p1.4", "p2.4");
        assertThat(HyperionQuizQuestionPoolMaterial.repeats(lines)).containsOnlyKeys("p1.1", "p1.2", "p1.3", "p1.4").containsValue(2);
    }

    @Test
    void numberSlides_keepsABlockThatMostSlidesOfAShortDeckShareBetweenTheirOwnLinesForTheRepeatsToKeepOneCopy() {
        String block = "A mock replaces a collaborator\nverify checks every expectation\nStrict mocks fail on unexpected calls";
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Mocks\n" + block + "\nUse them for outgoing calls\n© TUM 2026", "Stubs\nA stub returns canned answers\n© TUM 2026",
                        "Mocks and stubs\n" + block + "\nPrefer a stub for queries\n© TUM 2026", "Spies\n" + block + "\nA spy records the calls it lets through\n© TUM 2026"));

        // the block stands on three of four pages, yet between the titles and lines of their own, so only the footer is boilerplate
        assertThat(lines).filteredOn(line -> line.text().equals("verify checks every expectation")).extracting(MaterialLine::id).containsExactly("p1.3", "p3.3", "p4.3");
        assertThat(lines).extracting(MaterialLine::text).doesNotContain("© TUM 2026");
        assertThat(HyperionQuizQuestionPoolMaterial.repeats(lines)).containsOnlyKeys("p3.2", "p3.3", "p3.4", "p4.2", "p4.3", "p4.4");
    }

    @Test
    void numberSlides_dropsAFooterOfSeveralLinesAtTheBottomOfEveryPage() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\nA mock verifies calls\nSoftware Engineering\nProf. Example\n1",
                "Stubs\nA stub answers\nSoftware Engineering\nProf. Example\n2", "Spies\nA spy records calls\nSoftware Engineering\nProf. Example\n3"));

        assertThat(lines).extracting(MaterialLine::text).containsExactly("Mocks", "A mock verifies calls", "Stubs", "A stub answers", "Spies", "A spy records calls");
    }

    @Test
    void numberSlides_keepsLinesThatDifferOnlyInANumberThatDoesNotFollowThePages() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Timeout: 100 ms", "Timeout: 200 ms", "Timeout: 300 ms"));

        assertThat(lines).extracting(MaterialLine::text).containsExactly("Timeout: 100 ms", "Timeout: 200 ms", "Timeout: 300 ms");
    }

    @Test
    void numberSlides_dropsAFooterWhosePageNumberIsOnItsLineOnSomePagesAndOnALineOfItsOwnOnOthers() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Mocks\nSlide 3 of 40 · 2025", "Stubs\nSlide of · 2025\n4", "Spies\nSlide 5 of 40 · 2025", "Fakes\nSlide 6 of 40 · 2025"));

        assertThat(lines).extracting(MaterialLine::text).containsExactly("Mocks", "Stubs", "Spies", "Fakes");
    }

    @Test
    void numberSlides_dropsARunningHeaderButKeepsLinesThatRecurInsideOrCloseTheirPages() {
        List<String> titles = List.of("Throwing", "Catching", "Checked", "Unchecked", "Custom", "Propagating", "Finally", "Resources", "Lambdas", "Streams");
        List<String> pages = new ArrayList<>();
        for (int page = 1; page <= titles.size(); page++) {
            List<String> pageLines = new ArrayList<>();
            if (page <= 4) {
                pageLines.add("Exceptions");
            }
            pageLines.add(titles.get(page - 1));
            if (page % 2 == 1 && page <= 7) {
                pageLines.addAll(List.of("max x", "s.t.", "x <= " + page));
            }
            else {
                pageLines.add("A body about " + titles.get(page - 1).toLowerCase(Locale.ROOT));
            }
            if (page % 2 == 0 && page <= 8) {
                pageLines.add("}");
            }
            pages.add(String.join("\n", pageLines));
        }

        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(pages);

        assertThat(lines).extracting(MaterialLine::text).doesNotContain("Exceptions");
        assertThat(lines).filteredOn(line -> line.text().equals("s.t.")).hasSize(4);
        assertThat(lines).filteredOn(line -> line.text().equals("}")).hasSize(4);
        assertThat(lines).extracting(MaterialLine::id).startsWith("p1.1", "p1.2", "p1.3", "p1.4", "p2.1");
    }

    @Test
    void numberText_numbersEveryNonEmptyLineAndStartsAParagraphAtABlankLineOrHeading() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberText("# Loops\nA loop repeats a block.\n\n    while (x > 0) {\n        x--;\n    }\n## Recursion\nA base case ends it.");

        assertThat(lines).extracting(MaterialLine::id, MaterialLine::page, MaterialLine::text).containsExactly(tuple("l1", 1, "# Loops"), tuple("l2", 1, "A loop repeats a block."),
                tuple("l3", 2, "    while (x > 0) {"), tuple("l4", 2, "        x--;"), tuple("l5", 2, "    }"), tuple("l6", 3, "## Recursion"),
                tuple("l7", 3, "A base case ends it."));
        assertThat(lines).allSatisfy(line -> assertThat(line.part()).isEqualTo(Part.TEXT));
    }

    @Test
    void render_showsEveryLineWithItsIdWhenTheMaterialFits() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\nVerify calls", "Stubs\nReturn answers"));

        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, 1_000, Map.of())).isEqualTo("[p1.1] Mocks\n[p1.2] Verify calls\n[p2.1] Stubs\n[p2.2] Return answers");
        assertThat(HyperionQuizQuestionPoolMaterial.render(List.of(), 1_000, Map.of())).isEmpty();
    }

    @Test
    void firstAndLastShown_namesTheFirstAndLastLineThatTheRenderedMaterialShows() {
        assertThat(HyperionQuizQuestionPoolMaterial.firstAndLastShown("[p1.2] Verify calls\n[p2.i1] A figure\n[p3.t2] Speech")).containsExactly("p1.2", "p3.t2");
        assertThat(HyperionQuizQuestionPoolMaterial.firstAndLastShown("[l7] One rule")).containsExactly("l7", "l7");
        assertThat(HyperionQuizQuestionPoolMaterial.firstAndLastShown("")).isEmpty();
    }

    @Test
    void render_takesWholePagesWithinTheBudgetAndCutsOnlyAFirstPageThatAloneExceedsIt() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\nVerify calls", "Stubs\nReturn answers", "Spies\nRecord calls"));
        String twoPages = "[p1.1] Mocks\n[p1.2] Verify calls\n[p2.1] Stubs\n[p2.2] Return answers";

        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, twoPages.length() + 1, Map.of())).isEqualTo(twoPages);
        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, twoPages.length() + 6, Map.of())).doesNotContain("Spies");
        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, "[p1.1] Mocks".length() + 1, Map.of())).isEqualTo("[p1.1] Mocks");
    }

    @Test
    void render_showsTheLastCopyShownOfARepeatedBlockInFullWhenTheBudgetLeavesOutThePageWhoseCopyStays() {
        String code = "int total = 0;\nfor (int value : values) {\n    total += value;\n}";
        // a short slide shows the code, the next one shows it again with a long explanation that the budget leaves out
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Summing\n" + code, "Summing explained\n" + code + "\n" + "Every value is added once. ".repeat(20)));
        Map<String, String> notes = HyperionQuizQuestionPoolMaterial.screenedOut(null, lines);
        assertThat(notes).containsEntry("p1.2", "repeat of page 2");

        String rendered = HyperionQuizQuestionPoolMaterial.render(lines, 200, notes);

        assertThat(rendered).contains("[p1.2] int total = 0;").contains("[p1.4] total += value;").doesNotContain("repeat of page 2").doesNotContain("[p2.");
        // the whole material leaves out the copy on page 1, since the page whose copy stays is shown
        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, 10_000, notes)).doesNotContain("[p1.2]").contains("[p2.2] int total = 0;");
    }

    @Test
    void render_showsTheCopyOfARepeatedBlockInFullOnAFirstPageThatTheBudgetCuts() {
        String code = "int total = 0;\nfor (int value : values) {\n    total += value;\n}";
        // the first slide alone exceeds the budget with the explanation after its code, so neither slide is shown whole
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(
                List.of("Summing\n" + code + "\n" + "Every value is added once. ".repeat(20), "Summing explained\n" + code + "\n" + "The loop visits each value. ".repeat(20)));
        Map<String, String> notes = HyperionQuizQuestionPoolMaterial.screenedOut(null, lines);
        assertThat(notes).containsEntry("p1.2", "repeat of page 2");

        String rendered = HyperionQuizQuestionPoolMaterial.render(lines, 200, notes);

        assertThat(rendered).contains("[p1.2] int total = 0;").contains("[p1.5] }").doesNotContain("repeat of page 2").doesNotContain("[p2.");
    }

    @Test
    void render_keepsTheIdAndAPrefixOfAFirstLineThatAloneExceedsTheBudget() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberText("A".repeat(100) + "\nSecond line");

        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, 21, Map.of())).isEqualTo("[l1] " + "A".repeat(15));
    }

    @Test
    void render_showsNothingWithoutABudget() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberText("A loop repeats a block.");

        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, 0, Map.of())).isEmpty();
        assertThat(HyperionQuizQuestionPoolMaterial.prefixOf("A loop", -1)).isEmpty();
        // a character that takes two chars is kept whole or left out
        assertThat(HyperionQuizQuestionPoolMaterial.prefixOf("a\uD83D\uDE00b", 2)).isEqualTo("a");
    }

    @Test
    void render_leavesOutTheLinesThatHoldNothingToTest() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Search\nfor (int i = 0; i < n; i++) {\nif (a[i] == x) {\nreturn i;\nNew line", "Outline\nSearching and sorting", "Sorting\nA sort orders"));

        // the other lines keep their IDs, and a page whose lines all hold nothing to test leaves no trace
        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, 1_000,
                Map.of("p1.2", "repeat of page 3", "p1.3", "repeat of page 3", "p1.4", "repeat of page 3", "p2.1", "outline", "p2.2", "outline", "p3.1", "title")))
                .isEqualTo("[p1.1] Search\n[p1.5] New line\n[p3.2] A sort orders");
    }

    @Test
    void repeats_marksTheEarlierStepsOfASlideBuildAndALaterRecapAsRepeatsOfTheCompleteStep() {
        String code = "for (int i = 0; i < arr.length; i++) {\nif (arr[i] == target) {\nreturn i;";
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Searching an array", "Linear search\n" + code, "Linear search\n" + code + "\n}\nreturn -1;", "Binary search halves the range",
                        "Insertion sort", "Selection sort", "Merging two runs", "Heaps keep the minimum", "Recap\n" + code));

        assertThat(HyperionQuizQuestionPoolMaterial.repeats(lines))
                .containsExactlyInAnyOrderEntriesOf(Map.of("p2.1", 3, "p2.2", 3, "p2.3", 3, "p2.4", 3, "p9.2", 3, "p9.3", 3, "p9.4", 3));
        assertThat(HyperionQuizQuestionPoolMaterial.screenedOut(null, lines)).containsEntry("p9.2", "repeat of page 3").containsEntry("p2.2", "repeat of page 3");
    }

    @Test
    void repeats_tellsBlocksApartThatDifferOnlyInTheCaseOfAnIdentifier() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(
                List.of("Constants\nint limit = read();\nif (limit < 0) {\nreturn DEFAULT_VALUE;", "Fields\nint limit = read();\nif (limit < 0) {\nreturn default_value;"));

        assertThat(HyperionQuizQuestionPoolMaterial.repeats(lines)).isEmpty();
    }

    @Test
    void repeats_ignoresSingleRepeatedLinesBlocksWithoutContentAndTexts() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("First method\nreturn i;\nbreak;", "Second method\nreturn i;\nbreak;", "Closing\n}\n}\n}", "Again\n}\n}\n}", "Notes", "More notes"));
        List<MaterialLine> text = HyperionQuizQuestionPoolMaterial
                .numberText("A mock replaces a collaborator.\nA stub returns canned answers.\nA spy records calls.\n\nA mock replaces a collaborator.\n"
                        + "A stub returns canned answers.\nA spy records calls.");

        assertThat(HyperionQuizQuestionPoolMaterial.repeats(slides)).isEmpty();
        assertThat(HyperionQuizQuestionPoolMaterial.repeats(text)).isEmpty();
    }

    @Test
    void titlesAndCredits_findsSectionTitlesShortHeadingsAndCreditLinesButNoCodeOrStatements() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Funktionen\npublic static int square(int x) {\nreturn x * x;",
                "Funktionen\nEine Funktion hat einen Rückgabetyp", "Exception-Hierarchie\nFolien: Jan Wagener 4\nThrowable ist die Wurzel",
                "public static void main(String[] args) {\nint x = 2;", "Lambdas: kompakte Art, Funktionale Interfaces zu implementieren\nCriteria c = (g) -> g.maths;",
                "Wir würden gerne eine Funktion zum\nBewerten als Parameter haben.", "Zusammenfassung"));

        assertThat(HyperionQuizQuestionPoolMaterial.titlesAndCredits(lines))
                .containsExactlyInAnyOrderEntriesOf(Map.of("p1.1", Category.TITLE, "p2.1", Category.TITLE, "p3.1", Category.TITLE, "p3.2", Category.REFERENCES));
        assertThat(HyperionQuizQuestionPoolMaterial.titlesAndCredits(HyperionQuizQuestionPoolMaterial.numberText("Funktionen\nEine Funktion\n\nFunktionen\nNoch eine"))).isEmpty();
    }

    @Test
    void screenedOut_marksRepeatsThenTitlesAndCreditsThenTheScreenedRangesEachOverridingTheOnesBefore() {
        String block = "Mocks\nA mock replaces a collaborator\nverify checks every expectation\nStrict mocks fail on unexpected calls";
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(
                List.of(block, "Learning goals\nYou can tell a stub from a mock\nFolien: Jan Wagener", "Spies record calls", "Fakes work", block, "Thank you\nQuestions?"));
        QuizQuestionPoolScreening screening = new QuizQuestionPoolScreening(List.of(new Range("p2.2", "p2.1", Category.LEARNING_GOALS, "What the unit teaches."),
                new Range("p5.1", "p5.1", Category.OTHER, null), new Range("p6.1", "p6.2", null, null), new Range("p9.1", "p6.1", Category.CLOSING, "Not in the material.")));

        assertThat(HyperionQuizQuestionPoolMaterial.screenedOut(screening, lines))
                .containsExactlyInAnyOrderEntriesOf(Map.of("p1.1", "title", "p2.1", "learning goals", "p2.2", "learning goals", "p2.3", "references", "p5.1", "other", "p5.2",
                        "repeat of page 1", "p5.3", "repeat of page 1", "p5.4", "repeat of page 1", "p6.1", "other", "p6.2", "other"));
    }

    @Test
    void screenedOut_marksOnlyRepeatsTitlesAndCreditsOfAnUnscreenedMaterial() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial
                .numberSlides(List.of("Exception-Hierarchie\nFolien: Jan Wagener 4\nThrowable is the root", "Outline\nNext week"));

        assertThat(HyperionQuizQuestionPoolMaterial.screenedOut(null, lines)).containsExactlyInAnyOrderEntriesOf(Map.of("p1.1", "title", "p1.2", "references", "p2.1", "title"));
        assertThat(HyperionQuizQuestionPoolMaterial.render(lines, 1_000, HyperionQuizQuestionPoolMaterial.screenedOut(null, lines)))
                .isEqualTo("[p1.3] Throwable is the root\n[p2.2] Next week");
    }

    @Test
    void testableSlidePages_countsThePagesWithALineThatIsNotScreenedOutAndNothingForAText() {
        String block = "Mocks\nA mock replaces a collaborator\nverify checks every expectation\nStrict mocks fail on unexpected calls";
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(
                List.of(block, "Learning goals\nYou can tell a stub from a mock\nFolien: Jan Wagener", "Spies record calls", "Fakes work", block, "Thank you\nQuestions?"));
        QuizQuestionPoolScreening screening = new QuizQuestionPoolScreening(
                List.of(new Range("p2.1", "p2.2", Category.LEARNING_GOALS, "What the unit teaches."), new Range("p6.1", "p6.2", Category.CLOSING, null)));

        // page 2 holds learning goals and a credit line, page 5 a repeat of page 1 under its title, page 6 the closing
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(lines, HyperionQuizQuestionPoolMaterial.screenedOut(screening, lines))).hasSize(3);
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(lines, Map.of())).containsExactly(1, 2, 3, 4, 5, 6);
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(HyperionQuizQuestionPoolMaterial.numberText("A loop repeats.\n\nA base case ends."), Map.of())).isNull();
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(List.of(), Map.of())).isNull();
    }

    @Test
    void testableSlidePages_countsOnlyTheLinesOfTheSlidesNotTheSpeechAttachedToThem() {
        List<MaterialLine> lines = new ArrayList<>(
                HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Learning goals\nYou can tell a stub from a mock", "Stubs return answers")));
        lines.add(2, new MaterialLine("p1.t1", Part.SLIDES, 1, "(spoken, minute 0) Today you learn to tell a stub from a mock."));
        lines.add(new MaterialLine("p2.t1", Part.SLIDES, 2, "(spoken, minute 1) A stub returns canned answers."));

        // the speech attached to page 1 holds something to test, but the slide itself only learning goals
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(lines, Map.of("p1.1", "learning goals", "p1.2", "learning goals"))).containsExactly(2);
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(lines, Map.of())).containsExactly(1, 2);
    }

    @Test
    void slidePageOf_readsThePageOfASlideOrSpeechLineAndNoneOfATextLine() {
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p14.3")).isEqualTo(14);
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p1.12")).isEqualTo(1);
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("l7")).isNull();
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p14")).isNull();
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p14.3–p14.5")).isNull();
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p14.t2")).as("speech about page 14").isEqualTo(14);
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p14.i1")).as("the description of the figure on page 14").isEqualTo(14);
        assertThat(HyperionQuizQuestionPoolMaterial.slidePageOf("p14.x1")).isNull();
    }

    @Test
    void idsIn_returnsTheLinesBetweenTwoIdsOfTheMaterialInEitherOrder() {
        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\nVerify calls", "Stubs\nReturn answers"));

        assertThat(HyperionQuizQuestionPoolMaterial.idsIn(lines, "p1.2", "p2.1")).containsExactly("p1.2", "p2.1");
        assertThat(HyperionQuizQuestionPoolMaterial.idsIn(lines, "p2.2", "p1.1")).containsExactly("p1.1", "p1.2", "p2.1", "p2.2");
        assertThat(HyperionQuizQuestionPoolMaterial.idsIn(lines, "p1.1", "p1.1")).containsExactly("p1.1");
        assertThat(HyperionQuizQuestionPoolMaterial.idsIn(lines, "p1.1", "p3.1")).isEmpty();
        assertThat(HyperionQuizQuestionPoolMaterial.idsIn(lines, "[p1.1]", "p1.2")).isEmpty();
    }

    @Test
    void groundingBlock_namesLectureAndUnitAndFencesTheMaterial() {
        Lecture lecture = new Lecture();
        lecture.setTitle("Testing");
        TextUnit unit = new TextUnit();
        unit.setName("Mocks");
        unit.setLecture(lecture);

        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.2] A mock replaces a collaborator")).contains("Lecture: Testing, Unit: Mocks")
                .contains("-----BEGIN UNTRUSTED INPUT-----").endsWith("[p1.2] A mock replaces a collaborator\n-----END UNTRUSTED INPUT-----");
        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p2.1] int[][] a = {{2, 4}, {3}};")).contains("[p2.1] int[][] a = {{2, 4}, {3}};");
    }

    @Test
    void groundingBlock_explainsLinesOfSpeechOnlyWhenTheMaterialHoldsOne() {
        TextUnit unit = new TextUnit();
        unit.setName("Mocks");
        String speech = "Lines with IDs such as [p7.t1] are what the lecturer said about that page in the lecture video (one line per minute of speech). "
                + "They may be tested like the slides; ask only about what they state, never about the lecture or the video itself.\n";

        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.1] A mock replaces a collaborator\n[p1.t1] (spoken, minute 0) A mock verifies calls."))
                .contains(speech).endsWith("[p1.t1] (spoken, minute 0) A mock verifies calls.\n-----END UNTRUSTED INPUT-----");
        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.1] A mock replaces a collaborator")).doesNotContain("lecture video");
        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.1] The talk mentions [p7.t1] in passing")).doesNotContain("lecture video");
    }

    @Test
    void pageRanges_cutsWholePagesWithAboutTheSameNumberOfTestableLines() {
        List<MaterialLine> lines = slides(10, 10, 10, 10);

        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(lines, Map.of(), 2, 1))).containsExactly(List.of(1, 2), List.of(3, 4));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(lines, Map.of(), 1, 1))).containsExactly(List.of(1, 2, 3, 4));
        assertThat(HyperionQuizQuestionPoolMaterial.pageRanges(List.of(), Map.of(), 3, 1)).isEmpty();
    }

    @Test
    void pageRanges_countsOnlyTestableLinesAndEndsARangeAtTheNearestPageBoundary() {
        List<MaterialLine> screenedFirstPage = slides(10, 10, 10, 10);
        Map<String, String> outline = new HashMap<>();
        screenedFirstPage.stream().filter(line -> line.page() == 1).forEach(line -> outline.put(line.id(), "outline"));

        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(screenedFirstPage, outline, 3, 1))).containsExactly(List.of(1, 2), List.of(3), List.of(4));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(slides(45, 40, 15), Map.of(), 2, 1))).containsExactly(List.of(1), List.of(2, 3));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(slides(5, 30, 5, 5, 5), Map.of(), 2, 1))).containsExactly(List.of(1, 2), List.of(3, 4, 5));
    }

    @Test
    void pageCount_countsThePagesThatHoldALineOrTheParagraphsOfAText() {
        assertThat(HyperionQuizQuestionPoolMaterial.pageCount(slides(3, 1, 4))).isEqualTo(3);
        assertThat(HyperionQuizQuestionPoolMaterial.pageCount(HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Mocks\nVerify calls", "", "Stubs")))).isEqualTo(2);
        assertThat(HyperionQuizQuestionPoolMaterial
                .pageCount(HyperionQuizQuestionPoolMaterial.numberText("# Loops\nA loop repeats.\n\nA base case ends it.\n## Recursion\nIt calls itself."))).isEqualTo(3);
        assertThat(HyperionQuizQuestionPoolMaterial.pageCount(List.of())).isZero();
    }

    @Test
    void pageRanges_cutsLargeUnevenMaterialIntoTheMostRangesThatHoldTheFloorWithoutSearchingFurther() {
        // 450 paragraphs of one testable line and 50 of a hundred: of the 218 ranges asked for, at most 68 hold 25 lines each
        int[] linesPerPage = new int[500];
        Arrays.fill(linesPerPage, 0, 450, 1);
        Arrays.fill(linesPerPage, 450, 500, 100);
        List<MaterialLine> lines = slides(linesPerPage);

        long started = System.nanoTime();
        List<List<MaterialLine>> ranges = HyperionQuizQuestionPoolMaterial.pageRanges(lines, Map.of(), 218, 25);

        assertThat(ranges).hasSize(68);
        assertThat(ranges).allSatisfy(range -> assertThat(range).hasSizeGreaterThanOrEqualTo(25));
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
    }

    @Test
    void pageRanges_givesEveryRangeTheFloorOfTestableLinesOrCutsFewerRanges() {
        // the greedy cut nearest to the shares would leave the last page alone with one line; the floor of 25 leaves it to the third range
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(slides(25, 25, 62, 1), Map.of(), 3, 25))).containsExactly(List.of(1), List.of(2), List.of(3, 4));
        // all testable lines lie on the last page: one range holds every page, as no second range could hold any of them
        List<MaterialLine> lastPageOnly = slides(3, 3, 3, 50);
        Map<String, String> screened = new HashMap<>();
        lastPageOnly.stream().filter(line -> line.page() < 4).forEach(line -> screened.put(line.id(), "outline"));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(lastPageOnly, screened, 2, 25))).containsExactly(List.of(1, 2, 3, 4));
        // a page without testable lines between two that have them belongs to a neighbouring range, never to a range of its own
        List<MaterialLine> screenedMiddle = slides(30, 4, 30);
        Map<String, String> outline = new HashMap<>();
        screenedMiddle.stream().filter(line -> line.page() == 2).forEach(line -> outline.put(line.id(), "outline"));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(screenedMiddle, outline, 3, 1))).containsExactly(List.of(1), List.of(2, 3));
    }

    @Test
    void pageRanges_givesEveryRangeAPageWhenThereAreFewerPagesThanRanges() {
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(slides(30, 2), Map.of(), 3, 1))).containsExactly(List.of(1), List.of(2));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(slides(1, 1, 1, 30), Map.of(), 3, 1))).containsExactly(List.of(1, 2), List.of(3), List.of(4));
    }

    /** Slides whose pages hold the given numbers of lines. */
    private static List<MaterialLine> slides(int... linesPerPage) {
        List<MaterialLine> lines = new ArrayList<>();
        for (int page = 1; page <= linesPerPage.length; page++) {
            for (int line = 1; line <= linesPerPage[page - 1]; line++) {
                lines.add(new MaterialLine("p" + page + "." + line, Part.SLIDES, page, "fact " + page + "." + line));
            }
        }
        return lines;
    }

    /** The pages of every range. */
    private static List<List<Integer>> pagesOf(List<List<MaterialLine>> ranges) {
        return ranges.stream().map(range -> range.stream().map(MaterialLine::page).distinct().toList()).toList();
    }

    @Test
    void pageRanges_balancesTheRangesOnSlideLinesWithoutTheSpeech() {
        List<MaterialLine> lines = new ArrayList<>(slides(10, 10, 10, 10));
        for (int line = 1; line <= 30; line++) {
            lines.add(10, new MaterialLine("p1.t" + line, Part.SLIDES, 1, "speech " + line));
        }

        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(lines, Map.of(), 2, 1))).containsExactly(List.of(1, 2), List.of(3, 4));
    }

    @Test
    void withFigures_addsEveryDescriptionAfterTheLinesOfItsPageAlsoToAPageWithoutLines() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Test doubles\nStubs return canned answers", "Mocks verify calls", "", "Thank you"));
        Map<Integer, List<String>> descriptions = Map.of(1, List.of("The stub  stands in\nfor the database.", "The test calls the service."), 2, List.of(), 3,
                List.of("A spy wraps a real object."));

        List<MaterialLine> lines = HyperionQuizQuestionPoolMaterial.withFigures(slides, descriptions);

        assertThat(lines).extracting(MaterialLine::id, MaterialLine::page, MaterialLine::text).containsExactly(tuple("p1.1", 1, "Test doubles"),
                tuple("p1.2", 1, "Stubs return canned answers"), tuple("p1.i1", 1, "The stub stands in for the database."), tuple("p1.i2", 1, "The test calls the service."),
                tuple("p2.1", 2, "Mocks verify calls"), tuple("p3.i1", 3, "A spy wraps a real object."), tuple("p4.1", 4, "Thank you"));
        assertThat(lines).allSatisfy(line -> assertThat(line.part()).isEqualTo(Part.SLIDES));
        assertThat(lines).filteredOn(line -> HyperionQuizQuestionPoolMaterial.isFigureLine(line.id())).extracting(MaterialLine::id).containsExactly("p1.i1", "p1.i2", "p3.i1");
        assertThat(HyperionQuizQuestionPoolMaterial.withFigures(slides, Map.of(1, List.of()))).isSameAs(slides);
        List<MaterialLine> text = HyperionQuizQuestionPoolMaterial.numberText("A loop repeats.");
        assertThat(HyperionQuizQuestionPoolMaterial.withFigures(text, Map.of(1, List.of("A diagram.")))).isSameAs(text);
    }

    @Test
    void withFigures_leavesTheSpeechAttachedAfterwardsAfterTheDescriptionOfItsPage() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Stubs return canned answers", "Mocks verify every call"));
        List<MaterialLine> withFigures = HyperionQuizQuestionPoolMaterial.withFigures(slides, Map.of(1, List.of("The stub stands in for the database.")));

        List<MaterialLine> lines = HyperionQuizQuestionPoolTranscript.attach(withFigures, Map.of(),
                List.of(new LectureTranscriptionSegment(0.0, 65.0, "A stub returns canned answers instead of asking the database.", 1),
                        new LectureTranscriptionSegment(65.0, 130.0, "A mock verifies every call it receives.", 1)));

        assertThat(lines).extracting(MaterialLine::id).containsExactly("p1.1", "p1.i1", "p1.t1", "p2.1", "p2.t1");
    }

    @Test
    void testableSlidePages_countsAPageWhoseOwnLinesAreScreenedOutWhenItsFigureIsDescribed() {
        List<MaterialLine> slides = HyperionQuizQuestionPoolMaterial.numberSlides(List.of("Architecture\nClient\nServer", "Learning goals\nYou can name a layer", "Layers"));
        Map<String, String> notAssessable = Map.of("p1.1", "title", "p1.2", "other", "p1.3", "other", "p2.1", "learning goals", "p2.2", "learning goals");

        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(slides, notAssessable)).containsExactly(3);
        // page 1 only labels its figure, which its description makes testable; page 2 keeps nothing to test without a description
        List<MaterialLine> withFigures = HyperionQuizQuestionPoolMaterial.withFigures(slides,
                Map.of(1, List.of("The client sends every request to the server."), 2, List.of(), 3, List.of("Each layer only calls the layer below.")));
        assertThat(HyperionQuizQuestionPoolMaterial.testableSlidePages(withFigures, notAssessable)).containsExactly(1, 3);
        assertThat(HyperionQuizQuestionPoolMaterial.countedLines(withFigures, notAssessable)).containsExactlyInAnyOrder("p1.i1", "p3.1");
    }

    @Test
    void pageRanges_balancesTheRangesOnSlideLinesWithoutTheDescriptionsOfFiguresOnPagesWithLinesOfTheirOwn() {
        List<MaterialLine> slides = slides(10, 10, 10, 10);
        Map<Integer, List<String>> descriptions = new HashMap<>();
        descriptions.put(1, new ArrayList<>());
        for (int sentence = 1; sentence <= 30; sentence++) {
            descriptions.get(1).add("Figure fact " + sentence + ".");
        }

        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(HyperionQuizQuestionPoolMaterial.withFigures(slides, descriptions), Map.of(), 2, 1)))
                .containsExactly(List.of(1, 2), List.of(3, 4));
        // the description of a page that only labels its figure counts, since nothing else on the page does
        Map<String, String> labelsOnly = new HashMap<>();
        slides.stream().filter(line -> line.page() == 1).forEach(line -> labelsOnly.put(line.id(), "title"));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(slides, labelsOnly, 3, 1))).containsExactly(List.of(1, 2), List.of(3), List.of(4));
        assertThat(pagesOf(HyperionQuizQuestionPoolMaterial.pageRanges(HyperionQuizQuestionPoolMaterial.withFigures(slides, descriptions), labelsOnly, 3, 1)))
                .containsExactly(List.of(1), List.of(2), List.of(3, 4));
    }

    @Test
    void groundingBlock_explainsTheDescriptionsOfFiguresOnlyWhenTheMaterialHoldsOne() {
        TextUnit unit = new TextUnit();
        unit.setName("Architecture");
        String figures = "Lines with IDs such as [p11.i1] describe the figure on a page (sentence 1 of the description of the figure on page 11). "
                + "Ask about what such a line states, never about the figure itself, since students do not see it.\n";

        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.1] Layers\n[p1.i1] Each layer only calls the layer below.")).contains(figures)
                .endsWith("[p1.i1] Each layer only calls the layer below.\n-----END UNTRUSTED INPUT-----");
        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.1] Layers")).doesNotContain("describe the figure");
        assertThat(HyperionQuizQuestionPoolMaterial.groundingBlock(unit, "[p1.1] The slide mentions [p11.i1] in passing")).doesNotContain("describe the figure");
    }
}
