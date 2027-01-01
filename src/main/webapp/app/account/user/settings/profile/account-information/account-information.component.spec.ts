import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AccountService } from 'app/core/auth/account.service';
import { of, throwError } from 'rxjs';
import { User } from 'app/account/user/user.model';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AlertService } from 'app/foundation/service/alert.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountInformationComponent } from 'app/account/user/settings/profile/account-information/account-information.component';
import { UserSettingsService } from 'app/account/user/settings/directive/user-settings.service';
import { signal } from '@angular/core';
import { provideRouter } from '@angular/router';
import { By } from '@angular/platform-browser';
import { MockComponent } from 'ng-mocks';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { ImageCropperModalComponent } from 'app/course/manage/image-cropper-modal/image-cropper-modal.component';
import { AccountSettingsDialogComponent } from 'app/account/settings/account-settings-dialog.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { SKIP_HTTP_ERROR_ALERT } from 'app/core/interceptor/errorhandler.interceptor';
import { PendingEmailChange } from 'app/openapi/model/pending-email-change';
import { User as SavedUser } from 'app/openapi/model/user';

describe('AccountInformationComponent', () => {
    let fixture: ComponentFixture<AccountInformationComponent>;
    let comp: AccountInformationComponent;
    let confirmationService: TumAetUiConfirmationService;
    let httpMock: HttpTestingController;

    let accountServiceMock: {
        userIdentity: ReturnType<typeof signal<User | undefined>>;
        setImageUrl: ReturnType<typeof vi.fn>;
        identity: ReturnType<typeof vi.fn>;
    };
    let profileServiceMock: { getProfileInfo: ReturnType<typeof vi.fn>; isModuleFeatureActive: ReturnType<typeof vi.fn> };
    let userSettingsServiceMock: { updateProfilePicture: ReturnType<typeof vi.fn> };
    let alertServiceMock: { addAlert: ReturnType<typeof vi.fn> };

    beforeEach(async () => {
        accountServiceMock = {
            userIdentity: signal<User | undefined>({ id: 99, internal: true } as User),
            setImageUrl: vi.fn(),
            // the pending email change is only loaded for an internal account, see the tests of it
            identity: vi.fn().mockResolvedValue(undefined),
        };
        profileServiceMock = { getProfileInfo: vi.fn().mockReturnValue({ mailConfigured: true }), isModuleFeatureActive: vi.fn().mockReturnValue(false) };
        userSettingsServiceMock = {
            updateProfilePicture: vi.fn(),
        };
        alertServiceMock = {
            addAlert: vi.fn(),
        };

        await TestBed.configureTestingModule({
            providers: [
                { provide: AccountService, useValue: accountServiceMock },
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: UserSettingsService, useValue: userSettingsServiceMock },
                { provide: AlertService, useValue: alertServiceMock },
                { provide: ProfileService, useValue: profileServiceMock },
                { provide: TranslateService, useClass: MockTranslateService },
                provideRouter([]),
            ],
        })
            .overrideComponent(AccountInformationComponent, {
                remove: { imports: [ImageCropperModalComponent, AccountSettingsDialogComponent] },
                add: { imports: [MockComponent(ImageCropperModalComponent), MockComponent(AccountSettingsDialogComponent)] },
            })
            .compileComponents();
        fixture = TestBed.createComponent(AccountInformationComponent);
        comp = fixture.componentInstance;
        confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        httpMock = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        httpMock.verify();
        vi.restoreAllMocks();
    });

    it('should initialize and have current user from signal', () => {
        expect(comp.currentUser()).toEqual({ id: 99, internal: true });
    });

    it('should render account properties as valid definition pairs', () => {
        accountServiceMock.userIdentity.set({ id: 99, name: 'Ada Lovelace', login: 'ada', email: 'ada@tum.de' } as User);
        fixture.detectChanges();

        const definitions: NodeListOf<HTMLDListElement> = fixture.nativeElement.querySelectorAll('dl');
        expect(definitions).toHaveLength(3);
        expect(Array.from(definitions, (definition) => definition.querySelector('dd')?.textContent?.trim())).toEqual(['Ada Lovelace', 'ada', 'ada@tum.de']);
        for (const definition of definitions) {
            expect(definition.querySelectorAll(':scope > dt')).toHaveLength(1);
            expect(definition.querySelectorAll(':scope > dd')).toHaveLength(1);
        }
    });

    it('should open the account settings dialog from the edit button', () => {
        fixture.detectChanges();

        const editButton: HTMLButtonElement = fixture.nativeElement.querySelector('[data-testid="account-settings-edit-button"] button');
        editButton.click();

        expect(comp.accountSettingsDialogVisible()).toBe(true);
    });

    it('should show the image cropper when setting user image', () => {
        const file = new File([''], 'test.jpg', { type: 'image/jpeg' });
        const event = { currentTarget: { files: [file], value: '' } } as unknown as Event;

        comp.setUserImage(event);

        expect(comp.imageToCrop()).toBe(file);
    });

    it('should configure a small cropper dialog with the profile picture title', () => {
        fixture.detectChanges();

        const dialog = fixture.debugElement.query(By.directive(TumAetUiDialogComponent)).componentInstance as TumAetUiDialogComponent;
        expect(dialog.header()).toBe('artemisApp.userSettings.accountInformationPage.profilePicture');
        expect(dialog.size()).toBe('small');
    });

    it('should only remove the profile picture after deletion is confirmed', () => {
        comp.confirmDeleteUserImage();

        httpMock.expectNone('/api/account/profile-picture');

        const confirmationRequest = confirmationService.request('deleteProfilePictureConfirmation');
        expect(confirmationRequest).toBeDefined();
        confirmationRequest!.accept();

        httpMock.expectOne({ method: 'DELETE', url: '/api/account/profile-picture' }).flush(null);
        expect(accountServiceMock.setImageUrl).toHaveBeenCalledWith(undefined);
    });

    it('should update user image on successful upload via setUserImage flow', () => {
        const savedUser: SavedUser = { login: 'ada', imageUrl: 'new-image-url' };
        userSettingsServiceMock.updateProfilePicture.mockReturnValue(of(savedUser));
        comp.imageLoadFailed.set(true);

        const file = new File([''], 'test.jpg', { type: 'image/jpeg' });
        const event = { currentTarget: { files: [file], value: '' } } as unknown as Event;

        comp.setUserImage(event);

        comp.onImageCropped('data:image/jpeg;base64,dGVzdA==');
        expect(comp.imageToCrop()).toBeUndefined();

        expect(userSettingsServiceMock.updateProfilePicture).toHaveBeenCalled();
        expect(comp.imageLoadFailed()).toBe(false);
        expect(accountServiceMock.setImageUrl).toHaveBeenCalledWith('new-image-url');
    });

    it('should show error alert when image upload fails', () => {
        const errorResponse = new HttpErrorResponse({ error: { title: 'Upload failed' }, status: 400 });
        userSettingsServiceMock.updateProfilePicture.mockReturnValue(throwError(() => errorResponse));

        const file = new File([''], 'test.jpg', { type: 'image/jpeg' });
        const event = { currentTarget: { files: [file], value: '' } } as unknown as Event;

        comp.setUserImage(event);

        // Emit the dialog result via the subject
        comp.onImageCropped('data:image/jpeg;base64,dGVzdA==');

        expect(alertServiceMock.addAlert).toHaveBeenCalledWith(expect.objectContaining({ message: 'Upload failed' }));
        expect(accountServiceMock.setImageUrl).not.toHaveBeenCalled();
    });

    it('should show error alert when profile picture removal fails', () => {
        comp.confirmDeleteUserImage();
        confirmationService.request('deleteProfilePictureConfirmation')!.accept();
        httpMock
            .expectOne({ method: 'DELETE', url: '/api/account/profile-picture' })
            .flush(null, { status: 400, statusText: 'Bad Request', headers: { 'x-artemisapp-alert': 'Removal failed' } });

        expect(accountServiceMock.setImageUrl).not.toHaveBeenCalled();
        expect(alertServiceMock.addAlert).toHaveBeenCalledWith(
            expect.objectContaining({
                type: expect.anything(),
                message: 'Removal failed',
                disableTranslation: true,
            }),
        );
    });

    describe('pending email change', () => {
        const pending: PendingEmailChange = {
            newEmail: 'new.email@mail.com',
            requestedAt: '2026-10-13T10:00:00Z',
            expiresAt: '2026-10-14T10:00:00Z',
            currentAddressConfirmed: true,
            newAddressConfirmed: false,
        };

        /** Renders the page; the server answers with the pending request, or 204 if there is none. */
        async function render(pendingEmailChange?: PendingEmailChange): Promise<void> {
            fixture.detectChanges();
            const request = await vi.waitFor(() => httpMock.expectOne({ method: 'GET', url: '/api/account/pending-email-change' }));
            request.flush(pendingEmailChange ?? null, pendingEmailChange ? undefined : { status: 204, statusText: 'No Content' });
            await fixture.whenStable();
            fixture.detectChanges();
        }

        function byTestId(testId: string) {
            return fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));
        }

        beforeEach(() => {
            accountServiceMock.userIdentity.set({ id: 99, internal: true, email: 'john.doe@mail.com' } as User);
            accountServiceMock.identity.mockResolvedValue({ id: 99, internal: true });
        });

        it('shows the pending request with the confirmation state of both addresses', async () => {
            await render(pending);

            expect(byTestId('account-status-messages')).not.toBeNull();
            expect(byTestId('pending-email-change-new-email').nativeElement.textContent).toBe('new.email@mail.com');
            expect(byTestId('pending-email-change-current').nativeElement.textContent).toContain('john.doe@mail.com');
            expect(byTestId('pending-email-change-current').nativeElement.textContent).toContain('settings.pendingEmailChange.confirmed');
            expect(byTestId('pending-email-change-new').nativeElement.textContent).toContain('settings.pendingEmailChange.notConfirmed');
            expect(byTestId('pending-email-change-expires').nativeElement.textContent).not.toBe('');
        });

        it('shows no notice when no email change is pending', async () => {
            await render();

            expect(comp.pendingEmailChange()).toBeUndefined();
            expect(byTestId('account-status-messages')).toBeNull();
        });

        it.each([
            { name: 'an account that is not internal', identity: { id: 99, internal: false }, saml2: false },
            { name: 'an account that is synchronized through SAML2', identity: { id: 99, internal: true }, saml2: true },
        ])('does not load a pending request for $name', async ({ identity, saml2 }) => {
            accountServiceMock.identity.mockResolvedValue(identity);
            profileServiceMock.isModuleFeatureActive.mockReturnValue(saml2);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(accountServiceMock.identity).toHaveBeenCalledOnce();
            httpMock.expectNone('/api/account/pending-email-change');
        });

        it('announces the confirmation mails of a request created by the settings dialog', async () => {
            await render();

            comp.onEmailChangeRequested(pending);
            fixture.detectChanges();

            expect(byTestId('pending-email-change')).not.toBeNull();
            expect(byTestId('settings-success-message')).not.toBeNull();
        });

        it('resends the confirmation mails and shows the restarted request', async () => {
            const restarted = { ...pending, currentAddressConfirmed: false };
            await render(pending);

            byTestId('resend-email-change-button').query(By.css('button')).nativeElement.click();
            const resend = httpMock.expectOne({ method: 'POST', url: '/api/account/pending-email-change/resend' });
            expect(resend.request.context.get(SKIP_HTTP_ERROR_ALERT)).toBe(true);
            resend.flush(restarted);
            fixture.detectChanges();

            expect(comp.pendingEmailChange()).toEqual(restarted);
            expect(byTestId('settings-resent-message')).not.toBeNull();
        });

        it('shows the message of a known error when resending too soon', async () => {
            await render(pending);

            comp.resendConfirmationMails();
            httpMock
                .expectOne({ method: 'POST', url: '/api/account/pending-email-change/resend' })
                .flush({ errorKey: 'emailChangeRequestedTooRecently' }, { status: 400, statusText: 'Bad Request' });

            expect(comp.errorMessageKey()).toBe('settings.messages.error.emailChangeRequestedTooRecently');
            expect(comp.pendingChangeRequestRunning()).toBe(false);
            expect(comp.pendingEmailChange()).toEqual(pending);
        });

        it('cancels the pending request', async () => {
            await render(pending);

            byTestId('cancel-email-change-button').query(By.css('button')).nativeElement.click();
            httpMock.expectOne({ method: 'DELETE', url: '/api/account/pending-email-change' }).flush(null);
            fixture.detectChanges();

            expect(byTestId('pending-email-change')).toBeNull();
            expect(byTestId('settings-cancelled-message')).not.toBeNull();
        });

        it('keeps the pending request and shows a generic message when cancelling fails', async () => {
            await render(pending);

            comp.cancelEmailChange();
            httpMock.expectOne({ method: 'DELETE', url: '/api/account/pending-email-change' }).flush(null, { status: 500, statusText: 'Internal Server Error' });

            expect(comp.pendingEmailChange()).toEqual(pending);
            expect(comp.errorMessageKey()).toBe('settings.messages.error.fail');
        });

        it('disables resending when the server cannot send mails', async () => {
            profileServiceMock.getProfileInfo.mockReturnValue({ mailConfigured: false });
            fixture.destroy();
            fixture = TestBed.createComponent(AccountInformationComponent);
            comp = fixture.componentInstance;
            await render(pending);

            expect(byTestId('resend-email-change-button').query(By.css('button')).nativeElement.disabled).toBe(true);
        });
    });
});
