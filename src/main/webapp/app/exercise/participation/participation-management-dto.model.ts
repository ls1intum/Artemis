import dayjs from 'dayjs/esm';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { assessmentTypeByValue } from 'app/exercise/shared/util/enum-by-value.util';
import { convertDateStringFromServer } from 'app/foundation/util/date.utils';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { CorrectionRoundResult } from 'app/openapi/model/correction-round-result';
import { ParticipationManagement } from 'app/openapi/model/participation-management';

/**
 * One manual result of the participation's latest submission, with the correction round it belongs to. The assessment
 * actions are rendered per round and need an entry per round, not only the newest result.
 */
export interface CorrectionRoundResultDTO extends Omit<CorrectionRoundResult, 'assessmentType' | 'completionDate'> {
    assessmentType?: AssessmentType;
    completionDate?: dayjs.Dayjs;
}

/** A row of the participation table. The result fields describe the newest result of the latest submission. */
export interface ParticipationManagementDTO extends Omit<
    ParticipationManagement,
    'initializationDate' | 'individualDueDate' | 'completionDate' | 'assessmentType' | 'correctionRoundResults'
> {
    initializationDate?: dayjs.Dayjs;
    individualDueDate?: dayjs.Dayjs;
    completionDate?: dayjs.Dayjs;
    assessmentType?: AssessmentType;
    correctionRoundResults?: CorrectionRoundResultDTO[];
}

export function participationRowFromResponse(dto: ParticipationManagement): ParticipationManagementDTO {
    return cloneWith(dto, {
        initializationDate: convertDateStringFromServer(dto.initializationDate),
        individualDueDate: convertDateStringFromServer(dto.individualDueDate),
        completionDate: convertDateStringFromServer(dto.completionDate),
        assessmentType: dto.assessmentType && assessmentTypeByValue[dto.assessmentType],
        correctionRoundResults: dto.correctionRoundResults?.map((result) =>
            cloneWith(result, {
                completionDate: convertDateStringFromServer(result.completionDate),
                assessmentType: result.assessmentType && assessmentTypeByValue[result.assessmentType],
            }),
        ),
    });
}
