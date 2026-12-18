package de.tum.cit.aet.artemis.hyperion.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.jspecify.annotations.Nullable;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.converter.BeanOutputConverter;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.admin.service.LLMTokenUsageService;

/**
 * Builds {@link BeanOutputConverter}s that tolerate the JSON deviations language models commonly emit, and reads structured answers.
 * <p>
 * Models writing mathematical notation produce escapes such as {@code \(} and {@code \[} inside JSON strings, which a strict
 * parser rejects. The lenient mapper accepts such non-standard backslash escapes by dropping the backslash and keeping the escaped
 * character; the standard JSON escapes keep their meaning. It also tolerates single quotes, trailing commas, unescaped control
 * characters and unknown fields.
 */
final class HyperionStructuredOutputs {

    private static final JsonMapper LENIENT_MAPPER = JsonMapper.builder().enable(JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER,
            JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS, JsonReadFeature.ALLOW_SINGLE_QUOTES, JsonReadFeature.ALLOW_TRAILING_COMMA)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /** Standard JSON syntax only, as an answer constrained to a schema has it. */
    private static final JsonMapper STRICT_MAPPER = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /**
     * Lenient syntax, but every property must belong to the type. A bare array is read with it, so that an array of questions is not
     * mistaken for an array holding the whole output, or the other way round.
     */
    private static final JsonMapper EXACT_LENIENT_MAPPER = LENIENT_MAPPER.rebuild().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /**
     * A whole answer set in a Markdown code fence, optionally labelled as JSON. Each part of the pattern can match a character in one way only, so
     * that matching takes linear time; the whitespace it leaves around the answer is stripped.
     */
    private static final Pattern CODE_FENCE = Pattern.compile("^\\s*+```[A-Za-z]*+[^\\S\\n]*+\\n\\s*+(.*)```\\s*+$", Pattern.DOTALL);

    /** The JSON escapes of whitespace, {@code \n}, {@code \r} and {@code \t}, as they appear in an answer that is not parsed. */
    private static final Pattern ESCAPED_WHITESPACE = Pattern.compile("\\\\[nrt]");

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** A boolean outside a string literal, such as {@code true} or {@code True}. */
    private static final Pattern BOOLEAN = Pattern.compile("(?<![\\w.])(?:true|false)(?![\\w.])", Pattern.CASE_INSENSITIVE);

