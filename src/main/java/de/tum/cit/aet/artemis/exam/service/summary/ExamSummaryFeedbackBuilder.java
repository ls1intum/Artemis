package de.tum.cit.aet.artemis.exam.service.summary;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;

import tools.jackson.core.JacksonException;

import de.tum.cit.aet.artemis.assessment.domain.Feedback;
import de.tum.cit.aet.artemis.assessment.domain.FeedbackType;
import de.tum.cit.aet.artemis.assessment.dto.FeedbackItemDTO;
import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.FeedbackSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TextSegmentDTO;
import de.tum.cit.aet.artemis.exam.dto.summary.pdf.ExamSummaryDocumentDTO.TruncationDTO;
import de.tum.cit.aet.artemis.programming.dto.StaticCodeAnalysisIssue;
import de.tum.cit.aet.artemis.text.domain.TextBlock;

/**
 * Turns the feedback of a result, which stores identifiers and references for the client to interpret, into items that can be read on paper.
 * <p>
 * It does not decide what is visible: the feedback it gets is already filtered for the profile of the document.
 * Not a Spring bean; it is a part of {@link ExamSummaryDocumentService}.
 */
final class ExamSummaryFeedbackBuilder {

    /** The most feedback items of one exercise besides the tests, which are as many as the exercise has and give the tasks of the problem statement their status. */
    static final int MAX_FEEDBACK_ITEMS = 500;

    private static final int MAX_QUOTE_LENGTH = 120;

    /** The prefixes with which the assessment marks a suggestion that an assessor accepted or adapted, see {@code feedback.model.ts}. The longer ones come first. */
    private static final List<String> SUGGESTION_PREFIXES = List.of("FeedbackSuggestion:accepted:", "FeedbackSuggestion:adapted:", "FeedbackSuggestion:",
            "NonGradedFeedbackSuggestion:");

    /** The reference of inline feedback in the code editor, whose lines are counted from 0. */
    private static final Pattern FILE_REFERENCE = Pattern.compile("^file:(?<file>.+?)_line:(?<line>\\d{1,9})");

    /**
     * What the feedback refers to.
     *
     * @param longTexts       the full text of the feedback whose stored detail text is only a preview, by feedback id
     * @param textBlocks      the parts of a text answer by their id, which is the reference of the feedback about it
     * @param elementNames    the names of the elements of a diagram by their id
     * @param showTestDetails whether the profile may see the names of the tests and the rules of the code analysis
     */
    record References(Map<Long, String> longTexts, Map<String, TextBlock> textBlocks, Map<String, String> elementNames, boolean showTestDetails) {
    }

    /**
     * @param items    the printed items
     * @param omitted  the items that are left out, null if there are none
     * @param segments the text answer cut at the parts the feedback refers to, empty if it refers to none
     */
    record PrintedFeedback(List<FeedbackSummaryDTO> items, @Nullable TruncationDTO omitted, List<TextSegmentDTO> segments) {

        static final PrintedFeedback NONE = new PrintedFeedback(List.of(), null, List.of());
    }

    private ExamSummaryFeedbackBuilder() {
    }

    /**
     * @param feedbacks  the visible feedback in any order
     * @param references what the feedback refers to
     * @param answerText the printed text answer, null for other exercises
     * @return the feedback in a stable order
     */
    static PrintedFeedback build(List<FeedbackItemDTO> feedbacks, References references, @Nullable String answerText) {
        // the database gives no order, and the same state has to give the same document
        List<FeedbackItemDTO> sorted = feedbacks.stream()
                .sorted(Comparator.comparing((FeedbackItemDTO feedback) -> Objects.requireNonNullElse(feedback.type(), FeedbackType.AUTOMATIC))
                        .thenComparing(ExamSummaryFeedbackBuilder::kindOf).thenComparing(feedback -> feedback.id() == null ? 0L : Math.abs(feedback.id())))
                .toList();

        var numbers = new HashMap<FeedbackItemDTO, Integer>();
        List<TextSegmentDTO> segments = answerText == null ? List.of() : segmentsOf(sorted, references, answerText, numbers);

        List<FeedbackSummaryDTO> items = sorted.stream().map(feedback -> toSummary(feedback, references, numbers.get(feedback))).toList();
        var printed = new ArrayList<FeedbackSummaryDTO>();
        int counted = 0;
        for (FeedbackSummaryDTO item : items) {
            if (item.kind() == ExamSummaryFeedbackKind.TEST || counted++ < MAX_FEEDBACK_ITEMS) {
                printed.add(item);
            }
        }
        // the text of a record names all of its values, so it identifies the full list
        var omitted = printed.size() == items.size() ? null : new TruncationDTO(items.size() - printed.size(), ExamSummaryTextLimiter.sha256(items.toString()));
        return new PrintedFeedback(printed, omitted, segments);
    }

    private static ExamSummaryFeedbackKind kindOf(FeedbackItemDTO feedback) {
        if (feedback.isStaticCodeAnalysisFeedback()) {
            return ExamSummaryFeedbackKind.CODE_ISSUE;
        }
        if (feedback.isSubmissionPolicyFeedback()) {
            return ExamSummaryFeedbackKind.SUBMISSION_POLICY;
        }
        return feedback.testCase() != null ? ExamSummaryFeedbackKind.TEST : ExamSummaryFeedbackKind.REVIEW;
    }

