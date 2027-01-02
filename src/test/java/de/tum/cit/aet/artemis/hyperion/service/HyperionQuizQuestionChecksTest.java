package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.core.config.Constants;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizAnswerOptionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.GeneratedQuizQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.QuizQuestionGenerationType;
import de.tum.cit.aet.artemis.hyperion.service.HyperionQuizQuestionChecks.Defect;

class HyperionQuizQuestionChecksTest {

    private static final Set<QuizQuestionGenerationType> ALL_TYPES = Set.of(QuizQuestionGenerationType.values());

    private static final String PUT_REPLACES = "PUT replaces the target resource with the enclosed representation";

    private static final String DELETE_REPEATS = "DELETE leaves the server in the same state when it is repeated";

    private static final List<String> METHODS = List.of("PUT", "POST", "PATCH", "GET");

    private static final String IDEMPOTENT = "Which method is idempotent?";

    /** Single-choice questions, the first option correct, each with the defect the checks find in it or none. */
    private static Stream<Arguments> singleChoiceQuestions() {
        return Stream.of(Arguments.of("an option named by its position", IDEMPOTENT, List.of("PUT", "POST", "PATCH", "Option 2"), Defect.POSITION_REFERENCE),
                Arguments.of("a position word in the text", "Which method does the first option of the form use?", METHODS, null),
                Arguments.of("an answer named by its position in the text", "Take the second answer as the starting point: which method is idempotent?", METHODS,
                        Defect.POSITION_REFERENCE),
                Arguments.of("an answer named by its position in a German text", "Welche Methode ist idempotent, wenn die letzte Antwort nicht zutrifft?", METHODS,
                        Defect.POSITION_REFERENCE),
                Arguments.of("a position word in code of the text", "Which method does `first answer` call?", METHODS, null));
    }

    @ParameterizedTest(name = "{0}: {3}")
    @MethodSource("singleChoiceQuestions")
    void defectOf_findsTheDefectOfASingleChoiceQuestion(String description, String text, List<String> options, Defect defect) {
        assertThat(defectOf(question(text, options.getFirst(), options.subList(1, options.size()).toArray(String[]::new)))).isEqualTo(Optional.ofNullable(defect));
    }

    /** Explanations of the correct option of a single-choice question, each with the defect the checks find in it or none. */
    private static Stream<Arguments> optionExplanations() {
        return Stream.of(Arguments.of("e".repeat(500), null), Arguments.of("e".repeat(501), null), Arguments.of("e".repeat(Constants.MAX_QUIZ_EXPLANATION_LENGTH), null),
                Arguments.of("e".repeat(Constants.MAX_QUIZ_EXPLANATION_LENGTH + 1), Defect.TEXT_TOO_LONG),
                Arguments.of("Unlike the first option, PUT replaces the resource.", Defect.POSITION_REFERENCE),
                Arguments.of("Anders als Antwort B ersetzt PUT die Ressource.", Defect.POSITION_REFERENCE),
                Arguments.of("Wie die letzte Antwortmöglichkeit zeigt, ist PUT idempotent.", Defect.POSITION_REFERENCE),
                Arguments.of("The call `answer B` names a variable, and PUT is idempotent.", null), Arguments.of("Die Antwort 4 ergibt sich aus zwei Aufrufen.", null));
    }

    @ParameterizedTest(name = "[{index}] {1}")
    @MethodSource("optionExplanations")
    void defectOf_findsTheDefectOfAnOptionExplanation(String explanation, Defect defect) {
        assertThat(defectOf(withOptionExplanation(explanation))).isEqualTo(Optional.ofNullable(defect));
    }

    @Test
    void defectOf_acceptsAWellFormedQuestion() {
        assertThat(defectOf(question("Which method is idempotent?", "PUT", "POST", "PATCH", "GET"))).isEmpty();
    }

    @Test
    void defectOf_rejectsATypeTheRequestDidNotAskFor() {
        GeneratedQuizQuestionDTO question = question("Which method is idempotent?", "PUT", "POST", "PATCH", "GET");

        assertThat(HyperionQuizQuestionChecks.defectOf(question, Set.of(QuizQuestionGenerationType.MULTIPLE_CHOICE))).contains(Defect.TYPE_NOT_REQUESTED);
    }

    @Test
    void defectOf_rejectsBlankText() {
        assertThat(defectOf(question("  ", "PUT", "POST", "PATCH", "GET"))).contains(Defect.BLANK_TEXT);
    }

