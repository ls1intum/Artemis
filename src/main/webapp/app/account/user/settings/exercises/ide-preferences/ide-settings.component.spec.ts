import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CUSTOM_ELEMENTS_SCHEMA } from '@angular/core';
import { Subject, of, throwError } from 'rxjs';
import { ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { IdeSettingsComponent } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.component';
import { IdeSettingsService } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.service';

describe('IdeSettingsComponent', () => {
    let component: IdeSettingsComponent;
    let fixture: ComponentFixture<IdeSettingsComponent>;

    const mockIdeSettingsService = {
        loadPredefinedIdes: vi.fn(),
        loadIdePreferences: vi.fn(),
        saveIdePreference: vi.fn(),
        deleteIdePreference: vi.fn(),
    };

    beforeEach(async () => {
        mockIdeSettingsService.loadPredefinedIdes.mockReset().mockReturnValue(of([{ name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' }]));
        mockIdeSettingsService.loadIdePreferences.mockReset().mockResolvedValue(new Map());
        mockIdeSettingsService.saveIdePreference.mockReset();
        mockIdeSettingsService.deleteIdePreference.mockReset();

        await TestBed.configureTestingModule({
            providers: [
                { provide: IdeSettingsService, useValue: mockIdeSettingsService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
            schemas: [CUSTOM_ELEMENTS_SCHEMA],
        }).compileComponents();

        fixture = TestBed.createComponent(IdeSettingsComponent);
        component = fixture.componentInstance;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should load predefined IDEs and IDE preferences on init', async () => {
        const predefinedIdes = [
            { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' },
            { name: 'IntelliJ', deepLink: 'jetbrains://idea/checkout/git?idea.required.plugins.id=Git4Idea&checkout.repo={cloneUrl}' },
        ];
        const idePreferences = new Map([[ProgrammingLanguage.JAVA, predefinedIdes[0]]]);
        const loadedIdePreferences = new Map([
            [ProgrammingLanguage.JAVA, predefinedIdes[0]],
            [ProgrammingLanguage.EMPTY, predefinedIdes[0]],
        ]);

        mockIdeSettingsService.loadPredefinedIdes.mockReturnValue(of(predefinedIdes));
        mockIdeSettingsService.loadIdePreferences.mockReturnValue(Promise.resolve(idePreferences));

        expect(component.isLoading()).toBe(true);

        await component['initializeIdeSettingsComponent']();

        expect(mockIdeSettingsService.loadPredefinedIdes).toHaveBeenCalledOnce();
        expect(mockIdeSettingsService.loadIdePreferences).toHaveBeenCalledOnce();
        expect(component.PREDEFINED_IDE()).toEqual(predefinedIdes);
        expect(component.programmingLanguageToIde()).toEqual(loadedIdePreferences);
        expect(component.assignedProgrammingLanguages()).toEqual([ProgrammingLanguage.JAVA]);
        expect(component.remainingProgrammingLanguages()).toEqual(
            Object.values(ProgrammingLanguage).filter((x) => x !== ProgrammingLanguage.JAVA && x !== ProgrammingLanguage.EMPTY),
        );
        // Rendering is only unblocked after both async loads have completed.
        expect(component.isLoading()).toBe(false);
    });

    it('should save a new language preference and update the lists', () => {
        const programmingLanguage = ProgrammingLanguage.JAVA;
        const ide = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };
        component.PREDEFINED_IDE.set([ide]);
        mockIdeSettingsService.saveIdePreference.mockReturnValue(of(ide));
        component.startCreating();
        component.draftLanguage.set(programmingLanguage);
        component.draftIdeDeepLink.set(ide.deepLink);
        component.saveDraft();

        expect(mockIdeSettingsService.saveIdePreference).toHaveBeenCalledExactlyOnceWith(programmingLanguage, ide);
        expect(component.programmingLanguageToIde().get(programmingLanguage)).toEqual(ide);
        expect(component.assignedProgrammingLanguages()).toContain(programmingLanguage);
        expect(component.remainingProgrammingLanguages()).not.toContain(programmingLanguage);
    });

    it('locks the draft controls and prevents duplicate saves until the request succeeds', () => {
        const ide = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };
        const pendingSave = new Subject<typeof ide>();
        component.PREDEFINED_IDE.set([ide]);
        component.isLoading.set(false);
        mockIdeSettingsService.saveIdePreference.mockReturnValue(pendingSave);
        component.startCreating();
        component.draftLanguage.set(ProgrammingLanguage.PYTHON);
        component.draftIdeDeepLink.set(ide.deepLink);
        fixture.detectChanges();

        const saveButton = fixture.nativeElement.querySelector('[data-testid="save-language-preference-button"]') as HTMLButtonElement;
        const cancelButton = fixture.nativeElement.querySelector('[data-testid="cancel-language-preference-button"]') as HTMLButtonElement;
        saveButton.click();
        fixture.detectChanges();

        expect(saveButton.disabled).toBe(true);
        expect(cancelButton.disabled).toBe(true);
        const selects = fixture.nativeElement.querySelectorAll('tumaet-ui-select button[role="combobox"]') as NodeListOf<HTMLButtonElement>;
        expect(selects).toHaveLength(2);
        expect(Array.from(selects).every((select) => select.disabled)).toBe(true);
        cancelButton.click();
        component.saveDraft();
        expect(component.isCreating()).toBe(true);
        expect(mockIdeSettingsService.saveIdePreference).toHaveBeenCalledExactlyOnceWith(ProgrammingLanguage.PYTHON, ide);

        pendingSave.next(ide);
        pendingSave.complete();
        expect(component.draftSavePending()).toBe(false);
        expect(component.assignedProgrammingLanguages()).toContain(ProgrammingLanguage.PYTHON);
        expect(component.isCreating()).toBe(false);
    });

    it('unlocks the draft controls for a retry when saving fails', () => {
        const ide = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };
        const pendingSave = new Subject<typeof ide>();
        component.PREDEFINED_IDE.set([ide]);
        component.isLoading.set(false);
        mockIdeSettingsService.saveIdePreference.mockReturnValue(pendingSave);
        component.startCreating();
        component.draftLanguage.set(ProgrammingLanguage.PYTHON);
        component.draftIdeDeepLink.set(ide.deepLink);
        fixture.detectChanges();

        (fixture.nativeElement.querySelector('[data-testid="save-language-preference-button"]') as HTMLButtonElement).click();
        pendingSave.error(new Error('save failed'));
        fixture.detectChanges();

        expect(component.draftSavePending()).toBe(false);
        expect(component.isCreating()).toBe(true);
        expect((fixture.nativeElement.querySelector('[data-testid="save-language-preference-button"]') as HTMLButtonElement).disabled).toBe(false);
        expect((fixture.nativeElement.querySelector('[data-testid="cancel-language-preference-button"]') as HTMLButtonElement).disabled).toBe(false);
    });

    it('does not allow starting creation and editing at the same time', () => {
        const savedIde = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };
        component.programmingLanguageToIde.set(new Map([[ProgrammingLanguage.JAVA, savedIde]]));
        component.assignedProgrammingLanguages.set([ProgrammingLanguage.JAVA]);
        component.remainingProgrammingLanguages.set([ProgrammingLanguage.PYTHON]);
        component.isLoading.set(false);
        fixture.detectChanges();

        const addButton = () => fixture.nativeElement.querySelector('[data-testid="add-language-preference-button"]') as HTMLButtonElement;
        const editButton = () => fixture.nativeElement.querySelector('[data-testid="edit-language-preference-button"]') as HTMLButtonElement;

        editButton().click();
        fixture.detectChanges();
        expect(addButton().disabled).toBe(true);
        addButton().click();
        expect(component.isCreating()).toBe(false);

        component.cancelEditing();
        fixture.detectChanges();
        addButton().click();
        fixture.detectChanges();
        expect(editButton().disabled).toBe(true);
        editButton().click();
        expect(component.editingLanguage()).toBeUndefined();
    });

    it('should change the IDE for a programming language', () => {
        const programmingLanguage = ProgrammingLanguage.JAVA;
        const intelliJ = { name: 'IntelliJ', deepLink: 'intellij://open?url={cloneUrl}' };

        const idePreferences = new Map([[programmingLanguage, { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' }]]);
        component.programmingLanguageToIde.set(idePreferences);

        // Clear any previous calls that may have been triggered by the signal update
        mockIdeSettingsService.saveIdePreference.mockClear();
        mockIdeSettingsService.saveIdePreference.mockReturnValue(of(intelliJ));

        component.changeIde(programmingLanguage, intelliJ);

        expect(mockIdeSettingsService.saveIdePreference).toHaveBeenCalledExactlyOnceWith(programmingLanguage, intelliJ);
        expect(component.programmingLanguageToIde().get(programmingLanguage)).toEqual(intelliJ);
    });

    it('should remove a programming language and update the lists', () => {
        const programmingLanguage = ProgrammingLanguage.JAVA;
        const idePreferences = new Map([[programmingLanguage, { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' }]]);
        component.programmingLanguageToIde.set(idePreferences);
        component.assignedProgrammingLanguages.set([programmingLanguage]);
        component.remainingProgrammingLanguages.set([]);

        mockIdeSettingsService.deleteIdePreference.mockReturnValue(of(null));

        component.removeProgrammingLanguage(programmingLanguage);

        expect(mockIdeSettingsService.deleteIdePreference).toHaveBeenCalledExactlyOnceWith(programmingLanguage);
        expect(component.programmingLanguageToIde().size).toBe(0);
        expect(component.assignedProgrammingLanguages()).not.toContain(programmingLanguage);
        expect(component.remainingProgrammingLanguages()).toContain(programmingLanguage);
    });

    it('shows JetBrains guidance for a saved or draft JetBrains IDE', () => {
        const jetBrainsIde = { name: 'IntelliJ', deepLink: 'jetbrains://idea/checkout/git?checkout.repo={cloneUrl}' };
        const vsCode = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };
        component.programmingLanguageToIde.set(new Map([[ProgrammingLanguage.EMPTY, vsCode]]));
        expect(component.showJetBrainsHelp()).toBe(false);

        component.startCreating();
        component.draftIdeDeepLink.set(jetBrainsIde.deepLink);
        expect(component.showJetBrainsHelp()).toBe(true);

        component.cancelEditing();
        expect(component.showJetBrainsHelp()).toBe(false);
        component.programmingLanguageToIde.set(new Map([[ProgrammingLanguage.JAVA, jetBrainsIde]]));
        expect(component.showJetBrainsHelp()).toBe(true);
    });

    it('should keep the saved selection when the save fails', () => {
        const programmingLanguage = ProgrammingLanguage.JAVA;
        const saved = { name: 'VS Code', deepLink: 'vscode://vscode.git/clone?url={cloneUrl}' };
        component.programmingLanguageToIde.set(new Map([[programmingLanguage, saved]]));
        mockIdeSettingsService.saveIdePreference.mockClear();
        mockIdeSettingsService.saveIdePreference.mockReturnValue(throwError(() => new Error('save failed')));

        component.changeIde(programmingLanguage, { name: 'CLion', deepLink: 'jetbrains://clion/checkout/git?checkout.repo={cloneUrl}' });

        expect(component.programmingLanguageToIde().get(programmingLanguage)).toBe(saved);
    });
});
