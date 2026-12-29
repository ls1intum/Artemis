import { Service, inject } from '@angular/core';
import { newExerciseModel } from 'app/course/shared/entities/course-content-response.dto';
import { SubmissionVersion } from 'app/exam/shared/entities/submission-version.model';
import { exerciseTypeByValue } from 'app/exercise/shared/util/enum-by-value.util';
import { SubmissionApi } from 'app/openapi/api/submission-api';
import { SubmissionVersion as SubmissionVersionResponse } from 'app/openapi/model/submission-version';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import dayjs from 'dayjs/esm';
import { Observable } from 'rxjs';
import { map } from 'rxjs/operators';

@Service()
export class SubmissionVersionService {
    private readonly submissionApi = inject(SubmissionApi);

    /**
     * Find all submission versions for a given submission id.
     * This works because every participation has exactly one submission for all exercise types that support submission versions.
     * @param submissionId the id of the submission
     */
    findAllSubmissionVersionsOfSubmission(submissionId: number): Observable<SubmissionVersion[]> {
        return this.submissionApi.getSubmissionVersions(submissionId).pipe(map((dtos) => dtos.map(submissionVersionFromResponse)));
    }
}

function submissionVersionFromResponse(dto: SubmissionVersionResponse): SubmissionVersion {
    const { id, participation } = dto.submission;
    const exercise = participation?.exercise;
    return {
        id: dto.id,
        createdDate: dayjs(dto.createdDate),
        content: dto.content,
        submission: {
            id,
            participation: participation && {
                id: participation.id,
                exercise: exercise?.type && hydrate(newExerciseModel(exerciseTypeByValue[exercise.type]), { id: exercise.id }),
            },
        },
    };
}
