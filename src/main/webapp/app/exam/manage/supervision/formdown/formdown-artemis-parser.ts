/**
 * Parses Formdown step sources according to the Formdown Artemis profile (`formdown-artemis/1`). The module is a
 * plain, framework-free function module: it imports nothing from Angular. Parsing is pure and total, it never
 * throws on malformed input and returns diagnostics instead.
 *
 * Field extraction and attribute interpretation are delegated to the official `@formdown/core` 0.30.1 parser under
 * the pinned options of Profile §10.1 (preserveMarkdown, fieldPrefix `@`, inline delimiter `___`, auto-generated
 * form ids, no front-matter reader, no extensions/hooks), and the official parser's reading is normative wherever
 * this profile does not explicitly deviate: quoted and unquoted attribute values, flag coercion, last-wins
 * duplicate attributes, label resolution and generated labels, type-marker and `{…}`-braces options (including the
 * official `\\,` boundary in quoted options), and the `*` "other" choice all mean what the pinned parser reads
 * them as. This module is the profile adapter over its output: it drops inline fields, rejects the constructs the
 * profile excludes (front matter, declarations, groups, relations, actions, `$`, excluded types and attributes —
 * so no file uploads and no password inputs), validates the official field's attributes, defaults and options
 * against the profile limits, maps fields to the profile model, and emits profile diagnostics. Diagnostic columns
 * point at the start of the offending field or construct, not at the individual token. The conformance file, not
 * this file, is the contract.
 *
 * The closed lists below are part of the shared conformance contract and are asserted against
 * `formdown-artemis-conformance.json` by the conformance spec.
 */
import { FormdownParser } from '@formdown/core/parser';

import type { Field as OfficialField } from '@formdown/core';

/** One option of a choice field. */
export interface FormdownArtemisOption {
    value: string;
    label: string;
}

/** One field of a Formdown step source; mirrors the server's `FormdownField` component-for-component. */
export interface FormdownArtemisField {
    name: string;
    /** One of the profile field types. */
    type: string;
    /** The resolved label; the label source is not retained. */
    label: string;
    required: boolean;
    /** The options of a choice field, empty for non-choice fields and single checkboxes. */
    options: FormdownArtemisOption[];
    /** A number for `number`, a date/time string for the temporal types, otherwise null. */
    min: number | string | null;
    /** A number for `number`, a date/time string for the temporal types, otherwise null. */
    max: number | string | null;
    /** The number step; null means one. */
    step: number | null;
    minLength: number | null;
    maxLength: number | null;
    rows: number | null;
    placeholder: string | null;
    description: string | null;
    layout: 'inline' | 'vertical' | null;
    switch: boolean;
    readonly: boolean;
    defaultValue: string | number | boolean | string[] | null;
    /** The 1-based source line. */
    line: number;
}

/** The diagnostic codes of the Formdown Artemis profile; the wire names must not drift. */
export type FormdownArtemisDiagnosticCode =
    | 'invalid-field'
    | 'invalid-field-name'
    | 'duplicate-field'
    | 'missing-label'
    | 'unsupported-field-type'
    | 'invalid-attribute'
    | 'missing-options'
    | 'invalid-option'
    | 'limit-exceeded'
    | 'unsupported-feature'
    | 'invalid-value';

/** One problem found while parsing; `message` is developer text and never part of the conformance contract. */
export interface FormdownArtemisDiagnostic {
    code: FormdownArtemisDiagnosticCode;
    /** The 1-based source line. */
    line: number;
    /** The 1-based code-point column of the start of the offending field or construct. */
    column: number;
    /** Present when the field name is already known. */
    field?: string;
    message: string;
}

/** The result of parsing a Formdown step source. */
export interface FormdownArtemisParseResult {
    grammar: 'formdown-artemis/1';
    base: 'formdown/0.30.1';
    fields: FormdownArtemisField[];
    diagnostics: FormdownArtemisDiagnostic[];
}

/** The field types of the profile. */
export const FORMDOWN_ARTEMIS_TYPES: readonly string[] = [
    'text',
    'email',
    'tel',
    'url',
    'search',
    'textarea',
    'number',
    'checkbox',
    'radio',
    'select',
    'date',
    'time',
    'datetime-local',
];

/** The attributes of the profile. */
export const FORMDOWN_ARTEMIS_ATTRIBUTES: readonly string[] = [
    'required',
    'label',
    'content',
    'min',
    'max',
    'step',
    'minlength',
    'maxlength',
    'options',
    'value',
    'checked',
    'rows',
    'placeholder',
    'description',
    'layout',
    'switch',
    'readonly',
];

/** The type markers of the profile, in the conformance file's order. */
export const FORMDOWN_ARTEMIS_TYPE_MARKERS: Readonly<Record<string, string>> = {
    '#': 'number',
    d: 'date',
    t: 'time',
    dt: 'datetime-local',
    T: 'textarea',
    r: 'radio',
    c: 'checkbox',
    s: 'select',
    '@': 'email',
    '%': 'tel',
    '&': 'url',
};

/** The type markers that name a known but excluded type. */
export const FORMDOWN_ARTEMIS_UNSUPPORTED_TYPE_MARKERS: Readonly<Record<string, string>> = {
    '?': 'password',
    M: 'month',
    W: 'week',
    F: 'file',
    C: 'color',
    R: 'range',
};

/** The markers that name an unsupported feature. */
export const FORMDOWN_ARTEMIS_UNSUPPORTED_FEATURE_MARKERS: readonly string[] = ['$'];

/** The known field types, including the excluded ones. */
export const FORMDOWN_ARTEMIS_KNOWN_TYPES: readonly string[] = [
    'text',
    'email',
    'password',
    'search',
    'tel',
    'url',
    'number',
    'date',
    'time',
    'datetime-local',
    'month',
    'week',
    'color',
    'file',
    'range',
    'radio',
    'checkbox',
    'select',
    'textarea',
    'submit',
    'reset',
    'button',
    'hidden',
];

