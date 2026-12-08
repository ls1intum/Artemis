/**
 * Sent to an assessor who lost the lock of an assessment, because another user cancelled it or took it over.
 */
export interface AssessmentLockLostDTO {
    /** The submission the assessor had open. */
    submissionId: number;
    /** The result of the assessor that was released or taken over; absent if unknown. */
    resultId?: number;
}