    private static FeedbackSummaryDTO toSummary(FeedbackItemDTO feedback, References references, @Nullable Integer number) {
        ExamSummaryFeedbackKind kind = kindOf(feedback);
        String detailText = references.longTexts().getOrDefault(feedback.id(), feedback.detailText());
        return switch (kind) {
            case CODE_ISSUE -> codeIssue(feedback, references.showTestDetails());
            case SUBMISSION_POLICY -> summary(kind, withoutPrefix(feedback.text(), Feedback.SUBMISSION_POLICY_FEEDBACK_IDENTIFIER), detailText, feedback, null, null, null);
            case TEST -> summary(kind, references.showTestDetails() ? feedback.testCase().testName() : null, detailText, feedback, null, null, feedback.testCase().id());
            case REVIEW -> {
                String instruction = feedback.gradingInstruction() == null ? null : feedback.gradingInstruction().feedback();
                yield summary(kind, withoutSuggestionPrefix(feedback.text()), joinLines(instruction, detailText), feedback, referenceOf(feedback, references), number, null);
            }
        };
    }

    private static FeedbackSummaryDTO summary(ExamSummaryFeedbackKind kind, @Nullable String text, @Nullable String detailText, FeedbackItemDTO feedback,
            @Nullable String reference, @Nullable Integer number, @Nullable Long testCaseId) {
        var limited = ExamSummaryTextLimiter.limit(blankToNull(detailText), ExamSummaryTextLimiter.MAX_FEEDBACK_LENGTH);
        return new FeedbackSummaryDTO(kind, blankToNull(text), limited.text(), feedback.credits(), reference, feedback.positive(), number, testCaseId, limited.truncation());
    }

    /** The detail text of a code issue is the JSON of the issue. */
    private static FeedbackSummaryDTO codeIssue(FeedbackItemDTO feedback, boolean showRule) {
        String category = withoutPrefix(feedback.text(), Feedback.STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER);
        StaticCodeAnalysisIssue issue;
        try {
            issue = JsonObjectMapper.get().readValue(feedback.detailText(), StaticCodeAnalysisIssue.class);
        }
        catch (JacksonException | IllegalArgumentException notAnIssue) {
            return summary(ExamSummaryFeedbackKind.CODE_ISSUE, category, feedback.detailText(), feedback, null, null, null);
        }
        String message = showRule && issue.rule() != null ? issue.rule() + ": " + Objects.requireNonNullElse(issue.message(), "") : issue.message();
        return summary(ExamSummaryFeedbackKind.CODE_ISSUE, category, message, feedback, locationOf(issue), null, null);
    }

    @Nullable
    private static String locationOf(StaticCodeAnalysisIssue issue) {
        if (issue.filePath() == null) {
            return null;
        }
        if (issue.startLine() == null) {
            return issue.filePath();
        }
        boolean oneLine = issue.endLine() == null || issue.endLine().equals(issue.startLine());
        return issue.filePath() + ":" + issue.startLine() + (oneLine ? "" : "-" + issue.endLine());
    }

    @Nullable
    private static String referenceOf(FeedbackItemDTO feedback, References references) {
        String reference = feedback.reference();
        if (reference == null || reference.isBlank()) {
            return null;
        }
        TextBlock block = references.textBlocks().get(reference);
        if (block != null) {
            String quote = block.getText() == null ? "" : block.getText().strip();
            return quote.isEmpty() ? null : ExamSummaryTextLimiter.limit(quote, MAX_QUOTE_LENGTH).text() + (quote.length() > MAX_QUOTE_LENGTH ? "\u2026" : "");
        }
        Matcher file = FILE_REFERENCE.matcher(reference);
        if (file.find()) {
            return file.group("file") + ":" + (Long.parseLong(file.group("line")) + 1);
        }
        // the reference of feedback about a diagram is "<element type>:<element id>"
        return references.elementNames().get(reference.substring(reference.indexOf(':') + 1));
    }

    /** Cuts the text at the blocks that feedback refers to and numbers them in the order of the text. A block that overlaps the one before it is only quoted. */
    private static List<TextSegmentDTO> segmentsOf(List<FeedbackItemDTO> feedbacks, References references, String text, Map<FeedbackItemDTO, Integer> numbers) {
        record Mark(FeedbackItemDTO feedback, int start, int end) {
        }
        var marks = feedbacks.stream().flatMap(feedback -> {
            TextBlock block = feedback.reference() == null ? null : references.textBlocks().get(feedback.reference());
            return block == null ? Stream.<Mark>empty() : Stream.of(new Mark(feedback, block.getStartIndex(), block.getEndIndex()));
        }).filter(mark -> mark.start() >= 0 && mark.start() < mark.end() && mark.end() <= text.length()).sorted(Comparator.comparingInt(Mark::start).thenComparingInt(Mark::end))
                .toList();

        var segments = new ArrayList<TextSegmentDTO>();
        int position = 0;
        for (Mark mark : marks) {
            if (mark.start() < position) {
                continue;
            }
            if (mark.start() > position) {
                segments.add(new TextSegmentDTO(text.substring(position, mark.start()), null));
            }
            int number = numbers.size() + 1;
            numbers.put(mark.feedback(), number);
            segments.add(new TextSegmentDTO(text.substring(mark.start(), mark.end()), number));
            position = mark.end();
        }
        if (!segments.isEmpty() && position < text.length()) {
            segments.add(new TextSegmentDTO(text.substring(position), null));
        }
        return segments;
    }

    @Nullable
    private static String withoutSuggestionPrefix(@Nullable String text) {
        for (String prefix : SUGGESTION_PREFIXES) {
            if (text != null && text.startsWith(prefix)) {
                return text.substring(prefix.length());
            }
        }
        return text;
    }

    private static String withoutPrefix(String text, String prefix) {
        return text.startsWith(prefix) ? text.substring(prefix.length()) : text;
    }

    @Nullable
    private static String joinLines(@Nullable String first, @Nullable String second) {
        if (first == null || first.isBlank()) {
            return second;
        }
        return second == null || second.isBlank() ? first : first + "\n" + second;
    }

    @Nullable
    private static String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
