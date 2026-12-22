import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProgrammingExerciseBuildComponent } from 'app/programming/manage/update/update-components/build/programming-exercise-build.component';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { getDisplayedBuildSettings } from 'app/programming/manage/update/programming-exercise-form-sections';
import { IS_DISPLAYED_IN_SIMPLE_MODE, ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { AuxiliaryRepository } from 'app/programming/shared/entities/programming-exercise-auxiliary-repository-model';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { BuildTimeWindowError } from 'app/programming/shared/utils/build-time-window.utils';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ProgrammingExerciseBuildComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseBuildComponent>;
    let comp: ProgrammingExerciseBuildComponent;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { queryParams: of({}) } },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        });
        fixture = TestBed.createComponent(ProgrammingExerciseBuildComponent);
        comp = fixture.componentInstance;
    });

    interface RenderOptions {
        exercise?: ProgrammingExercise;
        language?: ProgrammingLanguage;
        simple?: boolean;
        checkoutSolutionRepositoryAllowed?: boolean;
        config?: Partial<ProgrammingExerciseCreationConfig>;
        shortNameValid?: boolean;
        buildTimeWindowError?: BuildTimeWindowError;
        repositoriesInvalid?: boolean;
    }

    const render = ({ exercise, language = ProgrammingLanguage.JAVA, simple = false, checkoutSolutionRepositoryAllowed = false, config, ...rest }: RenderOptions) => {
        if (!exercise) {
            exercise = new ProgrammingExercise(undefined, undefined);
            exercise.programmingLanguage = language;
            exercise.shortName = 'sorting';
            exercise.buildConfig = new ProgrammingExerciseBuildConfig();
        }
        const creationConfig = Object.assign({}, programmingExerciseCreationConfigMock, { staticCodeAnalysisAllowed: true, checkoutSolutionRepositoryAllowed }, config);
        const displayed = Object.fromEntries(Object.entries(IS_DISPLAYED_IN_SIMPLE_MODE).map(([field, inSimpleMode]) => [field, !simple || inSimpleMode])) as Record<
            ProgrammingExerciseInputField,
            boolean
        >;
        const shortNameValid = rest.shortNameValid ?? true;
        const inputs = {
            programmingExercise: exercise,
            programmingExerciseCreationConfig: creationConfig,
            importOptions: { recreateBuildPlans: false, updateTemplateFiles: false },
            isImport: false,
            isSimpleMode: simple,
            isEditFieldDisplayedRecord: displayed,
            shortNameValid,
            displayedSettings: getDisplayedBuildSettings(exercise, creationConfig, displayed, shortNameValid),
            buildTimeWindowError: rest.buildTimeWindowError,
            repositoriesInvalid: rest.repositoriesInvalid ?? false,
            showBuildTimeWindow: !simple,
            showSandbox: false,
            isAuxiliaryRepositoryInputValid: true,
        };
        Object.entries(inputs).forEach(([name, value]) => fixture.componentRef.setInput(name, value));
        fixture.detectChanges();
    };
    const byId = (id: string) => fixture.nativeElement.querySelector(`#${id}`) as HTMLElement | null;
    const query = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLElement | null;
    const foldTrigger = (testId: string) => query(testId)!.querySelector('[aria-expanded]') as HTMLButtonElement;
    const section = () => fixture.nativeElement.querySelector('jhi-form-section') as HTMLElement;

    it('shows only the sample solution option in the simple mode', () => {
        render({ language: ProgrammingLanguage.HASKELL, simple: true, checkoutSolutionRepositoryAllowed: true });
        expect(byId('field_checkoutSolutionRepository')).not.toBeNull();
        expect(byId('field_staticCodeAnalysisEnabled')).toBeNull();
        expect(query('repositories-fold')).toBeNull();
        expect(section().hidden).toBe(false);
    });

    it('is hidden when it shows nothing', () => {
        render({ simple: true });
        expect(section().hidden).toBe(true);
        expect(comp.isDisplayed()).toBe(false);
    });

    it('opens the build time window when it is invalid', () => {
        render({ simple: false, buildTimeWindowError: BuildTimeWindowError.OUTSIDE_EXERCISE_DATES });
        expect(foldTrigger('build-time-window').getAttribute('aria-expanded')).toBe('true');
        expect(foldTrigger('repositories-fold').getAttribute('aria-expanded')).toBe('false');
    });

    it('opens the repositories when one of them has to be corrected', () => {
        render({ repositoriesInvalid: true });
        expect(foldTrigger('repositories-fold').getAttribute('aria-expanded')).toBe('true');
    });

    it('sums up the repositories while they are folded', () => {
        const translate = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.shortName = 'sorting';
        exercise.buildConfig = new ProgrammingExerciseBuildConfig();
        exercise.auxiliaryRepositories = [new AuxiliaryRepository()];
        render({ exercise });
        expect(foldTrigger('repositories-fold').textContent).toContain('artemisApp.programmingExercise.repositoryCount');
        expect(translate).toHaveBeenCalledWith('artemisApp.programmingExercise.repositoryCount', { count: 4 });
    });

    it('has no repositories to show without a valid short name and without support for auxiliary repositories', () => {
        render({ shortNameValid: false });
        expect(query('repositories-fold')).toBeNull();
        render({ shortNameValid: false, config: { auxiliaryRepositoriesSupported: true } });
        expect(query('repositories-fold')).not.toBeNull();
    });

    it('offers new build plans only when an existing exercise is imported', () => {
        render({});
        expect(byId('field_recreateBuildPlans')).toBeNull();
        render({ config: { isImportFromExistingExercise: true } });
        expect(byId('field_recreateBuildPlans')).not.toBeNull();
    });

    describe('sequential test runs checkbox', () => {
        const getSequentialTestRunsCheckbox = (): HTMLInputElement => fixture.nativeElement.querySelector('#field_sequentialTestRuns');

        const setUp = async (configOverrides: Partial<ProgrammingExerciseCreationConfig>) => {
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.buildConfig = new ProgrammingExerciseBuildConfig();
            exercise.buildConfig.sequentialTestRuns = true;
            render({ exercise, config: Object.assign({ sequentialTestRunsAllowed: true }, configOverrides) });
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
});
