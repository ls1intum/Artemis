import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { IrisChatMode } from 'app/openapi/model/iris-chat-mode';

export enum ChatServiceMode {
    TEXT_EXERCISE = 'TEXT_EXERCISE_CHAT',
    PROGRAMMING_EXERCISE = 'PROGRAMMING_EXERCISE_CHAT',
    COURSE = 'COURSE_CHAT',
    LECTURE = 'LECTURE_CHAT',
    TUTOR_SUGGESTION = 'TUTOR_SUGGESTION',
}

/** The values of {@link ChatServiceMode} as they arrive from the server: the generated chat modes are string literals, not enum members. */
export type IrisSessionMode = `${ChatServiceMode}`;

/** The exercise types that have an Iris chat, and the chat mode each of them opens. To add Iris support for a new exercise type, add a single entry here. */
export const EXERCISE_TYPE_TO_CHAT_MODE: Record<string, IrisChatMode> = {
    [ExerciseType.TEXT]: ChatServiceMode.TEXT_EXERCISE,
    [ExerciseType.PROGRAMMING]: ChatServiceMode.PROGRAMMING_EXERCISE,
};

export interface SessionContext {
    mode: IrisSessionMode;
    entityId: number;
    entityName?: string;
}

/**
 * Structural equality for session contexts. Ignores `entityName` so a route-derived context
 * (no name) and a dropdown-picked context (with name) compare equal when they target the
 * same `mode + entityId`.
 */
export function sameSessionContext(a: SessionContext | undefined, b: SessionContext | undefined): boolean {
    if (a === b) return true;
    if (!a || !b) return false;
    return a.mode === b.mode && a.entityId === b.entityId;
}
