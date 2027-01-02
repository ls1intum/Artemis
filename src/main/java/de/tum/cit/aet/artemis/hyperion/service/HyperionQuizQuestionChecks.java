package de.tum.cit.aet.artemis.hyperion.service;

import java.util.ArrayList;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;

/**
 * Deterministic structural checks applied to every question of a filtered generation before the model-based filter judges it. Its length limits
 * and its option count also bound the request of an instructor's edit of a pool question ({@code QuizQuestionPoolEditDTO}), which these checks
 * judge as well.
 */
public final class HyperionQuizQuestionChecks {

    /** Answer options a single-choice or multiple-choice question must carry. */
    public static final int OPTION_COUNT = 4;

    private static final int TRUE_FALSE_OPTION_COUNT = 2;

    /**
     * Returns how many answer options a question of the given type carries: two for true-false, four otherwise.
     *
     * @param type the question type
     * @return the option count the generator is asked for and the checks require
     */
    static int optionCountFor(QuizQuestionGenerationType type) {
        return type == QuizQuestionGenerationType.TRUE_FALSE ? TRUE_FALSE_OPTION_COUNT : OPTION_COUNT;
    }

    /**
     * Length limits under which a question can be stored in a quiz: the quiz editor accepts titles below 250 characters, and a quiz
     * question stores up to 5,000 characters of text. The explanations of the question and of each answer option are bound by
     * {@link Constants#MAX_QUIZ_EXPLANATION_LENGTH}, the limit Artemis applies to both; option texts keep the limit of
     * {@code GeneratedQuizAnswerOptionDTO}.
     */
    public static final int MAX_QUESTION_TITLE_LENGTH = 249;

    public static final int MAX_QUESTION_TEXT_LENGTH = 5_000;

    public static final int MAX_OPTION_TEXT_LENGTH = 2_000;

    /**
     * The share of the shortest option of the longer group by which the correct options must all be longer, or all shorter, than the wrong ones
     * before their length counts as giving the answer away; a smaller difference is not visible.
     */
    static final double MIN_LENGTH_GAP = 0.1;

    /**
     * The characters by which the correct options must all be longer, or all shorter, than the wrong ones before their length counts as giving
     * the answer away; on short options such as numbers or signatures, {@link #MIN_LENGTH_GAP} alone is a difference of two or three characters
     * that no student notices.
     */
    static final int MIN_LENGTH_GAP_CHARACTERS = 10;

    /** Options a multiple-choice question may mark correct at most when the caller names no bound. */
    private static final int MAX_CORRECT_OPTIONS_MULTIPLE_CHOICE = 3;

    /**
     * Options that refer to the option set instead of the subject matter: "all of the above", "none of these options",
     * "both a and b", "all answers are correct" and their variants. Matching is case-insensitive and anchored on word boundaries.
     */
    private static final Pattern BANNED_CONSTRUCTION = Pattern
            .compile("\\b(all|none|both|any|either|neither) of (the |these |those )?(above|below|these|those|options|answers|preceding)\\b"
                    + "|\\bboth [a-d] and [a-d]\\b|\\ba and b\\b|\\ball answers are correct\\b", Pattern.CASE_INSENSITIVE);

    /**
     * References to an artifact the question would have to contain: "the following tableau", "the given network", "das folgende Tableau".
     * A question matching this while its text holds no multi-line data block names material the reader cannot see, so it is unanswerable.
     */
    private static final Pattern DANGLING_REFERENCE = Pattern
            .compile(
                    "\\b(the|this|that|das|die|der|dem|den) (following|above|given|shown|presented|folgende\\w*|obige\\w*|gegebene\\w*|gezeigte\\w*|dargestellte\\w*) "
                            + "(tableau|table|figure|diagram|network|matrix|linear program|program|lp|code|tabelle|abbildung|graph\\w*|netzwerk|programm)\\b",
                    Pattern.CASE_INSENSITIVE);

