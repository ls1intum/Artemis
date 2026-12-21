import { convertToParamMap } from '@angular/router';
import { describe, expect, it } from 'vitest';
import {
    SECONDS_DEFAULT,
    SECONDS_MAX,
    SECONDS_MIN,
    clampSeconds,
    isValidSeconds,
    parseSeatingPlanParameters,
    toPositiveInteger,
} from 'app/exam/manage/supervision/seating-plan/seating-plan-parameters';

/** Parses a query map the way the projector window will, so a case reads like its URL. */
const parse = (params: Record<string, string>) => parseSeatingPlanParameters(convertToParamMap(params));

/** The valid result for a room, so each identifier case only states what it changes. */
const validFor = (identifier: string, seconds: number = SECONDS_DEFAULT) => ({
    ok: true,
    value: { roomId: 7, identifier, seconds },
});

describe('seconds constants', () => {
    it('should default to 20 seconds within the 5 to 600 range', () => {
        expect(SECONDS_DEFAULT).toBe(20);
        expect(SECONDS_MIN).toBe(5);
        expect(SECONDS_MAX).toBe(600);
    });
});

describe('parseSeatingPlanParameters', () => {
    it('should read a complete parameter set', () => {
        expect(parse({ roomId: '7', identifier: 'REGISTRATION_NUMBER', seconds: '30' })).toEqual(validFor('REGISTRATION_NUMBER', 30));
    });

    it.each([
        ['zero', '0'],
        ['negative', '-1'],
        ['not a number', 'abc'],
        ['a number with trailing garbage', '12abc'],
    ])('should reject the roomId when it is %s', (_case, roomId) => {
        expect(parse({ roomId })).toEqual({ ok: false, error: 'roomId' });
    });

    it('should reject the roomId when it is missing', () => {
        expect(parse({})).toEqual({ ok: false, error: 'roomId' });
    });

    it('should default the identifier to NAME when it is absent', () => {
        expect(parse({ roomId: '7' })).toEqual(validFor('NAME'));
    });

    it.each(['NAME', 'REGISTRATION_NUMBER', 'LOGIN'])('should accept the identifier %s verbatim', (identifier) => {
        expect(parse({ roomId: '7', identifier })).toEqual(validFor(identifier));
    });

    it('should reject an unknown identifier instead of substituting one', () => {
        expect(parse({ roomId: '7', identifier: 'EMAIL' })).toEqual({ ok: false, error: 'identifier' });
    });

    it('should report the roomId error before the identifier error', () => {
        expect(parse({ roomId: '0', identifier: 'EMAIL' })).toEqual({ ok: false, error: 'roomId' });
    });

    it.each([
        ['empty', ''],
        ['garbage', 'soon'],
    ])('should default the seconds to 20 when they are %s', (_case, seconds) => {
        expect(parse({ roomId: '7', seconds })).toEqual(validFor('NAME'));
    });

    it('should default the seconds to 20 when they are absent', () => {
        expect(parse({ roomId: '7' })).toEqual(validFor('NAME'));
    });

    it.each([
        ['3', 5],
        ['601', 600],
        ['20.4', 20],
        ['5', 5],
        ['600', 600],
        ['30', 30],
    ])('should clamp %s seconds to %i', (seconds, expected) => {
        expect(parse({ roomId: '7', seconds })).toEqual(validFor('NAME', expected));
    });
});

describe('clampSeconds', () => {
    it.each([
        [SECONDS_MIN, SECONDS_MIN],
        [SECONDS_MAX, SECONDS_MAX],
        [SECONDS_DEFAULT, SECONDS_DEFAULT],
        [4, SECONDS_MIN],
        [601, SECONDS_MAX],
        [20.4, 20],
        [19.5, 20],
        [-30, SECONDS_MIN],
    ])('should map %i to %i', (value, expected) => {
        expect(clampSeconds(value)).toBe(expected);
    });

    it('should fall back to the default for a value that is not a number', () => {
        expect(clampSeconds(Number.NaN)).toBe(SECONDS_DEFAULT);
    });
});

describe('isValidSeconds', () => {
    it.each([SECONDS_MIN, SECONDS_DEFAULT, SECONDS_MAX])('should accept %i', (value) => {
        expect(isValidSeconds(value)).toBe(true);
    });

    it.each([[SECONDS_MIN - 1], [SECONDS_MAX + 1], [Number.NaN], [Number.POSITIVE_INFINITY]])('should reject %i', (value) => {
        expect(isValidSeconds(value)).toBe(false);
    });
});

describe('toPositiveInteger', () => {
    it.each([
        ['12', 12],
        ['1', 1],
        ['007', 7],
        ['0', undefined],
        ['-3', undefined],
        ['abc', undefined],
        ['12abc', undefined],
        ['9007199254740991', 9007199254740991],
        ['9007199254740993', undefined],
        ['', undefined],
        [undefined, undefined],
        [null, undefined],
    ])('should map %j to %j', (value, expected) => {
        expect(toPositiveInteger(value)).toBe(expected);
    });

    it('should tolerate whitespace around an otherwise valid value', () => {
        expect(toPositiveInteger(' 12 ')).toBe(12);
    });

    it('should reject a value with more digits than a number can hold', () => {
        expect(toPositiveInteger('1'.repeat(400))).toBeUndefined();
    });
});
