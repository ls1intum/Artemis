package de.tum.cit.aet.artemis.hyperion.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.util.JsonObjectMapper;
import de.tum.cit.aet.artemis.exercise.domain.DifficultyLevel;
import de.tum.cit.aet.artemis.hyperion.dto.ExerciseBriefQuestionDTO;
import de.tum.cit.aet.artemis.hyperion.dto.StudentWalkthroughDTO;

/**
 * Reads model suggestions for a brief. Only the metadata path accepts free text.
 * <p>
 * The prompt asks for one small JSON object, and most answers are one. The rest are the usual: a fenced code block, a sentence before the object, or plain prose with no object at
 * all. None of those may cost the instructor their suggestion, so parsing is layered: the JSON object if there is one, the first line if there is not, and the difficulty read
 * from whichever text is available. Anything unrecognised leaves {@link DifficultyLevel#MEDIUM}, which is the difficulty the dialog used to default to silently.
 */
final class HyperionExerciseMetadataParser {

    private static final JsonMapper MAPPER = JsonObjectMapper.get();

    /** Matches the difficulty wherever it is stated, in a JSON value ({@code "EASY"}) as well as in prose ({@code "Difficulty: easy."}). */
    private static final Pattern DIFFICULTY_WORD = Pattern.compile("\\b(easy|medium|hard)\\b", Pattern.CASE_INSENSITIVE);

