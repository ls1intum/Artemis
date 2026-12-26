package de.tum.cit.aet.artemis.hyperion.service;

import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.getSanitizedCourseDescription;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.getSanitizedCourseTitle;
import static de.tum.cit.aet.artemis.hyperion.service.HyperionUtils.sanitizeInput;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IntSummaryStatistics;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;
import de.tum.cit.aet.artemis.core.exception.ServiceUnavailableAlertException;
import de.tum.cit.aet.artemis.course.domain.Course;
import de.tum.cit.aet.artemis.hyperion.config.HyperionEnabled;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionDifficulty;
import de.tum.cit.aet.artemis.hyperion.domain.QuizQuestionFailureMode;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterDecisionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionFilterVerdictDTO;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolModelService.Model;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolOptionOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionPoolQuestionMapper.PoolQuestionOutput;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Answer;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.OutputShape;
import de.tum.cit.aet.artemis.hyperion.service.HyperionStructuredOutputs.Reading;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Checks generated quiz pool questions with the pool's judge model, up to {@link #QUESTIONS_PER_CALL} questions of one lecture unit per call,
 * and accepts, repairs or rejects each of them.
 * <p>
 * The call shows the lecture pages the questions are about and asks the model to solve every question before it looks at the key, to check
 * every option and every explanation, and to decide: accept a question it is sure of, repair one that a small edit fixes and give the
 * complete repaired question, or reject it. The call goes to the pool's own endpoint with its judge model, both provided by
 * {@link HyperionQuizQuestionPoolModelService}.
 */
@Service
@Lazy
@Conditional(HyperionEnabled.class)
public class HyperionQuizQuestionFilterService {

    private static final Logger log = LoggerFactory.getLogger(HyperionQuizQuestionFilterService.class);

    private static final String PROMPT_FILTER_SYSTEM = "/prompts/hyperion/filter_quiz_question_pool_system.st";

    private static final String PROMPT_FILTER_USER = "/prompts/hyperion/filter_quiz_question_pool_user.st";

    private static final String FILTER_PIPELINE_ID = "HYPERION_QUIZ_QUESTION_FILTER";

    private static final String PROMPT_LENGTH_REPAIR_SYSTEM = "/prompts/hyperion/repair_quiz_question_length_system.st";

    private static final String PROMPT_LENGTH_REPAIR_USER = "/prompts/hyperion/repair_quiz_question_length_user.st";

    private static final String LENGTH_REPAIR_PIPELINE_ID = "HYPERION_QUIZ_QUESTION_LENGTH_REPAIR";

    private static final String UNTRUSTED_BEGIN = "-----BEGIN UNTRUSTED INPUT-----";

    private static final String UNTRUSTED_END = "-----END UNTRUSTED INPUT-----";

    /** The questions one filter call checks at most. */
    static final int QUESTIONS_PER_CALL = 10;

    /** The failure modes the filter judges, in the order a decision lists them. */
    static final List<QuizQuestionFailureMode> JUDGED_MODES = List.of(QuizQuestionFailureMode.FACTUAL_ERROR, QuizQuestionFailureMode.EXPLANATION,
            QuizQuestionFailureMode.AMBIGUOUS_CORRECT_ANSWER, QuizQuestionFailureMode.ILL_FORMED_DISTRACTORS, QuizQuestionFailureMode.STANDALONE, QuizQuestionFailureMode.OFF_TOPIC,
            QuizQuestionFailureMode.DIFFICULTY);

    /** The letters the prompt labels the options of a question with. */
    private static final String OPTION_LETTERS = "ABCDEFGH";

    /** A letter of an option standing alone in a result's solution, such as both letters of {@code A, C} and none of {@code and}. */
    private static final Pattern SOLVED_LETTER = Pattern.compile("(?<![\\p{L}])[A-Ha-h](?![\\p{L}])");

    /** The separators between the letters of a solution, such as the comma in {@code A, C}. */
    private static final Pattern SOLUTION_SEPARATORS = Pattern.compile("[\\s,;/&]+");

