import { BuildDownloadsWarning } from 'app/programming/shared/entities/build-downloads-warning.model';

const STATUS_KEY = 'artemisApp.programmingExercise.status';

export interface BuildDownloadsWarningText {
    /** Translation key of the sentence that says what was downloaded. */
    messageKey: string;
    messageParams: { details: string; dockerImage: string };
    /** Translation keys of what to change, one for every kind of dependency that was downloaded. */
    remedyKeys: string[];
}

const HTML_ESCAPES: Record<string, string> = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };

/** The translation directive writes its text as HTML and the details name files of the build container, which the repository of the exercise decides. */
function escapeHtml(text: string): string {
    return text.replace(/[&<>"']/g, (character) => HTML_ESCAPES[character]);
}

/**
 * Describes what an instructor has to know about a template or solution build that downloaded dependencies the Docker image lacks, and what to change for every kind.
 *
 * @param warning what the latest build of the repository downloaded, absent if it downloaded nothing
 * @returns the translation keys and parameters, or undefined if there is nothing to warn about
 */
export function programmingExerciseBuildDownloadsWarning(warning: BuildDownloadsWarning | undefined): BuildDownloadsWarningText | undefined {
    if (!warning) {
        return undefined;
    }
    const kinds = warning.kinds ?? [];
    return {
        messageKey: `${STATUS_KEY}.buildDownloads`,
        messageParams: { details: escapeHtml(warning.details), dockerImage: escapeHtml(warning.dockerImage) },
        // Without a classification the instructor only gets the general advice, a kind that this client does not know falls back to it as well
        remedyKeys: kinds.length ? kinds.map((kind) => `${STATUS_KEY}.buildDownloadsRemedy.${kind}`) : [`${STATUS_KEY}.buildDownloadsRemedy.UNKNOWN`],
    };
}