    /** A line of the question text that opens like an enumerated answer option, "A) …", "(b) …", "- C. …", "**D:** …"; group 1 holds the rest of the line. */
    private static final Pattern ENUMERATED_OPTION_LINE = Pattern.compile("^\\s*(?:[-*+]\\s+)?(?:\\*\\*)?\\(?[A-Da-d][).:](?:\\*\\*)?\\s+(\\S.*)$", Pattern.MULTILINE);

    /** Enumerated lines that carry an answer option from which on the question text counts as listing its options. */
    private static final int MIN_ENUMERATED_OPTION_LINES = 2;

    /** Option length from which on an option found in the question text counts as repeated there. */
    private static final int MIN_REPEATED_OPTION_LENGTH = 3;

    /** Fenced code blocks, code spans, and math in {@code $$…$$} or {@code $…$}, in which LaTeX commands are allowed. */
    private static final Pattern CODE_OR_MATH = Pattern.compile("```.*?```|`[^`]*`|\\$\\$.+?\\$\\$|\\$[^$]+\\$", Pattern.DOTALL);

    /** A number such as -1 or 1.5 is a single answer, even when another option is 1. */
    private static final Pattern NUMERIC_OPTION = Pattern.compile("[-+−]?[0-9]+(?:[.,][0-9]+)?");

