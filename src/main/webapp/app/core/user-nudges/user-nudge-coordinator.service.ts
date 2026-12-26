import { Service, computed, inject, linkedSignal } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { PersonalVcsAccessTokenNudgeService } from 'app/core/user-nudges/personal-vcs-access-token/personal-vcs-access-token-nudge.service';
import { SetupPasskeyNudgeService } from 'app/core/user-nudges/setup-passkey/setup-passkey-nudge.service';
import { UserNudgeService } from 'app/core/user-nudges/user-nudge-service.model';
import { User } from 'app/account/user/user.model';

/** Selects at most one nudge registered in nudgeServiceQueue when a user signs in. */
@Service()
export class UserNudgeCoordinatorService {
    private readonly accountService = inject(AccountService);
    private readonly setupPasskeyNudgeService = inject(SetupPasskeyNudgeService);
    private readonly personalVcsAccessTokenNudgeService = inject(PersonalVcsAccessTokenNudgeService);
    private readonly nudgeDismissed = linkedSignal({ source: this.accountService.authenticated, computation: () => false });

    private readonly nudgeServiceQueue: readonly UserNudgeService[] = [this.personalVcsAccessTokenNudgeService, this.setupPasskeyNudgeService];

    readonly activeNudge = computed(() => {
        const user = this.accountService.userIdentity();
        return user && !this.nudgeDismissed() ? this.getFirstServiceForWhichNudgeShouldBeDisplayed(user) : undefined;
    });

    private getFirstServiceForWhichNudgeShouldBeDisplayed(user: User): UserNudgeService | undefined {
        return this.nudgeServiceQueue.find((nudge) => nudge.shouldDisplay(user));
    }

    dismissActiveNudge(): void {
        this.nudgeDismissed.set(true);
    }
}
