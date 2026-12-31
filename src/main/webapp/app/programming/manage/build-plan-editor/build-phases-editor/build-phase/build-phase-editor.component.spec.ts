import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { BuildPhaseEditorComponent } from './build-phase-editor.component';
import { BUILD_PHASE_CONDITION, BuildPhase } from 'app/programming/shared/entities/build-plan-phases.model';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { MonacoEditorFitTextComponent } from '../monaco-editor-auto-size/monaco-editor-fit-text.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import enGlobal from 'src/main/webapp/i18n/en/global.json';
import deGlobal from 'src/main/webapp/i18n/de/global.json';
import enProgrammingExercise from 'src/main/webapp/i18n/en/programmingExercise.json';
import deProgrammingExercise from 'src/main/webapp/i18n/de/programmingExercise.json';

describe('BuildPhaseEditorComponent', () => {
    let component: BuildPhaseEditorComponent;
    let fixture: ComponentFixture<BuildPhaseEditorComponent>;

    const initialPhase: BuildPhase = {
        name: 'build',
        script: 'echo "building..."',
        condition: 'ALWAYS',
        forceRun: false,
        resultPaths: ['**/results.xml', '**/coverage.xml'],
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [BuildPhaseEditorComponent],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        })
            .overrideComponent(BuildPhaseEditorComponent, {
                remove: { imports: [MonacoEditorFitTextComponent, TranslateDirective, ArtemisTranslatePipe] },
                add: { imports: [MockComponent(MonacoEditorFitTextComponent), MockDirective(TranslateDirective), MockPipe(ArtemisTranslatePipe, (key: string) => key)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(BuildPhaseEditorComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('phase', { ...initialPhase, resultPaths: [...initialPhase.resultPaths] });
        fixture.componentRef.setInput('index', 1);
        fixture.componentRef.setInput('phaseNames', ['phase-1', initialPhase.name, 'phase-3']);
        fixture.componentRef.setInput('isLast', false);
        fixture.detectChanges();
    });

    const getPhaseNameInput = () => fixture.debugElement.nativeElement.querySelector('#phase-name-input-1') as HTMLInputElement;
    const getScriptEditor = () => fixture.debugElement.query(By.css('[data-testid="script-editor"]'));
    const getResultPathInput = (index: number) => fixture.debugElement.nativeElement.querySelector(`[data-testid="result-path-input-${index}"]`) as HTMLInputElement | null;
    const getMoveUpButton = () => fixture.debugElement.nativeElement.querySelector(`#move-up-button-${component.index()}`) as HTMLButtonElement;
    const getMoveDownButton = () => fixture.debugElement.nativeElement.querySelector(`#move-down-button-${component.index()}`) as HTMLButtonElement;
    const getDeletePhaseButton = () => fixture.debugElement.nativeElement.querySelector(`#delete-phase-button-${component.index()}`) as HTMLButtonElement;
    const getAddResultPathButton = () => fixture.debugElement.nativeElement.querySelector(`#add-result-path-button-${component.index()}`) as HTMLButtonElement;
    const getDeleteResultPathButton = (index: number) =>
        fixture.debugElement.nativeElement.querySelector(`[data-testid="delete-result-path-button-${index}"]`) as HTMLButtonElement | null;

    describe('conditionOptions', () => {
        it('should generate options from BUILD_PHASE_CONDITION', () => {
            const options = component.conditionOptions();

            expect(options.length).toBe(Object.keys(BUILD_PHASE_CONDITION).length);
            expect(options).toContainEqual({ value: 'ALWAYS', label: 'artemisApp.programmingExercise.buildPhasesEditor.conditions.always' });
            expect(options).toContainEqual({ value: 'AFTER_DUE_DATE', label: 'artemisApp.programmingExercise.buildPhasesEditor.conditions.afterDueDate' });
            expect(options).not.toContainEqual({ value: 'FORCE_RUN', label: 'artemisApp.programmingExercise.buildPhasesEditor.conditions.forceRun' });
        });
    });

    describe('updateName', () => {
        it('should update the phase name', () => {
            const nameInput = getPhaseNameInput();
            nameInput.value = 'new-name';
            nameInput.dispatchEvent(new Event('input'));
            fixture.detectChanges();

            expect(component.phase().name).toBe('new-name');
        });

        it('should preserve other phase properties', () => {
            const nameInput = getPhaseNameInput();
            nameInput.value = 'updated';
            nameInput.dispatchEvent(new Event('input'));
            fixture.detectChanges();

            const phase = component.phase();
            expect(phase.script).toBe(initialPhase.script);
            expect(phase.condition).toBe(initialPhase.condition);
            expect(phase.forceRun).toBe(initialPhase.forceRun);
            expect(phase.resultPaths).toEqual(initialPhase.resultPaths);
        });

        it('should report duplicate names case-insensitively as invalid', () => {
            fixture.componentRef.setInput('phaseNames', ['build', 'BUILD']);
            fixture.detectChanges();

            expect(component.isNameUnique()).toBe(false);
            expect(component.isNameValid()).toBe(false);
            expect(component.shouldShowNameValidationError()).toBe(true);
            expect(component.nameValidationMessageKey()).toBe('artemisApp.programmingExercise.buildPhasesEditor.phaseNameDuplicate');
        });

        it('should report invalid characters as invalid', () => {
            component.phase.set({ ...component.phase(), name: 'bad name' });
            fixture.detectChanges();

            expect(component.isNamePatternValid()).toBe(false);
            expect(component.isNameValid()).toBe(false);
            expect(component.shouldShowNameValidationError()).toBe(true);
            expect(component.nameValidationMessageKey()).toBe('artemisApp.programmingExercise.buildPhasesEditor.phaseNameInvalidCharacters');
        });

        it.each(['main', 'Main'])('should report the reserved name %j with its own message', (reservedName) => {
            component.phase.set({ ...component.phase(), name: reservedName });
            fixture.detectChanges();

            expect(component.isNamePatternValid()).toBe(true);
            expect(component.isNameReserved()).toBe(true);
            expect(component.isNameValid()).toBe(false);
            expect(component.shouldShowNameValidationError()).toBe(true);
            // a reserved name obeys every character rule, so the message must name the actual reason
            expect(component.nameValidationMessageKey()).toBe('artemisApp.programmingExercise.buildPhasesEditor.phaseNameReserved');
        });

        it('should show validation error for empty phase name', () => {
            component.phase.set({ ...component.phase(), name: '' });
            fixture.detectChanges();

            expect(component.shouldShowNameValidationError()).toBe(true);
        });
    });

    describe('updateScript', () => {
        it('should update the phase script', () => {
            const newScript = 'echo test';
            getScriptEditor().triggerEventHandler('textChange', newScript);
            fixture.detectChanges();

            expect(component.phase().script).toBe(newScript);
        });

        it('should preserve other phase properties', () => {
            getScriptEditor().triggerEventHandler('textChange', 'new script');
            fixture.detectChanges();

            const phase = component.phase();
            expect(phase.name).toBe(initialPhase.name);
            expect(phase.condition).toBe(initialPhase.condition);
            expect(phase.forceRun).toBe(initialPhase.forceRun);
        });
    });

    describe('updateCondition', () => {
        it('should update the phase condition', () => {
            component.updateCondition('AFTER_DUE_DATE');

            expect(component.phase().condition).toBe('AFTER_DUE_DATE');
        });

        it('should preserve other phase properties', () => {
            component.updateCondition('AFTER_DUE_DATE');

            const phase = component.phase();
            expect(phase.name).toBe(initialPhase.name);
            expect(phase.script).toBe(initialPhase.script);
            expect(phase.forceRun).toBe(initialPhase.forceRun);
        });
    });

    describe('updateForceRun', () => {
        it('should update forceRun', () => {
            component.updateForceRun(true);

            expect(component.phase().forceRun).toBe(true);
        });

        it('should preserve other phase properties', () => {
            component.updateForceRun(true);

            const phase = component.phase();
            expect(phase.name).toBe(initialPhase.name);
            expect(phase.script).toBe(initialPhase.script);
            expect(phase.condition).toBe(initialPhase.condition);
        });
    });

    describe('updateTestsExpected', () => {
        it('should clear resultPaths when tests are not expected', () => {
            component.updateTestsExpected(false);

            expect(component.phase().resultPaths).toEqual([]);
        });

        it('should add one empty result path when tests are expected without cached values', () => {
            fixture.componentRef.setInput('phase', { ...initialPhase, resultPaths: [] });
            fixture.detectChanges();

            component.updateTestsExpected(true);

            expect(component.phase().resultPaths).toEqual(['']);
        });

        it('should restore cached resultPaths when tests are enabled again', () => {
            component.updateTestsExpected(false);
            fixture.detectChanges();

            component.updateTestsExpected(true);

            expect(component.phase().resultPaths).toEqual(['**/results.xml', '**/coverage.xml']);
        });
    });

    describe('updateResultPath', () => {
        it('should update result path at specified index', () => {
            const resultPathInput = getResultPathInput(0)!;
            resultPathInput.value = '**/new-results.xml';
            resultPathInput.dispatchEvent(new Event('input'));
            fixture.detectChanges();

            expect(component.phase().resultPaths[0]).toBe('**/new-results.xml');
            expect(component.phase().resultPaths[1]).toBe('**/coverage.xml');
        });

        it('should update result path at last index', () => {
            const resultPathInput = getResultPathInput(1)!;
            resultPathInput.value = '**/updated.xml';
            resultPathInput.dispatchEvent(new Event('input'));
            fixture.detectChanges();

            expect(component.phase().resultPaths[0]).toBe('**/results.xml');
            expect(component.phase().resultPaths[1]).toBe('**/updated.xml');
        });

        it('should handle empty resultPaths array', () => {
            fixture.componentRef.setInput('phase', { ...initialPhase, resultPaths: [] });
            fixture.detectChanges();

            component.updateTestsExpected(true);
            fixture.detectChanges();

            const resultPathInput = getResultPathInput(0)!;
            resultPathInput.value = 'new-path';
            resultPathInput.dispatchEvent(new Event('input'));
            fixture.detectChanges();

            expect(component.phase().resultPaths[0]).toBe('new-path');
        });
    });

    describe('addResultPath', () => {
        it('should add an empty result path', () => {
            const initialLength = component.phase().resultPaths.length;
            getAddResultPathButton().click();
            fixture.detectChanges();

            expect(component.phase().resultPaths.length).toBe(initialLength + 1);
            expect(component.phase().resultPaths[initialLength]).toBe('');
        });

        it('should add to empty resultPaths', () => {
            fixture.componentRef.setInput('phase', { ...initialPhase, resultPaths: [] });
            fixture.detectChanges();

            component.addResultPath();

            expect(component.phase().resultPaths.length).toBe(1);
            expect(component.phase().resultPaths[0]).toBe('');
        });

        it('should handle undefined resultPaths', () => {
            fixture.componentRef.setInput('phase', { ...initialPhase, resultPaths: undefined as any });
            fixture.detectChanges();

            component.addResultPath();

            expect(component.phase().resultPaths.length).toBe(1);
        });
    });

    describe('deleteResultPath', () => {
        it('should remove result path at specified index', () => {
            getDeleteResultPathButton(0)!.click();
            fixture.detectChanges();

            expect(component.phase().resultPaths.length).toBe(1);
            expect(component.phase().resultPaths[0]).toBe('**/coverage.xml');
        });

        it('should remove last result path', () => {
            getDeleteResultPathButton(1)!.click();
            fixture.detectChanges();

            expect(component.phase().resultPaths.length).toBe(1);
            expect(component.phase().resultPaths[0]).toBe('**/results.xml');
        });

        it('should handle deleting from single-item array', () => {
            fixture.componentRef.setInput('phase', { ...initialPhase, resultPaths: ['single'] });
            fixture.detectChanges();

            getDeleteResultPathButton(0)!.click();
            fixture.detectChanges();

            expect(component.phase().resultPaths.length).toBe(0);
        });
    });

    describe('outputs', () => {
        it('gives the phase delete button an accessible name', () => {
            expect(getDeletePhaseButton().getAttribute('aria-label')).toBe('artemisApp.programmingExercise.buildPhasesEditor.deletePhaseLabel');
        });

        it('should emit delete event', () => {
            const deleteSpy = vi.fn();
            component.delete.subscribe(deleteSpy);

            getDeletePhaseButton().click();
            fixture.detectChanges();

            expect(deleteSpy).toHaveBeenCalledOnce();
        });

        it('should emit moveUp event', () => {
            const moveUpSpy = vi.fn();
            component.moveUp.subscribe(moveUpSpy);

            getMoveUpButton().click();
            fixture.detectChanges();

            expect(moveUpSpy).toHaveBeenCalledOnce();
        });

        it('should emit moveDown event', () => {
            const moveDownSpy = vi.fn();
            component.moveDown.subscribe(moveDownSpy);

            getMoveDownButton().click();
            fixture.detectChanges();

            expect(moveDownSpy).toHaveBeenCalledOnce();
        });
    });

    describe('button states', () => {
        it('should disable the move up button for the first phase', () => {
            fixture.componentRef.setInput('index', 0);
            fixture.detectChanges();

            expect(getMoveUpButton().disabled).toBe(true);
        });

        it('should disable the move down button for the last phase', () => {
            fixture.componentRef.setInput('isLast', true);
            fixture.detectChanges();

            expect(getMoveDownButton().disabled).toBe(true);
        });

        it('should disable the delete button when there is only one phase', () => {
            fixture.componentRef.setInput('index', 0);
            fixture.componentRef.setInput('isLast', true);
            fixture.detectChanges();

            expect(getDeletePhaseButton().disabled).toBe(true);
        });
    });

    it('should show the script as a code block if the phase is read-only', async () => {
        fixture.componentRef.setInput('readonly', true);
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('[data-testid="readonly-script"] pre code')?.textContent?.trim()).toBe(initialPhase.script);
        }, 5000);
    });

    describe('expected tests before due date warning', () => {
        const warningKey = 'artemisApp.programmingExercise.buildPhasesEditor.expectedTestsBeforeDueDateWarning';
        const getTranslateKeys = () => fixture.debugElement.queryAll(By.directive(TranslateDirective)).map((element) => element.injector.get(TranslateDirective).jhiTranslate());

        it('should show the instruction that points to the build plan editor on the read-only detail view in exam mode', () => {
            fixture.componentRef.setInput('readonly', true);
            fixture.componentRef.setInput('isExamMode', true);
            fixture.detectChanges();

            expect(getTranslateKeys()).toContain(warningKey);
        });

        it('should only show the short warning while editing, because the user is already in the build plan editor', () => {
            fixture.componentRef.setInput('isExamMode', true);
            fixture.detectChanges();

            expect(getTranslateKeys()).not.toContain(warningKey);
            expect(getTranslateKeys()).toContain('artemisApp.programmingExercise.buildPhasesEditor.expectedTestsBeforeDueDateEditorWarning');
        });

        it.each([
            ['en', enGlobal, enProgrammingExercise],
            ['de', deGlobal, deProgrammingExercise],
        ])('should name the actual %s labels of the build plan editor in the instruction', (_language, global, programmingExercise) => {
            const buildPhasesEditor = programmingExercise.artemisApp.programmingExercise.buildPhasesEditor;
            const text = buildPhasesEditor.expectedTestsBeforeDueDateWarning;

            expect(text).toContain(`"${global.entity.action.editBuildPlan}"`);
            expect(text).toContain(`"${buildPhasesEditor.condition}"`);
            expect(text).toContain(`"${buildPhasesEditor.conditions.afterDueDate}"`);
        });

        it.each([
            ['en', enProgrammingExercise],
            ['de', deProgrammingExercise],
        ])('should not refer to the removed advanced mode of the exercise form in %s', (_language, programmingExercise) => {
            const text = programmingExercise.artemisApp.programmingExercise.buildPhasesEditor.expectedTestsBeforeDueDateWarning.toLowerCase();

            expect(text).not.toContain('advanced mode');
            expect(text).not.toContain('erweiterten modus');
            expect(text).not.toContain('customize build configuration');
            expect(text).not.toContain('build konfiguration anpassen');
        });
    });
});
