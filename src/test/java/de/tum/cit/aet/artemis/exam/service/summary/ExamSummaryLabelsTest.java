package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.assessment.domain.ComplaintType;
import de.tum.cit.aet.artemis.exam.domain.ExamMode;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryFeedbackKind;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryNotice;
import de.tum.cit.aet.artemis.exam.domain.ExamSummaryViewProfile;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.exercise.domain.ExerciseType;
import de.tum.cit.aet.artemis.exercise.domain.IncludedInOverallScore;
import de.tum.cit.aet.artemis.exercise.service.ProblemStatementTask;
import de.tum.cit.aet.artemis.modeling.domain.DiagramType;
import de.tum.cit.aet.artemis.quiz.domain.ScoringType;

/**
 * The template of {@code services/exam-pdf} has no text of its own: it asks for labels by key. These tests keep the keys of the template and the message bundles in step, so that
 * a label cannot be missing in one language or be left behind when the template drops it.
 */
class ExamSummaryLabelsTest {

    private static final String PREFIX = ExamSummaryRenderRequestService.LABEL_PREFIX;

    private static final Path TEMPLATE = Path.of("services", "exam-pdf", "template", "exam-summary.typ");

    private static final Pattern STATIC_KEY = Pattern.compile("\\bt\\(\"([A-Za-z0-9_.-]+)\"\\)");

    private static final Pattern DYNAMIC_KEY = Pattern.compile("\\bt\\(\"([A-Za-z0-9_.-]+\\.)\" \\+");

    private static Set<String> keysOf(Locale locale) {
        var bundle = ResourceBundle.getBundle("i18n.messages", locale);
        var keys = new TreeSet<String>();
        for (String key : bundle.keySet()) {
            if (key.startsWith(PREFIX)) {
                keys.add(key.substring(PREFIX.length()));
            }
        }
        return keys;
    }

    /** The keys the template can ask for: the literal ones, and the prefixes it completes with a value of a data field. */
    private static Set<String> keysOfTemplate() throws IOException {
        String source = Files.readString(TEMPLATE, StandardCharsets.UTF_8);
        var keys = new TreeSet<String>();
        Matcher literal = STATIC_KEY.matcher(source);
        while (literal.find()) {
            keys.add(literal.group(1));
        }
        Matcher dynamic = DYNAMIC_KEY.matcher(source);
        while (dynamic.find()) {
            keys.addAll(expand(dynamic.group(1)));
        }
        return keys;
    }

    private static List<String> expand(String prefix) {
        return switch (prefix) {
            case "profile." -> withPrefix(prefix, Arrays.stream(ExamSummaryViewProfile.values()).map(Enum::name));
            case "examMode." -> withPrefix(prefix, Arrays.stream(ExamMode.values()).map(Enum::name));
            case "included." -> withPrefix(prefix, Arrays.stream(IncludedInOverallScore.values()).map(Enum::name));
            case "difficulty." -> withPrefix(prefix, Arrays.stream(DifficultyLevel.values()).map(Enum::name));
            case "exerciseType." -> withPrefix(prefix, Arrays.stream(ExerciseType.values()).map(ExerciseType::getValue));
            case "complaint.title." -> withPrefix(prefix, Arrays.stream(ComplaintType.values()).map(Enum::name));
            case "feedback.kind." -> withPrefix(prefix, Arrays.stream(ExamSummaryFeedbackKind.values()).filter(kind -> kind != ExamSummaryFeedbackKind.REVIEW).map(Enum::name));
            case "task." -> withPrefix(prefix, Arrays.stream(ProblemStatementTask.Status.values()).map(Enum::name));
            case "diagramType." -> withPrefix(prefix, Arrays.stream(DiagramType.values()).map(Enum::name));
            case "quiz.scoring." -> withPrefix(prefix, Arrays.stream(ScoringType.values()).map(Enum::name));
            case "notice." ->
                Arrays.stream(ExamSummaryNotice.values()).flatMap(notice -> Stream.of("notice." + notice.name() + ".title", "notice." + notice.name() + ".text")).toList();
            default -> throw new AssertionError("The template completes the key prefix '" + prefix + "' with a value this test does not know. Add it to expand().");
        };
    }

    private static List<String> withPrefix(String prefix, Stream<String> values) {
        return values.map(value -> prefix + value).toList();
    }

    @Test
    void everyLabelOfTheTemplateExistsInBothLanguages() throws IOException {
        Set<String> used = keysOfTemplate();

        assertThat(keysOf(Locale.ENGLISH)).containsAll(used);
        assertThat(keysOf(Locale.GERMAN)).containsAll(used);
        assertThat(used).isNotEmpty();
    }

    @Test
    void noLabelIsLeftBehind() throws IOException {
        // the glyph notice is shown by the template with a count the service adds; its keys are literal in the template like all others
        Set<String> unused = new HashSet<>(keysOf(Locale.ENGLISH));
        unused.removeAll(keysOfTemplate());

        assertThat(unused).as("labels no template line asks for").isEmpty();
    }

    @Test
    void bothLanguagesHaveTheSameLabelsAndNoneIsEmpty() {
        var english = ResourceBundle.getBundle("i18n.messages", Locale.ENGLISH);
        var german = ResourceBundle.getBundle("i18n.messages", Locale.GERMAN);

        assertThat(keysOf(Locale.GERMAN)).isEqualTo(keysOf(Locale.ENGLISH));
        for (String key : keysOf(Locale.ENGLISH)) {
            assertThat(english.getString(PREFIX + key)).as(key).isNotBlank();
            assertThat(german.getString(PREFIX + key)).as(key).isNotBlank();
        }
    }
}