    /** A solution that finds no option correct. */
    private static final Pattern NO_OPTION = Pattern.compile("(?i)none|keine?|-");

    /** A question's ID as the prompt gives it, {@code Q} and its position counted from 1. */
    private static final Pattern QUESTION_ID = Pattern.compile("[Qq]\\s*(\\d{1,2})");

    private final HyperionQuizQuestionPoolModelService modelService;

    private final HyperionPromptTemplateService templateService;

    private final LLMTokenUsageService llmTokenUsageService;

    private final JsonMapper jsonMapper;

    public HyperionQuizQuestionFilterService(HyperionQuizQuestionPoolModelService modelService, HyperionPromptTemplateService templateService,
            LLMTokenUsageService llmTokenUsageService, JsonMapper jsonMapper) {
        this.modelService = modelService;
        this.templateService = templateService;
        this.llmTokenUsageService = llmTokenUsageService;
        this.jsonMapper = jsonMapper;
    }

    /**
     * Returns the judge model of the pool's endpoint.
     *
     * @return the model name sent with every filter call, empty when the pool is not configured
     */
    public String getJudgeModel() {
        return modelService.judgeModel();
    }

    /**
     * One question to check.
     *
     * @param question   the question as stored
     * @param difficulty the difficulty it was generated at
     * @param pages      the pages it is about, as the prompt names them, such as {@code pages 3 to 5}
     */
    record Candidate(GeneratedQuizQuestionDTO question, QuizQuestionDifficulty difficulty, String pages) {
    }

    /**
     * What the filter decided about one question.
     */
    enum Outcome {
        ACCEPT, REPAIR, REJECT
    }

    /**
     * The filter's verdict on one question.
     *
     * @param outcome  whether the question is accepted, repaired or rejected
     * @param failures the failure modes the filter found, before a repair
     * @param reason   what is wrong, empty for an accepted question
     * @param repaired the repaired question as the model wrote it, present only for a repair
     */
    record Verdict(Outcome outcome, Set<QuizQuestionFailureMode> failures, String reason, @Nullable PoolQuestionOutput repaired) {

        /**
         * Returns the decision this verdict stands for.
         *
         * @return the decision
         */
        QuizQuestionFilterDecisionDTO decision() {
            return decisionOf(outcome, failures, reason);
        }

        /**
         * Returns the decision for this verdict's question when its repair cannot be used: the question counts as rejected for the failures the
         * filter found.
         *
         * @param why why the repair cannot be used
         * @return the decision
         */
        QuizQuestionFilterDecisionDTO rejectedRepair(String why) {
            return decisionOf(Outcome.REJECT, failures, (reason + " " + why).strip());
        }
    }

