import { Service } from '@angular/core';
import { User } from 'app/account/user/user.model';
import { PersonalVcsAccessTokenNudgeComponent } from 'app/core/user-nudges/personal-vcs-access-token/personal-vcs-access-token-nudge.component';
import { UserNudgeService } from 'app/core/user-nudges/user-nudge-service.model';

@Service()
export class PersonalVcsAccessTokenNudgeService implements UserNudgeService {
    readonly id = 'personal-vcs-access-token';
    readonly component = PersonalVcsAccessTokenNudgeComponent;

    shouldDisplay(user: User): boolean {
        return !!user.vcsAccessTokenExpiryDate;
    }
}
