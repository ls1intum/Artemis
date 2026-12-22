/** What the section navigation shows about a section of a form. */
export type FormSectionStatus = {
    /** Translation key of the title, and the id of the heading. */
    title: string;
    valid: boolean;
    empty?: boolean;
};

/** The translation key of the title of a section of an exercise form. */
export const formSectionKey = (section: string): string => `artemisApp.exercise.form.sections.${section}`;