/** The known attributes, including the excluded families. An entry ending in `*` is a prefix family. */
export const FORMDOWN_ARTEMIS_KNOWN_ATTRIBUTES: readonly string[] = [
    'required',
    'label',
    'placeholder',
    'description',
    'content',
    'value',
    'min',
    'max',
    'minlength',
    'maxlength',
    'pattern',
    'options',
    'rows',
    'cols',
    'step',
    'accept',
    'multiple',
    'checked',
    'disabled',
    'readonly',
    'switch',
    'format',
    'error-message',
    'allow-other',
    'other-label',
    'compute',
    'datalist',
    'list',
    'visible-if',
    'hidden-if',
    'enabled-if',
    'disabled-if',
    'required-if',
    'form',
    'id',
    'name',
    'class',
    'style',
    'layout',
    'label-width',
    'columns',
    'gap',
    'width',
    'span',
    'aria-*',
    'data-*',
    '--*',
    'suggest:*',
];

const MAX_FIELDS = 200;
const MAX_NAME_CODE_POINTS = 64;
const MAX_LABEL_CODE_POINTS = 500;
const MAX_DESCRIPTION_CODE_POINTS = 500;
const MAX_PLACEHOLDER_CODE_POINTS = 200;
const MAX_OPTIONS = 50;
const MAX_OPTION_SIDE_CODE_POINTS = 200;
const MIN_TEXT_LENGTH = 1;
const MAX_TEXT_LENGTH = 10_000;
const MIN_ROWS = 1;
const MAX_ROWS = 20;
const MAX_SAFE_INTEGER_BIGINT = 9_007_199_254_740_991n;

// The name rule is the pinned parser's: a Unicode letter or `_`, then letters, numbers (`\p{N}`) or `_`.
// The name is tested as written, so an NFD name is rejected, as the base parser rejects it.
const NAME_PATTERN = /^[\p{L}_][\p{L}\p{N}_]*$/u;
// Java `Character.isWhitespace` spelled as a class (it excludes the three non-breaking spaces U+00A0, U+2007 and
// U+202F), so trimming and name tokens agree with the server parser.
const JAVA_WHITESPACE_CLASS = '[ \\t\\n\\x0b\\f\\r\\u001c-\\u001f\\u1680\\u2000-\\u2006\\u2008-\\u200a\\u2028\\u2029\\u205f\\u3000]';
const JAVA_WHITESPACE_PATTERN = new RegExp(`^${JAVA_WHITESPACE_CLASS}+|${JAVA_WHITESPACE_CLASS}+$`, 'g');
// Java's `\s` is the ASCII set; `containsAsciiWhitespace` spells it out so the email/url checks match the server.
const DATE_PATTERN = /^[0-9]{4}-[0-9]{2}-[0-9]{2}$/;
const TIME_PATTERN = /^([01][0-9]|2[0-3]):[0-5][0-9]$/;
const TEL_PATTERN = /^\+?[0-9A-Za-z ()\-./]+$/;
const INTEGER_PATTERN = /^-?[0-9]+$/;

interface FieldLineResult {
    field: FormdownArtemisField | null;
    diagnostic: FormdownArtemisDiagnostic | null;
}

interface AttributeState {
    required: boolean;
    switchFlag: boolean;
    readonlyFlag: boolean;
    checkedFlag: boolean;
    min: number | string | null;
    max: number | string | null;
    step: number | null;
    minLength: number | null;
    maxLength: number | null;
    rows: number | null;
    placeholder: string | null;
    description: string | null;
    layout: 'inline' | 'vertical' | null;
    content: string | null;
}

/**
 * Parses a Formdown step source.
 *
 * `null` and `undefined` are treated as empty, mirroring the server parser; an empty result has no fields
 * and no diagnostics. The function is pure and never throws on malformed input.
 *
 * @param source the step source
 * @returns the parsed fields and diagnostics
 */
export function parseFormdownArtemis(source: string | null | undefined): FormdownArtemisParseResult {
    const fields: FormdownArtemisField[] = [];
    const diagnostics: FormdownArtemisDiagnostic[] = [];
    if (source === null || source === undefined || source.length === 0) {
        return { grammar: 'formdown-artemis/1', base: 'formdown/0.30.1', fields, diagnostics };
    }

    const withoutBom = source.charCodeAt(0) === 0xfeff ? source.slice(1) : source;
    const rawLines = withoutBom.split('\n');
    const frontMatterEnd = detectFrontMatter(rawLines);
    if (frontMatterEnd >= 0) {
        diagnostics.push(diagnostic('unsupported-feature', 1, 1, null, 'YAML front matter is not supported'));
    }

    // Pin: the official parser under its default options, made explicit — no front-matter reader (so no
    // YAML values ever override field values), no extensions or hooks. Everything about extraction (types,
    // labels, options, required, fences, spans) comes from its output; the profile layer below only validates.
    const official = new FormdownParser({
        preserveMarkdown: true,
        fieldPrefix: '@',
        inlineFieldDelimiter: '___',
        autoGenerateFormIds: true,
    }).parseFormdown(source);
    const mappedDiagnostics = mapOfficialDiagnostics(official.diagnostics ?? [], rawLines);
    const officialByLine = new Map<number, OfficialField>();
    for (const officialField of official.forms ?? []) {
        if (officialField.inline || !officialField.span) {
            // Inline fields (incl. table cells) are ordinary Markdown in the profile: no field, no diagnostic.
            continue;
        }
        // Only a leading BOM at the very start of the source is stripped; a BOM before a later `@` is
        // content, so the line does not start with a field there (spaces/tabs indent only).
        const fieldLine = (rawLines[officialField.span.line - 1] ?? '').replace(/\r$/, '');
        if (!/^[ \t]*@/.test(fieldLine)) {
            continue;
        }
        officialByLine.set(officialField.span.line, officialField);
    }

    const lineDiagnostics = new Map<number, FormdownArtemisDiagnostic>();
    let inFence = false;
    let fenceChar = '';
    let fenceLength = 0;
    for (let index = 0; index < rawLines.length; index++) {
        if (frontMatterEnd >= 0 && index <= frontMatterEnd) {
            continue;
        }
        const rawLine = rawLines[index].endsWith('\r') ? rawLines[index].slice(0, -1) : rawLines[index];
        // Fence tracking only suppresses the profile's own construct diagnostics inside code fences; the
        // official parser already suppresses fields there (open with ≤3 spaces and ≥3 backticks or tildes,
        // close with the same character at least as often and nothing else on the line).
        if (inFence) {
            if (isClosingFence(rawLine, fenceChar, fenceLength)) {
                inFence = false;
            }
            continue;
        }
        const fence = openingFence(rawLine);
        if (fence !== null) {
            inFence = true;
            fenceChar = fence.char;
            fenceLength = fence.length;
            continue;
        }
        const line = index + 1;
        const unsupported = unsupportedConstruct(rawLine, line);
        if (unsupported !== null) {
            lineDiagnostics.set(line, unsupported);
            continue;
        }
        const officialField = officialByLine.get(line);
        if (officialField) {
            const result = validateOfficialField(officialField, rawLine, line);
            if (result.diagnostic !== null) {
                lineDiagnostics.set(line, result.diagnostic);
            } else if (result.field !== null) {
                fields.push(result.field);
            }
            continue;
        }
        const mapped = mappedDiagnostics.get(line);
        if (mapped) {
            lineDiagnostics.set(line, mapped);
            continue;
        }
        const candidate = candidateName(rawLine);
        // Candidacy needs the colon prefix as well as a bracket block; without the colon the line is
        // ordinary Markdown with no diagnostic (`@name [text]`), as in the server parser.
        if (candidate && rawLine.includes('[') && rawLine.indexOf(':', candidate.atPosition) >= 0) {
            lineDiagnostics.set(line, diagnostic('invalid-field', line, candidate.atPosition + 1, candidate.fieldName, 'Invalid field syntax'));
        }
    }

    for (const line of [...lineDiagnostics.keys()].sort((a, b) => a - b)) {
        diagnostics.push(lineDiagnostics.get(line)!);
    }
    applyDocumentLevelChecks(fields, diagnostics);
    return { grammar: 'formdown-artemis/1', base: 'formdown/0.30.1', fields, diagnostics };
}

