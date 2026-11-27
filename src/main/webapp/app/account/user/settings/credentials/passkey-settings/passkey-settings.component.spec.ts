import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { PasskeySettingsComponent } from 'app/account/user/settings/credentials/passkey-settings/passkey-settings.component';
import { PasskeySettingsApiService } from 'app/account/user/settings/credentials/passkey-settings/passkey-settings-api.service';
import { WebauthnApiService } from 'app/account/user/settings/credentials/passkey-settings/webauthn-api.service';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { DisplayedPasskey } from 'app/account/user/settings/credentials/passkey-settings/passkey-settings.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { PasskeyDTO } from 'app/account/user/settings/credentials/passkey-settings/dto/passkey.dto';

import { MockAlertService } from 'test/helpers/mocks/service/mock-alert.service';
import { TranslateService } from '@ngx-translate/core';
import { firstValueFrom } from 'rxjs';
import { Authority } from 'app/foundation/constants/authority.constants';
import { User } from 'app/account/user/user.model';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

describe('PasskeySettingsComponent', () => {
    let component: PasskeySettingsComponent;
    let fixture: ComponentFixture<PasskeySettingsComponent>;
    let passkeySettingsApiService: PasskeySettingsApiService;
    let webauthnApiService: WebauthnApiService;
    let accountService: AccountService;
    let alertService: AlertService;

    const mockPasskeys: DisplayedPasskey[] = [
        {
            credentialId: '123',
            label: 'Test Passkey',
            created: new Date().toISOString(),
            lastUsed: new Date().toISOString(),
            isSuperAdminApproved: true,
        },
    ];

    beforeEach(async () => {
        Object.defineProperty(navigator, 'credentials', {
            value: {
                create: vi.fn().mockResolvedValue({} as any),
            },
            writable: true,
        });

        await TestBed.configureTestingModule({
            imports: [],
            declarations: [],
            providers: [
                { provide: AccountService, useClass: MockAccountService },
                { provide: AlertService, useClass: MockAlertService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
                WebauthnApiService,
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(PasskeySettingsComponent);
        component = fixture.componentInstance;
        passkeySettingsApiService = TestBed.inject(PasskeySettingsApiService);
        vi.spyOn(passkeySettingsApiService, 'getRegisteredPasskeys').mockResolvedValue([]);
        webauthnApiService = TestBed.inject(WebauthnApiService);
        accountService = TestBed.inject(AccountService);
        alertService = TestBed.inject(AlertService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should load the current user on initialization', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        expect(component.currentUserResource.value()).toEqual({ id: 99 });
    });

    it('should update registered passkeys', async () => {
        vi.spyOn(passkeySettingsApiService, 'getRegisteredPasskeys').mockResolvedValue(mockPasskeys);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(component.registeredPasskeys.value()).toEqual(mockPasskeys);
    });

    it('shows a refresh message in the table when passkeys cannot be loaded', async () => {
        vi.spyOn(passkeySettingsApiService, 'getRegisteredPasskeys').mockRejectedValue(new Error('Load failed'));
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        const status = (fixture.nativeElement as HTMLElement).querySelector('tbody [role="status"]');
        expect(status?.textContent).toContain('passkeySettingsPage.error.load');
    });

    it('keeps Add visible and disabled when there is no user', () => {
        component.currentUserResource.set(undefined);
        fixture.detectChanges();

        const addButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('#add-new-token-button button');
        expect(addButton?.disabled).toBe(true);
    });

    it('should update userIdentity when no passkeys are registered', async () => {
        // Set initial user identity
        const initialUser: User = {
            id: 1,
            login: 'testuser',
            authorities: [Authority.STUDENT],
            askToSetupPasskey: false,
            internal: true,
        };
        accountService.userIdentity.set(initialUser);
        component.currentUserResource.set(initialUser);

        // Mock getRegisteredPasskeys to return empty array
        vi.spyOn(passkeySettingsApiService, 'getRegisteredPasskeys').mockResolvedValue([]);

        fixture.detectChanges();
        await fixture.whenStable();

        // Verify that registeredPasskeys is empty
        expect(component.registeredPasskeys.value()).toEqual([]);
        fixture.detectChanges();
        const emptyRow = (fixture.nativeElement as HTMLElement).querySelector('tbody');
        expect(emptyRow?.textContent).toContain('passkeySettingsPage.noneRegistered');
        expect(emptyRow?.querySelector('button')?.textContent).toContain('passkeySettingsPage.addFirstPasskey');

        // Verify that userIdentity has been updated with askToSetupPasskey: true
        const updatedUser = accountService.userIdentity();
        expect(updatedUser).toEqual({
            id: 1,
            login: 'testuser',
            authorities: [Authority.STUDENT],
            askToSetupPasskey: true,
            internal: true,
        });
    });

    it('should handle errors when adding a new passkey', async () => {
        vi.spyOn(alertService, 'addErrorAlert');
        vi.spyOn(webauthnApiService, 'getRegistrationOptions').mockRejectedValue(new Error('Test Error'));
        fixture.detectChanges();
        await fixture.whenStable();
        await expect(component.addPasskey()).rejects.toThrow('Test Error');
        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.userSettings.passkeySettingsPage.error.registration');
    });

    it('should edit a passkey label', async () => {
        const passkey = { ...mockPasskeys[0], isEditingLabel: false };
        component.editPasskeyLabel(passkey);
        expect(passkey.isEditingLabel).toBe(true);
        expect(passkey.labelBeforeEdit).toEqual(passkey.label);
    });

    it('should save a passkey label', async () => {
        const passkey = { ...mockPasskeys[0], isEditingLabel: true };
        vi.spyOn(passkeySettingsApiService, 'updatePasskeyLabel').mockResolvedValue(passkey);

        await component.savePasskeyLabel(passkey);
        expect(passkey.isEditingLabel).toBe(false);
        expect(passkeySettingsApiService.updatePasskeyLabel).toHaveBeenCalledWith(passkey.credentialId, passkey);
    });

    it('should handle errors when saving a passkey label', async () => {
        const passkey = { ...mockPasskeys[0], isEditingLabel: true };
        passkey.labelBeforeEdit = 'Initial Label - before save';
        vi.spyOn(alertService, 'addErrorAlert');
        vi.spyOn(passkeySettingsApiService, 'updatePasskeyLabel').mockRejectedValue(new Error('Test Error'));

        await component.savePasskeyLabel(passkey);
        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.userSettings.passkeySettingsPage.error.save');
        expect(passkey.label).toEqual(passkey.labelBeforeEdit);
    });

    it('should delete a passkey', async () => {
        vi.spyOn(passkeySettingsApiService, 'deletePasskey').mockResolvedValue(undefined);
        vi.spyOn(passkeySettingsApiService, 'getRegisteredPasskeys').mockResolvedValue([]);

        fixture.detectChanges();
        await fixture.whenStable();
        await component.deletePasskey(mockPasskeys[0]);
        await fixture.whenStable();
        expect(passkeySettingsApiService.deletePasskey).toHaveBeenCalledWith(mockPasskeys[0].credentialId);
        expect(component.registeredPasskeys.value()).toEqual([]);
    });

    it('should handle errors when deleting a passkey', async () => {
        vi.spyOn(alertService, 'addErrorAlert');
        vi.spyOn(passkeySettingsApiService, 'deletePasskey').mockRejectedValue(new Error('Test Error'));

        await component.deletePasskey(mockPasskeys[0]);
        expect(alertService.addErrorAlert).toHaveBeenCalledWith('artemisApp.userSettings.passkeySettingsPage.error.delete');
    });

    it('should return undefined when no passkey is provided', () => {
        const result = component.getDeleteSummary(undefined);
        expect(result).toBeUndefined();
    });

    it('should return a valid EntitySummary for a given passkey', async () => {
        const passkey: PasskeyDTO = {
            credentialId: '123',
            label: 'Test Passkey',
            created: '2023-10-01T12:00:00Z',
            lastUsed: '2023-10-02T12:00:00Z',
            isSuperAdminApproved: true,
        };

        const result = component.getDeleteSummary(passkey);

        if (result) {
            const summary = await firstValueFrom(result);
            expect(summary).toEqual({
                'artemisApp.userSettings.passkeySettingsPage.label': 'Test Passkey',
                'artemisApp.userSettings.passkeySettingsPage.created': '2023-10-01T12:00:00Z',
                'artemisApp.userSettings.passkeySettingsPage.lastUsed': '2023-10-02T12:00:00Z',
            });
        }
    });

    it('should cancel editing a passkey label', () => {
        const passkey: DisplayedPasskey = {
            credentialId: '123',
            label: 'New Label',
            labelBeforeEdit: 'Original Label',
            isEditingLabel: true,
            created: new Date().toISOString(),
            lastUsed: new Date().toISOString(),
            isSuperAdminApproved: true,
        };

        component.cancelEditPasskeyLabel(passkey);

        expect(passkey.isEditingLabel).toBe(false);
        expect(passkey.label).toBe('Original Label');
    });

    it('should display editing label input field when isEditingLabel is true', async () => {
        const passkey: DisplayedPasskey = {
            credentialId: '123',
            label: 'Test Passkey',
            isEditingLabel: false,
            created: new Date().toISOString(),
            lastUsed: new Date().toISOString(),
            isSuperAdminApproved: true,
        };

        // Test with user (editing disabled)
        const user: User = { id: 1, login: 'user', authorities: [Authority.STUDENT], internal: true };
        component.currentUserResource.set(user);
        component.registeredPasskeys.set([passkey]);
        fixture.detectChanges();

        let editingInput = fixture.nativeElement.querySelector('input[type="text"]');
        expect(editingInput).toBeNull();

        // Enable editing mode
        passkey.isEditingLabel = true;
        component.registeredPasskeys.set([passkey]);
        fixture.detectChanges();

        editingInput = fixture.nativeElement.querySelector('input[type="text"]');
        expect(editingInput).not.toBeNull();
    });

    it('should display approved badge for admin when passkey is super admin approved', () => {
        const approvedPasskey: DisplayedPasskey = {
            credentialId: '123',
            label: 'Approved Passkey',
            isEditingLabel: false,
            created: new Date().toISOString(),
            lastUsed: new Date().toISOString(),
            isSuperAdminApproved: true,
        };

        // Set user as admin
        const adminUser: User = { id: 1, login: 'admin', authorities: [Authority.ADMIN], internal: true };
        component.currentUserResource.set(adminUser);
        component.registeredPasskeys.set([approvedPasskey]);
        fixture.detectChanges();

        // The approval state is carried by the tag's severity, which is a component input rather than a class.
        const tag = fixture.debugElement.query(By.directive(TumAetUiTagComponent));
        expect(tag).not.toBeNull();
        expect(tag.componentInstance.severity()).toBe('success');
    });

    it('should display not approved badge for admin when passkey is not super admin approved', () => {
        const notApprovedPasskey: DisplayedPasskey = {
            credentialId: '456',
            label: 'Not Approved Passkey',
            isEditingLabel: false,
            created: new Date().toISOString(),
            lastUsed: new Date().toISOString(),
            isSuperAdminApproved: false,
        };

        // Set user as admin
        const adminUser: User = { id: 1, login: 'admin', authorities: [Authority.ADMIN], internal: true };
        component.currentUserResource.set(adminUser);
        component.registeredPasskeys.set([notApprovedPasskey]);
        fixture.detectChanges();

        const tag = fixture.debugElement.query(By.directive(TumAetUiTagComponent));
        expect(tag).not.toBeNull();
        expect(tag.componentInstance.severity()).toBe('danger');
    });

    it('should not display badge for non-admin users', () => {
        const passkey: DisplayedPasskey = {
            credentialId: '789',
            label: 'Regular User Passkey',
            isEditingLabel: false,
            created: new Date().toISOString(),
            lastUsed: new Date().toISOString(),
            isSuperAdminApproved: true,
        };

        // Set user as regular user (not admin)
        const regularUser: User = { id: 1, login: 'user', authorities: [Authority.STUDENT], internal: true };
        component.currentUserResource.set(regularUser);
        component.registeredPasskeys.set([passkey]);
        fixture.detectChanges();

        // Check that the approval tag does not exist
        expect(fixture.debugElement.query(By.directive(TumAetUiTagComponent))).toBeNull();
    });
});
