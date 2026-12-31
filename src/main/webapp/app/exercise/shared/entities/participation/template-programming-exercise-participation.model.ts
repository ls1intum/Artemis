import { Participation, ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { BuildDownloadsWarning } from 'app/programming/shared/entities/build-downloads-warning.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

export class TemplateProgrammingExerciseParticipation extends Participation {
    public programmingExercise?: ProgrammingExercise;
    public repositoryUri?: string;
    public buildPlanId?: string;
    public buildPlanUrl?: string;
    /** What the latest build downloaded although the Docker image does not contain it. */
    public buildDownloads?: BuildDownloadsWarning;

    constructor() {
        super(ParticipationType.TEMPLATE);
    }
}