/** The `@` position (string index; only spaces/tabs precede it, so it is also the code-point position) and name token of a candidate line. */
function candidateName(lineText: string): { atPosition: number; fieldName: string } | null {
    const indent = /^[ \t]*/.exec(lineText)![0].length;
    if (lineText[indent] !== '@') {
        return null;
    }
    const nameStart = indent + 1;
    let nameEnd = nameStart;
    while (nameEnd < lineText.length && !isNameTokenBreak(lineText[nameEnd])) {
        nameEnd++;
    }
    if (nameEnd === nameStart) {
        return null;
    }
    return { atPosition: indent, fieldName: normalizeNfc(lineText.slice(nameStart, nameEnd)) };
}

/**
 * Locates the bracket block of a field line: the header colon at parenthesis/brace depth zero, then the
 * first `[` after it, then its quote-aware matching `]`. Returns the colon and block indices, or null.
 */
function bracketBlockRange(lineText: string): { colon: number; start: number; end: number } | null {
    let index = /^[ \t]*/.exec(lineText)![0].length + 1;
    let parenDepth = 0;
    let braceDepth = 0;
    let colon = -1;
    for (; index < lineText.length; index++) {
        const character = lineText[index];
        if (character === '(') {
            parenDepth++;
        } else if (character === ')') {
            parenDepth = Math.max(0, parenDepth - 1);
        } else if (character === '{') {
            braceDepth++;
        } else if (character === '}') {
            braceDepth = Math.max(0, braceDepth - 1);
        } else if (character === ':' && parenDepth === 0 && braceDepth === 0) {
            colon = index;
            break;
        }
    }
    if (colon < 0) {
        return null;
    }
    const start = lineText.indexOf('[', colon + 1);
    if (start < 0) {
        return null;
    }
    let quote = '';
    for (let position = start + 1; position < lineText.length; position++) {
        const character = lineText[position];
        if (quote) {
            if (character === '\\' && (lineText[position + 1] === quote || lineText[position + 1] === '\\')) {
                position++;
            } else if (character === quote) {
                quote = '';
            }
        } else if (character === '"' || character === "'") {
            quote = character;
        } else if (character === ']') {
            return { colon, start, end: position };
        }
    }
    return null;
}

/**
 * True when the field line's bracket block carries an authored `form` attribute (bare or valued). The
 * official parser overwrites an authored `form` with its auto-generated form id, so the attribute bag
 * cannot tell the two apart; this small quote-aware token scan of the bracket block can.
 */
function hasAuthoredFormAttribute(lineText: string): boolean {
    const range = bracketBlockRange(lineText);
    if (range === null) {
        return false;
    }
    const bracketStart = range.start;
    const bracketEnd = range.end;
    let quote = '';
    let atTokenStart = true;
    for (let position = bracketStart + 1; position < bracketEnd; position++) {
        const character = lineText[position];
        if (quote) {
            if (character === '\\' && (lineText[position + 1] === quote || lineText[position + 1] === '\\')) {
                position++;
            } else if (character === quote) {
                quote = '';
            }
            continue;
        }
        if (character === '"' || character === "'") {
            quote = character;
            atTokenStart = false;
            continue;
        }
        if (character === ' ' || character === '\t') {
            atTokenStart = true;
            continue;
        }
        if (atTokenStart) {
            let end = position;
            while (end < bracketEnd && lineText[end] !== ' ' && lineText[end] !== '\t' && lineText[end] !== '=' && lineText[end] !== '"' && lineText[end] !== "'") {
                end++;
            }
            if (lineText.slice(position, end) === 'form') {
                return true;
            }
            position = end - 1;
            atTokenStart = false;
        }
    }
    return false;
}

/**
 * True when the field line spells its type with the `$` money marker. The official parser stamps an
 * authored `inputmode=decimal` and the `$` marker identically (plus a decimal step and placeholder for
 * the marker), so the marker is read from the source line instead of the attribute bag.
 */
