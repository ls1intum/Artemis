import { PlagiarismStatus } from './PlagiarismStatus';
import { PlagiarismSubmission } from './PlagiarismSubmission';
import { PlagiarismMatch } from './PlagiarismMatch';

/**
 * Pair of compared student submissions whose similarity is above a certain threshold.
 *
 * Instantiated and/or deserialized from server data; fields are populated after construction, hence the definite-assignment (!) markers.
 */
export class PlagiarismComparison {
    /**
     * Unique identifier of the comparison.
     */
    id!: number;

    /**
     * First submission involved in this comparison.
     */
    submissionA!: PlagiarismSubmission;

    /**
     * Second submission involved in this comparison.
     */
    submissionB!: PlagiarismSubmission;

    /**
     * List of matches between both submissions involved in this comparison.
     */
    matches?: PlagiarismMatch[];

    /**
     * Similarity of the compared submissions in percentage (between 0 and 100).
     */
    similarity!: number;

    /**
     * Status of this submission comparison. Undefined when the server has no status stored for the comparison.
     */
    status?: PlagiarismStatus;
}

/**
 * Comparison as the split view loads it. The server sends a comparison without a submission it cannot read, so either side may be missing.
 */
export interface PlagiarismSplitViewComparison {
    id: number;
    submissionA?: PlagiarismSubmission;
    submissionB?: PlagiarismSubmission;
    matches?: PlagiarismMatch[];
    similarity: number;
    status?: PlagiarismStatus;
}

export interface PlagiarismComparisonSummary {
    id: number;
    similarity: number;
    /** Undefined when the server has no status stored for the comparison. */
    status?: PlagiarismStatus;
}
