import { Signal, linkedSignal } from '@angular/core';

/** Show an advanced field while correcting it, including after the first valid keystroke. Switching modes resets the disclosure. */
export function showAdvancedField(simpleMode: Signal<boolean>, needsCorrection: () => boolean): Signal<boolean> {
    return linkedSignal({
        source: () => ({ simple: simpleMode(), invalid: simpleMode() && needsCorrection() }),
        computation: (current, previous) => !current.simple || current.invalid || !!(previous?.source.simple && previous.value),
    });
}
