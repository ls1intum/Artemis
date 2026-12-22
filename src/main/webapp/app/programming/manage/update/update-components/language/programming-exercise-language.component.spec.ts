import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Signal } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { of } from 'rxjs';
import { NgModel } from '@angular/forms';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseLanguageComponent } from 'app/programming/manage/update/update-components/language/programming-exercise-language.component';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { provideHttpClient } from '@angular/common/http';
import { TheiaService } from 'app/programming/shared/services/theia.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MAX_PACKAGE_NAME_LENGTH } from 'app/foundation/constants/input.constants';

/**
 * Typed view onto the `packageNameField` viewChild signal so the spec can stub it directly
 * instead of depending on real NgModel validity timing in the zoneless test environment.
 */
type LanguageInternals = ProgrammingExerciseLanguageComponent & {
    packageNameField: Signal<NgModel | undefined>;
};
const internals = (c: ProgrammingExerciseLanguageComponent): LanguageInternals => c as LanguageInternals;

describe('ProgrammingExerciseLanguageComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseLanguageComponent>;
    let comp: ProgrammingExerciseLanguageComponent;

    let theiaServiceMock!: { getTheiaImages: ReturnType<typeof vi.fn> };

    beforeEach(() => {
        theiaServiceMock = {
            getTheiaImages: vi.fn(),
        };
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                {
                    provide: ActivatedRoute,
                    useValue: { queryParams: of({}) },
                },
                {
                    provide: TheiaService,
                    useValue: theiaServiceMock,
                },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        fixture = TestBed.createComponent(ProgrammingExerciseLanguageComponent);
        comp = fixture.componentInstance;
        fixture.componentRef.setInput('programmingExerciseCreationConfig', programmingExerciseCreationConfigMock);
        fixture.componentRef.setInput('programmingExercise', new ProgrammingExercise(undefined, undefined));
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', {
            programmingLanguage: true,
            projectType: true,
            withExemplaryDependency: true,
            packageName: true,
            enableStaticCodeAnalysis: true,
            sequentialTestRuns: true,
        });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it('should not load TheiaComponent when online IDE is not allowed', () => {
        fixture.componentRef.setInput('allowOnlineIde', false);
        fixture.detectChanges();
        expect(comp.programmingExerciseTheiaComponent()).toBeUndefined();
    });

    it('should load TheiaComponent when online IDE is allowed', () => {
        theiaServiceMock.getTheiaImages.mockReturnValue(of({}));
        fixture.componentRef.setInput('allowOnlineIde', true);
        fixture.detectChanges();
        expect(comp.programmingExerciseTheiaComponent()).toBeDefined();
    });

    it('should show the online IDE settings as soon as the online IDE is allowed', () => {
        theiaServiceMock.getTheiaImages.mockReturnValue(of({}));
        fixture.componentRef.setInput('allowOnlineIde', false);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('#field_onlineIdeExperienceLevel')).toBeNull();

        // The checkbox in the mode section only changes the exercise in place; the parent passes the new value on.
        comp.programmingExercise().allowOnlineIde = true;
        fixture.componentRef.setInput('allowOnlineIde', true);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('#field_onlineIdeExperienceLevel')).not.toBeNull();
    });

    it.each([
        [ProgrammingLanguage.JAVA, ProjectType.PLAIN_MAVEN, '#field_packageName', 'org.example'],
        [ProgrammingLanguage.KOTLIN, undefined, '#field_packageName', 'org.example'],
        [ProgrammingLanguage.SWIFT, ProjectType.XCODE, '#field_appName', 'ExampleApp'],
    ] as const)('locks the archived %s project identity during a Sharing import', async (language, projectType, field, name) => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.programmingLanguage = language;
        exercise.projectType = projectType;
        exercise.packageName = name;
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('isImport', true);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', { ...programmingExerciseCreationConfigMock, packageNameRequired: true });
        fixture.detectChanges();
        await fixture.whenStable();

        const input: HTMLInputElement = fixture.nativeElement.querySelector(field);
        expect(input.value).toBe(name);
        expect(input.disabled).toBe(true);
    });

    it('should mark package name as invalid when it exceeds the maximum length', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.programmingLanguage = ProgrammingLanguage.JAVA;
        exercise.packageName = 'a'.repeat(MAX_PACKAGE_NAME_LENGTH + 1);
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', Object.assign({}, programmingExerciseCreationConfigMock, { packageNameRequired: true }));
        fixture.detectChanges();
        const packageNameInput: HTMLInputElement = fixture.nativeElement.querySelector('#field_packageName');
        expect(packageNameInput.maxLength).toBe(MAX_PACKAGE_NAME_LENGTH);
        vi.spyOn(internals(comp), 'packageNameField').mockReturnValue({ valid: false } as NgModel);
        expect(comp.isPackageNameValid()).toBe(false);
    });

    it('should mark package name as valid when it is within the maximum length', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.programmingLanguage = ProgrammingLanguage.JAVA;
        exercise.packageName = 'validpackage';
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', Object.assign({}, programmingExerciseCreationConfigMock, { packageNameRequired: true }));
        fixture.detectChanges();
        const packageNameInput: HTMLInputElement = fixture.nativeElement.querySelector('#field_packageName');
        expect(packageNameInput.maxLength).toBe(MAX_PACKAGE_NAME_LENGTH);
        vi.spyOn(internals(comp), 'packageNameField').mockReturnValue({ valid: true } as NgModel);
        expect(comp.isPackageNameValid()).toBe(true);
    });

    describe('sequential test runs checkbox', () => {
        const getSequentialTestRunsCheckbox = (): HTMLInputElement => fixture.nativeElement.querySelector('#field_sequentialTestRuns');

        const setUp = async (configOverrides: Partial<ProgrammingExerciseCreationConfig>) => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.buildConfig = new ProgrammingExerciseBuildConfig();
            exercise.buildConfig.sequentialTestRuns = true;
            fixture.componentRef.setInput('programmingExercise', exercise);
            fixture.componentRef.setInput(
                'programmingExerciseCreationConfig',
                Object.assign({}, programmingExerciseCreationConfigMock, { sequentialTestRunsAllowed: true }, configOverrides),
            );
            fixture.detectChanges();
            // NgModel applies the disabled state in a microtask
            await fixture.whenStable();
        };

        it('should be enabled when a new exercise is created', async () => {
            await setUp({});
            expect(getSequentialTestRunsCheckbox().disabled).toBe(false);
        });

        it('should be disabled when importing from a file', async () => {
            await setUp({ isImportFromFile: true });
            expect(getSequentialTestRunsCheckbox().disabled).toBe(true);
        });

        it('should be disabled when using an external import', async () => {
            await setUp({ isExternalImport: true });
            expect(getSequentialTestRunsCheckbox().disabled).toBe(true);
        });
    });

    describe('programming language selector', () => {
        const getLanguageSelect = (): HTMLSelectElement => fixture.nativeElement.querySelector('#field_programmingLanguage');

        const setUp = async (isImport: boolean, exerciseId?: number) => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.id = exerciseId;
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.buildConfig = new ProgrammingExerciseBuildConfig();
            fixture.componentRef.setInput('programmingExercise', exercise);
            fixture.componentRef.setInput('isImport', isImport);
            fixture.componentRef.setInput('programmingExerciseCreationConfig', {
                ...programmingExerciseCreationConfigMock,
                supportedLanguages: [ProgrammingLanguage.JAVA, ProgrammingLanguage.PYTHON],
            });
            fixture.detectChanges();
            // NgModel applies the disabled state in a microtask
            await fixture.whenStable();
        };

        it('should be enabled when a new exercise is created', async () => {
            await setUp(false);
            expect(getLanguageSelect().disabled).toBe(false);
        });

        it('should be disabled when editing an existing exercise', async () => {
            await setUp(false, 42);
            expect(getLanguageSelect().disabled).toBe(true);
        });

        it('should be disabled during import', async () => {
            await setUp(true);
            expect(getLanguageSelect().disabled).toBe(true);
        });
    });

    describe('project type picker', () => {
        const getProjectTypeButtons = (): HTMLButtonElement[] => Array.from(fixture.nativeElement.querySelectorAll('#field_projectType button'));

        const setUp = (isImport: boolean, configOverrides: Partial<ProgrammingExerciseCreationConfig> = {}) => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.buildConfig = new ProgrammingExerciseBuildConfig();
            fixture.componentRef.setInput('programmingExercise', exercise);
            fixture.componentRef.setInput('isImport', isImport);
            fixture.componentRef.setInput(
                'programmingExerciseCreationConfig',
                Object.assign({}, programmingExerciseCreationConfigMock, {
                    projectTypes: [ProjectType.PLAIN_GRADLE, ProjectType.PLAIN_MAVEN, ProjectType.MAVEN_BLACKBOX],
                    modePickerOptions: [
                        { value: ProjectType.PLAIN_GRADLE, label: 'Gradle', btnClass: 'btn-primary' },
                        { value: ProjectType.MAVEN_BLACKBOX, label: 'Blackbox', btnClass: 'btn-primary' },
                    ],
                    selectedProjectType: ProjectType.PLAIN_GRADLE,
                    ...configOverrides,
                }),
            );
            fixture.detectChanges();
        };

        it('should be enabled when a new exercise is created', () => {
            setUp(false);
            expect(getProjectTypeButtons()).toHaveLength(2);
            expect(getProjectTypeButtons().every((button) => !button.disabled)).toBe(true);
        });

        it('should be disabled during import', () => {
            setUp(true);
            expect(getProjectTypeButtons()).toHaveLength(2);
            expect(getProjectTypeButtons().every((button) => button.disabled)).toBe(true);
        });

        /** NgModel writes in a microtask after the first render, which the second pass then shows. */
        const showWrittenValue = async () => {
            await fixture.whenStable();
            fixture.detectChanges();
        };
        const pressed = () => getProjectTypeButtons().map((button) => button.getAttribute('aria-pressed'));

        it('should report only a project type that the user chooses', async () => {
            const onProjectTypeChange = vi.fn((projectType: ProjectType) => projectType);
            setUp(false, { onProjectTypeChange });
            await showWrittenValue();
            expect(fixture.nativeElement.querySelector('tumaet-ui-select-button#field_projectType [data-testid="picker-option"]')).not.toBeNull();
            expect(pressed()).toEqual(['true', 'false']);
            expect(onProjectTypeChange).not.toHaveBeenCalled();

            getProjectTypeButtons()[1].click();

            expect(onProjectTypeChange).toHaveBeenCalledExactlyOnceWith(ProjectType.MAVEN_BLACKBOX);
        });

        it('should keep showing the previous project type when the change is refused', async () => {
            setUp(false, { onProjectTypeChange: () => ProjectType.PLAIN_GRADLE });
            await showWrittenValue();

            getProjectTypeButtons()[1].click();
            await fixture.whenStable();

            expect(pressed()).toEqual(['true', 'false']);
        });

        it('should show the project types of a newly selected language', async () => {
            setUp(false);
            await fixture.whenStable();
            // The parent hands over the same config object and only replaces the options on it.
            comp.programmingExerciseCreationConfig().modePickerOptions = [{ value: ProjectType.FACT, label: 'FACT' }];
            fixture.componentRef.setInput('allowOnlineIde', false);
            fixture.componentRef.setInput('isImport', true);
            await fixture.whenStable();

            expect(getProjectTypeButtons().map((button) => button.textContent?.trim())).toEqual(['FACT']);
        });

        it('should not offer the with dependencies option when using an external import', () => {
            const isEditFieldDisplayedRecord = { programmingLanguage: true, projectType: true, withExemplaryDependency: true, packageName: true };
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', isEditFieldDisplayedRecord);
            setUp(false);
            expect(fixture.nativeElement.querySelector('#field_with_dependencies')).not.toBeNull();
            setUp(true);
            expect(fixture.nativeElement.querySelector('#field_with_dependencies')).toBeNull();
        });
    });
});
