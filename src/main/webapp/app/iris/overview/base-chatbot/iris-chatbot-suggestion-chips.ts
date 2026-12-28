import { Signal, computed } from '@angular/core';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { faBrain } from '@fortawesome/free-solid-svg-icons/faBrain';
import { faCompass } from '@fortawesome/free-solid-svg-icons/faCompass';
import { faGraduationCap } from '@fortawesome/free-solid-svg-icons/faGraduationCap';
import { ChatServiceMode } from 'app/iris/overview/services/iris-chat.service';
import { IrisSessionMode } from 'app/iris/shared/entities/iris-session-context.model';

export interface IrisSuggestionChip {
    icon: IconDefinition;
    translationKey: string;
    starterKey: string;
}

const QUIZ_COURSE_CHIP: IrisSuggestionChip = {
    icon: faBrain,
    translationKey: 'artemisApp.iris.chat.suggestions.quiz',
    starterKey: 'artemisApp.iris.chat.suggestions.quizTopicStarter',
};

const QUIZ_LECTURE_CHIP: IrisSuggestionChip = {
    icon: faBrain,
    translationKey: 'artemisApp.iris.chat.suggestions.quiz',
    starterKey: 'artemisApp.iris.chat.suggestions.quizLectureStarter',
};

const QUIZ_EXERCISE_CHIP: IrisSuggestionChip = {
    icon: faBrain,
    translationKey: 'artemisApp.iris.chat.suggestions.quiz',
    starterKey: 'artemisApp.iris.chat.suggestions.quizExerciseStarter',
};

export const COURSE_SUGGESTION_CHIPS = [
    { icon: faGraduationCap, translationKey: 'artemisApp.iris.chat.suggestions.learn', starterKey: 'artemisApp.iris.chat.suggestions.learnStarter' },
    QUIZ_COURSE_CHIP,
    { icon: faCompass, translationKey: 'artemisApp.iris.chat.suggestions.tips', starterKey: 'artemisApp.iris.chat.suggestions.tipsStarter' },
] as const satisfies readonly IrisSuggestionChip[];

export const EXERCISE_SUGGESTION_CHIPS = [
    {
        icon: faGraduationCap,
        translationKey: 'artemisApp.iris.chat.suggestions.learn',
        starterKey: 'artemisApp.iris.chat.placeholders.exercise.walkThrough',
    },
    QUIZ_EXERCISE_CHIP,
    {
        icon: faCompass,
        translationKey: 'artemisApp.iris.chat.suggestions.tips',
        starterKey: 'artemisApp.iris.chat.placeholders.exercise.testsFailing',
    },
] as const satisfies readonly IrisSuggestionChip[];

export const LECTURE_SUGGESTION_CHIPS = [
    {
        icon: faGraduationCap,
        translationKey: 'artemisApp.iris.chat.suggestions.learn',
        starterKey: 'artemisApp.iris.chat.placeholders.lecture.keyPoints',
    },
    QUIZ_LECTURE_CHIP,
    {
        icon: faCompass,
        translationKey: 'artemisApp.iris.chat.suggestions.tips',
        starterKey: 'artemisApp.iris.chat.placeholders.lecture.whereToStart',
    },
] as const satisfies readonly IrisSuggestionChip[];

export function getActiveSuggestionChips(mode: IrisSessionMode | undefined): readonly IrisSuggestionChip[] {
    switch (mode) {
        case ChatServiceMode.COURSE:
            return COURSE_SUGGESTION_CHIPS;
        case ChatServiceMode.LECTURE:
            return LECTURE_SUGGESTION_CHIPS;
        case ChatServiceMode.TEXT_EXERCISE:
        case ChatServiceMode.PROGRAMMING_EXERCISE:
            return EXERCISE_SUGGESTION_CHIPS;
        default:
            return [];
    }
}

export function createActiveSuggestionChips(currentChatMode: Signal<IrisSessionMode | undefined>) {
    return computed(() => getActiveSuggestionChips(currentChatMode()));
}
