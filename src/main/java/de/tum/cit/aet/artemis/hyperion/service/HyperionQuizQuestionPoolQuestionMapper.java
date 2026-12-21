package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeExerciseContent;
import static de.tum.cit.aet.artemis.hyperion.service.QuizQuestionCodeFormatting.formatCode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.OutputShape;

/**
 * Maps the answer of a quiz question pool generation call to questions: maps every question of the read output onto
 * {@link GeneratedQuizQuestionDTO} and drops the questions that fail {@link HyperionQuizQuestionChecks}. Source code given as plain text
 * is set in Markdown code, math in {@code \(…\)} or {@code \[…\]} is rewritten to dollar signs, and Markdown is removed from titles.
 */
final class HyperionQuizQuestionPoolQuestionMapper {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionPoolQuestionMapper.class);

    /** Markdown in a title: backticks, asterisk bold and italic markers, and dollar-sign math delimiters. Underscores are kept, since identifiers contain them. */
    private static final Pattern TITLE_MARKDOWN = Pattern.compile("`|\\*|\\$");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Fenced code blocks and code spans, inside which math delimiters are left as they are. */
    private static final Pattern MARKDOWN_CODE = Pattern.compile("```.*?```|`[^`]*`", Pattern.DOTALL);

    private static final Pattern INLINE_MATH_PARENTHESES = Pattern.compile("\\\\\\((.+?)\\\\\\)", Pattern.DOTALL);

    private static final Pattern DISPLAY_MATH_BRACKETS = Pattern.compile("\\\\\\[(.+?)\\\\]", Pattern.DOTALL);

    /** A letter label at the start of an option, such as {@code A) }, {@code b. }, {@code (C) } or {@code **D)** }. */
    private static final Pattern LETTER_LABEL = Pattern.compile("^\\s*(?:\\*\\*)?\\(?([A-Ha-h])[).:](?:\\*\\*)?\\s+");

    private HyperionQuizQuestionPoolQuestionMapper() {
    }

    /** The output of a generation call: a list of questions, or a bare array of them. */
    static final OutputShape<PoolQuestionsOutput> OUTPUT = HyperionStructuredOutputs.listShapeOf(PoolQuestionsOutput.class, PoolQuestionOutput.class, PoolQuestionsOutput::new);

    /**
     * Maps the model's answer to one result per position of the batch, so that the question written for an item reaches that item and an
     * item without a usable question learns why. A question whose correct options do not number what its position asked for is unusable.
     *
     * @param answer              the model's answer as read
     * @param requestedType       the question type the call asked for
     * @param courseId            the course, for logging
     * @param correctOptionCounts the number of correct options asked for at each position; one entry per position of the batch
     * @param maxCorrectOptions   the most options a multiple-choice question may mark correct
     * @return one result per position of the batch, in order
     */
    static List<MappedQuestion> mapQuestions(Answer<PoolQuestionsOutput> answer, QuizQuestionGenerationType requestedType, long courseId, List<Integer> correctOptionCounts,
            int maxCorrectOptions) {
        int positions = correctOptionCounts.size();
        PoolQuestionsOutput output = answer.output();
        if (output == null) {
            log.warn("Quiz question pool of course [{}]: the generation answer cannot be read ({})", courseId, answer.reading());
            return Collections.nCopies(positions, MappedQuestion.discarded(HyperionQuizQuestionChecks.Defect.UNPARSEABLE));
        }
        List<PoolQuestionOutput> generated = output.questions() == null ? List.of() : output.questions();
        List<MappedQuestion> questions = new ArrayList<>();
        Map<HyperionQuizQuestionChecks.Defect, Integer> defects = new EnumMap<>(HyperionQuizQuestionChecks.Defect.class);
        for (int index = 0; index < positions; index++) {
            MappedQuestion mapped = index < generated.size() ? map(generated.get(index), requestedType, correctOptionCounts.get(index), maxCorrectOptions)
                    : MappedQuestion.discarded(HyperionQuizQuestionChecks.Defect.MISSING);
            if (mapped.defect() != null) {
                defects.merge(mapped.defect(), 1, Integer::sum);
            }
            questions.add(mapped);
        }
        if (!defects.isEmpty()) {
            log.info("Discarded {} of {} generated pool questions for course [{}]: {}", defects.values().stream().mapToInt(Integer::intValue).sum(), positions, courseId, defects);
        }
        return questions;
    }

    /** Maps the question at one position and checks it, including the number of correct options that position asked for. */
    private static MappedQuestion map(@Nullable PoolQuestionOutput generated, QuizQuestionGenerationType requestedType, int correctOptionCount, int maxCorrectOptions) {
        Optional<GeneratedQuizQuestionDTO> question = toQuestion(generated, requestedType);
        if (question.isEmpty()) {
            return MappedQuestion.discarded(HyperionQuizQuestionChecks.Defect.UNMAPPABLE);
        }
        Optional<HyperionQuizQuestionChecks.Defect> defect = HyperionQuizQuestionChecks.defectOf(question.get(), Set.of(requestedType), maxCorrectOptions);
        if (defect.isPresent()) {
            return MappedQuestion.discarded(defect.get());
        }
        if (correctOptionCount(question.get()) != correctOptionCount) {
            return MappedQuestion.discarded(HyperionQuizQuestionChecks.Defect.CORRECT_COUNT);
        }
        return new MappedQuestion(question.get(), nonNull(generated.lines()), generated.difficulty(), nonNull(generated.competencies()), null);
    }

    /**
     * Maps a question the filter repaired and checks it like a generated one, except that a multiple-choice question may mark any number of
     * options correct within the course's range, since a repair may change which options are correct.
     *
     * @param repaired          the repaired question as the filter wrote it
     * @param type              the type of the question it repairs
     * @param minCorrectOptions the fewest options a multiple-choice question may mark correct
     * @param maxCorrectOptions the most options a multiple-choice question may mark correct
     * @return the repaired question, or the defect for which it cannot be used
     */
    static MappedQuestion mapRepair(PoolQuestionOutput repaired, QuizQuestionGenerationType type, int minCorrectOptions, int maxCorrectOptions) {
        Optional<GeneratedQuizQuestionDTO> question = toQuestion(repaired, type);
        if (question.isEmpty()) {
            return MappedQuestion.discarded(HyperionQuizQuestionChecks.Defect.UNMAPPABLE);
        }
        Optional<HyperionQuizQuestionChecks.Defect> defect = HyperionQuizQuestionChecks.defectOf(question.get(), Set.of(type), minCorrectOptions, maxCorrectOptions);
        return defect.map(MappedQuestion::discarded).orElseGet(() -> new MappedQuestion(question.get(), List.of(), null, List.of(), null));
    }

    private static List<String> nonNull(@Nullable List<String> values) {
        return values == null ? List.of() : values.stream().filter(Objects::nonNull).map(String::strip).toList();
    }

    private static int correctOptionCount(GeneratedQuizQuestionDTO question) {
        return (int) question.options().stream().filter(GeneratedQuizAnswerOptionDTO::correct).count();
    }

    /**
     * Maps a generated question to the DTO the checks and the pool use. A missing type counts as the requested one, because the model
     * was asked for exactly that type; a named type is matched ignoring case and separator characters, and an unknown name makes the
     * question unmappable. Source code the question text, an option or an explanation carries as plain text is set in Markdown code.
     *
     * @param generated     the model's question, or {@code null}
     * @param requestedType the type the generation call asked for
     * @return the question, or empty when it cannot be mapped
     */
    static Optional<GeneratedQuizQuestionDTO> toQuestion(@Nullable PoolQuestionOutput generated, QuizQuestionGenerationType requestedType) {
        if (generated == null || generated.options() == null || generated.options().stream().anyMatch(option -> option == null)) {
            return Optional.empty();
        }
        QuizQuestionGenerationType questionType = requestedType;
        if (generated.type() != null && !generated.type().isBlank()) {
            try {
                questionType = QuizQuestionGenerationType.fromValue(generated.type().trim().replace('_', '-').replace(' ', '-'));
            }
            catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }
        List<String> texts = withoutLetterLabels(generated.options().stream().map(option -> format(option.text())).toList());
        List<GeneratedQuizAnswerOptionDTO> options = new ArrayList<>();
        for (int index = 0; index < texts.size(); index++) {
            PoolOptionOutput option = generated.options().get(index);
            options.add(new GeneratedQuizAnswerOptionDTO(texts.get(index), Boolean.TRUE.equals(option.correct()), null, blankToNull(format(option.explanation()))));
        }
        return Optional.of(new GeneratedQuizQuestionDTO(questionType, plainTitle(generated.title()), format(generated.questionText()), List.copyOf(options), null,
                blankToNull(format(generated.explanation()))));
    }

    /**
     * Removes the letters a model sets before its options despite the prompt, such as {@code A) } or {@code (B) }, which the shuffled order
     * of the options would make wrong. They are removed only when every option carries one and they run A, B, C, … in order, so an option
     * that merely starts with a capital letter and a parenthesis keeps it.
     *
     * @param texts the option texts in the model's order
     * @return the texts without their letters, or the texts as given
     */
    static List<String> withoutLetterLabels(List<String> texts) {
        List<String> stripped = new ArrayList<>();
        for (int index = 0; index < texts.size(); index++) {
            Matcher label = LETTER_LABEL.matcher(texts.get(index));
            if (!label.find() || Character.toUpperCase(label.group(1).charAt(0)) != 'A' + index) {
                return texts;
            }
            stripped.add(texts.get(index).substring(label.end()));
        }
        return stripped.stream().anyMatch(String::isBlank) ? texts : stripped;
    }

    private static @Nullable String blankToNull(String text) {
        return text.isBlank() ? null : text;
    }

    /**
     * Removes the Markdown a model sets in a title, which is shown as plain text: backticks, asterisk bold and italic markers and dollar-sign
     * math delimiters. Underscores stay, since they belong to identifiers such as {@code __init__}.
     *
     * @param title the model's title, or {@code null}
     * @return the title without Markdown
     */
    static String plainTitle(@Nullable String title) {
        return WHITESPACE.matcher(TITLE_MARKDOWN.matcher(sanitizeExerciseContent(title)).replaceAll("")).replaceAll(" ").strip();
    }

    /**
     * Sanitizes a text of a generated question and sets its code and math as the pool shows them. Template expressions such as {@code {{a}}}
     * are kept, since they are legitimate code, such as the array literal {@code {{2, 4}, {3}}}, and prompts substitute their variables in a
     * single pass.
     */
    private static String format(@Nullable String text) {
        return formatCode(normaliseMathDelimiters(sanitizeExerciseContent(text)));
    }

    /**
     * Rewrites math delimited by {@code \(…\)} as {@code $…$} and math delimited by {@code \[…\]} as {@code $$…$$}, outside Markdown code,
     * since the Markdown renderer only recognises dollar signs.
     *
     * @param text a text of a generated question
     * @return the text with dollar-sign math delimiters
     */
    static String normaliseMathDelimiters(String text) {
        if (!text.contains("\\(") && !text.contains("\\[")) {
            return text;
        }
        StringBuilder result = new StringBuilder();
        Matcher code = MARKDOWN_CODE.matcher(text);
        int start = 0;
        while (code.find()) {
            result.append(replaceMathDelimiters(text.substring(start, code.start()))).append(code.group());
            start = code.end();
        }
        return result.append(replaceMathDelimiters(text.substring(start))).toString();
    }

    private static String replaceMathDelimiters(String text) {
        String inline = INLINE_MATH_PARENTHESES.matcher(text).replaceAll(match -> Matcher.quoteReplacement("$" + match.group(1) + "$"));
        return DISPLAY_MATH_BRACKETS.matcher(inline).replaceAll(match -> Matcher.quoteReplacement("$$" + match.group(1) + "$$"));
    }

    /**
     * The result of one position of a batch: the usable question with what the model says about it, or the defect for which the position
     * yields none.
     *
     * @param question         the question, or {@code null} when the position yields none
     * @param lines            the IDs of the lines the model says the question tests, as written; empty when the position yields none
     * @param difficulty       the difficulty the model says it wrote the question at, or {@code null}
     * @param competencyLabels the competency labels the model gave the question, as written; empty when the position yields none
     * @param defect           why the position yields no question, or {@code null} when it does
     */
    record MappedQuestion(@Nullable GeneratedQuizQuestionDTO question, List<String> lines, @Nullable Integer difficulty, List<String> competencyLabels,
            HyperionQuizQuestionChecks.@Nullable Defect defect) {

        static MappedQuestion discarded(HyperionQuizQuestionChecks.Defect defect) {
            return new MappedQuestion(null, List.of(), null, List.of(), defect);
        }
    }

    record PoolQuestionsOutput(List<PoolQuestionOutput> questions) {
    }

    /**
     * One generated question. A grammar engine generates the fields in the order of the schema, which is fixed here rather than alphabetical,
     * so the question is written before what the model says about it.
     */
    @JsonPropertyOrder({ "type", "title", "questionText", "correctOptionCount", "options", "explanation", "difficulty", "lines", "competencies" })
    record PoolQuestionOutput(@JsonPropertyDescription("the requested question type, exactly as given") String type, String title, String questionText,
            @JsonPropertyDescription("how many options the task requires this question to mark correct; decide it before writing the options") Integer correctOptionCount,
            List<PoolOptionOutput> options, @JsonPropertyDescription("the work the reader must do to reach the answer; under 300 characters") String explanation,
            @JsonPropertyDescription("the difficulty the task asked for at this question's position, 0 = very easy, 100 = very hard") Integer difficulty,
            @JsonPropertyDescription("the IDs of the lines the question tests, such as p4.2") List<String> lines,
            @JsonPropertyDescription("the labels of the competencies the question assesses, such as C1; several when several fit similarly well") List<String> competencies) {
    }

    record PoolOptionOutput(String text, Boolean correct,
            @JsonPropertyDescription("why this option is correct or wrong, naming the misconception a wrong option reflects; under 300 characters") String explanation) {
    }
}
