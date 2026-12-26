import { Service, inject } from '@angular/core';
import { User } from 'app/account/user/user.model';
import { PersonalVcsAccessTokenNudgeComponent } from 'app/core/user-nudges/personal-vcs-access-token/personal-vcs-access-token-nudge.component';
import { UserNudgeService } from 'app/core/user-nudges/user-nudge-service.model';

import { EARLIEST_PERSONAL_VCS_ACCESS_TOKEN_REMINDER_DATE_LOCAL_STORAGE_KEY, LocalStorageService } from 'app/foundation/service/local-storage.service';

@Service()
export class PersonalVcsAccessTokenNudgeService implements UserNudgeService {
    private readonly localStorageService = inject(LocalStorageService);

    readonly id = 'personal-vcs-access-token';
    readonly component = PersonalVcsAccessTokenNudgeComponent;

    shouldDisplay(user: User): boolean {
        const earliestReminderDate = this.localStorageService.retrieveDate(EARLIEST_PERSONAL_VCS_ACCESS_TOKEN_REMINDER_DATE_LOCAL_STORAGE_KEY);
        return !!user.vcsAccessTokenExpiryDate && (!earliestReminderDate || new Date() >= earliestReminderDate);
    }
}
