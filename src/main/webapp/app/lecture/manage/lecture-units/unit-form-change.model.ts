import { FormGroup } from '@angular/forms';

/**
 * A change in the form of a content item that is edited in place and saved automatically.
 */
export interface UnitFormChange<T> {
    /** The whole form, as the save request needs it. */
    data: T;
    /** Save right away, as for a choice such as the release date; typed text is saved after a pause instead. */
    immediate: boolean;
    /** Whether the form can be saved as it is; an invalid form waits until it is corrected. */
    valid: boolean;
}

/** Whether the form of a new content item holds anything the user entered, which leaving it would lose. */
export function hasFormInput(form: FormGroup): boolean {
    return Object.values(form.getRawValue()).some((value) => (Array.isArray(value) ? value.length > 0 : !!value));
}