    /**
     * An explicit statement of difficulty in an instructor's brief, in either order: "Difficulty: easy" and "an easy difficulty" both count, "easy to test" does not, because the
     * word has to be tied to the noun to be a statement about the exercise rather than about something in it.
     */
    private static final Pattern DIFFICULTY_IN_BRIEF = Pattern.compile("difficulty\\s*+(?:level)?\\s*+[:=-]?\\s*+(easy|medium|hard)|\\b(easy|medium|hard)\\s++difficulty",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern CODE_FENCE = Pattern.compile("(?:^```[a-zA-Z]*)|(?:```$)");

    private HyperionExerciseMetadataParser() {
    }

    /**
     * What the model said, before any of it is checked against what Artemis accepts.
     *
     * @param title      the raw title text, empty when the answer carried none
     * @param difficulty the difficulty the answer stated, null when it stated none this parser recognises
     */
    record ModelAnswer(String title, @Nullable DifficultyLevel difficulty) {
    }

    /**
     * Parses a model answer into a title and a difficulty.
     *
     * @param rawAnswer the model's answer, possibly null, fenced, prefixed with prose, or not JSON at all
     * @return what could be read out of it; the title is raw and still has to be sanitised by the caller
     */
    static ModelAnswer parse(@Nullable String rawAnswer) {
        if (rawAnswer == null || rawAnswer.isBlank()) {
            return new ModelAnswer("", null);
        }
        String answer = CODE_FENCE.matcher(rawAnswer.strip()).replaceAll("").strip();
        AnswerObject object = readJsonObject(answer);
        if (object != null) {
            String title = textOf(object.title());
            DifficultyLevel difficulty = parseDifficulty(textOf(object.difficulty()));
            if (!title.isBlank()) {
                return new ModelAnswer(title, difficulty);
            }
            // An object without a usable title is no better than prose, so the prose path still gets its turn at naming the exercise.
            return new ModelAnswer(firstLine(answer), difficulty);
        }
        return new ModelAnswer(firstLine(answer), parseDifficulty(answer));
    }

    /**
     * Reads a difficulty an instructor stated in their own words, used when the model reported none. A brief that says how hard the exercise is has already answered the question,
     * and honouring it means a suggestion is still right when there is no model at all.
     *
     * @param brief the instructor's brief
     * @return the difficulty the brief states, or null when it states none
     */
    @Nullable
    static DifficultyLevel difficultyStatedInBrief(String brief) {
        Matcher matcher = DIFFICULTY_IN_BRIEF.matcher(brief);
        if (!matcher.find()) {
            return null;
        }
        String word = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
        return parseDifficulty(word);
    }

    static Optional<StudentWalkthroughDTO> parseWalkthrough(String answer) {
        try {
            StudentWalkthroughDTO result = MAPPER.readValue(CODE_FENCE.matcher(answer.strip()).replaceAll("").strip(), StudentWalkthroughDTO.class);
            if (result == null || !validObservation(result.firstStep()) || !validObservation(result.ambiguity()) || !validObservation(result.shortcut())
                    || !validObservation(result.workload())) {
                return Optional.empty();
            }
            return Optional.of(result);
        }
        catch (JacksonException _) {
            return Optional.empty();
        }
    }

    private static boolean validObservation(@Nullable String value) {
        // The model call already limits the entire response. A long observation should not hide the other three.
        return value != null && !value.isBlank();
    }

    /** A valid empty list means the brief is clear. A malformed answer must never be shown as that verdict. */
    static Optional<List<ExerciseBriefQuestionDTO>> parseQuestions(String answer) {
        try {
            Interview interview = MAPPER.readValue(CODE_FENCE.matcher(answer.strip()).replaceAll("").strip(), Interview.class);
            if (interview == null || interview.questions() == null || interview.questions().size() > 3) {
                return Optional.empty();
            }
            List<ExerciseBriefQuestionDTO> questions = new ArrayList<>();
            for (ProposedQuestion proposal : interview.questions()) {
                if (proposal == null) {
                    return Optional.empty();
                }
                String question = plainText(proposal.question());
                String recommendation = plainText(proposal.recommendation());
                var examples = proposal.examples();
                if (examples != null && !examples.isEmpty()) {
                    if (examples.size() > 3 || examples.stream().anyMatch(HyperionExerciseMetadataParser::invalidExample)) {
                        return Optional.empty();
                    }
                    recommendation = examples.stream().map(example -> "@example " + example.strip()).collect(Collectors.joining("\n"));
                }
                if (question.isBlank() || question.length() > 180 || recommendation.isBlank() || recommendation.length() > 300) {
                    return Optional.empty();
                }
                questions.add(new ExerciseBriefQuestionDTO(question, recommendation));
            }
            return Optional.of(questions);
        }
        catch (JacksonException _) {
            return Optional.empty();
        }
    }

    // Only explicit array entries may become editable examples. Keep markers in prose out of the brief.
    private static String plainText(@Nullable String value) {
        String text = textOf(value);
        return text.contains("@example") ? text.replace("\\n", "\n").replace("@example", "").strip() : text;
    }

    private static boolean invalidExample(@Nullable String example) {
        return example == null || !example.contains("=>") || example.contains("@example") || example.contains("\\n") || example.contains("\n") || example.contains("\r");
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Interview(@Nullable List<ProposedQuestion> questions) {
    }

    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ProposedQuestion(@Nullable @JsonDeserialize(using = StringOnlyDeserializer.class) String question,
            @Nullable @JsonDeserialize(using = StringOnlyDeserializer.class) String recommendation,
            @Nullable @JsonDeserialize(contentUsing = StringOnlyDeserializer.class) List<String> examples) {
    }

    /** The first non-blank line, which is where a model that ignores "JSON only" puts the title before explaining itself. */
    private static String firstLine(String answer) {
        return answer.lines().map(String::strip).filter(line -> !line.isEmpty()).findFirst().orElse("");
    }

    /** Null unless the answer contains something that parses as a JSON object; a model may put a sentence in front of it, so the braces are located rather than assumed. */
    @Nullable
    private static AnswerObject readJsonObject(String answer) {
        int start = answer.indexOf('{');
        int end = answer.lastIndexOf('}');
        if (start < 0 || end <= start) {
            return null;
        }
        try {
            return MAPPER.readValue(answer.substring(start, end + 1), AnswerObject.class);
        }
        catch (Exception e) {
            return null;
        }
    }

    /** The text of a value the model gave as a JSON string, and the empty text for a missing value or one of any other type. */
    private static String textOf(@Nullable String value) {
        return value == null ? "" : value.strip();
    }

    /**
     * The two fields read out of the JSON object a model answered with; any other field is ignored.
     *
     * @param title      the title, absent when it is missing or not a JSON string
     * @param difficulty the difficulty word, absent when it is missing or not a JSON string
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record AnswerObject(@Nullable @JsonDeserialize(using = StringOnlyDeserializer.class) String title,
            @Nullable @JsonDeserialize(using = StringOnlyDeserializer.class) String difficulty) {
    }

    /** Reads a JSON string as it is and skips a value of any other type, which is then absent, because a model may answer with a number or an object where text was asked for. */
    static final class StringOnlyDeserializer extends ValueDeserializer<String> {

        @Override
        public String deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() == JsonToken.VALUE_STRING) {
                return parser.getString();
            }
            parser.skipChildren();
            return null;
        }
    }

    /** Null rather than {@link DifficultyLevel#MEDIUM} for an unrecognised value, so the caller can still try the brief before settling for the default. */
    @Nullable
    private static DifficultyLevel parseDifficulty(String text) {
        Matcher matcher = DIFFICULTY_WORD.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        return switch (matcher.group(1).toLowerCase(Locale.ROOT)) {
            case "easy" -> DifficultyLevel.EASY;
            case "hard" -> DifficultyLevel.HARD;
            default -> DifficultyLevel.MEDIUM;
        };
    }
}
