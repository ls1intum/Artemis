/**
 * The links of a course to other courses.
 */
export interface CourseLinks {
    /** The series of the recurring course this course is an instance of. Absent if the course is in no series. */
    seriesId?: number;
    /** The course this test course exists for. Only set on test courses. */
    mainCourseId?: number;
    /** The previous instance in the series, derived by the server from the start dates. Absent for the first instance. */
    previousCourseId?: number;
}
