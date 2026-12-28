import { PyrisActivity } from 'app/openapi/model/pyris-activity';

export enum IrisRunState {
    RUNNING = 'RUNNING',
    FINISHED = 'FINISHED',
    FAILED = 'FAILED',
}

export enum IrisActivityState {
    RUNNING = 'RUNNING',
    FINISHED = 'FINISHED',
    FAILED = 'FAILED',
}

export type IrisActivityItem = PyrisActivity;

export interface IrisStatusError {
    message?: string;
    code?: string;
}