    /** A number outside a string literal, such as {@code 3}, {@code -0.5} or {@code 1E-3}. */
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w.])-?\\d+(?:\\.\\d+)?(?:e[+-]?\\d+)?(?![\\w.])", Pattern.CASE_INSENSITIVE);

    /**
     * The {@code format} the schema generator adds to numbers ({@code "type" : "integer", "format" : "int32"}). Grammar engines such as
     * xgrammar, behind vLLM, support only some formats, and these carry nothing the type does not, so they are removed from schemas sent to an
     * endpoint.
     */
    private static final Pattern NUMBER_FORMAT = Pattern.compile("\\s*,\\s*\"format\"\\s*:\\s*\"(?:int32|int64|float|double)\"");

    /** The finish reason of an answer that stopped at the output token limit. */
    private static final String FINISH_REASON_LENGTH = "length";

    private HyperionStructuredOutputs() {
    }

    /**
     * Creates a converter for the given output type.
     *
     * @param type the class the model output is deserialised into
     * @param <T>  the output type
     * @return a converter backed by the lenient mapper
     */
    private static <T> BeanOutputConverter<T> converterFor(Class<T> type) {
        return new BeanOutputConverter<>(type, LENIENT_MAPPER);
    }

    /**
     * The output a call asks for: its type, the format description its prompt carries, the JSON schema its answer is constrained to, and
     * how a bare JSON array is read as that output.
     *
     * @param type          the class the answer is deserialised into
     * @param format        the format instructions for the prompt
     * @param jsonSchema    the JSON schema derived from the type, as sent to the endpoint
     * @param fromBareArray reads a bare array as the output, empty when the array is not one
     * @param <T>           the output type
     */
    record OutputShape<T>(Class<T> type, String format, String jsonSchema, Function<String, Optional<T>> fromBareArray) {
    }

    /**
     * Describes an output whose answer must be a JSON object of the type; a bare array holding exactly one such object is read as it.
     *
     * @param type the output type
     * @param <T>  the output type
     * @return the shape
     */
    static <T> OutputShape<T> shapeOf(Class<T> type) {
        BeanOutputConverter<T> converter = converterFor(type);
        return new OutputShape<>(type, converter.getFormat(), endpointSchema(converter), text -> readSingleElement(text, type));
    }

    /**
     * Describes an output whose content is one list: a bare array of its items is read as the output with that list, besides a bare array
     * holding exactly one output object.
     *
     * @param type     the output type
     * @param itemType the type of the list's items
     * @param wrap     builds the output from a bare list of items
     * @param <T>      the output type
     * @param <I>      the item type
     * @return the shape
     */
    static <T, I> OutputShape<T> listShapeOf(Class<T> type, Class<I> itemType, Function<List<I>, T> wrap) {
        BeanOutputConverter<T> converter = converterFor(type);
        return new OutputShape<>(type, converter.getFormat(), endpointSchema(converter), text -> readSingleElement(text, type).or(() -> readList(text, itemType).map(wrap)));
    }

    /** The converter's JSON schema without the number formats grammar engines may reject; the schema in the prompt keeps them. */
    private static String endpointSchema(BeanOutputConverter<?> converter) {
        return NUMBER_FORMAT.matcher(converter.getJsonSchema()).replaceAll("");
    }

    /**
     * How a structured answer was read, or why it could not be.
     */
    enum Reading {

        /** The answer is valid JSON of the output type. */
        STRICT,
        /** The answer needed lenient syntax or a shape fix: a code fence, a bare array, non-standard escapes. */
        LENIENT,
        /** The answer could only be read after a repair call that kept its content. */
        REPAIRED,
        /** The answer holds no text. */
        EMPTY,
        /** The answer stopped at the output token limit and cannot be read; a repair could not restore what is missing. */
        CUT_OFF,
        /** The repair call failed or its answer could not be read either. */
        REPAIR_FAILED,
        /** The repair changed the content of the answer and was discarded. */
        REPAIR_REJECTED,
        /**
         * The build that asked may not go on after the call, as it lost its lease, was asked to stop or reached its deadline; the answer was
         * discarded.
         */
        STOPPED;

        boolean usable() {
            return this == STRICT || this == LENIENT || this == REPAIRED;
        }
    }

    /**
     * A structured answer as read.
     *
     * @param output  the output, {@code null} when the answer could not be read
     * @param reading how the answer was read, or why it could not be
     * @param <T>     the output type
     */
    record Answer<T>(@Nullable T output, Reading reading) {

        static <T> Answer<T> unusable(Reading reading) {
            return new Answer<>(null, reading);
        }
    }

    /**
     * Reads a model's answer as output of the given shape: as strict JSON first, then with lenient syntax and shape fixes that never touch
     * content (a Markdown code fence, a bare array). An answer neither reads is sent to {@code repair} once, unless it stopped at the token
     * limit; the repaired text is used only when its string values are the quoted values of the original answer in the same order, none
     * dropped, cut, moved or added (see {@link #keepsContent}), so a repair can fix quoting, escaping, commas and brackets but cannot change what
     * the model wrote.
     *
     * @param response the model's answer
     * @param shape    the output the call asked for
     * @param repair   asks a model to rewrite a broken answer as valid JSON of the shape; returns the rewritten text, or {@code null} when the
     *                     call failed
     * @param <T>      the output type
     * @return the output and how it was read
     */
    static <T> Answer<T> read(ChatResponse response, OutputShape<T> shape, UnaryOperator<@Nullable String> repair) {
        String text = LLMTokenUsageService.extractResponseText(response);
        if (text == null || text.isBlank()) {
            return Answer.unusable(Reading.EMPTY);
        }
        Optional<T> strict = readStrict(text, shape.type());
        if (strict.isPresent()) {
            return new Answer<>(strict.get(), Reading.STRICT);
        }
        Optional<T> lenient = readLenient(text, shape);
        if (lenient.isPresent()) {
            return new Answer<>(lenient.get(), Reading.LENIENT);
        }
        if (stoppedAtTokenLimit(response)) {
            return Answer.unusable(Reading.CUT_OFF);
        }
        String repaired = repair.apply(text);
        if (repaired == null || repaired.isBlank()) {
            return Answer.unusable(Reading.REPAIR_FAILED);
        }
        Optional<T> output = readStrict(repaired, shape.type()).or(() -> readLenient(repaired, shape));
        if (output.isEmpty()) {
            return Answer.unusable(Reading.REPAIR_FAILED);
        }
        return keepsContent(text, repaired) ? new Answer<>(output.get(), Reading.REPAIRED) : Answer.unusable(Reading.REPAIR_REJECTED);
    }

    /**
     * Tells whether a repair kept the content of a broken answer: the string values of the repaired JSON are the quoted values of the broken
     * answer, each as a whole, once whitespace and escapes are normalised in both, and its booleans and numbers are those written outside quotes
     * in the broken answer, both in the same order, so that a repair cannot move a value to another place, such as the end of one range to
     * another range, the text of an option to another option or a {@code true} from one option to another. A repair that drops, cuts, changes,
     * moves or adds a value keeps nothing, and neither does a repaired text that is no JSON at all. A quoted value of the broken answer is a
     * string literal no colon follows, which would make it a property name.
     *
     * @param broken   the answer that could not be read
     * @param repaired the repaired text
     * @return whether the repair only changed the syntax
     */
    static boolean keepsContent(String broken, String repaired) {
        Values values = valuesOf(stripCodeFence(repaired));
        if (values == null) {
            return false;
        }
        Literals literals = literals(stripCodeFence(broken));
        List<String> kept = values.strings().stream().map(HyperionStructuredOutputs::comparable).toList();
        return kept.equals(literals.values().stream().map(HyperionStructuredOutputs::comparable).toList()) && values.scalars().equals(scalarsOf(literals.outside()));
    }

    /**
     * The quoted values of a text that may be broken JSON, with their escapes as written, and the text outside them.
     *
     * @param values  the string literals that are values, see {@link #literals}
     * @param outside the text with every string literal left out
     */
    private record Literals(List<String> values, String outside) {
    }

    /**
     * The values of repaired JSON, in document order.
     *
     * @param strings the string values
     * @param scalars the booleans and numbers as written
     */
    private record Values(List<String> strings, List<String> scalars) {
    }

    /**
     * The booleans and numbers of a broken answer's text outside its string literals, in order, from the first opening bracket on, so that a sentence
     * before the JSON does not count; {@code True} counts as {@code true}.
     */
    private static List<String> scalarsOf(String outside) {
        int start = outside.length();
        for (char bracket : new char[] { '{', '[' }) {
            int index = outside.indexOf(bracket);
            if (index >= 0) {
                start = Math.min(start, index);
            }
        }
        String json = outside.substring(start);
        // a boolean and a number never overlap, so their matches in the order of the text are those of one pattern for both
        return Stream.of(BOOLEAN, NUMBER).flatMap(scalar -> scalar.matcher(json).results()).sorted(Comparator.comparingInt(MatchResult::start))
                .map(match -> match.group().toLowerCase(Locale.ROOT)).toList();
    }

    /**
     * The quoted values of a text that may be broken JSON, with their escapes as written: every string literal in double quotes, or in single
     * quotes where a value can start, after a colon, a comma, an opening bracket or another literal, that no colon follows. A literal the text ends in before
     * its closing quote counts up to the end.
     */
    private static Literals literals(String text) {
        List<String> values = new ArrayList<>();
        StringBuilder outside = new StringBuilder();
        char previous = '{';
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            // a value starts after a colon, a comma or an opening bracket, or right after another value whose comma is missing
            boolean opensLiteral = character == '"' || (character == '\'' && "{[,:\"'".indexOf(previous) >= 0);
            if (!opensLiteral) {
                if (!Character.isWhitespace(character)) {
                    previous = character;
                }
                outside.append(character);
                index++;
                continue;
            }
            outside.append(' ');
            int end = closingQuote(text, index);
            if (!colonFollows(text, end)) {
                values.add(text.substring(index + 1, Math.min(end, text.length())));
            }
            previous = character;
            index = end + 1;
        }
        return new Literals(values, outside.toString());
    }

    /** The index of the quote that closes the string literal opening at the given index, escaped characters skipped; at least the text's length when it is not closed. */
    private static int closingQuote(String text, int opening) {
        char quote = text.charAt(opening);
        int end = opening + 1;
        while (end < text.length() && text.charAt(end) != quote) {
            end += text.charAt(end) == '\\' ? 2 : 1;
        }
        return end;
    }

    /** Whether the first character after the given index that is no whitespace is a colon, which makes the literal ending there a property name. */
    private static boolean colonFollows(String text, int end) {
        int next = end + 1;
        while (next < text.length() && Character.isWhitespace(text.charAt(next))) {
            next++;
        }
        return next < text.length() && text.charAt(next) == ':';
    }

    private static <T> Optional<T> readStrict(String text, Class<T> type) {
        try {
            return Optional.ofNullable(STRICT_MAPPER.readValue(text, type));
        }
        catch (JacksonException _) {
            return Optional.empty();
        }
    }

    private static <T> Optional<T> readLenient(String text, OutputShape<T> shape) {
        String json = stripCodeFence(text);
        if (json.startsWith("[")) {
            return shape.fromBareArray().apply(json);
        }
        try {
            return Optional.ofNullable(LENIENT_MAPPER.readValue(json, shape.type()));
        }
        catch (JacksonException _) {
            return Optional.empty();
        }
    }

    private static <T> Optional<T> readSingleElement(String json, Class<T> type) {
        return readList(json, type).filter(list -> list.size() == 1).map(List::getFirst);
    }

    private static <I> Optional<List<I>> readList(String json, Class<I> itemType) {
        try {
            List<I> list = EXACT_LENIENT_MAPPER.readValue(json, EXACT_LENIENT_MAPPER.getTypeFactory().constructCollectionType(List.class, itemType));
            return Optional.ofNullable(list);
        }
        catch (JacksonException _) {
            return Optional.empty();
        }
    }

    private static String stripCodeFence(String text) {
        Matcher fenced = CODE_FENCE.matcher(text);
        return (fenced.matches() ? fenced.group(1) : text).strip();
    }

    /** The string values of a JSON text, property names excluded; {@code null} when the text is no JSON. */
    private static @Nullable Values valuesOf(String json) {
        List<String> strings = new ArrayList<>();
        List<String> scalars = new ArrayList<>();
        try (JsonParser parser = LENIENT_MAPPER.createParser(json)) {
            for (JsonToken token = parser.nextToken(); token != null; token = parser.nextToken()) {
                if (token == JsonToken.VALUE_STRING) {
                    strings.add(parser.getString());
                }
                else if (token.isBoolean() || token.isNumeric()) {
                    scalars.add(parser.getString().toLowerCase(Locale.ROOT));
                }
            }
        }
        catch (JacksonException _) {
            return null;
        }
        return new Values(strings, scalars);
    }

    /** A text with escaped whitespace read as whitespace, backslashes removed and whitespace collapsed, so escaping differences vanish. */
    private static String comparable(String text) {
        String unescaped = ESCAPED_WHITESPACE.matcher(text).replaceAll(" ").replace("\\", "");
        return WHITESPACE.matcher(unescaped).replaceAll(" ").strip();
    }

    private static boolean stoppedAtTokenLimit(ChatResponse response) {
        if (response.getResult() == null) {
            return false;
        }
        ChatGenerationMetadata metadata = response.getResult().getMetadata();
        return metadata.getFinishReason() != null && FINISH_REASON_LENGTH.equals(metadata.getFinishReason().toLowerCase(Locale.ROOT));
    }
}
