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
        comp.ngOnInit();
        expect(sshServiceMock.getSshPublicKeys).toHaveBeenCalled();
        expect(comp.keyCount()).toBe(0);
    });

    it('should initialize with User with keys', async () => {
        sshServiceMock.getSshPublicKeys.mockReturnValue(of(mockedUserSshKeys));
        comp.ngOnInit();
        expect(sshServiceMock.getSshPublicKeys).toHaveBeenCalled();
        expect(comp.sshPublicKeys()).toHaveLength(2);
        expect(comp.sshPublicKeys()[0].publicKey).toEqual(mockKey);
        expect(comp.keyCount()).toBe(2);
    });

    it('should delete SSH key', async () => {
        sshServiceMock.getSshPublicKeys.mockReturnValue(of(mockedUserSshKeys));
        sshServiceMock.deleteSshPublicKey.mockReturnValue(of(new HttpResponse({ status: 200 })));
        comp.ngOnInit();
        comp.deleteSshKey(mockedUserSshKeys[0]);
        expect(sshServiceMock.deleteSshPublicKey).toHaveBeenCalled();
    });

    it('should fail to load SSH keys', () => {
        sshServiceMock.getSshPublicKeys.mockReturnValue(throwError(() => new HttpResponse({ body: new Blob() })));
        comp.ngOnInit();
        expect(comp.keyCount()).toBe(0);
        expect(alertServiceMock.error).toHaveBeenCalled();
    });

    /**
     * The row actions live in a menu whose content is destroyed the moment an item is activated, so the
     * confirmation the item opens has to outlive it.
     */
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

        const openRowMenu = () => {
            const trigger = templateFixture.nativeElement.querySelector('tbody button[aria-haspopup="menu"]') as HTMLButtonElement;
            expect(trigger).not.toBeNull();
            trigger.click();
            templateFixture.detectChanges();
        };

        const menuItem = (label: string) => [...document.querySelectorAll('[role="menuitem"]')].find((item) => (item.textContent ?? '').includes(label)) as HTMLElement | undefined;

        it('deletes the key after the menu that opened the confirmation is gone', () => {
            openRowMenu();

            const deleteItem = menuItem('deleteSshKey');
            expect(deleteItem).toBeDefined();
            deleteItem!.click();
            templateFixture.detectChanges();

            // Activating the item closes the menu, which is exactly what used to take the delete handler with it.
            expect(document.querySelector('[role="menu"]')).toBeNull();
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
            openRowMenu();
            menuItem('viewExistingSshKey')!.click();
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
