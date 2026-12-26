import dayjs from 'dayjs/esm';
import { CourseForImportDTO } from 'app/course/shared/entities/course.model';

export enum CourseRequestStatus {
    PENDING = 'PENDING',
    ACCEPTED = 'ACCEPTED',
    REJECTED = 'REJECTED',
}

/**
 * Lightweight requester information for course request display.
 */
export interface CourseRequestRequester {
    id?: number;
    login?: string;
    name?: string;
    email?: string;
}

/**
 * A course in which the requester of a course request is an instructor.
 */
export interface CourseRequestInstructorCourse {
    id: number;
    title?: string;
    shortName?: string;
    semester?: string;
    /** A test course cannot be the previous instance of a requested course. */
    testCourse?: boolean;
}

/**
 * Fields shared between the outgoing create/update payload and the incoming server representation. Kept apart
 * from the two so each can give startDate, endDate and semester their own optionality.
 */
interface CourseRequestCommon {
    title: string;
    shortName: string;
    testCourse: boolean;
    gradeRelevant: boolean;
    /** Whether accepting the request also creates a test course next to the requested course. */
    additionalTestCourse: boolean;
    /** The earlier instance of the same recurring course, if there is one. A test course has none. */
    previousCourseId?: number;
    reason: string;
}

/**
 * The create/update payload. The form guarantees startDate, endDate and semester, so they are required here.
 * The server rejects a payload that omits any of them, so leaving them optional would only let a programmatic
 * caller build a request that cannot succeed.
 */
export interface BaseCourseRequest extends CourseRequestCommon {
    startDate: dayjs.Dayjs;
    endDate: dayjs.Dayjs;
    semester: string;
}

/**
 * The server's representation of a course request. startDate, endDate and semester stay optional: a request
 * created before the three fields became mandatory can still arrive without them.
 */
export interface CourseRequest extends CourseRequestCommon {
    id?: number;
    startDate?: dayjs.Dayjs;
    endDate?: dayjs.Dayjs;
    semester?: string;
    status?: CourseRequestStatus;
    createdDate?: dayjs.Dayjs;
    processedDate?: dayjs.Dayjs;
    decisionReason?: string;
    requester?: CourseRequestRequester;
    createdCourseId?: number;
    instructorCourseCount?: number;
    /** The courses behind {@link instructorCourseCount}; absent when the requester instructs none. */
    instructorCourses?: CourseRequestInstructorCourse[];
}

export interface CourseRequestsAdminOverview {
    pendingRequests: CourseRequest[];
    decidedRequests: CourseRequest[];
    totalDecidedCount: number;
}

/**
 * A course the requester can name as the previous instance of the requested course.
 */
export interface PreviousCourseOption {
    id: number;
    label: string;
}

/**
 * Turns a course into the option of the previous course select.
 *
 * @param course the course, as the server lists it
 * @returns the option, labelled with the title and the semester of the course
 */
export function toPreviousCourseOption(course: { id: number; title?: string; semester?: string }): PreviousCourseOption {
    const title = course.title ?? String(course.id);
    return { id: course.id, label: course.semester ? `${title} (${course.semester})` : title };
}

/**
 * Turns the courses of a search result into the options of the previous course select. Test courses are left out, because a test course
 * is not an instance of a recurring course.
 *
 * @param courses the courses, as the server lists them
 * @param excludedCourseId a course that is not offered, e.g. the course whose previous instance is chosen
 */
export function toPreviousCourseOptions(courses: CourseForImportDTO[] | undefined, excludedCourseId?: number): PreviousCourseOption[] {
    return (courses ?? [])
        .filter((course): course is CourseForImportDTO & { id: number } => course.id !== undefined && course.id !== excludedCourseId && !course.testCourse)
        .map(toPreviousCourseOption);
}

/**
 * The error keys of the server that the alert service already explains, so the components add no generic message to them.
 */
export const COURSE_REQUEST_ALERTED_ERROR_KEYS: readonly string[] = [
    'courseRequestTestCourseShortNameExists',
    'courseRequestTestCourseTitleTooLong',
    'courseRequestTestCourseWithPreviousCourse',
    'courseRequestPreviousCourseIsTestCourse',
    'courseRequestPreviousCourseNotEarlier',
];
