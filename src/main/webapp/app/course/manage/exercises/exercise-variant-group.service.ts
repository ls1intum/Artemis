import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';
import dayjs from 'dayjs/esm';
import { convertDateFromClient, convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { CourseExerciseGroup, GroupTimelineField } from 'app/exercise/shared/entities/exercise/course-exercise-group.model';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseVariantGroupApi } from 'app/openapi/api/exercise-variant-group-api';
import { CreateExerciseVariantGroup } from 'app/openapi/model/create-exercise-variant-group';
import { ExerciseVariantGroup } from 'app/openapi/model/exercise-variant-group';
import { UpdateExerciseVariantGroup } from 'app/openapi/model/update-exercise-variant-group';

/** A variant group as the server sends it, with its dates as dayjs objects. */
export type ExerciseVariantGroupDTO = Omit<ExerciseVariantGroup, GroupTimelineField> & { [K in GroupTimelineField]?: dayjs.Dayjs };

/** Loads and saves the variant groups of a course and converts their dates. */
@Service()
export class ExerciseVariantGroupService {
    private readonly exerciseVariantGroupApi = inject(ExerciseVariantGroupApi);

    getGroupsForCourse(courseId: number): Observable<ExerciseVariantGroupDTO[]> {
        return this.exerciseVariantGroupApi.getExerciseVariantGroupsForCourse(courseId).pipe(map((groups) => groups.map(groupFromResponse)));
    }

    createGroup(courseId: number, group: CreateExerciseVariantGroup): Observable<ExerciseVariantGroupDTO> {
        return this.exerciseVariantGroupApi.createExerciseVariantGroup(courseId, group).pipe(map(groupFromResponse));
    }

    updateGroup(courseId: number, group: UpdateExerciseVariantGroup): Observable<ExerciseVariantGroupDTO> {
        return this.exerciseVariantGroupApi.updateExerciseVariantGroup(group.id, courseId, group).pipe(map(groupFromResponse));
    }
}

function groupFromResponse(group: ExerciseVariantGroup): ExerciseVariantGroupDTO {
    return {
        id: group.id,
        title: group.title,
        maxPoints: group.maxPoints,
        releaseDate: convertDateStringFromServer(group.releaseDate),
        startDate: convertDateStringFromServer(group.startDate),
        dueDate: convertDateStringFromServer(group.dueDate),
        assessmentDueDate: convertDateStringFromServer(group.assessmentDueDate),
        exampleSolutionPublicationDate: convertDateStringFromServer(group.exampleSolutionPublicationDate),
        exerciseIds: group.exerciseIds,
    };
}

/**
 * A group carrying everything the server needs to persist it. `title` is optional on the view model but required by
 * the payload, so callers narrow through {@link isPersistableGroup} instead of asserting with `!`.
 */
export type PersistableGroup = CourseExerciseGroup & { title: string };

/** Whether the group has the non-empty title the server requires (the edit dialog's Save button enforces this). */
export function isPersistableGroup(group: CourseExerciseGroup): group is PersistableGroup {
    return !!group.title?.trim();
}

/** Maps the edit dialog's view model to the create payload. */
export function toCreateGroupPayload(group: PersistableGroup): CreateExerciseVariantGroup {
    return {
        title: group.title,
        maxPoints: group.maxPoints,
        releaseDate: convertDateFromClient(group.releaseDate),
        startDate: convertDateFromClient(group.startDate),
        dueDate: convertDateFromClient(group.dueDate),
        assessmentDueDate: convertDateFromClient(group.assessmentDueDate),
        exampleSolutionPublicationDate: convertDateFromClient(group.exampleSolutionPublicationDate),
    };
}

/** Maps the edit dialog's view model to the update payload. The id is passed separately, so it cannot be missing. */
export function toUpdateGroupPayload(group: PersistableGroup, id: number): UpdateExerciseVariantGroup {
    return {
        id,
        title: group.title,
        maxPoints: group.maxPoints,
        releaseDate: convertDateFromClient(group.releaseDate),
        startDate: convertDateFromClient(group.startDate),
        dueDate: convertDateFromClient(group.dueDate),
        assessmentDueDate: convertDateFromClient(group.assessmentDueDate),
        exampleSolutionPublicationDate: convertDateFromClient(group.exampleSolutionPublicationDate),
    };
}

/**
 * Maps a server DTO to the client {@link CourseExerciseGroup}. Members are resolved from {@code exercisesById} since
 * the DTO carries only ids; the client-only {@code order} stays undefined.
 */
export function toCourseExerciseGroup(dto: ExerciseVariantGroupDTO, exercisesById: Map<number, Exercise>): CourseExerciseGroup {
    return {
        id: dto.id,
        title: dto.title,
        maxPoints: dto.maxPoints,
        releaseDate: dto.releaseDate,
        startDate: dto.startDate,
        dueDate: dto.dueDate,
        assessmentDueDate: dto.assessmentDueDate,
        exampleSolutionPublicationDate: dto.exampleSolutionPublicationDate,
        exercises: (dto.exerciseIds ?? []).map((id) => exercisesById.get(id)).filter((exercise): exercise is Exercise => exercise !== undefined),
    };
}
