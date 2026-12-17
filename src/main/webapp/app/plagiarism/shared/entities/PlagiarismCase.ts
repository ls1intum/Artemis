import dayjs from 'dayjs/esm';
import { PlagiarismSubmission } from 'app/plagiarism/shared/entities/PlagiarismSubmission';
import { PlagiarismVerdict } from 'app/plagiarism/shared/entities/PlagiarismVerdict';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';

export interface PlagiarismCase {
    id: number;
    exercise?: PlagiarismCaseExercise;
    post?: PlagiarismCasePostSummary;
    plagiarismSubmissions?: PlagiarismSubmission[];
    plagiarismSubmissionCount?: number;
    student?: PlagiarismCaseUser;
    verdict?: PlagiarismVerdict;
    verdictDate?: dayjs.Dayjs;
    verdictMessage?: string;
    verdictBy?: PlagiarismCaseUser;
    verdictPointDeduction?: number;
    createdByContinuousPlagiarismControl?: boolean;
    hasStudentAnswer?: boolean;
}

export interface PlagiarismCaseDTO {
    id: number;
    verdict?: PlagiarismVerdict;
    studentId?: number;
}

/**
 * The score-relevant information of a plagiarism case. A team case is resolved to one entry per team member.
 */
export interface PlagiarismCaseScoreDTO {
    studentId: number;
    exerciseId: number;
    verdict?: PlagiarismVerdict;
    pointDeduction?: number;
}

export interface PlagiarismCaseUser {
    id?: number;
    login?: string;
    name?: string;
    visibleRegistrationNumber?: string;
}

export interface PlagiarismCaseExercise {
    id?: number;
    title?: string;
    shortName?: string;
    type?: ExerciseType;
    dueDate?: dayjs.Dayjs;
    courseId?: number;
    courseTitle?: string;
    examId?: number;
    examTitle?: string;
    continuousPlagiarismControlPlagiarismCaseStudentResponsePeriod?: number;
}

export interface PlagiarismCasePostSummary {
    id?: number;
    creationDate?: dayjs.Dayjs;
}

export interface PlagiarismCaseVerdictResponse {
    verdict?: PlagiarismVerdict;
    verdictDate?: dayjs.Dayjs;
    verdictMessage?: string;
    verdictBy?: PlagiarismCaseUser;
    verdictPointDeduction?: number;
}
