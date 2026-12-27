import diff from 'html-diff-ts';

/**
 * Marks the differences between two rendered problem statements.
 *
 * @param outdated the HTML of the previous revision
 * @param updated the HTML of the current revision
 * @returns the current revision with the removed and the added parts
 */
export function compareStatements(outdated: string, updated: string): string {
    const body = new DOMParser().parseFromString(diff(outdated, updated), 'text/html').body;
    // A changed diagram is shown only once, in its current form.
    body.querySelectorAll('.artemis-diagram del').forEach((diagram) => diagram.remove());
    return body.innerHTML;
}
