import { describe, expect, it } from 'vitest';
import { parseFormdownArtemis } from 'app/exam/manage/supervision/formdown/formdown-artemis-parser';

const codesOf = (source: string): string[] => parseFormdownArtemis(source).diagnostics.map((diagnostic) => diagnostic.code);

describe('parseFormdownArtemis field lines', () => {
    it('should parse one field with every model property', () => {
        const result = parseFormdownArtemis('@name(Full name): [text]');

        expect(result.grammar).toBe('formdown-artemis/1');
        expect(result.base).toBe('formdown/0.30.1');
        expect(result.diagnostics).toEqual([]);
        expect(result.fields).toEqual([
            {
                name: 'name',
                type: 'text',
                label: 'Full name',
                required: false,
                options: [],
                min: null,
                max: null,
                step: null,
                minLength: null,
                maxLength: null,
                rows: null,
                placeholder: null,
                description: null,
                layout: null,
                switch: false,
                readonly: false,
                defaultValue: null,
                line: 1,
            },
        ]);
    });

    it('should keep the source line of each field', () => {
        const result = parseFormdownArtemis('@a(A): [text]\n\n@b(B): [text]');

        expect(result.fields.map((field) => field.line)).toEqual([1, 3]);
    });
});

describe('parseFormdownArtemis fences', () => {
    it('should treat a fenced field as text', () => {
        const result = parseFormdownArtemis('```formdown\n@name(Name): [text]\n```');

        expect(result.fields).toEqual([]);
        expect(result.diagnostics).toEqual([]);
    });

    it('should open a fence with up to three leading spaces', () => {
        expect(parseFormdownArtemis('   ```formdown\n@name(Name): [text]\n   ```').fields).toEqual([]);
    });

    it('should not open a fence with four leading spaces', () => {
        const result = parseFormdownArtemis('    ```\n@hidden(Hidden): [text]\n    ```');

        expect(result.fields.map((field) => field.name)).toEqual(['hidden']);
        expect(result.fields[0].line).toBe(2);
    });

    it('should treat an unclosed fence as running to the end of the source', () => {
        expect(parseFormdownArtemis('```formdown\n@hidden(Hidden): [text]').fields).toEqual([]);
    });
});

describe('parseFormdownArtemis line endings', () => {
    it('should strip one leading byte order mark', () => {
        const result = parseFormdownArtemis('\uFEFF@age(Age): ?[]');

        expect(result.fields).toEqual([]);
        expect(result.diagnostics).toHaveLength(1);
        expect(result.diagnostics[0].code).toBe('unsupported-field-type');
        expect(result.diagnostics[0].line).toBe(1);
        // Diagnostic columns point at the field start, which the stripped BOM does not shift.
        expect(result.diagnostics[0].column).toBe(1);
    });

    it('should accept CRLF line endings and count lines correctly', () => {
        const result = parseFormdownArtemis('@a(A): [text]\r\n@b(B): [text]');

        expect(result.fields.map((field) => ({ name: field.name, line: field.line }))).toEqual([
            { name: 'a', line: 1 },
            { name: 'b', line: 2 },
        ]);
        expect(result.diagnostics).toEqual([]);
    });

    it('should parse a final line without a trailing newline', () => {
        const result = parseFormdownArtemis('@a(A): [text]\n@b(B): [text]');

        expect(result.fields.map((field) => field.name)).toEqual(['a', 'b']);
        expect(result.diagnostics).toEqual([]);
    });
});

describe('parseFormdownArtemis base-parser alignment', () => {
    it('should not read an http:// marker', () => {
        const result = parseFormdownArtemis('@site(Site): http://[]');

        expect(result.fields).toEqual([]);
        expect(result.diagnostics.map((diagnostic) => diagnostic.code)).toEqual(['invalid-field']);
    });

    it('should not split brace options on pipes', () => {
        const field = parseFormdownArtemis('@priority(Priority){Low|Medium}: [radio]').fields[0];

        expect(field.options).toEqual([{ value: 'Low|Medium', label: 'Low|Medium' }]);
    });

    it('should keep an escaped pipe in brace options as written', () => {
        const field = parseFormdownArtemis('@pipe(Pipe){A\\|B,C}: [select]').fields[0];

        expect(field.options).toEqual([
            { value: 'A\\|B', label: 'A\\|B' },
            { value: 'C', label: 'C' },
        ]);
    });

    it('should ignore text after the closing bracket', () => {
        const result = parseFormdownArtemis('@name(Name): [text] trailing');

        expect(result.fields.map((field) => field.name)).toEqual(['name']);
        expect(result.diagnostics).toEqual([]);
    });

    it('should accept unquoted label and placeholder values as the base parser reads them', () => {
        const field = parseFormdownArtemis('@email: [text label=Email placeholder=Address]').fields[0];

        expect(field.label).toBe('Email');
        expect(field.placeholder).toBe('Address');
    });

    it('should not read a required star before braces', () => {
        const result = parseFormdownArtemis('@plan*(Plan){Basic,Pro}: r[]');

        expect(result.fields).toEqual([]);
        expect(result.diagnostics.map((diagnostic) => diagnostic.code)).toEqual(['invalid-field']);
    });

    it('should read empty braces on a checkbox as a single checkbox', () => {
        const field = parseFormdownArtemis('@agree(Agree){}: [checkbox]').fields[0];

        expect(field.type).toBe('checkbox');
        expect(field.options).toEqual([]);
    });

    it('should report a star option as an unsupported feature', () => {
        const result = parseFormdownArtemis('@choice(Choice): [radio options="*,Other"]');

        expect(result.fields).toEqual([]);
        expect(result.diagnostics.map((diagnostic) => diagnostic.code)).toEqual(['unsupported-feature']);
    });

    it('should report an unknown bare attribute as invalid', () => {
        const result = parseFormdownArtemis('@name(Name): [text foo]');

        expect(result.fields).toEqual([]);
        expect(result.diagnostics.map((diagnostic) => diagnostic.code)).toEqual(['invalid-attribute']);
    });
});

