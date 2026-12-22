import dayjs from 'dayjs/esm';
import { DateFormat } from 'app/foundation/pipes/artemis-date.pipe';

/**
 * The format of the end of an answer window shown next to a reference moment: the time alone when the end falls on the
 * same day, so that a window closing tonight reads "until 23:35", else the date with the time, so that a window closing
 * on a later day is not read as closing today.
 * @param end the end of the window, if it has one
 * @param reference the moment the end is read against, usually the current time
 */
export function windowEndFormat(end: dayjs.Dayjs | undefined, reference: dayjs.Dayjs): DateFormat {
    return end?.isSame(reference, 'day') ? 'time' : 'short';
}
