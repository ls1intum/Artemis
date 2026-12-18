package de.tum.cit.aet.artemis.exam.service.supervision.formdown;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parses Formdown step sources according to the Formdown Artemis profile ({@code formdown-artemis/1}).
 * <p>
 * The parser is pure: it reads no file, uses no Spring bean and never throws on malformed input. Diagnostics are
 * returned in document order with 1-based code-point column of the field or construct start. The closed lists below are part of the shared
 * conformance contract and are asserted against {@code formdown-artemis-conformance.json} by the conformance test.
 * <p>
 * Target pin: field extraction aligns with the official {@code @formdown/core} 0.30.1 parser under its default
 * options (preserveMarkdown, fieldPrefix {@code @}, inline delimiter {@code ___}, auto-generated form ids, no
 * front-matter reader, no extensions/hooks); the profile's diagnostics, limits and hard rejections stay profile
 * rules layered on that target, exactly as the TypeScript and Swift parsers implement them.
 */
public final class FormdownArtemisParser {

    /** The field types of the profile. */
    public static final List<String> PROFILE_TYPES = List.of("text", "email", "tel", "url", "search", "textarea", "number", "checkbox", "radio", "select", "date", "time",
            "datetime-local");

    /** The attributes of the profile. */
    public static final List<String> PROFILE_ATTRIBUTES = List.of("required", "label", "content", "min", "max", "step", "minlength", "maxlength", "options", "value", "checked",
            "rows", "placeholder", "description", "layout", "switch", "readonly");

    /** The type markers of the profile. */
    public static final Map<String, String> TYPE_MARKERS;

    /** The type markers that name a known but excluded type. */
    public static final Map<String, String> UNSUPPORTED_TYPE_MARKERS;

    /** The markers that name an unsupported feature. */
    public static final List<String> UNSUPPORTED_FEATURE_MARKERS = List.of("$");

    /** The known field types, including the excluded ones. */
    public static final List<String> KNOWN_TYPES = List.of("text", "email", "password", "search", "tel", "url", "number", "date", "time", "datetime-local", "month", "week",
            "color", "file", "range", "radio", "checkbox", "select", "textarea", "submit", "reset", "button", "hidden");

    /** The known attributes, including the excluded families. An entry ending in {@code *} is a prefix family. */
    public static final List<String> KNOWN_ATTRIBUTES = List.of("required", "label", "placeholder", "description", "content", "value", "min", "max", "minlength", "maxlength",
            "pattern", "options", "rows", "cols", "step", "accept", "multiple", "checked", "disabled", "readonly", "switch", "format", "error-message", "allow-other",
            "other-label", "compute", "datalist", "list", "visible-if", "hidden-if", "enabled-if", "disabled-if", "required-if", "form", "id", "name", "class", "style", "layout",
            "label-width", "columns", "gap", "width", "span", "aria-*", "data-*", "--*", "suggest:*");

    static {
        Map<String, String> typeMarkers = new LinkedHashMap<>();
        typeMarkers.put("#", "number");
        typeMarkers.put("d", "date");
        typeMarkers.put("t", "time");
        typeMarkers.put("dt", "datetime-local");
        typeMarkers.put("T", "textarea");
        typeMarkers.put("r", "radio");
        typeMarkers.put("c", "checkbox");
        typeMarkers.put("s", "select");
        typeMarkers.put("@", "email");
        typeMarkers.put("%", "tel");
        typeMarkers.put("&", "url");
        TYPE_MARKERS = Collections.unmodifiableMap(new LinkedHashMap<>(typeMarkers));

        Map<String, String> unsupportedTypeMarkers = new LinkedHashMap<>();
        unsupportedTypeMarkers.put("?", "password");
        unsupportedTypeMarkers.put("M", "month");
        unsupportedTypeMarkers.put("W", "week");
        unsupportedTypeMarkers.put("F", "file");
        unsupportedTypeMarkers.put("C", "color");
        unsupportedTypeMarkers.put("R", "range");
        UNSUPPORTED_TYPE_MARKERS = Collections.unmodifiableMap(new LinkedHashMap<>(unsupportedTypeMarkers));
    }

    private static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;

    private static final int MAX_FIELDS = 200;

    private static final int MAX_NAME_CODE_POINTS = 64;

    private static final int MAX_LABEL_CODE_POINTS = 500;

    private static final int MAX_DESCRIPTION_CODE_POINTS = 500;

    private static final int MAX_PLACEHOLDER_CODE_POINTS = 200;

    private static final int MAX_OPTIONS = 50;

    private static final int MAX_OPTION_SIDE_CODE_POINTS = 200;

    private static final int MIN_TEXT_LENGTH = 1;

    private static final int MAX_TEXT_LENGTH = 10_000;

    private static final int MIN_ROWS = 1;

    private static final int MAX_ROWS = 20;

    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    private FormdownArtemisParser() {
    }

    /**
     * Parses a Formdown step source.
     *
     * @param source the step source, {@code null} is treated as empty
     * @return the parsed fields and diagnostics
     */
    public static FormdownParseResult parse(String source) {
        List<FormdownField> fields = new ArrayList<>();
        List<FormdownDiagnostic> diagnostics = new ArrayList<>();
        if (source == null || source.isEmpty()) {
            return new FormdownParseResult(List.of(), List.of());
        }
        String withoutBom = source.charAt(0) == '\uFEFF' ? source.substring(1) : source;
        String[] rawLines = withoutBom.split("\n", -1);
        int frontMatterEnd = detectFrontMatter(rawLines);
        if (frontMatterEnd >= 0) {
            diagnostics.add(diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, 1, 1, null, "YAML front matter is not supported"));
        }

        boolean inFence = false;
        int fenceChar = 0;
        int fenceLength = 0;
        for (int index = 0; index < rawLines.length; index++) {
            if (frontMatterEnd >= 0 && index <= frontMatterEnd) {
                continue;
            }
            String rawLine = rawLines[index];
            if (rawLine.endsWith("\r")) {
                rawLine = rawLine.substring(0, rawLine.length() - 1);
            }
            int[] codePoints = rawLine.codePoints().toArray();
            if (inFence) {
                if (isClosingFence(codePoints, fenceChar, fenceLength)) {
                    inFence = false;
                }
                continue;
            }
            int openingFenceLength = openingFenceLength(codePoints);
            if (openingFenceLength > 0) {
                inFence = true;
                fenceChar = firstNonSpaceCodePoint(codePoints);
                fenceLength = openingFenceLength;
                continue;
            }
            FormdownDiagnostic unsupported = unsupportedConstruct(codePoints, index + 1);
            if (unsupported != null) {
                diagnostics.add(unsupported);
                continue;
            }
            FieldLineResult result = parseFieldLine(codePoints, index + 1);
            if (result.diagnostic != null) {
                diagnostics.add(result.diagnostic);
            }
            else if (result.field != null) {
                fields.add(result.field);
            }
        }

