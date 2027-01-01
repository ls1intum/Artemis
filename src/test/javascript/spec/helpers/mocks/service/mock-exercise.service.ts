import { of } from 'rxjs';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { EntityArrayResponseType, EntityResponseType } from 'app/exercise/services/exercise.service';
import { convertDateFromClient } from 'app/foundation/util/date.utils';

export class MockExerciseService {
    find(exerciseId: number) {
        return of({ id: exerciseId } as Exercise);
    }

    findForStaff(exerciseId: number) {
        return of({ id: exerciseId } as Exercise);
    }

    findForExamManagement(exerciseId: number) {
        return of({ id: exerciseId } as Exercise);
    }

    getUpcomingExercises() {
        return of([{ id: 1 } as Exercise, { id: 2 } as Exercise]);
    }

    static convertExerciseFromClient<E extends Exercise>(exercise: E): Exercise {
        return exercise;
    }

    static convertExerciseArrayDatesFromServer<E extends Exercise, EART extends EntityArrayResponseType>(res: EART): EART {
        return res;
    }

    static convertExerciseCategoryArrayFromServer<E extends Exercise, EART extends EntityArrayResponseType>(res: EART): EART {
        return res;
    }

    static convertExerciseResponseDatesFromServer<ERT extends EntityResponseType>(res: ERT): ERT {
        return res;
    }

    static convertExerciseDatesFromClient<E extends Exercise>(exercise: E): E {
        return Object.assign({}, exercise, {
            releaseDate: convertDateFromClient(exercise.releaseDate),
            dueDate: convertDateFromClient(exercise.dueDate),
            assessmentDueDate: convertDateFromClient(exercise.assessmentDueDate),
        });
    }

    static convertExerciseCategoriesFromServer<ERT extends EntityResponseType>(res: ERT): ERT {
        return res;
    }

    setBonusPointsConstrainedByIncludedInOverallScore(exercise: Exercise) {
        return exercise;
    }

    checkPermission<ERT extends EntityResponseType>(res: ERT): ERT {
        return res;
    }

    static stringifyExerciseCategories(exercise: Exercise) {
        return exercise;
    }

    processExerciseEntityResponse(exerciseRes: EntityResponseType): EntityResponseType {
        return exerciseRes;
    }

    processExerciseEntityArrayResponse(exerciseResArray: EntityArrayResponseType): EntityArrayResponseType {
        return exerciseResArray;
    }
}
