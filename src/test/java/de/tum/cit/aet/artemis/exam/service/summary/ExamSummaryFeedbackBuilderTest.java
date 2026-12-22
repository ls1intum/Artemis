package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.domain.GradingInstruction;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSegmentDTO;
import de.tum.cit.aet.artemis.exam.service.summary.ExamSummaryFeedbackBuilder.References;
import de.tum.cit.aet.artemis.programming.domain.ProgrammingExerciseTestCase;
import de.tum.cit.aet.artemis.text.domain.TextBlock;

/**
 * The stored feedback holds identifiers, prefixes and JSON for the client to interpret. On paper nobody interprets them.
 */
class ExamSummaryFeedbackBuilderTest {

    private static final String ISSUE = "{\"filePath\":\"src/Sort.java\",\"startLine\":12,\"endLine\":14,\"rule\":\"EI_EXPOSE_REP\",\"message\":\"May expose representation\"}";

    private static References references(boolean showTestDetails) {
        return new References(Map.of(), Map.of(), Map.of(), showTestDetails);
    }

    private static Feedback feedback(long id, FeedbackType type, String text, String detailText) {
        var feedback = new Feedback();
        feedback.setId(id);
        feedback.setType(type);
        feedback.setText(text);
        feedback.setDetailText(detailText);
        feedback.setCredits(1.0);
        return feedback;
    }

    private static Feedback testFeedback(long id, String name, boolean passed, String message) {
        var testCase = new ProgrammingExerciseTestCase();
        testCase.setId(id * 10);
        testCase.setTestName(name);
        var feedback = feedback(-2 * id, FeedbackType.AUTOMATIC, null, message);
        feedback.setTestCase(testCase);
        feedback.setPositive(passed);
        return feedback;
    }

    private static FeedbackSummaryDTO only(Feedback feedback, References references) {
        return ExamSummaryFeedbackBuilder.build(List.of(feedback), references, null).items().getFirst();
    }

    private static TextBlock block(String id, String text, String answer) {
        var block = new TextBlock();
        block.setId(id);
        block.setText(text);
        block.setStartIndex(answer.indexOf(text));
        block.setEndIndex(answer.indexOf(text) + text.length());
        return block;
    }

    @Test
    void build_aTest_isNamedOnlyIfTheNamesAreShown() {
        var shown = only(testFeedback(1, "testSort", false, "expected 1"), references(true));
        var hidden = only(testFeedback(1, "testSort", false, "expected 1"), references(false));

        assertThat(shown.kind()).isEqualTo(ExamSummaryFeedbackKind.TEST);
        assertThat(shown.text()).isEqualTo("testSort");
        assertThat(shown.testCaseId()).isEqualTo(10);
        assertThat(shown.positive()).isFalse();
        assertThat(hidden.text()).isNull();
        assertThat(hidden.detailText()).isEqualTo("expected 1");
    }

    @Test
    void build_aCodeIssue_hasALocationAndTheRuleOnlyIfShown() {
        var feedback = feedback(-3, FeedbackType.AUTOMATIC, Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + "Bad Practice", ISSUE);

        var shown = only(feedback, references(true));
        var hidden = only(feedback, references(false));

        assertThat(shown.kind()).isEqualTo(ExamSummaryFeedbackKind.CODE_ISSUE);
        assertThat(shown.text()).isEqualTo("Bad Practice");
        assertThat(shown.reference()).isEqualTo("src/Sort.java:12-14");
        assertThat(shown.detailText()).isEqualTo("EI_EXPOSE_REP: May expose representation");
        assertThat(hidden.detailText()).isEqualTo("May expose representation");
    }

    @Test
    void build_aCodeIssueThatIsNotJson_isPrintedAsStored() {
        var issue = only(feedback(-3, FeedbackType.AUTOMATIC, Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + "Style", "plain message"), references(true));

        assertThat(issue.text()).isEqualTo("Style");
        assertThat(issue.detailText()).isEqualTo("plain message");
    }

    @Test
    void build_identifiersAndPrefixes_areNotPrinted() {
        var policy = only(feedback(1, FeedbackType.AUTOMATIC, Feedback.SUBMISSION_POLICY_FEEDBACK_IDENTIFIER + "Submission Penalty Policy", "too many"), references(true));
        var suggestion = only(feedback(2, FeedbackType.MANUAL, "FeedbackSuggestion:accepted:Naming", "use verbs"), references(true));

        assertThat(policy.kind()).isEqualTo(ExamSummaryFeedbackKind.SUBMISSION_POLICY);
        assertThat(policy.text()).isEqualTo("Submission Penalty Policy");
        assertThat(suggestion.kind()).isEqualTo(ExamSummaryFeedbackKind.REVIEW);
        assertThat(suggestion.text()).isEqualTo("Naming");
    }

