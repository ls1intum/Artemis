import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { of } from 'rxjs';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ProgrammingExerciseRepositoriesComponent } from 'app/programming/manage/update/update-components/repositories/programming-exercise-repositories.component';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ProgrammingExerciseRepositoriesComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseRepositoriesComponent>;
    let comp: ProgrammingExerciseRepositoriesComponent;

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
        fixture = TestBed.createComponent(ProgrammingExerciseRepositoriesComponent);
        comp = fixture.componentInstance;
        const exercise = new ProgrammingExercise(undefined, undefined);
        exercise.shortName = 'Sample';
        exercise.buildConfig = new ProgrammingExerciseBuildConfig();
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', { ...programmingExerciseCreationConfigMock, auxiliaryRepositoriesSupported: true });
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { addAuxiliaryRepository: true, editRepositoriesCheckoutPath: true });
        fixture.componentRef.setInput('isImport', false);
        fixture.componentRef.setInput('shortNameValid', true);
        fixture.componentRef.setInput('showAuxiliaryRepositories', true);
        fixture.componentRef.setInput('isAuxiliaryRepositoryInputValid', true);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it.each([true, false])('shows the preview only for a valid short name (%s), and the auxiliary repositories in any case', (valid) => {
        fixture.componentRef.setInput('shortNameValid', valid);
        fixture.detectChanges();
        expect(!!fixture.nativeElement.querySelector('jhi-programming-exercise-repository-and-build-plan-details')).toBe(valid);
        expect(fixture.nativeElement.querySelector('jhi-add-auxiliary-repository-button')).not.toBeNull();
    });

    it('reports a new auxiliary repository without a name as invalid until it gets one', async () => {
        fixture.detectChanges();
        await fixture.whenStable();
        expect(comp.isAuxiliaryRepositoryInputValid()).toBe(true);
        (fixture.nativeElement.querySelector('jhi-add-auxiliary-repository-button button') as HTMLButtonElement).click();
        await fixture.whenStable();
        await fixture.whenStable();
        expect(comp.isAuxiliaryRepositoryInputValid()).toBe(false);

        const name = fixture.nativeElement.querySelector('#auxiliary-repository-0-name') as HTMLInputElement;
        fixture.componentRef.setInput('programmingExerciseCreationConfig', {
            ...programmingExerciseCreationConfigMock,
            auxiliaryRepositoriesSupported: true,
            invalidRepositoryNamePattern: /^\w+$/,
        });
        await fixture.whenStable();
        name.value = 'helpers';
        name.dispatchEvent(new Event('input'));
        await fixture.whenStable();
        expect(comp.isAuxiliaryRepositoryInputValid()).toBe(true);
    });

    it.each(['file', 'sharing', 'create', 'edit'])('preserves the allowed auxiliary repository edits during %s', async (operation) => {
        const importing = operation === 'file' || operation === 'sharing';
        const repo = { id: 12, name: 'fixtures', checkoutDirectory: 'data', description: 'Inputs' };
        comp.programmingExercise().shortName = 'Sample';
        comp.programmingExercise().auxiliaryRepositories = [repo];
        fixture.componentRef.setInput('isImport', importing);
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { addAuxiliaryRepository: true });
        fixture.componentRef.setInput('programmingExerciseCreationConfig', {
            ...programmingExerciseCreationConfigMock,
            auxiliaryRepositoriesSupported: true,
            isEdit: operation === 'edit',
            isImportFromFile: operation === 'file',
            isExternalImport: operation === 'sharing',
        });
        fixture.detectChanges();
        await fixture.whenStable();

        const table = fixture.nativeElement.querySelector('#auxiliaryRepositoryTable');
        expect(table.querySelector('[data-column="checkoutDirectory"] input').value).toBe('data');
        expect(table.querySelector('textarea').value).toBe('Inputs');
        expect(!!table.querySelector('[data-column="name"] input')).toBe(!importing);
        expect(!!fixture.nativeElement.querySelector('jhi-add-auxiliary-repository-button')).toBe(!importing);
        if (importing) {
            expect(table.textContent).toContain('fixtures');
        }
    });

    it('should update checkout directories', () => {
        comp.onTestRepositoryCheckoutPathChange('test');
        expect(comp.programmingExercise().buildConfig?.testCheckoutPath).toBe('test');
        comp.onSolutionRepositoryCheckoutPathChange('solution');
        expect(comp.programmingExercise().buildConfig?.solutionCheckoutPath).toBe('solution');
        comp.onAssigmentRepositoryCheckoutPathChange('assignment');
        expect(comp.programmingExercise().buildConfig?.assignmentCheckoutPath).toBe('assignment');
    });
});
