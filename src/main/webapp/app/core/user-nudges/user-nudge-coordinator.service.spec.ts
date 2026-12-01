import { beforeEach, describe, expect, it } from 'vitest';
import { computed, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { AccountService } from 'app/core/auth/account.service';
import { User } from 'app/account/user/user.model';
import { UserNudgeService } from 'app/core/user-nudges/user-nudge-service.model';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';
import { PersonalVcsAccessTokenNudgeService } from 'app/core/user-nudges/personal-vcs-access-token/personal-vcs-access-token-nudge.service';
import { SetupPasskeyNudgeService } from 'app/core/user-nudges/setup-passkey/setup-passkey-nudge.service';

class FirstNudgeComponent {}
class SecondNudgeComponent {}

describe('UserNudgeCoordinatorService', () => {
    const userIdentity = signal<User | undefined>(undefined);
    const authenticated = computed(() => !!userIdentity());
    let coordinator: UserNudgeCoordinatorService;

    const firstNudge: UserNudgeService = {
        id: 'first',
        component: FirstNudgeComponent,
        shouldDisplay: () => true,
    };
    const secondNudge: UserNudgeService = {
        id: 'second',
        component: SecondNudgeComponent,
        shouldDisplay: () => true,
    };

    beforeEach(() => {
        userIdentity.set(undefined);
        TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useValue: { userIdentity, authenticated } },
                { provide: SetupPasskeyNudgeService, useValue: firstNudge },
                { provide: PersonalVcsAccessTokenNudgeService, useValue: secondNudge },
            ],
        });
        coordinator = TestBed.inject(UserNudgeCoordinatorService);
    });

    it('selects the first applicable nudge in registry order', () => {
        userIdentity.set({ id: 1, login: 'student' } as User);

        expect(coordinator.activeNudge()).toBe(firstNudge);
    });

    it('keeps nudges dismissed when user details are refreshed', () => {
        userIdentity.set({ id: 1, login: 'student' } as User);

        coordinator.dismissActiveNudge();
        userIdentity.set({ id: 1, login: 'student', imageUrl: 'new-image' } as User);

        expect(coordinator.activeNudge()).toBeUndefined();
    });

    it('evaluates the registry again after logout and a later login', () => {
        userIdentity.set({ id: 1, login: 'student' } as User);
        coordinator.dismissActiveNudge();

        userIdentity.set(undefined);
        userIdentity.set({ id: 1, login: 'student' } as User);

        expect(coordinator.activeNudge()).toBe(firstNudge);
    });
});
