import { Service, inject } from '@angular/core';
import { User } from 'app/account/user/user.model';
import { MODULE_FEATURE_PASSKEY } from 'app/app.constants';
import { SetupPasskeyNudgeDialogComponent } from 'app/core/user-nudges/setup-passkey/setup-passkey-nudge-dialog.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { UserNudgeService } from 'app/core/user-nudges/user-nudge-service.model';
import { EARLIEST_SETUP_PASSKEY_REMINDER_DATE_LOCAL_STORAGE_KEY, LocalStorageService } from 'app/foundation/service/local-storage.service';

@Service()
export class SetupPasskeyNudgeService implements UserNudgeService {
    private readonly profileService = inject(ProfileService);
    private readonly localStorageService = inject(LocalStorageService);

    readonly id = 'setup-passkey';
    readonly component = SetupPasskeyNudgeDialogComponent;

    shouldDisplay(user: User): boolean {
        const earliestReminderDate = this.localStorageService.retrieveDate(EARLIEST_SETUP_PASSKEY_REMINDER_DATE_LOCAL_STORAGE_KEY);
        return (
            this.profileService.isModuleFeatureActive(MODULE_FEATURE_PASSKEY) && user.askToSetupPasskey === true && (!earliestReminderDate || new Date() >= earliestReminderDate)
        );
    }
}
