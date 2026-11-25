import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { GetUserSshPublicKeyDTO } from './dto/get-user-ssh-public-key.dto';
import { AlertService } from 'app/foundation/service/alert.service';
import { SshUserSettingsComponent } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.component';
import { SshUserSettingsService } from 'app/account/user/settings/credentials/ssh-settings/ssh-user-settings.service';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { triggerDeleteDialogDelete } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { FontAwesomeTestingModule } from '@fortawesome/angular-fontawesome/testing';
import { provideRouter } from '@angular/router';
import { SshUserSettingsFingerprintsService } from './fingerprints/ssh-user-settings-fingerprints.service';

describe('SshUserSettingsComponent', () => {
    let fixture: ComponentFixture<SshUserSettingsComponent>;
    let comp: SshUserSettingsComponent;
    const mockKey = 'ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIJxKWdvcbNTWl4vBjsijoY5HN5dpjxU40huy1PFpdd2o comment';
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
        addNewSshPublicKey: ReturnType<typeof vi.fn>;
        deleteSshPublicKey: ReturnType<typeof vi.fn>;
        getSshPublicKeys: ReturnType<typeof vi.fn>;
        sshKeys: GetUserSshPublicKeyDTO[];
    };
    let translateService: TranslateService;

    beforeEach(async () => {
        sshServiceMock = {
            addNewSshPublicKey: vi.fn(),
            deleteSshPublicKey: vi.fn(),
            getSshPublicKeys: vi.fn(),
            sshKeys: [],
        };
        alertServiceMock = {
            error: vi.fn(),
            success: vi.fn(),
        };
        await TestBed.configureTestingModule({
            imports: [SshUserSettingsComponent],
            providers: [
                { provide: SshUserSettingsService, useValue: sshServiceMock },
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
        sshServiceMock.getSshPublicKeys.mockReturnValue(of([] as GetUserSshPublicKeyDTO[]));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(sshServiceMock.getSshPublicKeys).toHaveBeenCalled();
        expect(sshServiceMock.sshKeys).toHaveLength(0);
    });

    it('should initialize with User with keys', async () => {
        sshServiceMock.getSshPublicKeys.mockReturnValue(of(mockedUserSshKeys));
        fixture.detectChanges();
        await fixture.whenStable();
        expect(sshServiceMock.getSshPublicKeys).toHaveBeenCalled();
        expect(sshServiceMock.sshKeys).toHaveLength(2);
        expect(sshServiceMock.sshKeys[0].publicKey).toEqual(mockKey);
    });

    it('should delete SSH key', async () => {
        sshServiceMock.getSshPublicKeys.mockReturnValue(of(mockedUserSshKeys));
        sshServiceMock.deleteSshPublicKey.mockReturnValue(of(new HttpResponse({ status: 200 })));
        fixture.detectChanges();
        await fixture.whenStable();
        comp.deleteSshKey(mockedUserSshKeys[0]);
        expect(sshServiceMock.deleteSshPublicKey).toHaveBeenCalled();
    });

    describe('SSH key actions', () => {
        let templateFixture: ComponentFixture<SshUserSettingsComponent>;
        let deleteDialogService: DeleteDialogService;
        const fingerprints = { RSA: 'SHA256:rsa', EdDSA: 'SHA256:ed25519', EC: 'SHA256:ecdsa' };
        const getSshFingerprints = vi.fn().mockResolvedValue(fingerprints);

        beforeEach(async () => {
            TestBed.resetTestingModule();
            sshServiceMock = {
                addNewSshPublicKey: vi.fn().mockReturnValue(of(new HttpResponse({ status: 201 }))),
                deleteSshPublicKey: vi.fn().mockReturnValue(of(new HttpResponse({ status: 200 }))),
                getSshPublicKeys: vi.fn().mockReturnValue(of(mockedUserSshKeys)),
                sshKeys: [],
            };
            alertServiceMock = { error: vi.fn(), success: vi.fn() };

            await TestBed.configureTestingModule({
                imports: [SshUserSettingsComponent, FontAwesomeTestingModule],
                providers: [
                    { provide: SshUserSettingsService, useValue: sshServiceMock },
                    { provide: AlertService, useValue: alertServiceMock },
                    { provide: TranslateService, useClass: MockTranslateService },
                    { provide: SshUserSettingsFingerprintsService, useValue: { getSshFingerprints } },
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
            sshServiceMock.getSshPublicKeys.mockReturnValue(throwError(() => new Error('Load failed')));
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

            expect(sshServiceMock.deleteSshPublicKey).toHaveBeenCalledWith(mockedUserSshKeys[0].id);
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

            expect(sshServiceMock.addNewSshPublicKey).toHaveBeenCalledWith(expect.objectContaining({ publicKey: mockKey, expiryDate: undefined }));
            expect(sshServiceMock.getSshPublicKeys).toHaveBeenCalledTimes(2);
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
            sshServiceMock.getSshPublicKeys.mockReturnValue(of([]));
            templateFixture.componentInstance.refreshSshKeys();
            templateFixture.detectChanges();

            const button = templateFixture.nativeElement.querySelector('[data-testid="displayServerFingerprintsButton"]') as HTMLButtonElement;
            expect(getSshFingerprints).toHaveBeenCalledOnce();
            button.click();

            const dialog = await renderDialog();
            expect(getSshFingerprints).toHaveBeenCalledOnce();
            expect(Array.from(dialog.querySelectorAll('dt'), (label) => label.textContent.trim())).toEqual(['RSA', 'Ed25519', 'ECDSA']);
            expect(Array.from(dialog.querySelectorAll('dd'), (value) => value.textContent.trim())).toEqual(Object.values(fingerprints));

            dialog.querySelector<HTMLButtonElement>('button')!.click();
            expect(await renderDialog()).toBeNull();
            button.click();

            const reopenedDialog = await renderDialog();
            expect(Array.from(reopenedDialog.querySelectorAll('dd'), (value) => value.textContent.trim())).toEqual(Object.values(fingerprints));
            expect(getSshFingerprints).toHaveBeenCalledOnce();
        });
    });
});
