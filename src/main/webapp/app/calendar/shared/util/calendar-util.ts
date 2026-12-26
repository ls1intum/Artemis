import { IconProp } from '@fortawesome/fontawesome-svg-core';
import { faChalkboardUser } from '@fortawesome/free-solid-svg-icons/faChalkboardUser';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faDiagramProject } from '@fortawesome/free-solid-svg-icons/faDiagramProject';
import { faFileArrowUp } from '@fortawesome/free-solid-svg-icons/faFileArrowUp';
import { faFont } from '@fortawesome/free-solid-svg-icons/faFont';
import { faGraduationCap } from '@fortawesome/free-solid-svg-icons/faGraduationCap';
import { faKeyboard } from '@fortawesome/free-solid-svg-icons/faKeyboard';
import { faPersonChalkboard } from '@fortawesome/free-solid-svg-icons/faPersonChalkboard';
import { CalendarEventType } from 'app/openapi/model/calendar-event-type';

const eventTypeIconMap: Record<CalendarEventType, IconProp> = {
    ['LECTURE']: faChalkboardUser,
    ['TUTORIAL']: faPersonChalkboard,
    ['EXAM']: faGraduationCap,
    ['QUIZ_EXERCISE']: faCheckDouble,
    ['TEXT_EXERCISE']: faFont,
    ['MODELING_EXERCISE']: faDiagramProject,
    ['PROGRAMMING_EXERCISE']: faKeyboard,
    ['FILE_UPLOAD_EXERCISE']: faFileArrowUp,
};

export function getIconForEventType(type: CalendarEventType): IconProp {
    return eventTypeIconMap[type];
}

export function getWeekdayNameKeys(): string[] {
    return [
        'global.weekdays.mondayShort',
        'global.weekdays.tuesdayShort',
        'global.weekdays.wednesdayShort',
        'global.weekdays.thursdayShort',
        'global.weekdays.fridayShort',
        'global.weekdays.saturdayShort',
        'global.weekdays.sundayShort',
    ];
}

export enum CalendarEventFilterOption {
    ExamEvents = 'examEvents',
    LectureEvents = 'lectureEvents',
    TutorialEvents = 'tutorialEvents',
    ExerciseEvents = 'exerciseEvents',
}

const eventTypeToColorClassMap: Record<CalendarEventType, string> = {
    ['EXAM']: 'var(--category-amber)',
    ['LECTURE']: 'var(--category-sky)',
    ['TUTORIAL']: 'var(--category-teal)',
    ['TEXT_EXERCISE']: 'var(--category-indigo)',
    ['MODELING_EXERCISE']: 'var(--category-indigo)',
    ['PROGRAMMING_EXERCISE']: 'var(--category-indigo)',
    ['FILE_UPLOAD_EXERCISE']: 'var(--category-indigo)',
    ['QUIZ_EXERCISE']: 'var(--category-indigo)',
};

/** The fill of an event. It is a bit darker than the category color, so that the small white label can be read in both themes. */
export function getColorForEventType(type: CalendarEventType): string {
    return `color-mix(in srgb, ${eventTypeToColorClassMap[type]} 90%, var(--shadow-color))`;
}
