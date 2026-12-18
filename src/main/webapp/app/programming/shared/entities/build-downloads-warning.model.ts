/**
 * What the latest build of a template or solution repository downloaded although the Docker image does not contain it. The server removes it again once a later build of
 * the repository downloads nothing.
 */
export interface BuildDownloadsWarning {
    dockerImage: string;
    megabytes: number;
    /** The kinds of dependencies that were downloaded, absent if the build agent could not classify the download. */
    kinds?: string[];
    /** The downloaded dependencies as the instructor knows them, or the amount if they could not be classified. */
    details: string;
}
