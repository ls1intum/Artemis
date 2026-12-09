import { Type } from '@angular/core';
import { User } from 'app/account/user/user.model';

/** A service exposing a component displaying a user nudge and whether the nudge should be displayed . */
export interface UserNudgeService {
    readonly id: string;
    readonly component: Type<unknown>;

    shouldDisplay(user: User): boolean;
}
