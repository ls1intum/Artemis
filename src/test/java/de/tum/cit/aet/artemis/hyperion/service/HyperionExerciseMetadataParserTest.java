package de.tum.cit.aet.artemis.hyperion.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;

class HyperionExerciseMetadataParserTest {

    @Test
    void distinguishesEditableExamplesFromMarkersEmbeddedInProse() {
        String response = """
                {"questions":[
                    {"question":"Which boundaries?", "examples":["task.postage(0) => -1", "task.postage(500) => 250"]},
                    {"question":"What about zero?", "recommendation":"Try @example postage(0) => -1\\\\n@example postage(-1) => -1"}
                ]}
                """;
        var questions = HyperionExerciseMetadataParser.parseQuestions(response).orElseThrow();
        assertThat(questions.getFirst().recommendation()).isEqualTo("@example task.postage(0) => -1\n@example task.postage(500) => 250");
        assertThat(questions.getLast().recommendation()).doesNotContain("@example", "\\n").contains("postage(0)", "postage(-1)");
        assertThat(HyperionExerciseMetadataParser.parseQuestions(response.replace("250", "250\\n@example task.postage(42) => 0"))).isEmpty();
    }

    @Test
    void rejectsMalformedOrOversizedQuestionnairesInsteadOfClippingRequirements() {
        String one = """
                {"question":"Which skill?","recommendation":"Test range checks."}
                """;
        String questionnaire = "{\"questions\":[%s]}";
        assertThat(HyperionExerciseMetadataParser.parseQuestions("null")).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions("{}")).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions(questionnaire.formatted("null"))).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions(questionnaire.formatted(one.replace("\"Which skill?\"", "12")))).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions(questionnaire.formatted(one.replace("Which skill?", "x".repeat(181))))).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions(questionnaire.formatted(one.replace("Test range checks.", " ")))).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions(questionnaire.formatted(one.replace("Test range checks.", "x".repeat(301))))).isEmpty();
        assertThat(HyperionExerciseMetadataParser.parseQuestions(questionnaire.formatted(String.join(",", one, one, one, one)))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = { "{\"title\":\"Bounded Stack\",\"difficulty\":\"HARD\"}", "```json\n{\"title\":\"Bounded Stack\",\"difficulty\":\"HARD\"}\n```",
            "```\n{\"title\":\"Bounded Stack\",\"difficulty\":\"HARD\"}\n```", "```json\n{\"title\":\"Bounded Stack\",\"difficulty\":\"HARD\"}",
            "{\"title\":\"Bounded Stack\",\"difficulty\":\"HARD\"}\n```" })
    void preservesMetadataWithEitherOrBothOuterFences(String answer) {
        assertThat(HyperionExerciseMetadataParser.parse(answer)).isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer("Bounded Stack", DifficultyLevel.HARD));
    }

    @Test
    void preservesFencesInsideTheTitle() {
        String title = "Array ``` Examples";

        assertThat(HyperionExerciseMetadataParser.parse(title + "\nDifficulty: easy.")).isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer(title, DifficultyLevel.EASY));
    }

    @Test
    void stripsOuterFencesFromProseWithoutChangingTheFirstLine() {
        assertThat(HyperionExerciseMetadataParser.parse("```text\nBounded Stack\nDifficulty: medium.\n```"))
                .isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer("Bounded Stack", DifficultyLevel.MEDIUM));
    }

    @ParameterizedTest
    @ValueSource(strings = { "```text\nBounded Stack", "Bounded Stack```", "\t```text\r\nBounded Stack\r\n```\t" })
    void removesEitherOuterFenceFromPlainText(String answer) {
        assertThat(HyperionExerciseMetadataParser.parse(answer)).isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer("Bounded Stack", null));
    }

    @ParameterizedTest
    @ValueSource(strings = { "```", "```text\n```", " \t```\r\n```\t " })
    void acceptsEmptyFencedAnswers(String answer) {
        assertThat(HyperionExerciseMetadataParser.parse(answer)).isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer("", null));
    }

    @Test
    void preservesLongFencedModelAnswers() {
        String title = "a".repeat(100_000);
        String answer = "```json\n{\"title\":\"" + title + "\",\"difficulty\":\"EASY\"}\n```";

        assertThat(HyperionExerciseMetadataParser.parse(answer)).isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer(title, DifficultyLevel.EASY));
    }

    @Test
    void preservesMetadataAcrossLongInteriorWhitespace() {
        String answer = "```json\n{\"title\":\"Bounded Stack\"," + " ".repeat(100_000) + "\"difficulty\":\"HARD\"}\n```";

        assertThat(HyperionExerciseMetadataParser.parse(answer)).isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer("Bounded Stack", DifficultyLevel.HARD));
    }

    @ParameterizedTest
    @CsvSource({ "Difficulty: easy,EASY", "an easy difficulty,EASY", "Difficulty level = hard,HARD", "Difficulty MEDIUM,MEDIUM", "difficultylevel-hard,HARD" })
    void readsExplicitDifficultyWithOptionalLevelAndSeparator(String brief, DifficultyLevel expected) {
        assertThat(HyperionExerciseMetadataParser.difficultyStatedInBrief(brief)).isEqualTo(expected);
    }

    @Test
    void readsDifficultyAcrossTabsAndLineBreaks() {
        assertThat(HyperionExerciseMetadataParser.difficultyStatedInBrief("DIFFICULTY\tLEVEL\r\n:\tHARD")).isEqualTo(DifficultyLevel.HARD);
    }

    @Test
    void readsDifficultyAcrossLongWhitespaceWithoutBacktracking() {
        String whitespace = " ".repeat(100_000);

        assertThat(HyperionExerciseMetadataParser.difficultyStatedInBrief("difficulty" + whitespace + "hard")).isEqualTo(DifficultyLevel.HARD);
        assertThat(HyperionExerciseMetadataParser.difficultyStatedInBrief("easy" + whitespace + "difficulty")).isEqualTo(DifficultyLevel.EASY);
        assertThat(HyperionExerciseMetadataParser.difficultyStatedInBrief("difficulty" + whitespace + "invalid")).isNull();
        assertThat(HyperionExerciseMetadataParser.difficultyStatedInBrief("difficulty" + whitespace + "level" + whitespace + ":" + whitespace + "invalid")).isNull();
    }

    @Test
    void preservesLongFencedProseAnswers() {
        String title = "A".repeat(100_000);

        assertThat(HyperionExerciseMetadataParser.parse("```text\n" + title + "\nDifficulty: medium.\n```"))
                .isEqualTo(new HyperionExerciseMetadataParser.ModelAnswer(title, DifficultyLevel.MEDIUM));
    }

}