    /** An option that refers to a statement of the question text by number or name: "Statement 1 is correct", "Aussage II", "Only (2) and (3)". */
    private static final Pattern STATEMENT_REFERENCE = Pattern.compile(
            "\\b(?:statements?|claims?|cases?|aussagen?|behauptungen?|fälle|fall)\\s*\\(?(?:\\d+|(?-i:[IVX]+|[A-D]))\\b|\\(\\d\\)\\s*(?:and|und|,)\\s*\\(\\d\\)|^\\s*(?:only|nur)\\s+(?:\\d+|(?-i:[IVX]+))\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Options referring to statements of the question text from which on the question counts as listing its options there. */
    private static final int MIN_STATEMENT_REFERENCES = 2;

    /** A German ordinal of an option's position with its ending, such as "erste", "letzten" or "vorherige", and the whitespace after it. */
    private static final String GERMAN_POSITION = "\\b(?:erst|zweit|dritt|viert|letzt|vorherig|vorig|nächst|obig)(?:e|en|er|es|em)\\s+";

    /** A German noun for an answer option after an ordinal, such as "Option", "Antwortmöglichkeit" or "Auswahl". */
    private static final String GERMAN_OPTION = "(?:option|antwort(?:option|möglichkeit)?|auswahl(?:möglichkeit)?|möglichkeit)\\b";

    /** An English ordinal of an option's position with its noun, such as "the second option" or "the previous answer". */
    private static final String ENGLISH_POSITION = "\\b(?:first|second|third|fourth|last|previous|next)\\s+(?:option|answer|choice)\\b";

    /** "Option" with a number from 1 to 4, such as "Option 3" or "option (2)". */
    private static final String OPTION_NUMBER = "\\boption\\s+\\(?[1-4]\\)?(?![\\p{L}\\p{N}])";

    /**
     * A noun for an answer option with a capital letter from A to D, such as "Option B" or "Antwort (C)". The letter alone is matched with case:
     * case-insensitivity is turned off from the letter to the end of the pattern, so this part comes last.
     */
    private static final String OPTION_LETTER = "\\b(?:option|antwort(?:option|möglichkeit)?|answer|choice)\\s+\\(?(?-i)[A-D]\\)?(?![\\p{L}\\p{N}])";

    /**
     * A reference to an answer option by its position, letter or number, which the shuffled order of the options makes wrong: "die erste Option",
     * "der letzten Antwort", "die vorherige Antwortmöglichkeit", "Option B", "Antwort 3", "the second option", "answer C". A letter counts only in
     * capitals, and a number only after "Option", so that "die Antwort 4" naming a value is no reference. An umlaut matches both as one character and
     * as a letter followed by a combining mark.
     */
    private static final Pattern POSITION_REFERENCE = Pattern.compile(GERMAN_POSITION + GERMAN_OPTION + "|" + ENGLISH_POSITION + "|" + OPTION_NUMBER + "|" + OPTION_LETTER,
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.CANON_EQ);

    /** A German ordinal of one of the first four or the last position with its ending, such as "erste" or "letzten", and the whitespace after it. */
    private static final String GERMAN_STEM_POSITION = "\\b(?:erst|zweit|dritt|viert|letzt)(?:e|en|er|es|em)\\s+";

    /** A complement after a German noun for an option that makes it an option of what the question asks about, as in "die erste Option von". */
    private static final String GERMAN_COMPLEMENT = "(?!\\s+(?:von|des|der|im|in|aus)\\b)";

    /** An English ordinal before "option" or "answer" without a complement, as in "the second answer" but not "the first option of the form". */
    private static final String ENGLISH_STEM_POSITION = "\\b(?:first|second|third|fourth|last)\\s+(?:option|answer)\\b(?!\\s+(?:of|in|from|on|for)\\b)";

    /**
     * A reference of the question text to an answer option by its position, which the shuffled order of the options makes wrong: "the second
     * answer", "die erste Antwort". Only ordinals before "option" or "answer" count, and not when a complement follows, as in "the first option of
     * the form", since the text may name the options of what it asks about. An umlaut matches both as one character and as a letter
     * followed by a combining mark.
     */
    private static final Pattern STEM_POSITION_REFERENCE = Pattern.compile(
            GERMAN_STEM_POSITION + "(?:option|antwort(?:option|möglichkeit)?)\\b" + GERMAN_COMPLEMENT + "|" + ENGLISH_STEM_POSITION,
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.CANON_EQ);

    /** A LaTeX command such as {@code \leq} or {@code \frac}. */
    private static final Pattern LATEX_COMMAND = Pattern.compile("\\\\[A-Za-z]{2,}");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private static final Pattern TRAILING_PUNCTUATION = Pattern.compile("[.,;:]+$");

    private HyperionQuizQuestionChecks() {
    }

    /**
     * Why a generated question was discarded before the filter judged it.
     */
    enum Defect {
        /** The model's answer could not be read as output of the requested format, not even after a repair. */
        UNPARSEABLE,
        /** The model's question for this item could not be read as a question at all. */
        UNMAPPABLE,
        /** The model's answer holds fewer questions than the call asked for and none for this item. */
        MISSING,
        /** The question carries a type the request did not ask for. */
        TYPE_NOT_REQUESTED,
        /** The title or the question text is empty. */
        BLANK_TEXT,
        /** The title, the question text, an explanation or an option exceeds its length limit. */
        TEXT_TOO_LONG,
        /** The question names a tableau, figure or program whose data it does not contain. */
        DANGLING_REFERENCE,
        /** The question text lists the answer options, which the question carries separately. */
        OPTIONS_IN_QUESTION_TEXT,
        /** A LaTeX command stands outside math delimiters and code, so it renders as raw text. */
        UNDELIMITED_MATH,
        /** The question carries the wrong number of answer options. */
        OPTION_COUNT,
        /** An answer option has no text. */
        BLANK_OPTION,
        /** Two answer options have the same text. */
        DUPLICATE_OPTIONS,
        /** An option uses a banned construction such as "all of the above". */
        BANNED_CONSTRUCTION,
        /** One option's text contains another's, so the pair is not independent. */
        CONTAINED_OPTION,
        /** The number of options marked correct is wrong for the question type. */
        CORRECT_COUNT,
        /** The lengths of the options separate the correct from the wrong ones, so they give the answer away, and evening them out failed. */
        CONSPICUOUS_LENGTH,
        /** An option or an explanation names an option by its position, letter or number, which the shuffled order of the options makes wrong. */
        POSITION_REFERENCE,
        /** The question names lines of the material, but none of the section its call asked about, so it cannot count for that section. */
        OUTSIDE_SECTION
    }

    /**
     * Validates a question against the rules every question of a filtered generation must satisfy; a multiple-choice question may mark
     * one to three options correct.
     *
     * @param question     the mapped question
     * @param allowedTypes question types the request asked for
     * @return the first defect found, empty when the question is usable
     */
    static Optional<Defect> defectOf(GeneratedQuizQuestionDTO question, Set<QuizQuestionGenerationType> allowedTypes) {
        return defectOf(question, allowedTypes, MAX_CORRECT_OPTIONS_MULTIPLE_CHOICE);
    }

    /**
     * Validates a question against the rules every question of a filtered generation must satisfy.
     *
     * @param question          the mapped question
     * @param allowedTypes      question types the request asked for
     * @param maxCorrectOptions the most options a multiple-choice question may mark correct
     * @return the first defect found, empty when the question is usable
     */
    static Optional<Defect> defectOf(GeneratedQuizQuestionDTO question, Set<QuizQuestionGenerationType> allowedTypes, int maxCorrectOptions) {
        return defectOf(question, allowedTypes, 1, maxCorrectOptions);
    }

    /**
     * Validates a question against the rules every question of a filtered generation must satisfy, with a range of correct options for a
     * multiple-choice question, as an instructor's edit of a pool question must keep the course's range.
     *
     * @param question          the question
     * @param allowedTypes      question types the question may have
     * @param minCorrectOptions the fewest options a multiple-choice question may mark correct
     * @param maxCorrectOptions the most options a multiple-choice question may mark correct
     * @return the first defect found, empty when the question is usable
     */
    static Optional<Defect> defectOf(GeneratedQuizQuestionDTO question, Set<QuizQuestionGenerationType> allowedTypes, int minCorrectOptions, int maxCorrectOptions) {
        if (!allowedTypes.contains(question.type())) {
            return Optional.of(Defect.TYPE_NOT_REQUESTED);
        }
        if (isBlank(question.title()) || isBlank(question.questionText())) {
            return Optional.of(Defect.BLANK_TEXT);
        }
        if (hasTooLongText(question)) {
            return Optional.of(Defect.TEXT_TOO_LONG);
        }
        if (DANGLING_REFERENCE.matcher(question.questionText()).find() && !question.questionText().contains("\n")) {
            return Optional.of(Defect.DANGLING_REFERENCE);
        }
        Optional<Defect> optionDefect = optionDefectOf(question, minCorrectOptions, maxCorrectOptions);
        if (optionDefect.isPresent()) {
            return optionDefect;
        }
        if (listsOptionsInQuestionText(question)) {
            return Optional.of(Defect.OPTIONS_IN_QUESTION_TEXT);
        }
        if (hasUndelimitedMathInAnyText(question)) {
            return Optional.of(Defect.UNDELIMITED_MATH);
        }
        if (namesAnOptionByPosition(question)) {
            return Optional.of(Defect.POSITION_REFERENCE);
        }
        return Optional.empty();
    }

    /** Detects a title, question text or explanation longer than its column allows. */
    private static boolean hasTooLongText(GeneratedQuizQuestionDTO question) {
        return question.title().length() > MAX_QUESTION_TITLE_LENGTH || question.questionText().length() > MAX_QUESTION_TEXT_LENGTH
                || (question.explanation() != null && question.explanation().length() > Constants.MAX_QUIZ_EXPLANATION_LENGTH)
                || question.options().stream().anyMatch(option -> option.explanation() != null && option.explanation().length() > Constants.MAX_QUIZ_EXPLANATION_LENGTH);
    }

    /** Detects math outside delimiters in the question text, an option or an explanation (see {@link #hasUndelimitedMath(String)}). */
    private static boolean hasUndelimitedMathInAnyText(GeneratedQuizQuestionDTO question) {
        return hasUndelimitedMath(question.questionText())
                || question.options().stream().anyMatch(option -> hasUndelimitedMath(option.text()) || (option.explanation() != null && hasUndelimitedMath(option.explanation())))
                || (question.explanation() != null && hasUndelimitedMath(question.explanation()));
    }

    /**
     * Detects an option or an explanation that names an option by its position, letter or number, outside code and math. The question text is
     * checked only for an ordinal before "option" or "answer" (see {@link #STEM_POSITION_REFERENCE}), since it comes before the options and may
     * name lines or variants.
     */
    private static boolean namesAnOptionByPosition(GeneratedQuizQuestionDTO question) {
        List<String> texts = new ArrayList<>();
        for (GeneratedQuizAnswerOptionDTO option : question.options()) {
            texts.add(option.text());
            texts.add(option.explanation());
        }
        texts.add(question.explanation());
        return texts.stream().filter(Objects::nonNull).anyMatch(text -> POSITION_REFERENCE.matcher(CODE_OR_MATH.matcher(text).replaceAll(" ")).find())
                || STEM_POSITION_REFERENCE.matcher(CODE_OR_MATH.matcher(question.questionText()).replaceAll(" ")).find();
    }

    /**
     * Detects a question text that lists the answer options: two or more lines that open like enumerated options and carry an option, two or more options that
     * refer to statements of the text by number or name, or all but at most one of the options repeated in it as whole phrases. True-false questions are only checked for
     * enumerated lines, since their options
     * "True" and "False" commonly occur in the text.
     */
    private static boolean listsOptionsInQuestionText(GeneratedQuizQuestionDTO question) {
        List<String> options = question.options().stream().map(option -> comparable(option.text())).filter(option -> !option.isEmpty()).toList();
        long enumeratedOptions = ENUMERATED_OPTION_LINE.matcher(question.questionText()).results().map(line -> comparable(line.group(1)))
                .filter(line -> options.stream().anyMatch(option -> line.equals(option) || containsAsWholePhrase(line, option))).count();
        if (enumeratedOptions >= MIN_ENUMERATED_OPTION_LINES) {
            return true;
        }
        if (question.options().stream().filter(option -> STATEMENT_REFERENCE.matcher(option.text()).find()).count() >= MIN_STATEMENT_REFERENCES) {
            return true;
        }
        if (question.type() == QuizQuestionGenerationType.TRUE_FALSE) {
            return false;
        }
        String text = comparable(question.questionText());
        long repeated = question.options().stream().map(option -> comparable(option.text()))
                .filter(option -> option.length() >= MIN_REPEATED_OPTION_LENGTH && containsAsWholePhrase(text, option)).count();
        return repeated >= question.options().size() - 1;
    }

    /** Whether the text holds a LaTeX command outside code and math delimiters. */
    private static boolean hasUndelimitedMath(String text) {
        return LATEX_COMMAND.matcher(CODE_OR_MATH.matcher(text).replaceAll(" ")).find();
    }

    /** The first defect of the question's answer options, empty when they are usable. */
    private static Optional<Defect> optionDefectOf(GeneratedQuizQuestionDTO question, int minCorrectOptions, int maxCorrectOptions) {
        List<GeneratedQuizAnswerOptionDTO> options = question.options();
        int requiredOptions = optionCountFor(question.type());
        if (options == null || options.size() != requiredOptions) {
            return Optional.of(Defect.OPTION_COUNT);
        }
        if (options.stream().anyMatch(option -> isBlank(option.text()))) {
            return Optional.of(Defect.BLANK_OPTION);
        }
        if (options.stream().anyMatch(option -> option.text().length() > MAX_OPTION_TEXT_LENGTH)) {
            return Optional.of(Defect.TEXT_TOO_LONG);
        }
        long distinct = options.stream().map(option -> comparable(option.text())).distinct().count();
        if (distinct != requiredOptions) {
            return Optional.of(Defect.DUPLICATE_OPTIONS);
        }
        if (options.stream().anyMatch(option -> BANNED_CONSTRUCTION.matcher(option.text()).find())) {
            return Optional.of(Defect.BANNED_CONSTRUCTION);
        }
        if (hasContainedOption(options)) {
            return Optional.of(Defect.CONTAINED_OPTION);
        }
        long correct = options.stream().filter(GeneratedQuizAnswerOptionDTO::correct).count();
        boolean correctCountValid = switch (question.type()) {
            case SINGLE_CHOICE, TRUE_FALSE -> correct == 1;
            case MULTIPLE_CHOICE -> correct >= minCorrectOptions && correct <= maxCorrectOptions;
        };
        if (!correctCountValid) {
            return Optional.of(Defect.CORRECT_COUNT);
        }
        return Optional.empty();
    }

    /**
     * Reduces a question text to a form in which two questions that differ only in case or whitespace compare equal.
     *
     * @param text the question text
     * @return the normalised text
     */
    static String normalise(String text) {
        return WHITESPACE.matcher(text.toLowerCase(Locale.ROOT)).replaceAll(" ").strip();
    }

    /**
     * Detects option lengths that separate the correct from the wrong options, so that a student can pick the answer by length in either
     * direction: every correct option is longer than every wrong one, or every correct option is shorter, by at least
     * {@link #MIN_LENGTH_GAP} of the shortest option of the longer group and at least {@link #MIN_LENGTH_GAP_CHARACTERS} characters. Smaller
     * differences are not visible, and lengths that overlap give
     * nothing away. True-false questions are not checked, since their options are "True" and "False", and a question without a wrong option has
     * nothing to compare with.
     *
     * @param question a question whose options passed the other checks
     * @return {@code true} when the lengths of the options separate the correct from the wrong ones
     */
    static boolean optionLengthsGiveAnswerAway(GeneratedQuizQuestionDTO question) {
        if (question.type() == QuizQuestionGenerationType.TRUE_FALSE) {
            return false;
        }
        IntSummaryStatistics correct = optionLengths(question, true);
        IntSummaryStatistics wrong = optionLengths(question, false);
        if (correct.getCount() == 0 || wrong.getCount() == 0) {
            return false;
        }
        if (correct.getMin() > wrong.getMax()) {
            return isVisibleGap(correct.getMin(), wrong.getMax());
        }
        return correct.getMax() < wrong.getMin() && isVisibleGap(wrong.getMin(), correct.getMax());
    }

    /** Whether the shortest option of the longer group is visibly longer than the longest option of the shorter group. */
    private static boolean isVisibleGap(int shortestOfLonger, int longestOfShorter) {
        int gap = shortestOfLonger - longestOfShorter;
        return gap >= MIN_LENGTH_GAP_CHARACTERS && gap >= MIN_LENGTH_GAP * shortestOfLonger;
    }

    /**
     * Returns the lengths of the question's correct or wrong options, without surrounding whitespace.
     *
     * @param question the question
     * @param correct  whether to measure the correct or the wrong options
     * @return the count, shortest and longest length of those options
     */
    static IntSummaryStatistics optionLengths(GeneratedQuizQuestionDTO question, boolean correct) {
        return question.options().stream().filter(option -> option.correct() == correct).mapToInt(option -> option.text().strip().length()).summaryStatistics();
    }

    /** The form in which two option texts are compared: lower case, whitespace collapsed, trailing punctuation removed. */
    private static String comparable(String text) {
        return TRAILING_PUNCTUATION.matcher(normalise(text)).replaceAll("").strip();
    }

    /**
     * Detects one option appearing as a whole phrase inside another, which lets a student eliminate by overlap.
     * Matching on word boundaries avoids flagging coincidental substrings such as "2" inside "12".
     */
    private static boolean hasContainedOption(List<GeneratedQuizAnswerOptionDTO> options) {
        List<String> normalised = options.stream().map(option -> comparable(option.text())).toList();
        for (int i = 0; i < normalised.size(); i++) {
            for (int j = 0; j < normalised.size(); j++) {
                if (i == j) {
                    continue;
                }
                String shorter = normalised.get(i);
                String longer = normalised.get(j);
                if (shorter.length() < longer.length() && !NUMERIC_OPTION.matcher(longer).matches() && containsAsWholePhrase(longer, shorter)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether {@code phrase} occurs in {@code text} with no letter or digit directly before or after it.
     */
    private static boolean containsAsWholePhrase(String text, String phrase) {
        if (phrase.isEmpty()) {
            return false;
        }
        int start = text.indexOf(phrase);
        while (start >= 0) {
            int end = start + phrase.length();
            boolean boundaryBefore = start == 0 || !Character.isLetterOrDigit(text.charAt(start - 1));
            boolean boundaryAfter = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (boundaryBefore && boundaryAfter) {
                return true;
            }
            start = text.indexOf(phrase, start + 1);
        }
        return false;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
