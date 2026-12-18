import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import type { FormdownArtemisDiagnostic, FormdownArtemisField } from 'app/exam/manage/supervision/formdown/formdown-artemis-parser';
import {
    FORMDOWN_ARTEMIS_ATTRIBUTES,
    FORMDOWN_ARTEMIS_KNOWN_ATTRIBUTES,
    FORMDOWN_ARTEMIS_KNOWN_TYPES,
    FORMDOWN_ARTEMIS_TYPES,
    FORMDOWN_ARTEMIS_TYPE_MARKERS,
    FORMDOWN_ARTEMIS_UNSUPPORTED_FEATURE_MARKERS,
    FORMDOWN_ARTEMIS_UNSUPPORTED_TYPE_MARKERS,
    parseFormdownArtemis,
} from 'app/exam/manage/supervision/formdown/formdown-artemis-parser';

/**
 * Runs the shared conformance cases of `formdown-artemis-conformance.json` through the web-client parser. The file is
 * the contract both the Java and the TypeScript parser are measured against; it is read from the server test-data
 * folder rather than copied into the client tree, so the two runners cannot drift.
 */

interface ConformanceDiagnostic {
    code: FormdownArtemisDiagnostic['code'];
    line: number;
    column: number;
    field?: string;
}

interface ConformanceCase {
    name: string;
    input: string;
    fields: FormdownArtemisField[];
    diagnostics: ConformanceDiagnostic[];
}

interface ConformanceFile {
    grammar: string;
    base: string;
    types: string[];
    attributes: string[];
    typeMarkers: Record<string, string>;
    unsupportedTypeMarkers: Record<string, string>;
    unsupportedFeatureMarkers: string[];
    knownTypes: string[];
    knownAttributes: string[];
    cases: ConformanceCase[];
}

const conformance = JSON.parse(readFileSync('src/test/resources/test-data/exam-supervision/formdown-artemis-conformance.json', 'utf8')) as ConformanceFile;

/** Drops the developer-only `message` so only the contract fields of a diagnostic are compared. */
function comparedDiagnostics(diagnostics: readonly FormdownArtemisDiagnostic[]): ConformanceDiagnostic[] {
    return diagnostics.map(({ code, line, column, field }) => (field === undefined ? { code, line, column } : { code, line, column, field }));
}

describe('Formdown Artemis conformance file', () => {
    it('should use the identifiers of the conformance file', () => {
        const result = parseFormdownArtemis('');

        expect(result.grammar).toBe(conformance.grammar);
        expect(result.base).toBe(conformance.base);
    });

    it('should export the field types of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_TYPES).toEqual(conformance.types);
    });

    it('should export the attributes of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_ATTRIBUTES).toEqual(conformance.attributes);
    });

    it('should export the type markers of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_TYPE_MARKERS).toEqual(conformance.typeMarkers);
    });

    it('should export the unsupported type markers of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_UNSUPPORTED_TYPE_MARKERS).toEqual(conformance.unsupportedTypeMarkers);
    });

    it('should export the unsupported feature markers of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_UNSUPPORTED_FEATURE_MARKERS).toEqual(conformance.unsupportedFeatureMarkers);
    });

    it('should export the known types of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_KNOWN_TYPES).toEqual(conformance.knownTypes);
    });

    it('should export the known attributes of the conformance file', () => {
        expect(FORMDOWN_ARTEMIS_KNOWN_ATTRIBUTES).toEqual(conformance.knownAttributes);
    });
});

describe('Formdown Artemis conformance cases', () => {
    it.each(conformance.cases)('should pass the shared case $name', (testCase) => {
        const result = parseFormdownArtemis(testCase.input);

        expect(result.fields).toEqual(testCase.fields);
        expect(comparedDiagnostics(result.diagnostics)).toEqual(testCase.diagnostics);
    });
});