    @Test
    void build_aGradingInstruction_isPartOfTheText() {
        var feedback = feedback(1, FeedbackType.MANUAL, null, "and more");
        var instruction = new GradingInstruction();
        instruction.setFeedback("The roles are named");
        feedback.setGradingInstruction(instruction);

        assertThat(only(feedback, references(true)).detailText()).isEqualTo("The roles are named\nand more");
    }

    @Test
    void build_referencesOfCodeAndDiagrams_areReadable() {
        var inline = feedback(1, FeedbackType.MANUAL, "File", "x");
        inline.setReference("file:src/Sort.java_line:11");
        var element = feedback(2, FeedbackType.MANUAL, null, "x");
        element.setReference("Class:abc");
        var unknown = feedback(3, FeedbackType.MANUAL, null, "x");
        unknown.setReference("Class:gone");

        var items = ExamSummaryFeedbackBuilder.build(List.of(inline, element, unknown), new References(Map.of(), Map.of(), Map.of("abc", "Book"), true), null).items();

        assertThat(items).extracting(FeedbackSummaryDTO::reference).containsExactly("src/Sort.java:12", "Book", null);
    }

    @Test
    void build_textBlocks_areNumberedInTheOrderOfTheTextWithoutLosingACharacter() {
        String answer = "First sentence. Second sentence. Third.";
        var second = feedback(1, FeedbackType.MANUAL, null, "about the second");
        second.setReference("b2");
        var first = feedback(2, FeedbackType.MANUAL, null, "about the first");
        first.setReference("b1");
        var overlapping = feedback(3, FeedbackType.MANUAL, null, "about an overlap");
        overlapping.setReference("b3");
        var blocks = Map.of("b1", block("b1", "First sentence.", answer), "b2", block("b2", "Second sentence.", answer), "b3", block("b3", "sentence. Second", answer));

        var printed = ExamSummaryFeedbackBuilder.build(List.of(second, first, overlapping), new References(Map.of(), blocks, Map.of(), true), answer);

        assertThat(printed.segments()).containsExactly(new TextSegmentDTO("First sentence.", 1), new TextSegmentDTO(" ", null), new TextSegmentDTO("Second sentence.", 2),
                new TextSegmentDTO(" Third.", null));
        assertThat(printed.items()).extracting(FeedbackSummaryDTO::number).containsExactly(2, 1, null);
        assertThat(printed.items()).extracting(FeedbackSummaryDTO::reference).containsExactly("Second sentence.", "First sentence.", "sentence. Second");
    }

    @Test
    void build_aLongText_isPrintedInFullUpToTheLimit() {
        var preview = feedback(7, FeedbackType.MANUAL, null, "preview");
        String full = "x".repeat(ExamSummaryTextLimiter.MAX_FEEDBACK_LENGTH + 40);

        var item = only(preview, new References(Map.of(7L, full), Map.of(), Map.of(), true));

        assertThat(item.detailText()).hasSize(ExamSummaryTextLimiter.MAX_FEEDBACK_LENGTH);
        assertThat(item.truncation().omitted()).isEqualTo(40);
        assertThat(item.truncation().sha256()).isEqualTo(ExamSummaryTextLimiter.sha256(full));
    }

    @Test
    void build_moreItemsThanTheLimit_leavesOutCodeIssuesButNeverTests() {
        var feedbacks = new ArrayList<Feedback>();
        for (int i = 1; i <= ExamSummaryFeedbackBuilder.MAX_FEEDBACK_ITEMS + 10; i++) {
            feedbacks.add(feedback(-2L * i - 1, FeedbackType.AUTOMATIC, Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + "Style", ISSUE));
            feedbacks.add(testFeedback(i, "test" + i, true, null));
        }

        var printed = ExamSummaryFeedbackBuilder.build(feedbacks, references(true), null);

        assertThat(printed.omitted().omitted()).isEqualTo(10);
        assertThat(printed.items()).filteredOn(item -> item.kind() == ExamSummaryFeedbackKind.TEST).hasSize(ExamSummaryFeedbackBuilder.MAX_FEEDBACK_ITEMS + 10);
    }

    @Test
    void build_theOrderOfTheDatabase_doesNotChangeTheDocument() {
        var feedbacks = List.of(testFeedback(2, "b", true, null), feedback(5, FeedbackType.MANUAL, "m", null), testFeedback(1, "a", true, null));

        var items = ExamSummaryFeedbackBuilder.build(feedbacks, references(true), null).items();

        assertThat(ExamSummaryFeedbackBuilder.build(feedbacks.reversed(), references(true), null).items()).isEqualTo(items);
    }
}
