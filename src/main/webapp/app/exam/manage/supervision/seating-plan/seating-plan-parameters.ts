/**
 * Pure parsing and validation of the parameters of a seating-plan projector URL.
 *
 * The projector window is opened with the query parameters `roomId`, `identifier` and `seconds`, and its route
 * carries `courseId` and `examId`. Reading them is validation, not layout, so it lives here instead of in the
 * component: the window only maps a result to its invalid-link state, and every rule can be tested without a
 * router.
 *
 * The identifier is never substituted. A missing one falls back to `NAME`, but an unknown one is an error: a
 * projector that silently shows a different identifier than the one on the link would be worse than one that
 * reports a broken link. The seconds are the opposite: they are a presentation preference, so an absent or
 * unparsable value falls back to the default and an out-of-range value is clamped.
 */

import type { ParamMap } from '@angular/router';
import { ExamSupervisionSeatingPlanIdentifierEnumValues } from 'app/openapi/model/exam-supervision-seating-plan';
import type { ExamSupervisionSeatingPlanIdentifierEnum } from 'app/openapi/model/exam-supervision-seating-plan';

/** Seconds per page when the projector URL names none, or names something unparsable. */
export const SECONDS_DEFAULT = 20;
/** Fastest allowed page turn. */
export const SECONDS_MIN = 5;
/** Slowest allowed page turn. */
export const SECONDS_MAX = 600;
/**
 * How often the projector views check for changed seating in the background. A student reseated at the door finds the
 * new seat within this time, at the cost of one small request per open view.
 */
export const REFRESH_MS = 15_000;

/** The validated parameters of a seating-plan projector URL. */
export interface SeatingPlanParameters {
    roomId: number;
    identifier: ExamSupervisionSeatingPlanIdentifierEnum;
    seconds: number;
}

/** The query parameter that made a projector link invalid, so the window can name it in its error state. */
export type SeatingPlanParameterError = 'roomId' | 'identifier';

/** The parse result: a value, or the parameter that is invalid. */
type SeatingPlanParametersResult = { ok: true; value: SeatingPlanParameters } | { ok: false; error: SeatingPlanParameterError };

/**
 * Reads the projector URL's query params. `ok: false` means the window shows its invalid-link state.
 *
 * `roomId` is required and must be a positive integer: falling back to another room could put the wrong room on
 * the projector. `identifier` defaults to `NAME` when absent and rejects an unknown value. `seconds` defaults to
 * {@link SECONDS_DEFAULT} when absent or unparsable and is clamped into {@link SECONDS_MIN}–{@link SECONDS_MAX}
 * otherwise.
 *
 * @param params The query parameter map of the projector route
 * @returns The validated parameters, or the first invalid parameter
 */
export function parseSeatingPlanParameters(params: ParamMap): SeatingPlanParametersResult {
    const roomId = toPositiveInteger(params.get('roomId'));
    if (roomId === undefined) {
        return { ok: false, error: 'roomId' };
    }
    const identifier = parseIdentifier(params.get('identifier'));
    if (identifier === undefined) {
        return { ok: false, error: 'identifier' };
    }
    return { ok: true, value: { roomId, identifier, seconds: parseSeconds(params.get('seconds')) } };
}

/**
 * Clamps into 5–600 and rounds to an integer; never rejects.
 *
 * The openings use this instead of the seconds input's validation, so a value the input marks as invalid still
 * opens a usable plan: `4` becomes `5`, `601` becomes `600` and a non-number becomes the default.
 *
 * @param value The requested seconds per page
 * @returns An integer from {@link SECONDS_MIN} to {@link SECONDS_MAX}, or {@link SECONDS_DEFAULT} for `NaN`
 */
export function clampSeconds(value: number): number {
    if (Number.isNaN(value)) {
        return SECONDS_DEFAULT;
    }
    return Math.min(SECONDS_MAX, Math.max(SECONDS_MIN, Math.round(value)));
}

/**
 * `false` outside 5–600, for the seconds input's invalid state.
 *
 * Unlike {@link clampSeconds} this does not correct the value; it only reports whether the current input is
 * within the allowed range, so the field can show its invalid state while the open button stays enabled.
 *
 * @param value The value currently entered in the seconds input
 * @returns Whether the value lies inside the allowed range
 */
export function isValidSeconds(value: number): boolean {
    return Number.isFinite(value) && value >= SECONDS_MIN && value <= SECONDS_MAX;
}

/**
 * Positive integer from a route or query value, otherwise `undefined`.
 *
 * The whole string has to be an unsigned integer: `Number.parseInt` would accept `12abc` as `12`, which would
 * turn a mistyped link into a working projector for a different id. Leading and trailing whitespace is tolerated
 * because it survives URL encoding unnoticed. A value beyond the safe integer range is rejected, because it would
 * be rounded to another id or become `Infinity`.
 *
 * @param value The raw route or query value
 * @returns The parsed positive integer, or `undefined` for anything else
 */
export function toPositiveInteger(value: string | null | undefined): number | undefined {
    if (value === null || value === undefined) {
        return undefined;
    }
    const trimmed = value.trim();
    if (!/^[0-9]+$/.test(trimmed)) {
        return undefined;
    }
    const parsed = Number(trimmed);
    return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : undefined;
}

/** Reads the identifier, defaulting an absent value to `NAME` and rejecting an unknown one. */
function parseIdentifier(value: string | null | undefined): ExamSupervisionSeatingPlanIdentifierEnum | undefined {
    if (value === null || value === undefined) {
        return 'NAME';
    }
    return isIdentifier(value) ? value : undefined;
}

/** Whether the raw value is one of the identifiers the server knows. */
function isIdentifier(value: string): value is ExamSupervisionSeatingPlanIdentifierEnum {
    return (ExamSupervisionSeatingPlanIdentifierEnumValues as readonly string[]).includes(value);
}

/** Reads the seconds, defaulting an absent or unparsable value and clamping a parsed one. */
function parseSeconds(value: string | null | undefined): number {
    if (value === null || value === undefined || value.trim() === '') {
        return SECONDS_DEFAULT;
    }
    const seconds = Number(value);
    return Number.isNaN(seconds) ? SECONDS_DEFAULT : clampSeconds(seconds);
}
