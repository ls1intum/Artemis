import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute } from '@angular/router';
import { of } from 'rxjs';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseLanguageComponent } from 'app/programming/manage/update/update-components/language/programming-exercise-language.component';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { provideHttpClient } from '@angular/common/http';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MAX_PACKAGE_NAME_LENGTH } from 'app/foundation/constants/input.constants';

describe('ProgrammingExerciseLanguageComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseLanguageComponent>;
    let comp: ProgrammingExerciseLanguageComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                {
                    provide: ActivatedRoute,
                    useValue: { queryParams: of({}) },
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
        });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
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

    it.each([
        ['a'.repeat(MAX_PACKAGE_NAME_LENGTH + 1), true],
        ['validpackage', false],
    ])('marks the package name %s as invalid: %s', async (packageName, invalid) => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.programmingLanguage = ProgrammingLanguage.JAVA;
        exercise.packageName = packageName;
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', Object.assign({}, programmingExerciseCreationConfigMock, { packageNameRequired: true }));
        await fixture.whenStable();
        const packageNameInput: HTMLInputElement = fixture.nativeElement.querySelector('#field_packageName');
        expect(packageNameInput.maxLength).toBe(MAX_PACKAGE_NAME_LENGTH);
        packageNameInput.dispatchEvent(new Event('blur'));
        await fixture.whenStable();
        expect(packageNameInput.getAttribute('aria-invalid') === 'true').toBe(invalid);
        expect(!!fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.exercise.form.packageName.maxlength"]')).toBe(invalid);
    });

    it('should report a package name typed by the instructor, so it is no longer generated', () => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.programmingLanguage = ProgrammingLanguage.JAVA;
        const onPackageNameEdited = vi.fn();
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput(
            'programmingExerciseCreationConfig',
            Object.assign({}, programmingExerciseCreationConfigMock, { packageNameRequired: true, onPackageNameEdited }),
        );
        fixture.detectChanges();

        const packageNameInput: HTMLInputElement = fixture.nativeElement.querySelector('#field_packageName');
        packageNameInput.value = 'com.example.sorting';
        packageNameInput.dispatchEvent(new Event('input'));

        expect(onPackageNameEdited).toHaveBeenCalledOnce();
        expect(exercise.packageName).toBe('com.example.sorting');
    });

    describe('package name', () => {
        const show = async (language: ProgrammingLanguage, projectType: ProjectType | undefined, packageName: string) => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.programmingLanguage = language;
            exercise.projectType = projectType;
            exercise.packageName = packageName;
            fixture.componentRef.setInput('programmingExercise', exercise);
            const config = Object.assign({}, programmingExerciseCreationConfigMock, {
                packageNameRequired: true,
                packageNamePattern: '^[a-z]+$',
                projectTypes: [ProjectType.PLAIN_MAVEN],
                modePickerOptions: [{ value: ProjectType.PLAIN_MAVEN, label: 'Maven' }],
            });
            fixture.componentRef.setInput('programmingExerciseCreationConfig', config);
            await fixture.whenStable();
        };

        it('follows the programming language and is in front of the project type', async () => {
            await show(ProgrammingLanguage.JAVA, ProjectType.PLAIN_MAVEN, 'example');
            const fields = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('[id^="field_"]')).map((field) => field.id);
            expect(fields).toEqual(['field_programmingLanguage', 'field_packageName', 'field_projectType', 'field_with_dependencies']);
        });

        it.each([
            [ProgrammingLanguage.JAVA, ProjectType.PLAIN_MAVEN, 'field_packageName', 'JAVA'],
            [ProgrammingLanguage.JAVA, ProjectType.MAVEN_BLACKBOX, 'field_packageName', 'JAVA_BLACKBOX'],
            [ProgrammingLanguage.SWIFT, ProjectType.XCODE, 'field_appName', 'SWIFT'],
        ])('has one short line for an invalid name of %s %s and the rules behind the help icon', async (language, projectType, inputId, rules) => {
            await show(language, projectType, '1 Invalid');
            const input: HTMLInputElement = fixture.nativeElement.querySelector(`#${inputId}`);
            expect(fixture.nativeElement.querySelector('[role="alert"]')).toBeNull();

            input.dispatchEvent(new Event('blur'));
            await fixture.whenStable();
            const error: HTMLElement = fixture.nativeElement.querySelector('[role="alert"]');
            expect(error.classList).toContain('text-state-danger');
            expect(error.querySelector('[jhiTranslate="artemisApp.exercise.form.packageName.invalid"]')).not.toBeNull();
            expect(input.getAttribute('aria-describedby')).toContain(error.id);
            expect(fixture.nativeElement.querySelector('tumaet-ui-message')).toBeNull();
            const help = fixture.debugElement.query(By.css('[role="alert"] jhi-help-icon')).componentInstance as HelpIconComponent;
            expect(help.text()).toBe(`artemisApp.exercise.form.packageName.pattern.${rules}`);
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

    it.each([
        ['a new exercise', false, undefined, undefined],
        ['a saved exercise', false, 42, 'artemisApp.programmingExercise.projectIdentityLocked'],
        ['an import', true, undefined, 'artemisApp.programmingExercise.projectIdentityImported'],
    ])('says for %s why the project cannot be changed', (_case, isImport, id, hint) => {
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.id = id;
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('isImport', isImport);
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="project-identity-hint"]')?.textContent.trim()).toBe(hint);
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
            fixture.componentRef.setInput('programmingExerciseCreationConfig', {
                ...comp.programmingExerciseCreationConfig(),
                modePickerOptions: [{ value: ProjectType.FACT, label: 'FACT' }],
            });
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