    /**
     * Checks up to {@link #QUESTIONS_PER_CALL} questions of one lecture unit in one call.
     *
     * @param course          the course the questions were generated for
     * @param userId          the user the token usage is attributed to; may be {@code null}
     * @param competencyBlock the labelled competencies of the unit, as the generation prompt lists them
     * @param material        the fenced lecture pages the questions are about
     * @param candidates      the questions to check, at most {@link #QUESTIONS_PER_CALL}
     * @param afterEachCall   runs after every model call and returns whether the build may go on, see {@link HyperionQuizQuestionPoolModelService#ask}
     * @return one verdict per candidate, in order; an entry is {@code null} when the answer has no usable verdict for that candidate, and every
     *         entry is when the call failed or its answer cannot be read
     * @throws ServiceUnavailableAlertException if the pool has no judge preset
     */
    List<@Nullable Verdict> judge(Course course, @Nullable Long userId, String competencyBlock, String material, List<Candidate> candidates, BooleanSupplier afterEachCall) {
        String systemPrompt = templateService.render(PROMPT_FILTER_SYSTEM, Map.of());
        List<String> questions = new ArrayList<>();
        for (int index = 0; index < candidates.size(); index++) {
            questions.add(renderQuestion(index, candidates.get(index)));
        }
        String userPrompt = templateService.renderObject(PROMPT_FILTER_USER,
                Map.ofEntries(Map.entry("courseTitle", getSanitizedCourseTitle(course)), Map.entry("courseDescription", getSanitizedCourseDescription(course)),
                        Map.entry("competencies", competencyBlock), Map.entry("material", material), Map.entry("count", candidates.size()),
                        Map.entry("questions", String.join("\n---\n\n", questions)), Map.entry("format", OUTPUT.format())));
        List<@Nullable Verdict> verdicts = new ArrayList<>(Collections.nCopies(candidates.size(), null));
        Answer<FilterOutput> answer;
        try {
            answer = modelService.ask(Model.JUDGE, systemPrompt, userPrompt, OUTPUT,
                    HyperionQuizQuestionPoolModelService.usageTracker(llmTokenUsageService, FILTER_PIPELINE_ID, course.getId(), userId), afterEachCall);
        }
        catch (ServiceUnavailableAlertException e) {
            throw e;
        }
        catch (Exception e) {
            log.warn("Quiz question pool of course [{}]: the filter call for {} questions failed", course.getId(), candidates.size(), e);
            return verdicts;
        }
        if (answer.output() == null || answer.output().results() == null) {
            log.warn("Quiz question pool of course [{}]: the filter answer for {} questions cannot be read ({})", course.getId(), candidates.size(), answer.reading());
            return verdicts;
        }
        if (answer.reading() != Reading.STRICT) {
            log.info("Quiz question pool of course [{}]: the filter answer was read as {}", course.getId(), answer.reading());
        }
        List<ResultOutput> results = answer.output().results();
        // the results with an ID first, so that a result without one never takes the place of a question that a result names, even an unusable one
        Set<Integer> named = new HashSet<>();
        for (boolean withId : List.of(true, false)) {
            for (int position = 0; position < results.size(); position++) {
                ResultOutput result = results.get(position);
                if (result != null && hasId(result) == withId) {
                    takeVerdict(course, result, position, candidates, verdicts, named);
                }
            }
        }
        long missing = verdicts.stream().filter(Objects::isNull).count();
        if (missing > 0) {
            log.info("Quiz question pool of course [{}]: the filter answer has no usable verdict for {} of {} questions", course.getId(), missing, candidates.size());
        }
        return verdicts;
    }

    /** Whether a result names the question it judges by an ID. */
    private static boolean hasId(ResultOutput result) {
        return result.id() != null && !result.id().isBlank();
    }

    /**
     * Takes the usable verdict of one result for the question it names, see {@link #indexOf}, unless that question has a verdict already or, for a
     * result without an ID, a result with an ID named it. An acceptance whose solution does not match the question's key is no verdict.
     *
     * @param position the position of the result in the answer
     * @param verdicts the verdicts so far, by question, which this result may fill
     * @param named    the questions that results with an ID named so far, which a result with an ID adds to
     */
    private static void takeVerdict(Course course, ResultOutput result, int position, List<Candidate> candidates, List<@Nullable Verdict> verdicts, Set<Integer> named) {
        boolean withId = hasId(result);
        int index = indexOf(result.id(), position);
        if (withId) {
            named.add(index);
        }
        Optional<Verdict> verdict = verdictOf(result);
        if (index < 0 || index >= candidates.size() || verdicts.get(index) != null || verdict.isEmpty() || (!withId && named.contains(index))) {
            return;
        }
        if (verdict.get().outcome() == Outcome.ACCEPT && !solvesAsKeyed(result.solved(), candidates.get(index).question())) {
            // an acceptance of a key the judge did not find correct is no verdict; the question is judged again
            log.info("Quiz question pool of course [{}]: the filter accepted question {} but solved it as {}", course.getId(), index + 1, result.solved());
            return;
        }
        verdicts.set(index, verdict.get());
    }

