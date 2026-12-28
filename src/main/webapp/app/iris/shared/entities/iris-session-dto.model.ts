import { IrisSessionMode } from 'app/iris/shared/entities/iris-session-context.model';

export interface IrisSessionDTO {
    id: number;
    title?: string;
    creationDate: string;
    lastActivityDate?: string;
    mode: IrisSessionMode;
    entityId: number;
    entityName?: string;
}
