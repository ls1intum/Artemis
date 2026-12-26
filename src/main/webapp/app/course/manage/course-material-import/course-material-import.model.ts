/**
 * Options for importing course material.
 */
export interface CourseMaterialImportOptions {
    importExercises: boolean;
    importLectures: boolean;
    importExams: boolean;
    importCompetencies: boolean;
    importTutorialGroups: boolean;
    importFaqs: boolean;
}

/**
 * DTO for importing course material from another course.
 */
export interface CourseMaterialImportOptionsDTO extends CourseMaterialImportOptions {
    sourceCourseId: number;
}

/**
 * Result of a course material import operation.
 */
export interface CourseMaterialImportResultDTO {
    exercisesImported: number;
    lecturesImported: number;
    examsImported: number;
    competenciesImported: number;
    tutorialGroupsImported: number;
    faqsImported: number;
    /** Absent when nothing failed, because the server omits empty collections. */
    errors?: string[];
}

export interface CompletedCourseMaterialImport {
    targetCourseId: number;
    result: CourseMaterialImportResultDTO;
}

/** The management destinations for material that an import actually copied. */
export function importedCourseSections(result: CourseMaterialImportResultDTO) {
    return [
        { path: 'exercises', label: 'exercises', count: result.exercisesImported },
        { path: 'lectures', label: 'lectures', count: result.lecturesImported },
        { path: 'exams', label: 'exams', count: result.examsImported },
        { path: 'competency-management', label: 'competencies', count: result.competenciesImported },
        { path: 'tutorial-groups', label: 'tutorialGroups', count: result.tutorialGroupsImported },
        { path: 'faqs', label: 'faqs', count: result.faqsImported },
    ].filter((section) => section.count > 0);
}

/**
 * Creates default import options with all options set to false.
 */
export function createDefaultImportOptions(): CourseMaterialImportOptions {
    return {
        importExercises: false,
        importLectures: false,
        importExams: false,
        importCompetencies: false,
        importTutorialGroups: false,
        importFaqs: false,
    };
}