    /**
     * Rewrites questions whose option lengths separate the correct from the wrong options, in one call to the judge model: for each question the
     * prompt names the lengths of its correct and its wrong options and whether the correct ones are longer or shorter, and asks to bring the
     * options to similar lengths, by lengthening the shorter side with believable detail or shortening the longer side by detail the question
     * does not need, keeping the question, the key and the order of the options. The caller checks every rewritten question again.
     *
     * @param course        the course the questions were generated for
     * @param userId        the user the token usage is attributed to; may be {@code null}
     * @param material      the fenced lecture pages the questions are about
     * @param questions     the questions to rewrite, at most {@link #QUESTIONS_PER_CALL}
     * @param afterEachCall runs after every model call and returns whether the build may go on, see {@link HyperionQuizQuestionPoolModelService#ask}
     * @return one rewritten question per question, in order, an entry {@code null} when the answer has none for that question; {@code null} when
     *         the call failed or its answer cannot be read, which says nothing about the questions
     * @throws ServiceUnavailableAlertException if the pool has no judge preset
     */
    @Nullable
    List<@Nullable PoolQuestionOutput> repairLength(Course course, @Nullable Long userId, String material, List<GeneratedQuizQuestionDTO> questions,
            BooleanSupplier afterEachCall) {
        List<String> shown = new ArrayList<>();
        for (int index = 0; index < questions.size(); index++) {
            GeneratedQuizQuestionDTO question = questions.get(index);
            List<RepairedOptionOutput> options = question.options().stream().map(option -> new RepairedOptionOutput(option.text(), option.correct(), option.explanation()))
                    .toList();
            String json = jsonMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(new RepairedQuestionOutput(question.title(), question.questionText(), options, question.explanation()));
            shown.add("### Q" + (index + 1) + "\nProblem: " + lengthProblem(question) + "\n" + UNTRUSTED_BEGIN + "\n" + json + "\n" + UNTRUSTED_END);
        }
        String systemPrompt = templateService.render(PROMPT_LENGTH_REPAIR_SYSTEM, Map.of());
        String userPrompt = templateService.renderObject(PROMPT_LENGTH_REPAIR_USER, Map.ofEntries(Map.entry("material", material), Map.entry("count", questions.size()),
                Map.entry("questions", String.join("\n\n", shown)), Map.entry("format", LENGTH_REPAIR_OUTPUT.format())));
        Answer<LengthRepairOutput> answer;
        try {
            answer = modelService.ask(Model.JUDGE, systemPrompt, userPrompt, LENGTH_REPAIR_OUTPUT,
                    HyperionQuizQuestionPoolModelService.usageTracker(llmTokenUsageService, LENGTH_REPAIR_PIPELINE_ID, course.getId(), userId), afterEachCall);
        }
        catch (ServiceUnavailableAlertException e) {
            throw e;
        }
        catch (Exception e) {
            log.warn("Quiz question pool of course [{}]: the length repair call for {} questions failed", course.getId(), questions.size(), e);
            return null;
        }
        if (answer.output() == null || answer.output().questions() == null) {
            log.warn("Quiz question pool of course [{}]: the length repair answer for {} questions cannot be read ({})", course.getId(), questions.size(), answer.reading());
            return null;
        }
        List<@Nullable PoolQuestionOutput> repaired = new ArrayList<>(Collections.nCopies(questions.size(), null));
        List<RepairedQuestionOutput> results = answer.output().questions();
        for (int index = 0; index < Math.min(results.size(), questions.size()); index++) {
            if (results.get(index) != null) {
                repaired.set(index, toQuestionOutput(results.get(index)));
            }
        }
        return repaired;
    }

