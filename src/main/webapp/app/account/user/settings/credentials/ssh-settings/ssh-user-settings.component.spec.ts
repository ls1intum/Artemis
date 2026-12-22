import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import { AlertService } from 'app/foundation/service/alert.service';
import { SshUserSettingsComponent } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.component';
import { SshService } from 'app/account/user/settings/credentials/ssh-settings/ssh.service';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { triggerDeleteDialogDelete } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { provideRouter } from '@angular/router';
import { ECDSA_P521, ED25519 } from 'test/helpers/sample/ssh-public-keys';
import { CreateSshKeyDialogComponent } from './dialog/create-ssh-key-dialog.component';

describe('SshUserSettingsComponent', () => {
    let fixture: ComponentFixture<SshUserSettingsComponent>;
    let comp: SshUserSettingsComponent;
    const mockKey = ECDSA_P521;
    const mockedUserSshKeys: GetUserSshPublicKeyDTO[] = [
        {
            id: 3,
            publicKey: mockKey,
            label: 'Key label',
            keyHash: 'Key hash',
            creationDate: '2026-01-01T00:00:00Z',
        },
        {
            id: 4,
            publicKey: mockKey,
            label: 'Key label',
            keyHash: 'Key hash 2',
            creationDate: '2026-01-01T00:00:00Z',
        },
    ];
    let alertServiceMock: {
        error: ReturnType<typeof vi.fn>;
        success: ReturnType<typeof vi.fn>;
    };
    let sshServiceMock: {
        addUserSshPublicKey: ReturnType<typeof vi.fn>;
        deleteUserSshPublicKey: ReturnType<typeof vi.fn>;
        getUserSshPublicKeys: ReturnType<typeof vi.fn>;
        getServerSshFingerprints: ReturnType<typeof vi.fn>;
        setCachedUserSshPublicKeys: ReturnType<typeof vi.fn>;
    };
    let translateService: TranslateService;

    beforeEach(async () => {
        sshServiceMock = {
            addUserSshPublicKey: vi.fn(),
            deleteUserSshPublicKey: vi.fn(),
            getUserSshPublicKeys: vi.fn(),
            getServerSshFingerprints: vi.fn(),
            setCachedUserSshPublicKeys: vi.fn(),
        };
        alertServiceMock = {
            error: vi.fn(),
            success: vi.fn(),
        };
        await TestBed.configureTestingModule({
            imports: [SshUserSettingsComponent],
            providers: [
                { provide: SshService, useValue: sshServiceMock },
                { provide: AlertService, useValue: alertServiceMock },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .overrideComponent(SshUserSettingsComponent, {
                set: {
                    imports: [],
                    template: '',
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(SshUserSettingsComponent);
        comp = fixture.componentInstance;
        translateService = TestBed.inject(TranslateService);
        translateService.use('en');
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize with User without keys', async () => {
        sshServiceMock.getUserSshPublicKeys.mockReturnValue(of([] as GetUserSshPublicKeyDTO[]));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(sshServiceMock.getUserSshPublicKeys).toHaveBeenCalled();
        expect(sshServiceMock.setCachedUserSshPublicKeys).toHaveBeenCalledWith([]);
    });

    it('should initialize with User with keys', async () => {
        sshServiceMock.getUserSshPublicKeys.mockReturnValue(of(mockedUserSshKeys));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(sshServiceMock.getUserSshPublicKeys).toHaveBeenCalled();
        expect(sshServiceMock.setCachedUserSshPublicKeys).toHaveBeenCalledWith(mockedUserSshKeys);
    });

    it('should delete SSH key', async () => {
        sshServiceMock.getUserSshPublicKeys.mockReturnValue(of(mockedUserSshKeys));
        sshServiceMock.deleteUserSshPublicKey.mockReturnValue(of(new HttpResponse({ status: 200 })));
        fixture.detectChanges();
        await fixture.whenStable();
        comp.deleteSshKey(mockedUserSshKeys[0]);
        expect(sshServiceMock.deleteUserSshPublicKey).toHaveBeenCalled();
    });

    it.each([
        { userAgent: 'Linux', copyCommand: expect.stringContaining('xclip') },
        { userAgent: 'Unknown', copyCommand: undefined },
    ])('names the public key field using only the translated label on $userAgent', async ({ userAgent, copyCommand }) => {
        vi.spyOn(window.navigator, 'userAgent', 'get').mockReturnValue(userAgent);
        const dialog = TestBed.createComponent(CreateSshKeyDialogComponent);
        dialog.componentInstance.visible.set(true);
        dialog.detectChanges();
        await dialog.whenStable();

        const field = document.querySelector<HTMLElement>('[data-testid="ssh-public-key-form-field"]')!;
        expect(field.querySelector('code')?.textContent).toEqual(copyCommand);
        const keyField = field.querySelector<HTMLTextAreaElement>('[data-testid="sshKeyField"]')!;
        const keyLabel = document.getElementById(keyField.getAttribute('aria-labelledby')!);
        expect(keyLabel?.textContent).toBe(translateService.instant('artemisApp.userSettings.sshSettingsPage.dialog.publicKey'));
        expect(keyLabel?.closest('label')?.control).toBe(keyField);
    });

    describe('SSH key actions', () => {
        let templateFixture: ComponentFixture<SshUserSettingsComponent>;
        let deleteDialogService: DeleteDialogService;
        const fingerprints = { RSA: 'SHA256:rsa', EdDSA: 'SHA256:ed25519', EC: 'SHA256:ecdsa' };
        const getServerSshFingerprints = vi.fn().mockResolvedValue(fingerprints);

        beforeEach(async () => {
            TestBed.resetTestingModule();
            sshServiceMock = {
                addUserSshPublicKey: vi.fn().mockReturnValue(of(new HttpResponse({ status: 201 }))),
                deleteUserSshPublicKey: vi.fn().mockReturnValue(of(new HttpResponse({ status: 200 }))),
                getUserSshPublicKeys: vi.fn().mockReturnValue(of(mockedUserSshKeys)),
                getServerSshFingerprints,
                setCachedUserSshPublicKeys: vi.fn(),
            };
            alertServiceMock = { error: vi.fn(), success: vi.fn() };

            await TestBed.configureTestingModule({
                imports: [SshUserSettingsComponent, FontAwesomeTestingModule],
                providers: [
                    { provide: SshService, useValue: sshServiceMock },
                    { provide: AlertService, useValue: alertServiceMock },
                    { provide: TranslateService, useClass: MockTranslateService },
                    provideRouter([]),
                ],
            }).compileComponents();

            deleteDialogService = TestBed.inject(DeleteDialogService);
            vi.spyOn(deleteDialogService, 'openDeleteDialog').mockImplementation(() => {});

            templateFixture = TestBed.createComponent(SshUserSettingsComponent);
            templateFixture.detectChanges();
            await templateFixture.whenStable();
            templateFixture.detectChanges();
        });

        afterEach(() => templateFixture?.destroy());

        it('shows a load failure in the table', async () => {
            sshServiceMock.getUserSshPublicKeys.mockReturnValue(throwError(() => new Error('Load failed')));
            templateFixture.componentInstance.refreshSshKeys();
            templateFixture.detectChanges();
            await templateFixture.whenStable();
            templateFixture.detectChanges();

            const status = (templateFixture.nativeElement as HTMLElement).querySelector('tbody [role="status"]');
            expect(status?.textContent).toContain('loadKeyFailure');
        });

        it('deletes the key after confirming the row action', () => {
            const deleteButton = templateFixture.nativeElement.querySelector('[data-testid="deleteSshKeyButton"]') as HTMLButtonElement;
            deleteButton.click();

            expect(deleteDialogService.openDeleteDialog).toHaveBeenCalledOnce();

            const [dialogData] = vi.mocked(deleteDialogService.openDeleteDialog).mock.calls[0];
            triggerDeleteDialogDelete(dialogData.delete);

            expect(sshServiceMock.deleteUserSshPublicKey).toHaveBeenCalledWith(mockedUserSshKeys[0].id);
        });

        async function renderDialog() {
            templateFixture.detectChanges();
            await templateFixture.whenStable();
            templateFixture.detectChanges();
            return document.querySelector<HTMLElement>('[role="dialog"]')!;
        }

        it('opens a blank form and refreshes the key list after adding a key', async () => {
            const addButton = templateFixture.nativeElement.querySelector('[data-testid="addNewSshKeyButton"]') as HTMLButtonElement;
            addButton.click();
            const dialog = await renderDialog();
            const keyField = dialog.querySelector<HTMLTextAreaElement>('[data-testid="sshKeyField"]')!;
            expect(keyField.value).toBe('');
            expect(keyField.readOnly).toBe(false);

            const save = () => dialog.querySelector<HTMLButtonElement>('.tumaet-ui-dialog-footer [data-testid="saveSshKeyButton"] button')!;
            keyField.value = mockKey.padEnd(1001, 'x');
            keyField.dispatchEvent(new Event('input'));
            await renderDialog();
            expect(save().disabled).toBe(true);
            expect(keyField.getAttribute('aria-invalid')).toBe('true');
            const errorId = keyField.getAttribute('aria-describedby');
            const error = document.getElementById(errorId!);
            expect(error?.getAttribute('role')).toBe('alert');
            expect(error?.hidden).toBe(false);

            keyField.value = ED25519;
            keyField.dispatchEvent(new Event('input'));
            await renderDialog();
            expect(save().disabled).toBe(true);
            expect(error?.hidden).toBe(false);

            keyField.value = mockKey.padEnd(1000, 'x');
            keyField.dispatchEvent(new Event('input'));
            await renderDialog();
            expect(save().disabled).toBe(false);
            expect(keyField.hasAttribute('aria-invalid')).toBe(false);
            expect(keyField.hasAttribute('aria-describedby')).toBe(false);

            keyField.value = mockKey;
            keyField.dispatchEvent(new Event('input'));
            await renderDialog();

            const expiryInput = dialog.querySelector<HTMLInputElement>('#ssh-key-expiry-date')!;
            expiryInput.value = 'invalid date';
            expiryInput.dispatchEvent(new Event('input'));
            await renderDialog();
            expect(save().disabled).toBe(true);

            expiryInput.value = '';
            expiryInput.dispatchEvent(new Event('input'));
            await renderDialog();
            expect(save().disabled).toBe(false);
            save().click();
            await renderDialog();

            expect(sshServiceMock.addUserSshPublicKey).toHaveBeenCalledWith(expect.objectContaining({ publicKey: mockKey, expiryDate: undefined }));
            expect(sshServiceMock.getUserSshPublicKeys).toHaveBeenCalledTimes(2);
            expect(document.querySelector('[role="dialog"]')).toBeNull();

            addButton.click();
            const reopenedDialog = await renderDialog();
            expect(reopenedDialog.querySelector<HTMLTextAreaElement>('[data-testid="sshKeyField"]')?.value).toBe('');
        });

        it('opens the selected key read-only', async () => {
            const viewButton = templateFixture.nativeElement.querySelector('[data-testid="viewSshKeyButton"]') as HTMLButtonElement;
            viewButton.click();
            const dialog = await renderDialog();

            expect(dialog.querySelector('[data-testid="sshKeyValue"]')?.textContent?.trim()).toBe(mockedUserSshKeys[0].publicKey);
            expect(dialog.querySelector('input, textarea')).toBeNull();
            expect(dialog.querySelector('.tumaet-ui-dialog-footer')).toBeNull();
        });

        it('opens the server fingerprints dialog even when the user has no SSH keys', async () => {
            sshServiceMock.getUserSshPublicKeys.mockReturnValue(of([]));
            templateFixture.componentInstance.refreshSshKeys();
            templateFixture.detectChanges();

            const button = templateFixture.nativeElement.querySelector('[data-testid="displayServerFingerprintsButton"]') as HTMLButtonElement;
            expect(getServerSshFingerprints).toHaveBeenCalledOnce();
            button.click();

            const dialog = await renderDialog();
            expect(getServerSshFingerprints).toHaveBeenCalledOnce();
            expect(Array.from(dialog.querySelectorAll('dt'), (label) => label.textContent.trim())).toEqual(['RSA', 'Ed25519', 'ECDSA']);
            expect(Array.from(dialog.querySelectorAll('dd'), (value) => value.textContent.trim())).toEqual(Object.values(fingerprints));

            dialog.querySelector<HTMLButtonElement>('button')!.click();
            expect(await renderDialog()).toBeNull();
            button.click();

            const reopenedDialog = await renderDialog();
            expect(Array.from(reopenedDialog.querySelectorAll('dd'), (value) => value.textContent.trim())).toEqual(Object.values(fingerprints));
            expect(getServerSshFingerprints).toHaveBeenCalledOnce();
        });
    });
});