describe('parseFormdownArtemis labels', () => {
    it('should resolve a parenthesised label', () => {
        expect(parseFormdownArtemis('@email(Address): [text]').fields[0].label).toBe('Address');
    });

    it('should resolve a quoted label attribute', () => {
        expect(parseFormdownArtemis('@email: [text label="Email address"]').fields[0].label).toBe('Email address');
    });

    it('should let content win on a single checkbox', () => {
        expect(parseFormdownArtemis('@terms(Terms): [checkbox content="I agree"]').fields[0].label).toBe('I agree');
    });

    it('should generate a label from camel case', () => {
        expect(parseFormdownArtemis('@firstName: [text]').fields[0].label).toBe('First Name');
    });

    it('should keep the generated double space of doubled underscores', () => {
        expect(parseFormdownArtemis('@door__sign: [text]').fields[0].label).toBe('Door  Sign');
    });

    it('should keep the leading space of a generated label from a leading underscore', () => {
        expect(parseFormdownArtemis('@_foo: [text]').fields[0].label).toBe(' Foo');
    });

    it('should let the label attribute win over the parenthesised label', () => {
        expect(parseFormdownArtemis('@name(Paren): [text label="Attr"]').fields[0].label).toBe('Attr');
    });

    it('should lowercase and capitalise generated parts', () => {
        expect(parseFormdownArtemis('@URL_value: [text]').fields[0].label).toBe('Url Value');
    });
});

describe('parseFormdownArtemis option escapes', () => {
    it('should read an escaped backslash before a comma the base way (one escaped comma)', () => {
        // The base parser decodes the quoted value first (`\\` collapses to `\`), so the comma is escaped.
        const field = parseFormdownArtemis('@case(Case): [select options="a\\\\,b=C"]').fields[0];

        expect(field.options).toEqual([{ value: 'a,b', label: 'C' }]);
    });

    it('should read the same boundary in braces as a backslash then a delimiter', () => {
        // Braces contents are not quoted-decoded, so `\\` is consumed as a pair and the comma separates.
        const field = parseFormdownArtemis('@case(Case){a\\\\,b=C}: [select]').fields[0];

        expect(field.options).toEqual([
            { value: 'a\\', label: 'a\\' },
            { value: 'b', label: 'C' },
        ]);
    });

    it('should decode escaped commas on both option sides in one pass', () => {
        const field = parseFormdownArtemis('@region(Region): [select options="a\\,b=A\\,B,c=C"]').fields[0];

        expect(field.options).toEqual([
            { value: 'a,b', label: 'A,B' },
            { value: 'c', label: 'C' },
        ]);
    });
});

describe('parseFormdownArtemis diagnostics', () => {
    // `invalid-value` is reserved for submitted-entry validation (#14924) and is never emitted by a parse (D50).
    const cases: { source: string; code: string }[] = [
        { source: '@door-sign: [text]', code: 'invalid-field-name' },
        { source: '@name(A): [text]\n@name(B): [text]', code: 'duplicate-field' },
        { source: '@age(Age): ?[]', code: 'unsupported-field-type' },
        { source: '@choice(Choice): [radio]', code: 'missing-options' },
        { source: `@${'a'.repeat(65)}(A): [text]`, code: 'limit-exceeded' },
        { source: '## [Group]', code: 'unsupported-feature' },
    ];

    for (const { source, code } of cases) {
        it(`should report ${code}`, () => {
            expect(codesOf(source)).toEqual([code]);
        });
    }

    it('should report the position and field of a known diagnostic', () => {
        const diagnostic = parseFormdownArtemis('@door-sign: [text]').diagnostics[0];

        expect({ code: diagnostic.code, line: diagnostic.line, column: diagnostic.column, field: diagnostic.field }).toEqual({
            code: 'invalid-field-name',
            line: 1,
            column: 1,
            field: 'door-sign',
        });
    });
});

describe('parseFormdownArtemis empty input', () => {
    it('should return an empty result for empty and null-equivalent input', () => {
        for (const source of ['', null, undefined]) {
            expect(parseFormdownArtemis(source)).toEqual({ grammar: 'formdown-artemis/1', base: 'formdown/0.30.1', fields: [], diagnostics: [] });
        }
    });
});