    /**
     * Describes the length cue of a question for the repair prompt: the lengths of its correct and its wrong options, which side is longer, and
     * how to even them out.
     *
     * @param question a question whose option lengths separate the correct from the wrong options
     * @return the problem statement
     */
    static String lengthProblem(GeneratedQuizQuestionDTO question) {
        IntSummaryStatistics correct = HyperionQuizQuestionChecks.optionLengths(question, true);
        IntSummaryStatistics wrong = HyperionQuizQuestionChecks.optionLengths(question, false);
        String lengths = (correct.getCount() == 1 ? "The correct option has " : "The correct options have ") + characters(correct) + ", the wrong options " + characters(wrong)
                + ".";
        if (correct.getMin() > wrong.getMax()) {
            return lengths + " Every correct option is longer than every wrong one. Lengthen one or two wrong options with believable detail, or shorten a correct "
                    + "option by detail the question does not need, until the lengths no longer separate the correct from the wrong options.";
        }
        return lengths + " Every correct option is shorter than every wrong one. Lengthen a correct option with true detail that fits the question, or shorten one "
                + "or two wrong options by detail the question does not need, until the lengths no longer separate the correct from the wrong options.";
    }

    private static String characters(IntSummaryStatistics lengths) {
        return lengths.getMin() == lengths.getMax() ? lengths.getMin() + " characters" : lengths.getMin() + " to " + lengths.getMax() + " characters";
    }

    /**
     * Whether the letters a result found correct, such as {@code A} or {@code A, C}, or {@code none}, are the letters of the options the question
     * marks correct, in the order the prompt lists the options. A solution that holds anything besides option letters, such as {@code not A}, does not match.
     */
    static boolean solvesAsKeyed(@Nullable String solved, GeneratedQuizQuestionDTO question) {
        if (solved == null || solved.isBlank()) {
            return false;
        }
        Set<String> keyed = new TreeSet<>();
        for (int option = 0; option < question.options().size(); option++) {
            if (question.options().get(option).correct()) {
                keyed.add(String.valueOf(OPTION_LETTERS.charAt(option)));
            }
        }
        String solution = solved.strip();
        if (!namesOnlyOptionLetters(solution)) {
            return keyed.isEmpty() && NO_OPTION.matcher(solution).matches();
        }
        Set<String> letters = SOLVED_LETTER.matcher(solution).results().map(match -> match.group().toUpperCase(Locale.ROOT)).collect(Collectors.toCollection(TreeSet::new));
        return letters.equals(keyed);
    }

    /**
     * Whether a solution names option letters and nothing else, such as {@code A}, {@code A, C}, {@code C and A} or {@code A und C}: letters
     * separated by commas, slashes, ampersands or spaces, with at most one "and" or "und" between two letters and an optional final period.
     */
    private static boolean namesOnlyOptionLetters(String solution) {
        String text = solution.endsWith(".") ? solution.substring(0, solution.length() - 1) : solution;
        boolean afterLetter = false;
        int letters = 0;
        for (String token : SOLUTION_SEPARATORS.split(text, -1)) {
            if (token.length() == 1 && OPTION_LETTERS.indexOf(Character.toUpperCase(token.charAt(0))) >= 0) {
                afterLetter = true;
                letters++;
            }
            else if (afterLetter && ("and".equalsIgnoreCase(token) || "und".equalsIgnoreCase(token))) {
                afterLetter = false;
            }
            else {
                return false;
            }
        }
        return letters > 0 && afterLetter;
    }

    /**
     * The position a result's ID names, such as 2 for {@code Q3}; the result's own position when it has no ID; -1 for an ID that names no
     * question, such as {@code Q100}, whose result then fills no question's verdict.
     */
    static int indexOf(@Nullable String id, int position) {
        if (id == null || id.isBlank()) {
            return position;
        }
        Matcher matcher = QUESTION_ID.matcher(id.strip());
        return matcher.matches() ? Integer.parseInt(matcher.group(1)) - 1 : -1;
    }

