import { beforeEach, describe, expect, it, vi } from 'vitest';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MockDirective, MockPipe } from 'ng-mocks';
import { TranslatePipe, TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { SetupPasskeyNudgeDialogComponent } from './setup-passkey-nudge-dialog.component';
import { AccountService } from 'app/core/auth/account.service';
import { WebauthnService } from 'app/account/user/settings/credentials/passkey-settings/webauthn.service';
import { UserNudgeCoordinatorService } from 'app/core/user-nudges/user-nudge-coordinator.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { EARLIEST_SETUP_PASSKEY_REMINDER_DATE_LOCAL_STORAGE_KEY, LocalStorageService } from 'app/foundation/service/local-storage.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('SetupPasskeyNudgeDialogComponent', () => {
    let component: SetupPasskeyNudgeDialogComponent;
    let fixture: ComponentFixture<SetupPasskeyNudgeDialogComponent>;
    let localStorageService: LocalStorageService;
    const dismissActiveNudge = vi.fn();

    beforeEach(async () => {
        const storageMap = new Map<string, string>();
        vi.stubGlobal('localStorage', {
            getItem: vi.fn((key: string) => storageMap.get(key) ?? null),
            setItem: vi.fn((key: string, value: string) => storageMap.set(key, value)),
            removeItem: vi.fn((key: string) => storageMap.delete(key)),
            clear: vi.fn(() => storageMap.clear()),
        });

        await TestBed.configureTestingModule({
            imports: [SetupPasskeyNudgeDialogComponent, MockPipe(TranslatePipe), MockDirective(TranslateDirective)],
            providers: [
                { provide: AccountService, useValue: { userIdentity: signal(undefined) } },
                { provide: AlertService, useValue: { success: vi.fn() } },
                { provide: WebauthnService, useValue: { addNewPasskey: vi.fn() } },
                { provide: UserNudgeCoordinatorService, useValue: { dismissActiveNudge } },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .overrideComponent(SetupPasskeyNudgeDialogComponent, {
                remove: { imports: [TranslatePipe] },
                add: { imports: [MockPipe(TranslatePipe)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(SetupPasskeyNudgeDialogComponent);
        component = fixture.componentInstance;
        localStorageService = TestBed.inject(LocalStorageService);
        localStorageService.clear();
        dismissActiveNudge.mockClear();
    });

    it('dismisses the selected nudge', () => {
        component.closeModal();

        expect(component.visible()).toBe(false);
        expect(dismissActiveNudge).toHaveBeenCalledOnce();
    });

    it('stores a reminder and dismisses the selected nudge', () => {
        const store = vi.spyOn(localStorageService, 'store');

        component.remindMeIn30Days();

        expect(store).toHaveBeenCalledWith(EARLIEST_SETUP_PASSKEY_REMINDER_DATE_LOCAL_STORAGE_KEY, expect.any(Date));
        expect(dismissActiveNudge).toHaveBeenCalledOnce();
    });

    it('renders the passkey-specific dialog and its actions', () => {
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('tumaet-ui-dialog')).toBeTruthy();
        expect(fixture.debugElement.queryAll(By.directive(TumAetUiButtonComponent))).toHaveLength(3);
    });
});