        applyDocumentLevelChecks(fields, diagnostics);
        return new FormdownParseResult(List.copyOf(fields), List.copyOf(diagnostics));
    }

    private static void applyDocumentLevelChecks(List<FormdownField> fields, List<FormdownDiagnostic> diagnostics) {
        Set<String> seenNames = new LinkedHashSet<>();
        int nonDuplicateFields = 0;
        for (FormdownField field : fields) {
            if (!seenNames.add(field.name())) {
                diagnostics.add(diagnostic(FormdownDiagnostic.Code.DUPLICATE_FIELD, field.line(), 1, field.name(), "Duplicate field name: " + field.name()));
                continue;
            }
            nonDuplicateFields++;
            if (nonDuplicateFields > MAX_FIELDS) {
                diagnostics.add(diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, field.line(), 1, field.name(), "A step source allows at most " + MAX_FIELDS + " fields"));
            }
        }
    }

    /**
     * Finds the closing line of YAML front matter that starts on line 1.
     *
     * @param rawLines the raw source lines
     * @return the index of the closing delimiter, or {@code -1} when there is no front matter
     */
    private static int detectFrontMatter(String[] rawLines) {
        if (rawLines.length == 0 || !rawLines[0].strip().equals("---")) {
            return -1;
        }
        for (int index = 1; index < rawLines.length; index++) {
            String line = rawLines[index].strip();
            if (line.equals("---") || line.equals("...")) {
                return index;
            }
        }
        return -1;
    }

    private static int firstNonSpaceCodePoint(int[] codePoints) {
        int index = 0;
        while (index < codePoints.length && index < 3 && codePoints[index] == ' ') {
            index++;
        }
        return index < codePoints.length ? codePoints[index] : 0;
    }

    private static int openingFenceLength(int[] codePoints) {
        int index = 0;
        while (index < codePoints.length && index < 3 && codePoints[index] == ' ') {
            index++;
        }
        if (index >= codePoints.length) {
            return 0;
        }
        int fence = codePoints[index];
        if (fence != '`' && fence != '~') {
            return 0;
        }
        int length = 0;
        while (index + length < codePoints.length && codePoints[index + length] == fence) {
            length++;
        }
        return length >= 3 ? length : 0;
    }

    private static boolean isClosingFence(int[] codePoints, int fenceChar, int fenceLength) {
        int index = 0;
        while (index < codePoints.length && index < 3 && codePoints[index] == ' ') {
            index++;
        }
        if (index >= codePoints.length || codePoints[index] != fenceChar) {
            return false;
        }
        int length = 0;
        while (index + length < codePoints.length && codePoints[index + length] == fenceChar) {
            length++;
        }
        if (length < fenceLength) {
            return false;
        }
        int after = index + length;
        while (after < codePoints.length && (codePoints[after] == ' ' || codePoints[after] == '\t')) {
            after++;
        }
        return after == codePoints.length;
    }

    private static FormdownDiagnostic unsupportedConstruct(int[] codePoints, int line) {
        // Constructs are checked after trimming leading spaces and tabs (any amount), like field lines.
        int index = 0;
        while (index < codePoints.length && (codePoints[index] == ' ' || codePoints[index] == '\t')) {
            index++;
        }
        if (index >= codePoints.length) {
            return null;
        }
        if (startsWith(codePoints, index, "##") && isGroupHeading(codePoints, index)) {
            return diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, index + 1, null, "Group headings are not supported");
        }
        if (startsWith(codePoints, index, "@form[") || startsWith(codePoints, index, "@datalist[")) {
            return diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, index + 1, null, "Form declarations are not supported");
        }
        if (startsWith(codePoints, index, "@[")) {
            return diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, index + 1, null, "Action declarations are not supported");
        }
        if (startsWith(codePoints, index, "@#") && contains(codePoints, index, ':')) {
            return diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, index + 1, null, "Datalist shorthand is not supported");
        }
        if (codePoints[index] == '@') {
            int arrow = indexOfRelationArrow(codePoints, index);
            if (arrow >= 0) {
                return diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, arrow + 1, null, "Relations are not supported");
            }
        }
        return null;
    }

    private static boolean isGroupHeading(int[] codePoints, int start) {
        int index = start + 2;
        while (index < codePoints.length && (codePoints[index] == ' ' || codePoints[index] == '\t')) {
            index++;
        }
        if (index >= codePoints.length || codePoints[index] != '[') {
            return false;
        }
        int close = index + 1;
        while (close < codePoints.length && codePoints[close] != ']') {
            close++;
        }
        if (close >= codePoints.length) {
            return false;
        }
        int after = close + 1;
        while (after < codePoints.length && (codePoints[after] == ' ' || codePoints[after] == '\t')) {
            after++;
        }
        return after == codePoints.length;
    }

    private record FieldLineResult(FormdownField field, FormdownDiagnostic diagnostic) {

        private static FieldLineResult field(FormdownField field) {
            return new FieldLineResult(field, null);
        }

        private static FieldLineResult diagnostic(FormdownDiagnostic diagnostic) {
            return new FieldLineResult(null, diagnostic);
        }

        private static FieldLineResult none() {
            return new FieldLineResult(null, null);
        }
    }

    private enum MarkerKind {
        NONE, TYPE, TEXTAREA_ROWS, UNSUPPORTED_TYPE, UNSUPPORTED_FEATURE
    }

    private record BracketItem(String name, boolean hasValue, int valueStartIndex, int valueEndIndex, boolean quoted, int quote, boolean malformed) {
    }

    private record OptionList(List<FormdownOption> options, FormdownDiagnostic error) {
    }

    private static final class AttributeState {

        private boolean required;

        private boolean switchFlag;

        private boolean readonlyFlag;

        private boolean checkedFlag;

        private Object min;

        private Object max;

        private Object step;

        private Integer minLength;

        private Integer maxLength;

        private Integer rows;

        private String placeholder;

        private String description;

        private String layout;

        private String labelAttribute;

        private String content;

        private List<FormdownOption> options;

        private String valueRaw;

        private Object valueCoerced;
    }

    private static FieldLineResult parseFieldLine(int[] codePoints, int line) {
        int length = codePoints.length;
        int index = 0;
        while (index < length && (codePoints[index] == ' ' || codePoints[index] == '\t')) {
            index++;
        }
        int atPosition = index;
        if (atPosition >= length || codePoints[atPosition] != '@') {
            return FieldLineResult.none();
        }
        int nameStart = atPosition + 1;
        int nameEnd = nameStart;
        while (nameEnd < length && isNameTokenCodePoint(codePoints[nameEnd])) {
            nameEnd++;
        }
        if (nameEnd == nameStart) {
            return FieldLineResult.none();
        }
        boolean hasColon = false;
        for (int position = nameEnd; position < length; position++) {
            if (codePoints[position] == ':') {
                hasColon = true;
                break;
            }
        }
        if (!hasColon) {
            return FieldLineResult.none();
        }
        boolean hasBracket = false;
        for (int position = nameStart; position < length; position++) {
            if (codePoints[position] == '[') {
                hasBracket = true;
                break;
            }
        }
        if (!hasBracket) {
            return FieldLineResult.none();
        }
        String fieldName = normalizeNfc(codePointSlice(codePoints, nameStart, nameEnd));
        return parseCandidate(codePoints, line, atPosition, nameStart, nameEnd, fieldName);
    }

    private static FieldLineResult parseCandidate(int[] codePoints, int line, int atPosition, int nameStart, int nameEnd, String fieldName) {
        int length = codePoints.length;
        int index = nameEnd;
        boolean starBefore = false;
        if (index < length && codePoints[index] == '*') {
            starBefore = true;
            index++;
        }
        String parenthesisedLabel = null;
        if (index < length && codePoints[index] == '(') {
            int depth = 0;
            int close = index;
            for (; close < length; close++) {
                if (codePoints[close] == '(') {
                    depth++;
                }
                else if (codePoints[close] == ')') {
                    depth--;
                    if (depth == 0) {
                        break;
                    }
                }
            }
            if (close >= length) {
                return invalidField(line, atPosition, fieldName);
            }
            parenthesisedLabel = codePointSlice(codePoints, index + 1, close);
            if (parenthesisedLabel.isEmpty()) {
                return invalidField(line, atPosition, fieldName);
            }
            index = close + 1;
        }
        boolean starAfter = false;
        if (index < length && codePoints[index] == '*') {
            if (starBefore) {
                return invalidField(line, atPosition, fieldName);
            }
            starAfter = true;
            index++;
        }
        String bracesContent = null;
        if (index < length && codePoints[index] == '{') {
            int depth = 1;
            int close = index + 1;
            while (close < length && depth > 0) {
                if (codePoints[close] == '{') {
                    depth++;
                }
                else if (codePoints[close] == '}') {
                    depth--;
                }
                close++;
            }
            if (depth != 0) {
                return invalidField(line, atPosition, fieldName);
            }
            bracesContent = codePointSlice(codePoints, index + 1, close - 1);
            if (starBefore && parenthesisedLabel != null) {
                // The required star before a parenthesised label does not combine with braces in the
                // pinned parser (`@plan*(Plan){…}: r[]` is not a field there), so it is not one here.
                // (`@plan*{…}` and `@plan(Plan)*{…}` are fields there, and here.)
                return invalidField(line, atPosition, fieldName);
            }
            index = close;
        }
        if (index >= length || codePoints[index] != ':') {
            return invalidField(line, atPosition, fieldName);
        }
        index++;
        while (index < length && (codePoints[index] == ' ' || codePoints[index] == '\t')) {
            index++;
        }
        int markerStart = index;
        int bracketStart = index;
        while (bracketStart < length && codePoints[bracketStart] != '[') {
            bracketStart++;
        }
        if (bracketStart >= length) {
            return FieldLineResult.none();
        }
        for (int position = markerStart; position < bracketStart; position++) {
            if (Character.isWhitespace(codePoints[position])) {
                return invalidField(line, atPosition, fieldName);
            }
        }
        String markerToken = codePointSlice(codePoints, markerStart, bracketStart);
        int bracketClose = findBracketClose(codePoints, bracketStart + 1);
        if (bracketClose < 0) {
            return invalidField(line, atPosition, fieldName);
        }
        // Anything after the closing bracket is ignored, as in the base parser's block pattern.

        MarkerKind markerKind = MarkerKind.NONE;
        String markerType = null;
        long markerRows = -1;
        if (!markerToken.isEmpty()) {
            String markerBase = markerToken;
            while (!markerBase.isEmpty()) {
                char last = markerBase.charAt(markerBase.length() - 1);
                if (last < '0' || last > '9') {
                    break;
                }
                markerBase = markerBase.substring(0, markerBase.length() - 1);
            }
            if (isTextareaRowsMarker(markerToken)) {
                markerKind = MarkerKind.TEXTAREA_ROWS;
                markerRows = parseMarkerRows(markerToken);
            }
            else if (TYPE_MARKERS.containsKey(markerBase)) {
                markerKind = MarkerKind.TYPE;
                markerType = TYPE_MARKERS.get(markerBase);
            }
            else if (UNSUPPORTED_TYPE_MARKERS.containsKey(markerBase)) {
                markerKind = MarkerKind.UNSUPPORTED_TYPE;
            }
            else if (UNSUPPORTED_FEATURE_MARKERS.contains(markerBase)) {
                markerKind = MarkerKind.UNSUPPORTED_FEATURE;
            }
            else {
                return invalidField(line, atPosition, fieldName);
            }
        }

        // The name is validated as written (before NFC normalization), so an NFD name is rejected, as the
        // pinned parser rejects it; the diagnostic and the model carry the normalized name.
        String rawName = codePointSlice(codePoints, nameStart, nameEnd);
        if (!isValidName(rawName)) {
            return new FieldLineResult(null, diagnostic(FormdownDiagnostic.Code.INVALID_FIELD_NAME, line, atPosition + 1, fieldName, "Invalid field name: " + fieldName));
        }
        if (fieldName.codePointCount(0, fieldName.length()) > MAX_NAME_CODE_POINTS) {
            return new FieldLineResult(null,
                    diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, atPosition + 1, fieldName, "Field names allow at most " + MAX_NAME_CODE_POINTS + " code points"));
        }
        if (markerKind == MarkerKind.UNSUPPORTED_TYPE) {
            return new FieldLineResult(null,
                    diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FIELD_TYPE, line, atPosition + 1, fieldName, "Unsupported field type marker: " + markerToken));
        }
        if (markerKind == MarkerKind.UNSUPPORTED_FEATURE) {
            return new FieldLineResult(null,
                    diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, atPosition + 1, fieldName, "Unsupported feature marker: " + markerToken));
        }

        List<BracketItem> items = tokenizeBracket(codePoints, bracketStart + 1, bracketClose);
        int typeItemIndex = -1;
        for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
            BracketItem item = items.get(itemIndex);
            if (!item.hasValue() && KNOWN_TYPES.contains(item.name())) {
                typeItemIndex = itemIndex;
                break;
            }
        }
        String type;
        if (markerKind == MarkerKind.TYPE || markerKind == MarkerKind.TEXTAREA_ROWS) {
            type = markerKind == MarkerKind.TYPE ? markerType : "textarea";
        }
        else if (typeItemIndex >= 0) {
            BracketItem typeItem = items.get(typeItemIndex);
            if (!PROFILE_TYPES.contains(typeItem.name())) {
                return new FieldLineResult(null,
                        diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FIELD_TYPE, line, atPosition + 1, fieldName, "Unsupported field type: " + typeItem.name()));
            }
            type = typeItem.name();
        }
        else {
            type = "text";
        }

        if (markerKind == MarkerKind.TEXTAREA_ROWS && (markerRows < MIN_ROWS || markerRows > MAX_ROWS)) {
            return invalidAttribute(line, atPosition, fieldName);
        }

        boolean hasOptionsAttribute = items.stream().anyMatch(item -> item.hasValue() && item.name().equals("options"));
        // Empty braces (`{}`) leave no trace in the pinned parser, so they do not make a group there.
        boolean hasBraces = bracesContent != null && !bracesContent.isEmpty();
        boolean group = type.equals("checkbox") && (hasOptionsAttribute || hasBraces);
        if (hasBraces && !isChoiceType(type)) {
            return new FieldLineResult(null,
                    diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, atPosition + 1, fieldName, "Option braces are only supported on choice fields"));
        }

        AttributeState state = new AttributeState();
        state.required = starBefore || starAfter;
        if (markerKind == MarkerKind.TEXTAREA_ROWS) {
            state.rows = (int) markerRows;
        }
        for (int itemIndex = 0; itemIndex < items.size(); itemIndex++) {
            BracketItem item = items.get(itemIndex);
            if (item.malformed()) {
                return invalidAttribute(line, atPosition, fieldName);
            }
            String name = item.name();
            if (!item.hasValue()) {
                if (itemIndex == typeItemIndex || KNOWN_TYPES.contains(name)) {
                    continue;
                }
                if (!PROFILE_ATTRIBUTES.contains(name)) {
                    if (matchesKnownAttribute(name)) {
                        return new FieldLineResult(null,
                                diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, atPosition + 1, fieldName, "Unsupported attribute: " + name));
                    }
                    return invalidAttribute(line, atPosition, fieldName);
                }
                switch (name) {
                    case "required" -> state.required = true;
                    case "switch" -> {
                        if (!type.equals("checkbox") || group) {
                            return invalidAttribute(line, atPosition, fieldName);
                        }
                        state.switchFlag = true;
                    }
                    case "readonly" -> state.readonlyFlag = true;
                    case "checked" -> {
                        if (!type.equals("checkbox") || group) {
                            return invalidAttribute(line, atPosition, fieldName);
                        }
                        state.checkedFlag = true;
                    }
                    case "value" -> {
                        // A bare `value` reads as the empty default in the pinned parser.
                        state.valueRaw = "";
                        state.valueCoerced = "";
                    }
                    default -> {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                }
                continue;
            }

            if (name.isEmpty()) {
                return invalidAttribute(line, atPosition, fieldName);
            }
            if (!PROFILE_ATTRIBUTES.contains(name)) {
                if (matchesKnownAttribute(name)) {
                    return new FieldLineResult(null, diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, atPosition + 1, fieldName, "Unsupported attribute: " + name));
                }
                return invalidAttribute(line, atPosition, fieldName);
            }
            String rawSlice = codePointSlice(codePoints, item.valueStartIndex(), item.valueEndIndex());
            // Quoted values are decoded the pinned way except in the options layer, which decodes first and
            // then parses the decoded text (see the options case). Unquoted values are read as written, as
            // the pinned parser reads them (no quotedness requirement on any attribute).
            String rawValue = item.quoted() && !name.equals("options") ? decodeQuotedValue(codePoints, item.valueStartIndex(), item.valueEndIndex(), item.quote()) : rawSlice;
            if (isBareFlag(name)) {
                Object coerced = coerceTokenValue(rawValue, item.quoted());
                if (name.equals("required")) {
                    state.required = true;
                }
                else if (name.equals("switch")) {
                    if (Boolean.TRUE.equals(coerced)) {
                        if (!type.equals("checkbox") || group) {
                            return invalidAttribute(line, atPosition, fieldName);
                        }
                        state.switchFlag = true;
                    }
                }
                else if (name.equals("checked")) {
                    if (Boolean.TRUE.equals(coerced)) {
                        if (!type.equals("checkbox") || group) {
                            return invalidAttribute(line, atPosition, fieldName);
                        }
                        state.checkedFlag = true;
                    }
                }
                else if (name.equals("readonly") && Boolean.TRUE.equals(coerced)) {
                    state.readonlyFlag = true;
                }
                continue;
            }
            if (name.equals("options") && !isChoiceType(type)) {
                continue;
            }
            if (!isApplicable(name, type, group)) {
                return invalidAttribute(line, atPosition, fieldName);
            }
            switch (name) {
                case "label" -> {
                    String normalizedLabel = normalizeNfc(rawValue);
                    if (normalizedLabel.isEmpty()) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    // The length limit is a late check (step 10 of the diagnostic order), so it is
                    // deferred until after the attribute loop, like the parenthesised label check.
                    state.labelAttribute = normalizedLabel;
                }
                case "content" -> {
                    String normalizedContent = normalizeNfc(rawValue);
                    if (normalizedContent.isEmpty()) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.content = normalizedContent;
                }
                case "min" -> {
                    Object parsed = parseBound(type, rawValue);
                    if (parsed == null) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.min = parsed;
                }
                case "max" -> {
                    Object parsed = parseBound(type, rawValue);
                    if (parsed == null) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.max = parsed;
                }
                case "step" -> {
                    Object parsed = parsePositiveStep(rawValue);
                    if (parsed == null) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.step = parsed;
                }
                case "minlength" -> {
                    Integer parsed = parseLength(rawValue);
                    if (parsed == null) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.minLength = parsed;
                }
                case "maxlength" -> {
                    Integer parsed = parseLength(rawValue);
                    if (parsed == null) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.maxLength = parsed;
                }
                case "rows" -> {
                    if (markerKind == MarkerKind.TEXTAREA_ROWS) {
                        // The T<n> marker rows win over a rows attribute, as in the base conversion.
                    }
                    else {
                        Integer parsed = parseInteger(rawValue);
                        if (parsed == null || parsed < MIN_ROWS || parsed > MAX_ROWS) {
                            return invalidAttribute(line, atPosition, fieldName);
                        }
                        state.rows = parsed;
                    }
                }
                case "placeholder" -> {
                    String normalizedPlaceholder = normalizeNfc(rawValue);
                    if (normalizedPlaceholder.codePointCount(0, normalizedPlaceholder.length()) > MAX_PLACEHOLDER_CODE_POINTS) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.placeholder = normalizedPlaceholder;
                }
                case "description" -> {
                    String normalizedDescription = normalizeNfc(rawValue);
                    if (normalizedDescription.codePointCount(0, normalizedDescription.length()) > MAX_DESCRIPTION_CODE_POINTS) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.description = normalizedDescription;
                }
                case "layout" -> {
                    String layout = rawValue.strip();
                    if (!layout.equals("inline") && !layout.equals("vertical")) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    state.layout = layout;
                }
                case "options" -> {
                    if (!hasBraces) {
                        // The pinned parser decodes the quoted value first and then parses the decoded
                        // text as the option list; braces, when present, win over this attribute entirely.
                        String optionText = item.quoted() ? decodeQuotedValue(codePoints, item.valueStartIndex(), item.valueEndIndex(), item.quote()) : rawSlice;
                        OptionList parsed = parseOptionList(optionText, line, atPosition + 1, fieldName);
                        if (parsed.error() != null) {
                            return FieldLineResult.diagnostic(parsed.error());
                        }
                        if (parsed.options().isEmpty()) {
                            FormdownDiagnostic.Code code = type.equals("checkbox") ? FormdownDiagnostic.Code.INVALID_OPTION : FormdownDiagnostic.Code.MISSING_OPTIONS;
                            return new FieldLineResult(null, diagnostic(code, line, atPosition + 1, fieldName, "Choice fields need at least one option"));
                        }
                        state.options = parsed.options();
                    }
                }
                case "value" -> {
                    state.valueRaw = rawValue;
                    state.valueCoerced = isGroupValue(name, type, group) ? rawValue : coerceTokenValue(rawValue, item.quoted());
                }
                default -> {
                    return invalidAttribute(line, atPosition, fieldName);
                }
            }
        }

        if (state.minLength != null && state.maxLength != null && state.minLength > state.maxLength) {
            return invalidAttribute(line, atPosition, fieldName);
        }
        if (state.min instanceof Number minNumber && state.max instanceof Number maxNumber && minNumber.longValue() > maxNumber.longValue()) {
            return invalidAttribute(line, atPosition, fieldName);
        }
        if (state.min instanceof String minString && state.max instanceof String maxString && minString.compareTo(maxString) > 0) {
            return invalidAttribute(line, atPosition, fieldName);
        }

        if (hasBraces) {
            OptionList parsed = parseOptionList(bracesContent, line, atPosition + 1, fieldName);
            if (parsed.error() != null) {
                return FieldLineResult.diagnostic(parsed.error());
            }
            if (parsed.options().isEmpty()) {
                FormdownDiagnostic.Code code = type.equals("checkbox") ? FormdownDiagnostic.Code.INVALID_OPTION : FormdownDiagnostic.Code.MISSING_OPTIONS;
                return new FieldLineResult(null, diagnostic(code, line, atPosition + 1, fieldName, "Choice fields need at least one option"));
            }
            state.options = parsed.options();
        }

        if ((type.equals("radio") || type.equals("select")) && state.options == null) {
            return new FieldLineResult(null, diagnostic(FormdownDiagnostic.Code.MISSING_OPTIONS, line, atPosition + 1, fieldName, "Choice fields need at least one option"));
        }
        List<FormdownOption> options = state.options == null ? List.of() : state.options;

        Object defaultValue = null;
        String coercedText = state.valueCoerced instanceof Number || state.valueCoerced instanceof Boolean ? String.valueOf(state.valueCoerced) : state.valueRaw;
        if (type.equals("checkbox") && !group) {
            if (state.valueRaw != null) {
                Object valueObject = state.valueCoerced instanceof Number || state.valueCoerced instanceof Boolean ? state.valueCoerced
                        : coercedText == null ? null : coercedText.strip();
                if (Boolean.TRUE.equals(valueObject) || "true".equals(valueObject)) {
                    defaultValue = Boolean.TRUE;
                }
                else if (Boolean.FALSE.equals(valueObject) || "false".equals(valueObject)) {
                    if (state.checkedFlag) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                    defaultValue = Boolean.FALSE;
                }
                else {
                    return invalidAttribute(line, atPosition, fieldName);
                }
            }
            else if (state.checkedFlag) {
                defaultValue = Boolean.TRUE;
            }
            if (state.required && Boolean.TRUE.equals(defaultValue)) {
                return invalidAttribute(line, atPosition, fieldName);
            }
        }
        else if (type.equals("checkbox")) {
            if (state.checkedFlag) {
                return invalidAttribute(line, atPosition, fieldName);
            }
            if (state.valueRaw != null) {
                List<String> values = parseValueList(state.valueRaw);
                if (values == null || values.isEmpty()) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                Set<String> seenValues = new LinkedHashSet<>();
                for (String value : values) {
                    boolean knownOption = options.stream().anyMatch(option -> option.value().equals(value));
                    if (!knownOption || !seenValues.add(value)) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                }
                defaultValue = List.copyOf(values);
            }
        }
        else if (type.equals("radio") || type.equals("select")) {
            if (state.valueRaw != null) {
                String value = normalizeNfc(coercedText == null ? "" : coercedText.strip());
                boolean knownOption = !value.isEmpty() && options.stream().anyMatch(option -> option.value().equals(value));
                if (!knownOption) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                defaultValue = value;
            }
        }
        else if (isTextLike(type)) {
            if (state.valueRaw != null && coercedText != null && !coercedText.strip().isEmpty()) {
                String value = normalizeNfc(coercedText);
                // The format checks run on the trimmed value; the default is stored as written.
                String trimmedValue = value.strip();
                if (type.equals("email") && !isEmail(trimmedValue) || type.equals("tel") && !isTel(trimmedValue) || type.equals("url") && !isUrl(trimmedValue)) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                int codePointsCount = value.codePointCount(0, value.length());
                if (codePointsCount > MAX_TEXT_LENGTH || state.minLength != null && codePointsCount < state.minLength
                        || state.maxLength != null && codePointsCount > state.maxLength) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                defaultValue = value;
            }
        }
        else if (type.equals("number")) {
            if (state.valueRaw != null) {
                Long parsed = parseIntegerLiteral(state.valueRaw);
                if (parsed == null) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                long value = parsed;
                if (state.min instanceof Number min && value < min.longValue() || state.max instanceof Number max && value > max.longValue()) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                if (state.step != null) {
                    long base = state.min instanceof Number min ? min.longValue() : 0;
                    if (Math.floorMod(value - base, ((Number) state.step).longValue()) != 0) {
                        return invalidAttribute(line, atPosition, fieldName);
                    }
                }
                defaultValue = boxInteger(value);
            }
        }
        else if (isTemporalType(type)) {
            if (state.valueRaw != null && coercedText != null && !coercedText.strip().isEmpty()) {
                String value = coercedText.strip();
                if (!isValidTemporal(type, value)) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                if (state.min instanceof String min && value.compareTo(min) < 0 || state.max instanceof String max && value.compareTo(max) > 0) {
                    return invalidAttribute(line, atPosition, fieldName);
                }
                defaultValue = value;
            }
        }

        if (state.readonlyFlag) {
            boolean hasDefault = defaultValue != null && !(defaultValue instanceof String string && string.isEmpty()) && !(defaultValue instanceof List<?> list && list.isEmpty());
            if (!hasDefault) {
                return invalidAttribute(line, atPosition, fieldName);
            }
        }

        // `label=`/`content=` values above the label limit are rejected here, at the label-limit step of
        // the diagnostic order, after attribute, options and default checks have had their say.
        if (state.labelAttribute != null && state.labelAttribute.codePointCount(0, state.labelAttribute.length()) > MAX_LABEL_CODE_POINTS
                || state.content != null && state.content.codePointCount(0, state.content.length()) > MAX_LABEL_CODE_POINTS) {
            return new FieldLineResult(null,
                    diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, atPosition + 1, fieldName, "Labels allow at most " + MAX_LABEL_CODE_POINTS + " code points"));
        }
        // A parenthesised label above the limit is rejected even when another label source wins, unless a
        // `label=` attribute is present.
        if (state.labelAttribute == null && parenthesisedLabel != null) {
            String label = normalizeNfc(parenthesisedLabel);
            if (label.codePointCount(0, label.length()) > MAX_LABEL_CODE_POINTS) {
                return new FieldLineResult(null,
                        diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, atPosition + 1, fieldName, "Labels allow at most " + MAX_LABEL_CODE_POINTS + " code points"));
            }
        }

        String resolvedLabel;
        if (type.equals("checkbox") && !group && state.content != null) {
            resolvedLabel = state.content;
        }
        else if (state.labelAttribute != null) {
            resolvedLabel = state.labelAttribute;
        }
        else {
            if (parenthesisedLabel != null) {
                resolvedLabel = normalizeNfc(parenthesisedLabel);
            }
            else {
                String generated = generatedLabel(fieldName);
                if (generated.isEmpty()) {
                    return new FieldLineResult(null, diagnostic(FormdownDiagnostic.Code.MISSING_LABEL, line, atPosition + 1, fieldName, "A field needs a label"));
                }
                if (generated.codePointCount(0, generated.length()) > MAX_LABEL_CODE_POINTS) {
                    return new FieldLineResult(null,
                            diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, atPosition + 1, fieldName, "Labels allow at most " + MAX_LABEL_CODE_POINTS + " code points"));
                }
                resolvedLabel = generated;
            }
        }

        FormdownField field = new FormdownField(fieldName, type, resolvedLabel, state.required, options, state.min, state.max, state.step, state.minLength, state.maxLength,
                state.rows, state.placeholder, state.description, state.layout, state.switchFlag, state.readonlyFlag, defaultValue, line);
        return FieldLineResult.field(field);
    }

    private static boolean isValidName(String name) {
        if (name.isEmpty()) {
            return false;
        }
        int first = name.codePointAt(0);
        if (!Character.isLetter(first) && first != '_') {
            return false;
        }
        for (int offset = Character.charCount(first); offset < name.length();) {
            int codePoint = name.codePointAt(offset);
            // The name rule is the pinned parser's: \p{L} or underscore first, then \p{L}, \p{N} (all three
            // number categories) or underscore. The categories are spelled out so the mapping to \p{N} is
            // visible here rather than left implicit.
            int type = Character.getType(codePoint);
            boolean number = type == Character.DECIMAL_DIGIT_NUMBER || type == Character.LETTER_NUMBER || type == Character.OTHER_NUMBER;
            if (!Character.isLetter(codePoint) && !number && codePoint != '_') {
                return false;
            }
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    private static boolean isNameTokenCodePoint(int codePoint) {
        return !Character.isWhitespace(codePoint) && codePoint != '*' && codePoint != '(' && codePoint != '{' && codePoint != ':' && codePoint != '[' && codePoint != ')'
                && codePoint != '}' && codePoint != ']' && codePoint != '@';
    }

    private static String generatedLabel(String name) {
        List<String> parts = new ArrayList<>();
        if (name.indexOf('_') >= 0) {
            int start = 0;
            for (int index = 0; index <= name.length(); index++) {
                if (index == name.length() || name.charAt(index) == '_') {
                    parts.add(name.substring(start, index));
                    start = index + 1;
                }
            }
        }
        else {
            int partStart = 0;
            int previous = -1;
            for (int offset = 0; offset < name.length();) {
                int codePoint = name.codePointAt(offset);
                if (previous >= 'a' && previous <= 'z' && codePoint >= 'A' && codePoint <= 'Z') {
                    parts.add(name.substring(partStart, offset));
                    partStart = offset;
                }
                previous = codePoint;
                offset += Character.charCount(codePoint);
            }
            parts.add(name.substring(partStart));
        }
        StringBuilder builder = new StringBuilder();
        for (int index = 0; index < parts.size(); index++) {
            if (index > 0) {
                builder.append(' ');
            }
            builder.append(capitalizePart(parts.get(index)));
        }
        return normalizeNfc(builder.toString());
    }

    private static String capitalizePart(String part) {
        StringBuilder builder = new StringBuilder();
        boolean first = true;
        for (int offset = 0; offset < part.length();) {
            int codePoint = part.codePointAt(offset);
            String character = new String(Character.toChars(codePoint));
            builder.append(first ? character.toUpperCase(Locale.ROOT) : character.toLowerCase(Locale.ROOT));
            first = false;
            offset += Character.charCount(codePoint);
        }
        return builder.toString();
    }

    private static int findBracketClose(int[] codePoints, int start) {
        int quote = 0;
        for (int index = start; index < codePoints.length; index++) {
            int codePoint = codePoints[index];
            if (codePoint == '\\') {
                index++;
                continue;
            }
            if (quote != 0) {
                if (codePoint == quote) {
                    quote = 0;
                }
            }
            else if (codePoint == '"' || codePoint == '\'') {
                quote = codePoint;
            }
            else if (codePoint == ']') {
                return index;
            }
        }
        return -1;
    }

    private static String decodeQuotedValue(int[] codePoints, int start, int end, int quote) {
        StringBuilder result = new StringBuilder();
        for (int index = start; index < end; index++) {
            int codePoint = codePoints[index];
            if (codePoint == '\\' && index + 1 < end && (codePoints[index + 1] == quote || codePoints[index + 1] == '\\')) {
                result.appendCodePoint(codePoints[++index]);
            }
            else {
                result.appendCodePoint(codePoint);
            }
        }
        return result.toString();
    }

    private static Object coerceTokenValue(String rawValue, boolean quoted) {
        if (quoted) {
            return rawValue;
        }
        if (rawValue.matches("-?\\d+")) {
            try {
                return Long.parseLong(rawValue);
            }
            catch (NumberFormatException exception) {
                return Double.parseDouble(rawValue);
            }
        }
        if (rawValue.matches("-?\\d*\\.\\d+")) {
            return Double.parseDouble(rawValue);
        }
        if (rawValue.equals("true")) {
            return Boolean.TRUE;
        }
        if (rawValue.equals("false")) {
            return Boolean.FALSE;
        }
        return rawValue;
    }

    private static List<BracketItem> tokenizeBracket(int[] codePoints, int start, int end) {
        List<BracketItem> items = new ArrayList<>();
        int index = start;
        while (index < end) {
            while (index < end && isBracketWhitespace(codePoints[index])) {
                index++;
            }
            if (index >= end) {
                break;
            }
            int itemStart = index;
            int nameEnd = index;
            while (nameEnd < end && !isBracketWhitespace(codePoints[nameEnd]) && codePoints[nameEnd] != '=') {
                nameEnd++;
            }
            String name = codePointSlice(codePoints, itemStart, nameEnd);
            if (nameEnd < end && codePoints[nameEnd] == '=') {
                int valueStart = nameEnd + 1;
                if (valueStart < end && (codePoints[valueStart] == '"' || codePoints[valueStart] == '\'')) {
                    int quote = codePoints[valueStart];
                    int close = valueStart + 1;
                    while (close < end) {
                        if (codePoints[close] == '\\' && close + 1 < end && (codePoints[close + 1] == quote || codePoints[close + 1] == '\\')) {
                            close += 2;
                            continue;
                        }
                        if (codePoints[close] == quote) {
                            break;
                        }
                        close++;
                    }
                    if (close >= end) {
                        items.add(new BracketItem(name, true, valueStart + 1, valueStart + 1, true, quote, true));
                        index = end;
                    }
                    else {
                        int after = close + 1;
                        boolean malformed = after < end && !isBracketWhitespace(codePoints[after]);
                        items.add(new BracketItem(name, true, valueStart + 1, close, true, quote, malformed));
                        index = after;
                        while (index < end && !isBracketWhitespace(codePoints[index])) {
                            index++;
                        }
                    }
                }
                else {
                    int valueEnd = valueStart;
                    while (valueEnd < end && !isBracketWhitespace(codePoints[valueEnd])) {
                        valueEnd++;
                    }
                    items.add(new BracketItem(name, true, valueStart, valueEnd, false, 0, false));
                    index = valueEnd;
                }
            }
            else {
                items.add(new BracketItem(name, false, 0, 0, false, 0, false));
                index = nameEnd;
            }
        }
        return items;
    }

    private static boolean isBracketWhitespace(int codePoint) {
        return codePoint == ' ' || codePoint == '\t';
    }

    /**
     * Parses one option list the way the pinned parser does: {@code \,} / {@code \=} / {@code \\} decode,
     * any other backslash sequence is kept, empty items are skipped, an item with an empty side of
     * {@code =} is stored whole, and a {@code *} (or {@code *(label)}) entry is the "other" choice, which
     * the profile reports as an unsupported feature. The caller passes the already-decoded text for a
     * quoted {@code options} attribute, and the raw contents for a {@code {…}} block.
     */
    private static OptionList parseOptionList(String optionText, int line, int column, String fieldName) {
        int[] codePoints = optionText.codePoints().toArray();
        int end = codePoints.length;
        boolean onlyWhitespace = true;
        for (int position = 0; position < end; position++) {
            if (!isBracketWhitespace(codePoints[position])) {
                onlyWhitespace = false;
                break;
            }
        }
        if (onlyWhitespace) {
            return new OptionList(List.of(), null);
        }
        List<FormdownOption> parsed = new ArrayList<>();
        FormdownDiagnostic firstInvalid = null;
        FormdownDiagnostic firstLimit = null;
        boolean allowOther = false;
        int index = 0;
        while (index < end) {
            StringBuilder text = new StringBuilder();
            int equalsOutput = -1;
            while (index < end) {
                int codePoint = codePoints[index];
                if (codePoint == '\\') {
                    if (index + 1 >= end) {
                        text.append('\\');
                        index++;
                        break;
                    }
                    int escaped = codePoints[index + 1];
                    if (escaped == ',' || escaped == '=' || escaped == '\\') {
                        text.appendCodePoint(escaped);
                    }
                    else {
                        text.append('\\');
                        text.appendCodePoint(escaped);
                    }
                    index += 2;
                    continue;
                }
                if (codePoint == ',') {
                    index++;
                    break;
                }
                if (codePoint == '=' && equalsOutput < 0) {
                    equalsOutput = text.length();
                }
                text.appendCodePoint(codePoint);
                index++;
            }

            String itemText = text.toString();
            if (itemText.strip().isEmpty()) {
                continue;
            }
            String trimmedItem = itemText.strip();
            if (trimmedItem.equals("*") || trimmedItem.startsWith("*(") && trimmedItem.endsWith(")")) {
                allowOther = true;
                continue;
            }
            String value;
            String label;
            if (equalsOutput >= 0) {
                value = itemText.substring(0, equalsOutput);
                label = itemText.substring(equalsOutput + 1);
            }
            else {
                value = itemText;
                label = itemText;
            }
            String normalizedValue = normalizeNfc(value.strip());
            String normalizedLabel = normalizeNfc(label.strip());
            if (equalsOutput >= 0 && (normalizedValue.isEmpty() || normalizedLabel.isEmpty())) {
                normalizedValue = normalizeNfc(itemText.strip());
                normalizedLabel = normalizedValue;
            }
            if (normalizedValue.isEmpty() || normalizedLabel.isEmpty()) {
                if (firstInvalid == null) {
                    firstInvalid = diagnostic(FormdownDiagnostic.Code.INVALID_OPTION, line, column, fieldName, "Invalid option item");
                }
                continue;
            }
            if (normalizedValue.codePointCount(0, normalizedValue.length()) > MAX_OPTION_SIDE_CODE_POINTS) {
                if (firstLimit == null) {
                    firstLimit = diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, column, fieldName,
                            "Option values allow at most " + MAX_OPTION_SIDE_CODE_POINTS + " code points");
                }
            }
            if (normalizedLabel.codePointCount(0, normalizedLabel.length()) > MAX_OPTION_SIDE_CODE_POINTS && firstLimit == null) {
                firstLimit = diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, column, fieldName,
                        "Option labels allow at most " + MAX_OPTION_SIDE_CODE_POINTS + " code points");
            }
            parsed.add(new FormdownOption(normalizedValue, normalizedLabel));
            if (parsed.size() > MAX_OPTIONS && firstLimit == null) {
                firstLimit = diagnostic(FormdownDiagnostic.Code.LIMIT_EXCEEDED, line, column, fieldName, "A choice field allows at most " + MAX_OPTIONS + " options");
            }
        }
        if (allowOther) {
            return new OptionList(List.of(), diagnostic(FormdownDiagnostic.Code.UNSUPPORTED_FEATURE, line, column, fieldName, "Unsupported feature: allow-other"));
        }
        if (firstInvalid != null) {
            return new OptionList(List.of(), firstInvalid);
        }
        if (firstLimit != null) {
            return new OptionList(List.of(), firstLimit);
        }
        return new OptionList(List.copyOf(parsed), null);
    }

    private static Object parseBound(String type, String rawValue) {
        if (type.equals("number")) {
            Long parsed = parseIntegerLiteral(rawValue);
            return parsed == null ? null : boxInteger(parsed);
        }
        if (isTemporalType(type)) {
            return isValidTemporal(type, rawValue) ? rawValue : null;
        }
        return null;
    }

    private static Object parsePositiveStep(String rawValue) {
        Long value = parseIntegerLiteral(rawValue);
        if (value == null || value < 1) {
            return null;
        }
        return boxInteger(value);
    }

    // Number bounds, steps and defaults may use the full safe-integer range; values that fit an int
    // stay Integer so the JSON form is unchanged, larger ones become Long.
    private static Object boxInteger(long value) {
        if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
            return Integer.valueOf((int) value);
        }
        return Long.valueOf(value);
    }

    private static Integer parseLength(String rawValue) {
        Integer value = parseInteger(rawValue);
        if (value == null || value < MIN_TEXT_LENGTH || value > MAX_TEXT_LENGTH) {
            return null;
        }
        return value;
    }

    private static Integer parseInteger(String rawValue) {
        Long value = parseIntegerLiteral(rawValue);
        if (value == null || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            return null;
        }
        return value.intValue();
    }

    private static Long parseIntegerLiteral(String rawValue) {
        if (rawValue == null || rawValue.isEmpty()) {
            return null;
        }
        int index = 0;
        if (rawValue.charAt(0) == '-') {
            index = 1;
        }
        if (index >= rawValue.length()) {
            return null;
        }
        if (rawValue.charAt(index) == '+') {
            return null;
        }
        for (int position = index; position < rawValue.length(); position++) {
            char character = rawValue.charAt(position);
            if (character < '0' || character > '9') {
                return null;
            }
        }
        long value;
        try {
            value = Long.parseLong(rawValue);
        }
        catch (NumberFormatException exception) {
            return null;
        }
        return Math.abs(value) > MAX_SAFE_INTEGER ? null : value;
    }

    private static boolean isValidTemporal(String type, String value) {
        if (type.equals("date")) {
            return isValidDate(value);
        }
        if (type.equals("time")) {
            return isValidTime(value);
        }
        if (type.equals("datetime-local")) {
            if (value.length() != 16 || value.charAt(10) != 'T') {
                return false;
            }
            return isValidDate(value.substring(0, 10)) && isValidTime(value.substring(11));
        }
        return false;
    }

    private static boolean isValidDate(String value) {
        if (!value.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return false;
        }
        int year = Integer.parseInt(value.substring(0, 4));
        if (year < 1 || year > 9999) {
            return false;
        }
        try {
            LocalDate.parse(value, DATE_FORMATTER);
            return true;
        }
        catch (DateTimeParseException exception) {
            return false;
        }
    }

    private static boolean isValidTime(String value) {
        if (!value.matches("([01]\\d|2[0-3]):[0-5]\\d")) {
            return false;
        }
        return true;
    }

    // The shallow email/tel/url format checks of the profile, run on the trimmed value and counted in
    // code points, identically in every implementation. Whitespace here is the ASCII set (Java \s), so
    // the three implementations agree; control characters are ISO controls on top of that.
    private static boolean isEmail(String value) {
        int at = value.indexOf('@');
        if (at < 0 || value.indexOf('@', at + 1) >= 0) {
            return false;
        }
        String local = value.substring(0, at);
        String domain = value.substring(at + 1);
        int localLength = local.codePointCount(0, local.length());
        int domainLength = domain.codePointCount(0, domain.length());
        if (localLength < 1 || localLength > 64 || domainLength < 1 || domainLength > 253 || value.codePointCount(0, value.length()) > 254) {
            return false;
        }
        String[] labels = domain.split("\\.", -1);
        if (labels.length < 2) {
            return false;
        }
        for (String label : labels) {
            if (label.isEmpty()) {
                return false;
            }
        }
        return !containsAsciiWhitespaceOrControl(value);
    }

    private static boolean isTel(String value) {
        if (!value.matches("\\+?[0-9A-Za-z ()\\-./]+")) {
            return false;
        }
        long digits = value.codePoints().filter(character -> character >= '0' && character <= '9').count();
        return digits >= 3;
    }

    private static boolean isUrl(String value) {
        String rest = null;
        String lowered = value.toLowerCase(Locale.ROOT);
        if (lowered.startsWith("http://")) {
            rest = value.substring("http://".length());
        }
        else if (lowered.startsWith("https://")) {
            rest = value.substring("https://".length());
        }
        if (rest == null || rest.isEmpty() || containsAsciiWhitespaceOrControl(rest) || rest.indexOf('\\') >= 0) {
            return false;
        }
        int authorityEnd = rest.length();
        for (int index = 0; index < rest.length(); index++) {
            char character = rest.charAt(index);
            if (character == '/' || character == '?' || character == '#') {
                authorityEnd = index;
                break;
            }
        }
        String authority = rest.substring(0, authorityEnd);
        if (authority.isEmpty()) {
            return false;
        }
        int colon = authority.indexOf(':');
        if (colon < 0) {
            return true;
        }
        String host = authority.substring(0, colon);
        String port = authority.substring(colon + 1);
        if (host.isEmpty() || port.isEmpty()) {
            return false;
        }
        for (int index = 0; index < port.length(); index++) {
            char character = port.charAt(index);
            if (character < '0' || character > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean containsAsciiWhitespaceOrControl(String value) {
        return value.codePoints().anyMatch(codePoint -> Character.isISOControl(codePoint) || codePoint == ' ' || codePoint == '\t' || codePoint == '\n' || codePoint == 0x0B
                || codePoint == '\f' || codePoint == '\r');
    }

    private static List<String> parseValueList(String rawValue) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (int index = 0; index < rawValue.length(); index++) {
            char character = rawValue.charAt(index);
            if (character == '\\') {
                if (index + 1 >= rawValue.length()) {
                    current.append('\\');
                    break;
                }
                char escaped = rawValue.charAt(++index);
                if (escaped == ',' || escaped == '=' || escaped == '\\') {
                    current.append(escaped);
                }
                else {
                    current.append('\\');
                    current.append(escaped);
                }
            }
            else if (character == ',') {
                String value = normalizeNfc(current.toString().strip());
                if (value.isEmpty()) {
                    return null;
                }
                values.add(value);
                current.setLength(0);
            }
            else {
                current.append(character);
            }
        }
        String value = normalizeNfc(current.toString().strip());
        if (value.isEmpty()) {
            return null;
        }
        values.add(value);
        return List.copyOf(values);
    }

    private static boolean isChoiceType(String type) {
        return type.equals("radio") || type.equals("select") || type.equals("checkbox");
    }

    private static boolean isTextLike(String type) {
        return switch (type) {
            case "text", "email", "tel", "url", "search", "textarea" -> true;
            default -> false;
        };
    }

    private static boolean isTemporalType(String type) {
        return type.equals("date") || type.equals("time") || type.equals("datetime-local");
    }

    private static boolean isBareFlag(String name) {
        return name.equals("required") || name.equals("switch") || name.equals("readonly") || name.equals("checked");
    }

    private static boolean isGroupValue(String name, String type, boolean group) {
        return name.equals("value") && type.equals("checkbox") && group;
    }

    private static boolean isApplicable(String name, String type, boolean group) {
        return switch (name) {
            case "required", "label", "description", "value", "readonly" -> true;
            case "content" -> type.equals("checkbox") && !group;
            case "min", "max" -> type.equals("number") || isTemporalType(type);
            case "step" -> type.equals("number");
            case "minlength", "maxlength" -> isTextLike(type);
            case "options" -> isChoiceType(type);
            case "checked" -> type.equals("checkbox") && !group;
            case "rows" -> type.equals("textarea");
            case "placeholder" -> isTextLike(type) || type.equals("number");
            case "layout" -> type.equals("radio") || type.equals("checkbox") && group;
            case "switch" -> type.equals("checkbox") && !group;
            default -> false;
        };
    }

    private static boolean matchesKnownAttribute(String name) {
        for (String known : KNOWN_ATTRIBUTES) {
            if (known.endsWith("*")) {
                if (name.startsWith(known.substring(0, known.length() - 1))) {
                    return true;
                }
            }
            else if (known.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isTextareaRowsMarker(String marker) {
        if (marker.length() < 2 || marker.charAt(0) != 'T') {
            return false;
        }
        for (int index = 1; index < marker.length(); index++) {
            if (marker.charAt(index) < '0' || marker.charAt(index) > '9') {
                return false;
            }
        }
        return true;
    }

    private static long parseMarkerRows(String marker) {
        try {
            return Long.parseLong(marker.substring(1));
        }
        catch (NumberFormatException exception) {
            return MAX_ROWS + 1L;
        }
    }

    private static FieldLineResult invalidField(int line, int atPosition, String fieldName) {
        return new FieldLineResult(null, diagnostic(FormdownDiagnostic.Code.INVALID_FIELD, line, atPosition + 1, fieldName, "Invalid field syntax"));
    }

    private static FieldLineResult invalidAttribute(int line, int atPosition, String fieldName) {
        return new FieldLineResult(null, diagnostic(FormdownDiagnostic.Code.INVALID_ATTRIBUTE, line, atPosition + 1, fieldName, "Invalid attribute"));
    }

    private static FormdownDiagnostic diagnostic(FormdownDiagnostic.Code code, int line, int column, String field, String message) {
        return new FormdownDiagnostic(code, line, column, field, message);
    }

    private static boolean startsWith(int[] codePoints, int start, String text) {
        if (start + text.length() > codePoints.length) {
            return false;
        }
        for (int index = 0; index < text.length(); index++) {
            if (codePoints[start + index] != text.charAt(index)) {
                return false;
            }
        }
        return true;
    }

    private static boolean contains(int[] codePoints, int start, int codePoint) {
        return indexOf(codePoints, start, codePoint) >= 0;
    }

    private static int indexOf(int[] codePoints, int start, int codePoint) {
        for (int index = start; index < codePoints.length; index++) {
            if (codePoints[index] == codePoint) {
                return index;
            }
        }
        return -1;
    }

    // Index of a relation arrow (`->` or `<->`, spaced or not) in the field header at parenthesis/brace
    // depth zero, before the header colon, or -1. Arrows inside a label or `{…}` braces are ordinary text.
    private static int indexOfRelationArrow(int[] codePoints, int start) {
        int parenDepth = 0;
        int braceDepth = 0;
        for (int index = start; index < codePoints.length; index++) {
            int codePoint = codePoints[index];
            if (codePoint == '(') {
                parenDepth++;
            }
            else if (codePoint == ')') {
                parenDepth = Math.max(0, parenDepth - 1);
            }
            else if (codePoint == '{') {
                braceDepth++;
            }
            else if (codePoint == '}') {
                braceDepth = Math.max(0, braceDepth - 1);
            }
            else if (parenDepth == 0 && braceDepth == 0) {
                if (codePoint == ':') {
                    return -1;
                }
                if (codePoint == '-' && index + 1 < codePoints.length && codePoints[index + 1] == '>') {
                    return index;
                }
                if (codePoint == '<' && index + 2 < codePoints.length && codePoints[index + 1] == '-' && codePoints[index + 2] == '>') {
                    return index;
                }
            }
        }
        return -1;
    }

    private static String codePointSlice(int[] codePoints, int start, int end) {
        return new String(codePoints, start, end - start);
    }

    private static String normalizeNfc(String value) {
        return Normalizer.normalize(value, Normalizer.Form.NFC);
    }
}