    /** The verdict of one result, empty when its verdict names no outcome, a repair comes without its question or an acceptance names a failing criterion. */
    private static Optional<Verdict> verdictOf(ResultOutput result) {
        if (result.verdict() == null) {
            return Optional.empty();
        }
        Outcome outcome;
        try {
            outcome = Outcome.valueOf(result.verdict().strip().toUpperCase(Locale.ROOT));
        }
        catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (outcome == Outcome.REPAIR && result.repaired() == null) {
            return Optional.empty();
        }
        Set<QuizQuestionFailureMode> failures = EnumSet.noneOf(QuizQuestionFailureMode.class);
        if (result.issues() != null) {
            result.issues().stream().filter(Objects::nonNull).map(HyperionQuizQuestionFilterService::failureModeOf).flatMap(Optional::stream).forEach(failures::add);
        }
        if (outcome == Outcome.ACCEPT && !failures.isEmpty()) {
            // the prompt asks for no failing criterion with an acceptance, so an acceptance that names one contradicts itself
            return Optional.empty();
        }
        String reason = outcome == Outcome.ACCEPT ? "" : sanitizeInput(result.reason());
        return Optional.of(new Verdict(outcome, failures, reason, outcome == Outcome.REPAIR ? toQuestionOutput(result.repaired()) : null));
    }

    /** The failure mode a criterion of the prompt stands for, empty for an unknown criterion. */
    static Optional<QuizQuestionFailureMode> failureModeOf(String issue) {
        return switch (issue.strip().toUpperCase(Locale.ROOT)) {
            case "KEY" -> Optional.of(QuizQuestionFailureMode.FACTUAL_ERROR);
            case "EXPLANATION", "EXPLANATIONS" -> Optional.of(QuizQuestionFailureMode.EXPLANATION);
            case "AMBIGUOUS" -> Optional.of(QuizQuestionFailureMode.AMBIGUOUS_CORRECT_ANSWER);
            case "DISTRACTORS" -> Optional.of(QuizQuestionFailureMode.ILL_FORMED_DISTRACTORS);
            case "STANDALONE" -> Optional.of(QuizQuestionFailureMode.STANDALONE);
            case "COMPETENCY" -> Optional.of(QuizQuestionFailureMode.OFF_TOPIC);
            case "DIFFICULTY" -> Optional.of(QuizQuestionFailureMode.DIFFICULTY);
            default -> Optional.empty();
        };
    }

    /**
     * Derives a decision from the filter's outcome. Every judged mode gets a verdict: for a rejected question, each mode the filter found
     * failing has severity one; an accepted or repaired question has severity zero everywhere, so none of its verdicts flags it, and a
     * repaired question's verdicts say what the repair fixed.
     *
     * @param outcome  the outcome
     * @param failures the failure modes the filter found
     * @param reason   what is wrong
     * @return the decision
     */
    static QuizQuestionFilterDecisionDTO decisionOf(Outcome outcome, Set<QuizQuestionFailureMode> failures, String reason) {
        boolean rejected = outcome == Outcome.REJECT;
        List<QuizQuestionFilterVerdictDTO> verdicts = JUDGED_MODES.stream().map(mode -> {
            boolean failing = failures.contains(mode);
            String justification = "";
            if (failing) {
                justification = outcome == Outcome.REPAIR ? "Repaired: " + reason : reason;
            }
            return new QuizQuestionFilterVerdictDTO(mode, rejected && failing ? 1 : 0, rejected && failing, justification);
        }).toList();
        return new QuizQuestionFilterDecisionDTO(!rejected, rejected ? 0 : 1, verdicts, reason, outcome == Outcome.REPAIR);
    }

    private static PoolQuestionOutput toQuestionOutput(RepairedQuestionOutput repaired) {
        List<PoolOptionOutput> options = repaired.options() == null ? null : repaired.options().stream().map(HyperionQuizQuestionFilterService::toOptionOutput).toList();
        return new PoolQuestionOutput(null, repaired.title(), repaired.questionText(), null, options, repaired.explanation(), null, null, null);
    }

    @Nullable
    private static PoolOptionOutput toOptionOutput(@Nullable RepairedOptionOutput option) {
        return option == null ? null : new PoolOptionOutput(option.text(), option.correct(), option.explanation());
    }