    @Test
    void defectOf_rejectsATitleOverTheLengthLimit() {
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "t".repeat(501), "Which method is idempotent?",
                options("PUT", "POST", "PATCH", "GET"), null, null);

        assertThat(defectOf(question)).contains(Defect.TEXT_TOO_LONG);
    }

    @Test
    void defectOf_rejectsAnExplanationOrTitleLongerThanAQuizStores() {
        GeneratedQuizQuestionDTO longExplanation = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP Methods", "Which method is idempotent?",
                options("PUT", "POST", "PATCH", "GET"), null, "e".repeat(2_001));
        GeneratedQuizQuestionDTO longTitle = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "t".repeat(250), "Which method is idempotent?",
                options("PUT", "POST", "PATCH", "GET"), null, null);
        GeneratedQuizQuestionDTO fitting = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "t".repeat(249), "Which method is idempotent?",
                options("PUT", "POST", "PATCH", "GET"), null, "e".repeat(2_000));

        assertThat(defectOf(longExplanation)).contains(Defect.TEXT_TOO_LONG);
        assertThat(defectOf(longTitle)).contains(Defect.TEXT_TOO_LONG);
        assertThat(defectOf(fitting)).isEmpty();
    }

    @Test
    void defectOf_rejectsUndelimitedMathInAnOptionExplanation() {
        assertThat(defectOf(withOptionExplanation("Holds since \\frac{1}{2} \\leq 1."))).contains(Defect.UNDELIMITED_MATH);
        assertThat(defectOf(withOptionExplanation("Holds since $\\frac{1}{2} \\leq 1$."))).isEmpty();
    }

    @Test
    void defectOf_rejectsAReferenceToMaterialTheQuestionDoesNotContain() {
        assertThat(defectOf(question("Which variable leaves the basis in the following tableau?", "x1", "x2", "x3", "x4"))).contains(Defect.DANGLING_REFERENCE);
    }

    @ParameterizedTest
    @ValueSource(strings = { "the following table", "the following tableau", "the given graph", "the shown network", "the presented matrix", "das folgende Programm",
            "die gegebene Tabelle", "der gezeigte Graph", "der gezeigte Graphen", "die dargestellte Matrix" })
    void defectOf_rejectsEnglishAndGermanReferencesToMissingArtifacts(String reference) {
        assertThat(defectOf(question("Consider " + reference + ". Which answer is correct?", "Alpha", "Beta", "Gamma", "Delta"))).contains(Defect.DANGLING_REFERENCE);
    }

    @Test
    void defectOf_acceptsAReferenceWhenTheQuestionCarriesADataBlock() {
        assertThat(defectOf(question("Which variable leaves the basis in the following tableau?\n| x1 | x2 |\n| 1 | 2 |", "x1", "x2", "x3", "x4"))).isEmpty();
    }

    @Test
    void defectOf_rejectsTheWrongNumberOfOptions() {
        assertThat(defectOf(question("Which method is idempotent?", "PUT", "POST", "PATCH"))).contains(Defect.OPTION_COUNT);
    }

    @Test
    void defectOf_requiresExactlyTwoOptionsForTrueFalse() {
        GeneratedQuizQuestionDTO twoOptions = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.TRUE_FALSE, "Idempotency", "PUT is idempotent.", options("True", "False"),
                null, null);
        GeneratedQuizQuestionDTO fourOptions = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.TRUE_FALSE, "Idempotency", "PUT is idempotent.",
                options("True", "False", "Sometimes", "Never"), null, null);

        assertThat(defectOf(twoOptions)).isEmpty();
        assertThat(defectOf(fourOptions)).contains(Defect.OPTION_COUNT);
    }

    @Test
    void defectOf_rejectsABlankOption() {
        assertThat(defectOf(question("Which method is idempotent?", "PUT", " ", "PATCH", "GET"))).contains(Defect.BLANK_OPTION);
    }

    @Test
    void defectOf_rejectsDuplicateOptionsIgnoringCase() {
        assertThat(defectOf(question("Which method is idempotent?", "PUT", "put", "PATCH", "GET"))).contains(Defect.DUPLICATE_OPTIONS);
    }

    @Test
    void defectOf_rejectsOptionsThatDifferOnlyInPunctuationOrSpacing() {
        assertThat(defectOf(question("Which method is idempotent?", "PUT", "PUT.", "PATCH", "GET"))).contains(Defect.DUPLICATE_OPTIONS);
        assertThat(defectOf(question("Which method is idempotent?", "a vertex", "a  vertex ", "an edge", "a face"))).contains(Defect.DUPLICATE_OPTIONS);
    }

    @Test
    void defectOf_rejectsABannedConstruction() {
        assertThat(defectOf(question("Which method is idempotent?", "PUT", "POST", "PATCH", "All of the above"))).contains(Defect.BANNED_CONSTRUCTION);
    }

    @Test
    void defectOf_rejectsAnOptionContainedInAnother() {
        assertThat(defectOf(question("Where is the optimum attained?", "a vertex", "a vertex of the polytope", "an edge", "the interior"))).contains(Defect.CONTAINED_OPTION);
    }

    @Test
    void defectOf_doesNotTreatANumericSubstringAsContainment() {
        assertThat(defectOf(question("How many constraints are binding?", "2", "12", "3", "4"))).isEmpty();
        assertThat(defectOf(question("Which index refers to the first element?", "0", "1", "-1", "2"))).isEmpty();
    }

    @Test
    void defectOf_rejectsTheWrongNumberOfCorrectOptions() {
        GeneratedQuizQuestionDTO twoCorrectSingleChoice = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP", "Which methods are idempotent?",
                List.of(option("PUT", true), option("GET", true), option("POST", false), option("PATCH", false)), null, null);
        GeneratedQuizQuestionDTO allCorrectMultipleChoice = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP", "Which methods exist?",
                List.of(option("PUT", true), option("GET", true), option("POST", true), option("PATCH", true)), null, null);
        GeneratedQuizQuestionDTO noneCorrectMultipleChoice = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP", "Which methods are idempotent?",
                List.of(option("PUT", false), option("GET", false), option("POST", false), option("PATCH", false)), null, null);

        assertThat(defectOf(twoCorrectSingleChoice)).contains(Defect.CORRECT_COUNT);
        assertThat(defectOf(allCorrectMultipleChoice)).contains(Defect.CORRECT_COUNT);
        assertThat(defectOf(noneCorrectMultipleChoice)).contains(Defect.CORRECT_COUNT);
    }

    @Test
    void defectOf_holdsAMultipleChoiceQuestionToTheGivenRangeOfCorrectOptions() {
        GeneratedQuizQuestionDTO oneCorrect = multipleChoice(option("PUT", true), option("GET", false), option("POST", false), option("PATCH", false));
        GeneratedQuizQuestionDTO twoCorrect = multipleChoice(option("PUT", true), option("GET", true), option("POST", false), option("PATCH", false));
        GeneratedQuizQuestionDTO fourCorrect = multipleChoice(option("PUT", true), option("GET", true), option("POST", true), option("PATCH", true));

        assertThat(HyperionQuizQuestionChecks.defectOf(oneCorrect, ALL_TYPES, 2, 3)).contains(Defect.CORRECT_COUNT);
        assertThat(HyperionQuizQuestionChecks.defectOf(twoCorrect, ALL_TYPES, 2, 3)).isEmpty();
        assertThat(HyperionQuizQuestionChecks.defectOf(fourCorrect, ALL_TYPES, 2, 3)).contains(Defect.CORRECT_COUNT);
        assertThat(HyperionQuizQuestionChecks.defectOf(fourCorrect, ALL_TYPES, 2, 4)).isEmpty();
    }

    @Test
    void defectOf_acceptsUpToThreeCorrectOptionsForMultipleChoice() {
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP", "Which methods are idempotent?",
                List.of(option("PUT", true), option("GET", true), option("DELETE", true), option("POST", false)), null, null);

        assertThat(defectOf(question)).isEmpty();
    }

    @Test
    void defectOf_leavesTheLengthOfTheOptionsToTheLengthRepair() {
        GeneratedQuizQuestionDTO question = question(IDEMPOTENT, "PUT, because repeating the same request leaves the resource in the same state", "POST", "PATCH", "CONNECT");

        assertThat(defectOf(question)).isEmpty();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(question)).isTrue();
    }

    @Test
    void optionLengthsGiveAnswerAway_flagsACorrectOptionClearlyShorterThanEveryWrongOne() {
        GeneratedQuizQuestionDTO shorterCorrect = question(IDEMPOTENT, "PUT", "POST, because the server creates a new resource for every request",
                "PATCH, because it applies a partial change", "CONNECT, because it opens a tunnel");

        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(shorterCorrect)).isTrue();
    }

    @Test
    void optionLengthsGiveAnswerAway_passesOverlappingOrBarelyDifferentLengths() {
        GeneratedQuizQuestionDTO longerWrongOption = question("Which statement about HTTP methods holds?", PUT_REPLACES,
                "DELETE removes the target resource together with its whole history", "POST", "PATCH");
        GeneratedQuizQuestionDTO equallyLongWrongOption = question("Which method is not idempotent?", "POST", "PUT", "GET", "HEAD");
        GeneratedQuizQuestionDTO slightlyLongerCorrectOption = question("Which statement about HTTP methods holds?", PUT_REPLACES,
                "DELETE removes the target resource together with its history", "POST", "PATCH");
        GeneratedQuizQuestionDTO shortOptions = question("Which running time does merge sort have in the worst case?", "O(n log n)", "O(n)", "O(n^2)", "O(1)");
        GeneratedQuizQuestionDTO trueFalse = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.TRUE_FALSE, "HTTP", "PUT is idempotent.",
                List.of(option("False", true), option("True", false)), null, null);

        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(longerWrongOption)).isFalse();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(equallyLongWrongOption)).isFalse();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(slightlyLongerCorrectOption)).isFalse();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(shortOptions)).as("short options that differ by fewer than ten characters").isFalse();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(trueFalse)).as("a true/false question").isFalse();
    }

    @Test
    void optionLengthsGiveAnswerAway_flagsAMultipleChoiceQuestionWhoseLengthsSeparateCorrectFromWrongOptions() {
        GeneratedQuizQuestionDTO longerCorrect = multipleChoice(option(PUT_REPLACES, true), option(DELETE_REPEATS, true), option("GET is safe", false),
                option("POST is safe", false));
        GeneratedQuizQuestionDTO longestSingleWrong = multipleChoice(option("GET is safe", true), option("HEAD is safe", true), option("PUT is idempotent", true),
                option("GET requests must always carry a request body to be processed by the server", false));
        GeneratedQuizQuestionDTO overlapping = multipleChoice(option(PUT_REPLACES, true), option("GET is safe", true),
                option("GET requests must always carry a request body", false), option("POST is safe", false));

        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(longerCorrect)).isTrue();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(longestSingleWrong)).isTrue();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(overlapping)).isFalse();
    }

    @Test
    void optionLengthsGiveAnswerAway_passesAMultipleChoiceQuestionWithoutWrongOptions() {
        GeneratedQuizQuestionDTO question = multipleChoice(option(PUT_REPLACES, true), option(DELETE_REPEATS, true), option("GET is safe", true), option("HEAD is safe", true));

        assertThat(HyperionQuizQuestionChecks.defectOf(question, ALL_TYPES, 4)).isEmpty();
        assertThat(HyperionQuizQuestionChecks.optionLengthsGiveAnswerAway(question)).isFalse();
    }

    @Test
    void optionCountFor_asksTwoOptionsForTrueFalseAndFourOtherwise() {
        assertThat(HyperionQuizQuestionChecks.optionCountFor(QuizQuestionGenerationType.TRUE_FALSE)).isEqualTo(2);
        assertThat(HyperionQuizQuestionChecks.optionCountFor(QuizQuestionGenerationType.SINGLE_CHOICE)).isEqualTo(4);
        assertThat(HyperionQuizQuestionChecks.optionCountFor(QuizQuestionGenerationType.MULTIPLE_CHOICE)).isEqualTo(4);
    }

    @Test
    void defectOf_rejectsAQuestionTextThatEnumeratesTheOptions() {
        assertThat(defectOf(question("Which method is idempotent?\n\nA) PUT\nB) POST\nC) PATCH\nD) GET", "PUT", "POST", "PATCH", "GET"))).contains(Defect.OPTIONS_IN_QUESTION_TEXT);
        assertThat(defectOf(question("Which method is idempotent?\n- **a:** PUT\n- **b:** POST", "PUT", "POST", "PATCH", "GET"))).contains(Defect.OPTIONS_IN_QUESTION_TEXT);
    }

    @Test
    void defectOf_acceptsLabelledInputData() {
        assertThat(defectOf(question("Two vectors are given:\nA: $(1,0)$\nB: $(0,1)$\nWhat is their dot product?", "$0$", "$1$", "$2$", "$3$"))).isEmpty();
    }

    @Test
    void defectOf_rejectsAQuestionTextThatRepeatsTheOptions() {
        assertThat(defectOf(question("Which method is idempotent: PUT, POST, PATCH or DELETE?", "PUT", "POST", "PATCH", "DELETE"))).contains(Defect.OPTIONS_IN_QUESTION_TEXT);
    }

    @Test
    void defectOf_rejectsOptionsThatReferToStatementsOfTheText() {
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "Logic",
                "Which statements are correct?\n1. OR is $x_1 + x_2 \\geq 1$.\n2. AND is $x_1 + x_2 = 2$.\n3. XOR is $x_1 = x_2$.\n4. NOT is $1 - x_1$.",
                List.of(option("Aussage 1 ist korrekt.", true), option("Aussage 2 ist korrekt.", true), option("Statement 3 is correct.", false),
                        option("Statement IV is correct.", false)),
                null, null);

        assertThat(defectOf(question)).contains(Defect.OPTIONS_IN_QUESTION_TEXT);
    }

    @Test
    void defectOf_acceptsNumberedRulesAndSingleMentionsOfAnOption() {
        GeneratedQuizQuestionDTO question = new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "Rules",
                "Two rules hold:\n1. Project A and project B exclude each other.\n2. Project A requires project B.\nIn case a project is chosen, which constraints are correct?",
                List.of(option("$x_A + x_B \\leq 1$ models rule 1", true), option("$x_A \\leq x_B$ models rule 2", true), option("$x_A + x_B = 1$ models rule 1", false),
                        option("$x_B \\leq x_A$ models rule 2", false)),
                null, null);

        assertThat(defectOf(question)).isEmpty();
        assertThat(defectOf(question("Is PUT idempotent, and which method is?", "PUT", "POST", "PATCH", "GET"))).isEmpty();
    }

    @Test
    void defectOf_rejectsLatexOutsideMathDelimiters() {
        assertThat(defectOf(question("Which constraint models the implication?", "x \\leq y", "x \\geq y", "x = y", "x + y = 1"))).contains(Defect.UNDELIMITED_MATH);
        assertThat(defectOf(question("What is the decimal value of \\frac{1}{2}?", "0.5", "0.2", "1.2", "2.0"))).contains(Defect.UNDELIMITED_MATH);
    }

    @Test
    void defectOf_acceptsLatexInsideMathDelimitersAndCode() {
        assertThat(defectOf(question("Which constraint models $x \\Rightarrow y$?\n$$\n\\max \\; x\n$$", "$x \\leq y$", "$x \\geq y$", "$x = y$", "$x + y = 1$"))).isEmpty();
        assertThat(defectOf(question("What does `System.out.print(\"a\\nb\")` print?", "Two lines", "One line", "Nothing", "An error"))).isEmpty();
    }

    @Test
    void normalise_collapsesCaseAndWhitespace() {
        assertThat(HyperionQuizQuestionChecks.normalise("  Which  Method\nis Idempotent? ")).isEqualTo("which method is idempotent?");
    }

    private static GeneratedQuizQuestionDTO multipleChoice(GeneratedQuizAnswerOptionDTO... options) {
        return new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.MULTIPLE_CHOICE, "HTTP Methods", "Which statements about HTTP methods hold?", List.of(options), null, null);
    }

    private static Optional<Defect> defectOf(GeneratedQuizQuestionDTO question) {
        return HyperionQuizQuestionChecks.defectOf(question, ALL_TYPES);
    }

    private static GeneratedQuizQuestionDTO question(String text, String correct, String... distractors) {
        return new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP Methods", text, options(correct, distractors), null, null);
    }

    private static List<GeneratedQuizAnswerOptionDTO> options(String correct, String... distractors) {
        List<GeneratedQuizAnswerOptionDTO> options = new ArrayList<>();
        options.add(option(correct, true));
        for (String distractor : distractors) {
            options.add(option(distractor, false));
        }
        return options;
    }

    private static GeneratedQuizAnswerOptionDTO option(String text, boolean correct) {
        return new GeneratedQuizAnswerOptionDTO(text, correct, null, null);
    }

    private static GeneratedQuizQuestionDTO withOptionExplanation(String explanation) {
        List<GeneratedQuizAnswerOptionDTO> options = List.of(new GeneratedQuizAnswerOptionDTO("PUT", true, null, explanation), option("POST", false), option("PATCH", false),
                option("GET", false));
        return new GeneratedQuizQuestionDTO(QuizQuestionGenerationType.SINGLE_CHOICE, "HTTP Methods", "Which method is idempotent?", options, null, null);
    }
}
