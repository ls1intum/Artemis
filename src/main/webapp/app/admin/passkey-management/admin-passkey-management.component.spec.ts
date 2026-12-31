import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AdminPasskeyManagementComponent } from './admin-passkey-management.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { PasskeyApi } from 'app/openapi/api/passkey-api';
import { PasskeyAdmin } from 'app/openapi/model/passkey-admin';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('AdminPasskeyManagementComponent', () => {
    let component: AdminPasskeyManagementComponent;
    let fixture: ComponentFixture<AdminPasskeyManagementComponent>;
    let passkeyApi: PasskeyApi;

    const mockPasskeys: PasskeyAdmin[] = [
        {
            credentialId: 'cred1',
            label: 'My Passkey 1',
            created: '2023-01-01T00:00:00Z',
            lastUsed: '2023-01-02T00:00:00Z',
            isSuperAdminApproved: false,
            userId: 1,
            userLogin: 'user1',
            userName: 'User One',
        },
        {
            credentialId: 'cred2',
            label: 'My Passkey 2',
            created: '2023-02-01T00:00:00Z',
            lastUsed: '2023-02-02T00:00:00Z',
            isSuperAdminApproved: true,
            userId: 2,
            userLogin: 'user2',
            userName: 'User Two',
        },
    ];

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [AdminPasskeyManagementComponent],
            providers: [provideHttpClient(), provideHttpClientTesting(), AlertService, { provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        vi.spyOn(PasskeyApi.prototype, 'getAllPasskeysForAdmin').mockReturnValue(of([]));

        fixture = TestBed.createComponent(AdminPasskeyManagementComponent);
        component = fixture.componentInstance;
        passkeyApi = TestBed.inject(PasskeyApi);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should load passkeys on init', async () => {
        const getAllPasskeysSpy = vi.spyOn(passkeyApi, 'getAllPasskeysForAdmin').mockReturnValue(of(mockPasskeys));

        // let Angular run ngOnInit and resolve async Promises
        fixture.detectChanges();
        await fixture.whenStable();

        expect(getAllPasskeysSpy).toHaveBeenCalledOnce();
        expect(component.passkeys()).toEqual(mockPasskeys);
        expect(component.isLoading()).toBe(false);
    });

    it('should handle error when loading passkeys fails', async () => {
        const errorResponse = new HttpErrorResponse({
            error: 'Error loading passkeys',
            status: 500,
            statusText: 'Internal Server Error',
        });
        vi.spyOn(passkeyApi, 'getAllPasskeysForAdmin').mockReturnValue(throwError(() => errorResponse));

        await component.loadPasskeys();

        expect(component.isLoading()).toBe(false);
    });

    it('should toggle approval status successfully', async () => {
        const passkey = { ...mockPasskeys[0] };
        const updatedPasskey = { credentialId: 'cred1', created: passkey.created, lastUsed: passkey.created, isSuperAdminApproved: true };
        vi.spyOn(passkeyApi, 'updatePasskeyApproval').mockReturnValue(of(updatedPasskey));

        component.passkeys.set([passkey]);

        await component.onApprovalToggle(passkey);

        expect(passkeyApi.updatePasskeyApproval).toHaveBeenCalledWith('cred1', true);
        expect(passkey.isSuperAdminApproved).toBe(true);
    });

    it('should toggle approval status from approved to not approved and send it as JSON', async () => {
        const passkey = { ...mockPasskeys[1], credentialId: 'a_b-1' };
        component.passkeys.set([passkey]);

        const toggled = component.onApprovalToggle(passkey);
        const request = TestBed.inject(HttpTestingController).expectOne({ method: 'PUT', url: '/api/account/passkeys/a_b-1/approval' });
        expect(request.request.serializeBody()).toBe('false');
        expect(request.request.detectContentTypeHeader()).toBe('application/json');
        request.flush({ credentialId: 'a_b-1', created: passkey.created, lastUsed: passkey.created, isSuperAdminApproved: false });
        await toggled;

        expect(passkey.isSuperAdminApproved).toBe(false);
    });

    it('should handle error when toggling approval status fails', async () => {
        const passkey = { ...mockPasskeys[0] };
        const errorResponse = new HttpErrorResponse({
            error: 'Error updating approval',
            status: 500,
            statusText: 'Internal Server Error',
        });
        vi.spyOn(passkeyApi, 'updatePasskeyApproval').mockReturnValue(throwError(() => errorResponse));

        component.passkeys.set([passkey]);
        const originalApprovalStatus = passkey.isSuperAdminApproved;

        await component.onApprovalToggle(passkey);

        expect(passkey.isSuperAdminApproved).toBe(originalApprovalStatus);
    });

    it('should say that the passkey no longer exists when the approval answers 404', async () => {
        const errorSpy = vi.spyOn(TestBed.inject(AlertService), 'error');
        const passkey = { ...mockPasskeys[0] };
        component.passkeys.set([passkey]);

        const toggled = component.onApprovalToggle(passkey);
        TestBed.inject(HttpTestingController).expectOne({ method: 'PUT', url: '/api/account/passkeys/cred1/approval' }).flush(null, { status: 404, statusText: 'Not Found' });
        await toggled;

        expect(errorSpy).toHaveBeenCalledExactlyOnceWith('artemisApp.adminPasskeyManagement.errors.passkeyNotFound');
        expect(passkey.isSuperAdminApproved).toBe(false);
    });

    it('should display empty state when no passkeys exist', async () => {
        vi.spyOn(passkeyApi, 'getAllPasskeysForAdmin').mockReturnValue(of([]));

        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(component.passkeys()).toEqual([]);
        expect(component.passkeys()).toHaveLength(0);
        expect(component.isLoading()).toBe(false);
    });
});