function hasDollarMarker(lineText: string): boolean {
    const range = bracketBlockRange(lineText);
    if (range === null) {
        return false;
    }
    const marker = lineText
        .slice(range.colon + 1, range.start)
        .replace(/^[ \t]+|[ \t]+$/g, '')
        .replace(/[0-9]+$/, '');
    return marker === '$';
}

/**
 * Index of a relation arrow (`->` or `<->`, spaced or not) in the field header at parenthesis/brace
 * depth zero, before the header colon, or -1. Arrows inside a label or `{…}` braces are ordinary text.
 */
function relationArrowIndex(text: string): number {
    let parenDepth = 0;
    let braceDepth = 0;
    for (let index = 0; index < text.length; index++) {
        const character = text[index];
        if (character === '(') {
            parenDepth++;
        } else if (character === ')') {
            parenDepth = Math.max(0, parenDepth - 1);
        } else if (character === '{') {
            braceDepth++;
        } else if (character === '}') {
            braceDepth = Math.max(0, braceDepth - 1);
        } else if (parenDepth === 0 && braceDepth === 0) {
            if (character === ':') {
                return -1;
            }
            if (character === '-' && text[index + 1] === '>') {
                return index;
            }
            if (character === '<' && text[index + 1] === '-' && text[index + 2] === '>') {
                return index;
            }
        }
    }
    return -1;
}

function isNameTokenBreak(character: string): boolean {
    return new RegExp(`^[${JAVA_WHITESPACE_CLASS.slice(1, -1)}*(){}:[\\]@]$`).test(character);
}

/**
 * Maps the official parser's diagnostics to profile diagnostics for lines it produced no field for.
 * Only errors and candidate-shaped warnings survive: `invalid-field-name` keeps its code, unterminated
 * brackets and bracketed `unrecognized-field` warnings become `invalid-field`; everything else
 * (warnings the profile re-derives itself, bracketless hints, front-matter-unread) is ignored.
 */
function mapOfficialDiagnostics(
    officialDiagnostics: readonly { code: string; span?: { line: number; column: number }; field?: string }[],
    rawLines: readonly string[],
): Map<number, FormdownArtemisDiagnostic> {
    const mapped = new Map<number, FormdownArtemisDiagnostic>();
    for (const entry of officialDiagnostics) {
        const line = entry.span?.line;
        if (!line || mapped.has(line)) {
            continue;
        }
        const rawLine = rawLines[line - 1] ?? '';
        const lineText = rawLine.endsWith('\r') ? rawLine.slice(0, -1) : rawLine;
        const candidate = candidateName(lineText);
        const atColumn = candidate ? candidate.atPosition + 1 : (entry.span?.column ?? 1);
        const fieldName = candidate?.fieldName ?? entry.field ?? null;
        if (entry.code === 'invalid-field-name') {
            mapped.set(line, diagnostic('invalid-field-name', line, atColumn, fieldName, 'Invalid field name'));
        } else if (entry.code === 'unterminated-attributes' || entry.code === 'unterminated-quoted-value') {
            mapped.set(line, diagnostic('invalid-field', line, atColumn, fieldName, 'Invalid field syntax'));
        } else if (entry.code === 'unrecognized-field' && lineText.includes('[')) {
            // The base candidate pattern stops at the first hyphen and reports the truncated name;
            // the profile scanner reads the whole name token and applies its own name rule to it.
            if (candidate && !isValidName(candidate.fieldName)) {
                mapped.set(line, diagnostic('invalid-field-name', line, atColumn, candidate.fieldName, 'Invalid field name'));
            } else {
                mapped.set(line, diagnostic('invalid-field', line, atColumn, fieldName, 'Invalid field syntax'));
            }
        }
    }
    return mapped;
}

function applyDocumentLevelChecks(fields: FormdownArtemisField[], diagnostics: FormdownArtemisDiagnostic[]): void {
    const seenNames = new Set<string>();
    let nonDuplicateFields = 0;
    for (const field of fields) {
        if (seenNames.has(field.name)) {
            diagnostics.push(diagnostic('duplicate-field', field.line, 1, field.name, `Duplicate field name: ${field.name}`));
            continue;
        }
        seenNames.add(field.name);
        nonDuplicateFields++;
        if (nonDuplicateFields > MAX_FIELDS) {
            diagnostics.push(diagnostic('limit-exceeded', field.line, 1, field.name, `A step source allows at most ${MAX_FIELDS} fields`));
        }
    }
}

/** Finds the closing line of YAML front matter that starts on line 1, or -1 when there is none. */
function detectFrontMatter(rawLines: readonly string[]): number {
    if (rawLines.length === 0 || stripWhitespace(rawLines[0]) !== '---') {
        return -1;
    }
    for (let index = 1; index < rawLines.length; index++) {
        const line = stripWhitespace(rawLines[index]);
        if (line === '---' || line === '...') {
            return index;
        }
    }
    return -1;
}

