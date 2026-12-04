/** Transient router navigation information. Files are handed directly to the lecture list, never stored in browser history. */
export class PreparationPdfSelection {
    constructor(
        readonly courseId: number,
        readonly files: File[],
    ) {}
}