    /** Renders one question as the prompt shows it, with lettered options, the keyed letters and every explanation. */
    private static String renderQuestion(int index, Candidate candidate) {
        GeneratedQuizQuestionDTO question = candidate.question();
        List<String> lines = new ArrayList<>();
        lines.add("### Q" + (index + 1) + ": " + question.type().getValue() + ", requested difficulty " + candidate.difficulty().name() + "; about " + candidate.pages());
        lines.add("");
        lines.add("**Title:** " + question.title());
        lines.add("");
        lines.add("**Question:**");
        lines.add("");
        lines.add(question.questionText());
        lines.add("");
        lines.add("**Options:**");
        lines.add("");
        List<String> keyed = new ArrayList<>();
        List<String> explanations = new ArrayList<>();
        for (int option = 0; option < question.options().size(); option++) {
            GeneratedQuizAnswerOptionDTO answer = question.options().get(option);
            String letter = String.valueOf(OPTION_LETTERS.charAt(option));
            lines.add(letter + ") " + answer.text());
            if (answer.correct()) {
                keyed.add(letter);
            }
            explanations.add("- " + letter + ": " + Objects.requireNonNullElse(answer.explanation(), "(none)"));
        }
        lines.add("");
        lines.add("**Keyed correct:** " + (keyed.isEmpty() ? "none" : String.join(", ", keyed)));
        lines.add("");
        lines.add("**Explanations:**");
        lines.add("");
        lines.addAll(explanations);
        lines.add("- Question: " + Objects.requireNonNullElse(question.explanation(), "(none)"));
        return String.join("\n", lines) + "\n";
    }

    /** The output of a filter call: one result per question, or a bare array of them. */
    static final OutputShape<FilterOutput> OUTPUT = HyperionStructuredOutputs.listShapeOf(FilterOutput.class, ResultOutput.class, FilterOutput::new);

    record FilterOutput(@JsonPropertyDescription("one result per question, in the order given") List<ResultOutput> results) {
    }

    /**
     * The verdict on one question. A grammar engine generates the fields in the order of the schema, which is fixed here rather than
     * alphabetical, so the model solves the question before it decides.
     */
    @JsonPropertyOrder({ "id", "solved", "verdict", "issues", "reason", "repaired" })
    record ResultOutput(@JsonPropertyDescription("the question's ID as given, such as Q3") String id,
            @JsonPropertyDescription("the letters of the options you found correct, such as A or A, C; none if no option is correct") String solved, @Schema(allowableValues = {
                    "ACCEPT", "REPAIR", "REJECT" }) @JsonPropertyDescription("ACCEPT, REPAIR or REJECT") String verdict,
            @JsonPropertyDescription("the failing criteria, from KEY, AMBIGUOUS, DISTRACTORS, STANDALONE, COMPETENCY, DIFFICULTY and EXPLANATIONS; empty for ACCEPT") List<String> issues,
            @JsonPropertyDescription("one English sentence on what is wrong; empty for ACCEPT") String reason,
            @JsonPropertyDescription("for REPAIR only, the complete repaired question; left out otherwise") @Nullable RepairedQuestionOutput repaired){
    }

    /** The output of a length repair call: one rewritten question per question, or a bare array of them. */
    static final OutputShape<LengthRepairOutput> LENGTH_REPAIR_OUTPUT = HyperionStructuredOutputs.listShapeOf(LengthRepairOutput.class, RepairedQuestionOutput.class,
            LengthRepairOutput::new);

    record LengthRepairOutput(@JsonPropertyDescription("one rewritten question per question, in the order given") List<RepairedQuestionOutput> questions) {
    }

    record RepairedQuestionOutput(String title, String questionText, List<RepairedOptionOutput> options,
            @JsonPropertyDescription("the work the reader must do to reach the answer") String explanation) {
    }

    record RepairedOptionOutput(String text, Boolean correct, @JsonPropertyDescription("why this option is correct or wrong") String explanation) {
    }
}