function openingFence(lineText: string): { char: string; length: number } | null {
    const match = /^ {0,3}(`{3,}|~{3,})/.exec(lineText);
    return match ? { char: match[1][0], length: match[1].length } : null;
}

function isClosingFence(lineText: string, fenceChar: string, fenceLength: number): boolean {
    return new RegExp(`^ {0,3}${fenceChar}{${fenceLength},}[ \\t]*$`).test(lineText);
}

/** Returns the unsupported-feature diagnostic of a document-level construct, or null. */
function unsupportedConstruct(lineText: string, line: number): FormdownArtemisDiagnostic | null {
    const indent = /^[ \t]*/.exec(lineText)![0].length;
    const rest = lineText.slice(indent);
    if (rest === '') {
        return null;
    }
    const column = indent + 1;
    if (/^##[ \t]*\[[^\]]*\][ \t]*$/.test(rest)) {
        return diagnostic('unsupported-feature', line, column, null, 'Group headings are not supported');
    }
    if (rest.startsWith('@form[') || rest.startsWith('@datalist[')) {
        return diagnostic('unsupported-feature', line, column, null, 'Form declarations are not supported');
    }
    if (rest.startsWith('@[')) {
        return diagnostic('unsupported-feature', line, column, null, 'Action declarations are not supported');
    }
    if (rest.startsWith('@#') && rest.includes(':')) {
        return diagnostic('unsupported-feature', line, column, null, 'Datalist shorthand is not supported');
    }
    if (rest.startsWith('@')) {
        const arrow = relationArrowIndex(rest);
        if (arrow >= 0) {
            return diagnostic('unsupported-feature', line, indent + arrow + 1, null, 'Relations are not supported');
        }
    }
    return null;
}

/**
 * Validates one official-parser field against the profile and maps it to the profile model.
 * The official field supplies name, type, label (already resolved: `label=` over the parenthesised
 * label over the generated label), required, options, the attribute bag and the coerced default
 * (`value`); the profile checks below are the deviations that remain: excluded types/features,
 * attribute applicability and limits, option limits, and default-value
 * validation. Diagnostics point at the field start.
 */
function validateOfficialField(officialField: OfficialField, lineText: string, line: number): FieldLineResult {
    const fieldColumn = /^[ \t]*/.exec(lineText)![0].length + 1;
    const fieldName = officialField.name;
    const invalid = (message = 'Invalid attribute'): FieldLineResult => newResult(null, diagnostic('invalid-attribute', line, fieldColumn, fieldName, message));

    if (!isValidName(fieldName)) {
        return newResult(null, diagnostic('invalid-field-name', line, fieldColumn, fieldName, `Invalid field name: ${fieldName}`));
    }
    if (codePointCount(fieldName) > MAX_NAME_CODE_POINTS) {
        return newResult(null, diagnostic('limit-exceeded', line, fieldColumn, fieldName, `Field names allow at most ${MAX_NAME_CODE_POINTS} code points`));
    }

    const type = officialField.type;
    const attributes: Record<string, unknown> = officialField.attributes ?? {};
    // The `$` money marker reads as a decimal number in the base parser; it is detected on the source
    // line because the inputmode it stamps is also what a hand-written `inputmode=decimal` produces.
    if (hasDollarMarker(lineText)) {
        return newResult(null, diagnostic('unsupported-feature', line, fieldColumn, fieldName, 'Unsupported feature marker: $'));
    }
    if (!FORMDOWN_ARTEMIS_TYPES.includes(type)) {
        return newResult(null, diagnostic('unsupported-field-type', line, fieldColumn, fieldName, `Unsupported field type: ${type}`));
    }

    // Features the base parser models as dedicated properties rather than attributes. `pattern`/`compute`/
    // `suggest`/`conditions`/`relation`/`format`/`errorMessage` are the excluded attribute families, and
    // allowOther/otherLabel are the `*` "other" choice and its relatives. A group membership is not
    // rejected here: the heading line already carries the unsupported-feature diagnostic. A bare
    // `suggest:<word>` token (no `=`) is dropped by the base parser without a trace in its output, so it
    // is detected on the field line itself to keep the hard rejection.
    const bracketText = lineText.slice(lineText.indexOf('['));
    const authoredForm = hasAuthoredFormAttribute(lineText);
    if (
        /(?:^|\s)suggest:/.test(bracketText) ||
        authoredForm ||
        officialField.pattern !== undefined ||
        officialField.compute !== undefined ||
        officialField.suggest !== undefined ||
        officialField.conditions !== undefined ||
        officialField.relation !== undefined ||
        officialField.format !== undefined ||
        officialField.errorMessage !== undefined ||
        officialField.allowOther === true ||
        officialField.otherLabel !== undefined
    ) {
        let feature = 'excluded feature';
        if (authoredForm) {
            feature = 'form';
        } else if (officialField.pattern !== undefined) {
            feature = 'pattern';
        } else if (officialField.compute !== undefined) {
            feature = 'compute';
        } else if (officialField.allowOther === true || officialField.otherLabel !== undefined) {
            feature = 'allow-other';
        }
        return newResult(null, diagnostic('unsupported-feature', line, fieldColumn, fieldName, `Unsupported feature: ${feature}`));
    }

    const rawOptions = officialField.options;
    const group = type === 'checkbox' && rawOptions !== undefined;

    const state: AttributeState = {
        required: officialField.required === true,
        switchFlag: false,
        readonlyFlag: false,
        checkedFlag: false,
        min: null,
        max: null,
        step: null,
        minLength: null,
        maxLength: null,
        rows: null,
        placeholder: null,
        description: null,
        layout: null,
        content: null,
    };

    // The attribute bag holds every attribute the base parser did not consume into a dedicated property —
    // including later bare type tokens (dropped, as the base drops them) and the auto-created `list`
    // attribute that `{…}` braces on a non-choice field leave behind.
    for (const [name, bagValue] of Object.entries(attributes)) {
        if (name === 'form') {
            continue;
        }
        if (bagValue === true && FORMDOWN_ARTEMIS_KNOWN_TYPES.includes(name)) {
            continue;
        }
        if (!FORMDOWN_ARTEMIS_ATTRIBUTES.includes(name)) {
            if (matchesKnownAttribute(name)) {
                return newResult(null, diagnostic('unsupported-feature', line, fieldColumn, fieldName, `Unsupported attribute: ${name}`));
            }
            return invalid();
        }
        switch (name) {
            case 'required': {
                state.required = true;
                break;
            }
            case 'switch': {
                if (bagValue === true) {
                    if (type !== 'checkbox' || group) {
                        return invalid();
                    }
                    state.switchFlag = true;
                }
                break;
            }
            case 'checked': {
                if (bagValue === true) {
                    if (type !== 'checkbox' || group) {
                        return invalid();
                    }
                    state.checkedFlag = true;
                }
                break;
            }
            case 'readonly': {
                if (bagValue === true) {
                    state.readonlyFlag = true;
                }
                break;
            }
            case 'layout': {
                if (!isApplicable(name, type, group)) {
                    return invalid();
                }
                const layout = stripWhitespace(textOf(bagValue) ?? '');
                if (layout !== 'inline' && layout !== 'vertical') {
                    return invalid();
                }
                state.layout = layout;
                break;
            }
            case 'min':
            case 'max': {
                if (!isApplicable(name, type, group)) {
                    return invalid();
                }
                const parsed = parseBound(type, bagValue);
                if (parsed === null) {
                    return invalid();
                }
                if (name === 'min') {
                    state.min = parsed;
                } else {
                    state.max = parsed;
                }
                break;
            }
            case 'step': {
                if (!isApplicable(name, type, group)) {
                    return invalid();
                }
                const parsed = asInteger(bagValue);
                if (parsed === null || parsed < 1) {
                    return invalid();
                }
                state.step = parsed;
                break;
            }
            case 'minlength':
            case 'maxlength': {
                if (!isApplicable(name, type, group)) {
                    return invalid();
                }
                const parsed = asInteger(bagValue);
                if (parsed === null || parsed < MIN_TEXT_LENGTH || parsed > MAX_TEXT_LENGTH) {
                    return invalid();
                }
                if (name === 'minlength') {
                    state.minLength = parsed;
                } else {
                    state.maxLength = parsed;
                }
                break;
            }
            case 'rows': {
                if (!isApplicable(name, type, group)) {
                    return invalid();
                }
                const parsed = asInteger(bagValue);
                if (parsed === null || parsed < MIN_ROWS || parsed > MAX_ROWS) {
                    return invalid();
                }
                state.rows = parsed;
                break;
            }
            default: {
                // `label`, `content`, `placeholder`, `description`, `options` and `value` reach the bag only
                // in bare form (the base parser consumes the valued forms into properties); a bare one is
                // an attribute without a value, which the profile rejects.
                return invalid();
            }
        }
    }

    if (officialField.placeholder !== undefined) {
        if (!isApplicable('placeholder', type, group)) {
            return invalid();
        }
        const placeholder = normalizeNfc(textOf(officialField.placeholder) ?? '');
        if (codePointCount(placeholder) > MAX_PLACEHOLDER_CODE_POINTS) {
            return invalid();
        }
        state.placeholder = placeholder;
    }
    if (officialField.description !== undefined) {
        const description = normalizeNfc(textOf(officialField.description) ?? '');
        if (codePointCount(description) > MAX_DESCRIPTION_CODE_POINTS) {
            return invalid();
        }
        state.description = description;
    }
    if (officialField.content !== undefined) {
        if (type !== 'checkbox' || group) {
            return invalid();
        }
        const content = normalizeNfc(textOf(officialField.content) ?? '');
        if (content === '') {
            return invalid();
        }
        if (codePointCount(content) > MAX_LABEL_CODE_POINTS) {
            return newResult(null, diagnostic('limit-exceeded', line, fieldColumn, fieldName, `Labels allow at most ${MAX_LABEL_CODE_POINTS} code points`));
        }
        state.content = content;
    }

    // The resolved label the base parser computed (label= over parenthesised over generated). An empty one
    // means an empty `label=` overwrote any authored label; an over-long one is a limit violation. Both are
    // checked even when `content=` wins, matching the server's per-source checks.
    const officialLabel = officialField.label ?? '';
    if (officialLabel === '') {
        return invalid();
    }
    if (codePointCount(normalizeNfc(officialLabel)) > MAX_LABEL_CODE_POINTS) {
        return newResult(null, diagnostic('limit-exceeded', line, fieldColumn, fieldName, `Labels allow at most ${MAX_LABEL_CODE_POINTS} code points`));
    }

    if (state.minLength !== null && state.maxLength !== null && state.minLength > state.maxLength) {
        return invalid();
    }
    if (typeof state.min === 'number' && typeof state.max === 'number' && state.min > state.max) {
        return invalid();
    }
    if (typeof state.min === 'string' && typeof state.max === 'string' && state.min > state.max) {
        return invalid();
    }

    let options: FormdownArtemisOption[] = [];
    if (rawOptions !== undefined) {
        options = rawOptions.map((option) => ({
            value: normalizeNfc(stripWhitespace(String(option.value))),
            label: normalizeNfc(stripWhitespace(String(option.label ?? option.value))),
        }));
        if (options.length === 0) {
            const code: FormdownArtemisDiagnosticCode = type === 'checkbox' ? 'invalid-option' : 'missing-options';
            return newResult(null, diagnostic(code, line, fieldColumn, fieldName, 'Choice fields need at least one option'));
        }
        for (const option of options) {
            if (codePointCount(option.value) > MAX_OPTION_SIDE_CODE_POINTS) {
                return newResult(null, diagnostic('limit-exceeded', line, fieldColumn, fieldName, `Option values allow at most ${MAX_OPTION_SIDE_CODE_POINTS} code points`));
            }
            if (codePointCount(option.label) > MAX_OPTION_SIDE_CODE_POINTS) {
                return newResult(null, diagnostic('limit-exceeded', line, fieldColumn, fieldName, `Option labels allow at most ${MAX_OPTION_SIDE_CODE_POINTS} code points`));
            }
        }
        if (options.length > MAX_OPTIONS) {
            return newResult(null, diagnostic('limit-exceeded', line, fieldColumn, fieldName, `A choice field allows at most ${MAX_OPTIONS} options`));
        }
    } else if (type === 'radio' || type === 'select') {
        return newResult(null, diagnostic('missing-options', line, fieldColumn, fieldName, 'Choice fields need at least one option'));
    }

    // Default-value validation on the base parser's coerced `value` (quoted values stay strings, bare
    // numeric/boolean tokens arrive typed), exactly as an entered value would be checked.
    const hasValue = officialField.value !== undefined;
    const bagValue: unknown = officialField.value;
    const valueText = textOf(bagValue);
    let defaultValue: FormdownArtemisField['defaultValue'] = null;
    if (type === 'checkbox' && !group) {
        if (hasValue) {
            const value: unknown = typeof bagValue === 'string' ? stripWhitespace(bagValue) : bagValue;
            if (value === true || value === 'true') {
                defaultValue = true;
            } else if (value === false || value === 'false') {
                if (state.checkedFlag) {
                    return invalid();
                }
                defaultValue = false;
            } else {
                return invalid();
            }
        } else if (state.checkedFlag) {
            defaultValue = true;
        }
        if (state.required && defaultValue === true) {
            return invalid();
        }
    } else if (type === 'checkbox') {
        if (state.checkedFlag) {
            return invalid();
        }
        if (hasValue) {
            const values = parseValueList(valueText ?? '');
            if (values === null || values.length === 0) {
                return invalid();
            }
            const seenValues = new Set<string>();
            for (const value of values) {
                if (!options.some((option) => option.value === value) || seenValues.has(value)) {
                    return invalid();
                }
                seenValues.add(value);
            }
            defaultValue = values;
        }
    } else if (type === 'radio' || type === 'select') {
        if (hasValue) {
            const value = normalizeNfc(stripWhitespace(valueText ?? ''));
            if (value === '' || !options.some((option) => option.value === value)) {
                return invalid();
            }
            defaultValue = value;
        }
    } else if (isTextLike(type)) {
        if (hasValue && valueText !== null && stripWhitespace(valueText) !== '') {
            const value = normalizeNfc(valueText);
            // The format checks run on the trimmed value; the default is stored as written.
            const trimmedValue = stripWhitespace(value);
            if ((type === 'email' && !isEmail(trimmedValue)) || (type === 'tel' && !isTel(trimmedValue)) || (type === 'url' && !isUrl(trimmedValue))) {
                return invalid();
            }
            const count = codePointCount(value);
            if (count > MAX_TEXT_LENGTH || (state.minLength !== null && count < state.minLength) || (state.maxLength !== null && count > state.maxLength)) {
                return invalid();
            }
            defaultValue = value;
        }
    } else if (type === 'number') {
        if (hasValue) {
            const value = asInteger(bagValue);
            if (value === null) {
                return invalid();
            }
            if ((typeof state.min === 'number' && value < state.min) || (typeof state.max === 'number' && value > state.max)) {
                return invalid();
            }
            if (state.step !== null) {
                const base = typeof state.min === 'number' ? state.min : 0;
                if ((value - base) % state.step !== 0) {
                    return invalid();
                }
            }
            defaultValue = value;
        }
    } else if (isTemporalType(type)) {
        if (hasValue && valueText !== null && stripWhitespace(valueText) !== '') {
            const value = stripWhitespace(valueText);
            if (!isValidTemporal(type, value)) {
                return invalid();
            }
            if ((typeof state.min === 'string' && value < state.min) || (typeof state.max === 'string' && value > state.max)) {
                return invalid();
            }
            defaultValue = value;
        }
    }

    if (state.readonlyFlag) {
        const hasDefault = defaultValue !== null && !(typeof defaultValue === 'string' && defaultValue === '') && !(Array.isArray(defaultValue) && defaultValue.length === 0);
        if (!hasDefault) {
            return invalid();
        }
    }

    // Label resolution is the base parser's (`label=` overwrites the parenthesised label, generated
    // otherwise), with `content` winning on a single checkbox per Formdown's rendering priority.
    const resolvedLabel = type === 'checkbox' && !group && state.content !== null ? state.content : normalizeNfc(officialLabel);

    const field: FormdownArtemisField = {
        name: fieldName,
        type,
        label: resolvedLabel,
        required: state.required,
        options,
        min: state.min,
        max: state.max,
        step: state.step,
        minLength: state.minLength,
        maxLength: state.maxLength,
        rows: state.rows,
        placeholder: state.placeholder,
        description: state.description,
        layout: state.layout,
        switch: state.switchFlag,
        readonly: state.readonlyFlag,
        defaultValue,
        line,
    };
    return newResult(field, null);
}

function isValidName(name: string): boolean {
    return NAME_PATTERN.test(name);
}

/** The string form of a base-parser attribute value: strings as written, numbers/booleans stringified, anything else null. */
function textOf(value: unknown): string | null {
    return typeof value === 'string' ? value : typeof value === 'number' || typeof value === 'boolean' ? String(value) : null;
}

/**
 * The integer reading of a base-parser attribute value within the safe-integer bound (2^53−1). Bare
 * integers arrive as numbers; quoted ones as digit strings; decimals, booleans and out-of-range values
 * are rejected, so both parsers agree on the bound.
 */
function asInteger(value: unknown): number | null {
    if (typeof value === 'number') {
        return Number.isSafeInteger(value) ? value : null;
    }
    if (typeof value === 'string' && INTEGER_PATTERN.test(value)) {
        const parsed = BigInt(value);
        return parsed >= -MAX_SAFE_INTEGER_BIGINT && parsed <= MAX_SAFE_INTEGER_BIGINT ? Number(parsed) : null;
    }
    return null;
}

function parseBound(type: string, value: unknown): number | string | null {
    if (type === 'number') {
        return asInteger(value);
    }
    if (isTemporalType(type)) {
        const text = textOf(value);
        return text !== null && isValidTemporal(type, text) ? text : null;
    }
    return null;
}

function isValidTemporal(type: string, value: string): boolean {
    if (type === 'date') {
        return isValidDate(value);
    }
    if (type === 'time') {
        return isValidTime(value);
    }
    if (type === 'datetime-local') {
        return value.length === 16 && value[10] === 'T' && isValidDate(value.slice(0, 10)) && isValidTime(value.slice(11, 16));
    }
    return false;
}

function isValidDate(value: string): boolean {
    if (!DATE_PATTERN.test(value)) {
        return false;
    }
    const year = Number(value.slice(0, 4));
    if (year < 1 || year > 9999) {
        return false;
    }
    const month = Number(value.slice(5, 7));
    const day = Number(value.slice(8, 10));
    if (month < 1 || month > 12 || day < 1) {
        return false;
    }
    const leap = year % 4 === 0 && (year % 100 !== 0 || year % 400 === 0);
    const daysInMonth = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][month - 1];
    return day <= daysInMonth;
}

function isValidTime(value: string): boolean {
    return TIME_PATTERN.test(value);
}

function containsAsciiWhitespace(value: string): boolean {
    for (const character of value) {
        if (character === ' ' || character === '\t' || character === '\n' || character === '\v' || character === '\f' || character === '\r') {
            return true;
        }
    }
    return false;
}

// The shallow email/tel/url format checks of the profile, run on the trimmed value and counted in
// code points, identically in every implementation. Whitespace here is the ASCII set (Java \s is the
// same set), so the three implementations agree; control characters are checked on top of that.
function isEmail(value: string): boolean {
    const at = value.indexOf('@');
    if (at < 0 || value.indexOf('@', at + 1) >= 0) {
        return false;
    }
    const local = value.slice(0, at);
    const domain = value.slice(at + 1);
    const localLength = codePointCount(local);
    const domainLength = codePointCount(domain);
    if (localLength < 1 || localLength > 64 || domainLength < 1 || domainLength > 253 || codePointCount(value) > 254) {
        return false;
    }
    const labels = domain.split('.');
    if (labels.length < 2 || labels.some((label) => label === '')) {
        return false;
    }
    return !containsAsciiWhitespaceOrControl(value);
}

function isTel(value: string): boolean {
    if (!TEL_PATTERN.test(value)) {
        return false;
    }
    let digits = 0;
    for (const character of value) {
        if (character >= '0' && character <= '9') {
            digits++;
        }
    }
    return digits >= 3;
}

function isUrl(value: string): boolean {
    const lowered = value.toLowerCase();
    const prefix = lowered.startsWith('https://') ? 'https://' : lowered.startsWith('http://') ? 'http://' : null;
    if (prefix === null) {
        return false;
    }
    const rest = value.slice(prefix.length);
    if (rest === '' || containsAsciiWhitespaceOrControl(rest) || rest.includes('\\')) {
        return false;
    }
    let authorityEnd = rest.length;
    for (let index = 0; index < rest.length; index++) {
        const character = rest[index];
        if (character === '/' || character === '?' || character === '#') {
            authorityEnd = index;
            break;
        }
    }
    const authority = rest.slice(0, authorityEnd);
    if (authority === '') {
        return false;
    }
    const colon = authority.indexOf(':');
    if (colon < 0) {
        return true;
    }
    const host = authority.slice(0, colon);
    const port = authority.slice(colon + 1);
    if (host === '' || port === '') {
        return false;
    }
    for (const character of port) {
        if (character < '0' || character > '9') {
            return false;
        }
    }
    return true;
}

function containsAsciiWhitespaceOrControl(value: string): boolean {
    for (const character of value) {
        const codePoint = character.codePointAt(0) ?? 0;
        if (codePoint <= 0x1f || (codePoint >= 0x7f && codePoint <= 0x9f)) {
            return true;
        }
    }
    return containsAsciiWhitespace(value);
}

function parseValueList(rawValue: string): string[] | null {
    const values: string[] = [];
    let current = '';
    const characters = Array.from(rawValue);
    for (let index = 0; index < characters.length; index++) {
        const character = characters[index];
        if (character === '\\') {
            if (index + 1 >= characters.length) {
                current += '\\';
                break;
            }
            const escaped = characters[++index];
            current += escaped === ',' || escaped === '=' || escaped === '\\' ? escaped : '\\' + escaped;
        } else if (character === ',') {
            const value = normalizeNfc(stripWhitespace(current));
            if (value === '') {
                return null;
            }
            values.push(value);
            current = '';
        } else {
            current += character;
        }
    }
    const value = normalizeNfc(stripWhitespace(current));
    if (value === '') {
        return null;
    }
    values.push(value);
    return values;
}

function isChoiceType(type: string): boolean {
    return type === 'radio' || type === 'select' || type === 'checkbox';
}

function isTextLike(type: string): boolean {
    return type === 'text' || type === 'email' || type === 'tel' || type === 'url' || type === 'search' || type === 'textarea';
}

function isTemporalType(type: string): boolean {
    return type === 'date' || type === 'time' || type === 'datetime-local';
}

function isApplicable(name: string, type: string, group: boolean): boolean {
    switch (name) {
        case 'required':
        case 'label':
        case 'description':
        case 'value':
        case 'readonly':
            return true;
        case 'content':
            return type === 'checkbox' && !group;
        case 'min':
        case 'max':
            return type === 'number' || isTemporalType(type);
        case 'step':
            return type === 'number';
        case 'minlength':
        case 'maxlength':
            return isTextLike(type);
        case 'options':
            return isChoiceType(type);
        case 'checked':
            return type === 'checkbox' && !group;
        case 'rows':
            return type === 'textarea';
        case 'placeholder':
            return isTextLike(type) || type === 'number';
        case 'layout':
            return type === 'radio' || (type === 'checkbox' && group);
        case 'switch':
            return type === 'checkbox' && !group;
        default:
            return false;
    }
}

function matchesKnownAttribute(name: string): boolean {
    for (const known of FORMDOWN_ARTEMIS_KNOWN_ATTRIBUTES) {
        if (known.endsWith('*')) {
            if (name.startsWith(known.slice(0, -1))) {
                return true;
            }
        } else if (known === name) {
            return true;
        }
    }
    return false;
}

function newResult(field: FormdownArtemisField | null, diagnosticValue: FormdownArtemisDiagnostic | null): FieldLineResult {
    return { field, diagnostic: diagnosticValue };
}

function diagnostic(code: FormdownArtemisDiagnosticCode, line: number, column: number, field: string | null, message: string): FormdownArtemisDiagnostic {
    const result: FormdownArtemisDiagnostic = { code, line, column, message };
    if (field !== null) {
        result.field = field;
    }
    return result;
}

function codePointCount(value: string): number {
    return Array.from(value).length;
}

function stripWhitespace(value: string): string {
    return value.replace(JAVA_WHITESPACE_PATTERN, '');
}

function normalizeNfc(value: string): string {
    return value.normalize('NFC');
}
