import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { of } from 'rxjs';
import { ProgrammingExerciseParticipationComponent } from 'app/programming/manage/update/update-components/participation/programming-exercise-participation.component';
import { programmingExerciseCreationConfigMock } from 'test/helpers/mocks/programming-exercise-creation-config-mock';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { provideHttpClient } from '@angular/common/http';
import { By } from '@angular/platform-browser';
import { TheiaService } from 'app/programming/shared/services/theia.service';

describe('ProgrammingExerciseParticipationComponent', () => {
    let fixture: ComponentFixture<ProgrammingExerciseParticipationComponent>;
    let comp: ProgrammingExerciseParticipationComponent;
    let exercise: ProgrammingExercise;

    const allSettings = { participationMode: true, allowOfflineIde: true, allowOnlineCodeEditor: true, allowOnlineIde: true, allowBranching: true };
    const byId = (id: string) => fixture.nativeElement.querySelector(`#${id}`) as HTMLElement | null;
    const section = () => fixture.nativeElement.querySelector('jhi-form-section') as HTMLElement;

    beforeEach(() => {
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { queryParams: of({}) } },
                { provide: ProfileService, useClass: MockProfileService },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: TheiaService, useValue: { getTheiaImages: () => of({ 'Java 17': 'java-17' }) } },
                provideHttpClient(),
            ],
        });

        fixture = TestBed.createComponent(ProgrammingExerciseParticipationComponent);
        comp = fixture.componentInstance;
        exercise = new ProgrammingExercise(undefined, undefined);
        fixture.componentRef.setInput('programmingExercise', exercise);
        fixture.componentRef.setInput('programmingLanguage', ProgrammingLanguage.JAVA);
        fixture.componentRef.setInput('programmingExerciseCreationConfig', programmingExerciseCreationConfigMock);
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', allSettings);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', () => {
        fixture.detectChanges();
        expect(comp).not.toBeNull();
    });

    it.each([true, false])('offers the online IDE when available: %s', (available) => {
        fixture.componentRef.setInput('onlineIdeAvailable', available);
        fixture.detectChanges();
        expect(!!fixture.nativeElement.querySelector('#field_allowOnlineIde')).toBe(available);
    });

    it('has no work mode and no online IDE in exams', () => {
        exercise.allowOnlineIde = true;
        fixture.componentRef.setInput('programmingExerciseCreationConfig', Object.assign({}, programmingExerciseCreationConfigMock, { isExamMode: true }));
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="team-configuration"]')).toBeNull();
        expect(byId('field_allowOnlineIde')).toBeNull();
        expect(byId('field_theiaImage')).toBeNull();
        expect(byId('field_allowOfflineIde')).not.toBeNull();
    });

    it('offers no online code editor for Xcode projects', () => {
        fixture.detectChanges();
        expect(byId('field_allowOnlineEditor')).not.toBeNull();
        fixture.componentRef.setInput('projectType', ProjectType.XCODE);
        fixture.detectChanges();
        expect(byId('field_allowOnlineEditor')).toBeNull();
    });

    it('is hidden without a setting to show, but keeps the online IDE settings in the page', () => {
        exercise.allowOnlineIde = true;
        fixture.detectChanges();
        expect(section().hidden).toBe(false);
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', {});
        fixture.detectChanges();
        expect(comp.isDisplayed()).toBe(false);
        expect(section().hidden).toBe(true);
        expect(byId('field_theiaImage')).not.toBeNull();
        expect(byId('field_allowOfflineIde')).toBeNull();
    });

    it('shows only the setting that has to be corrected', () => {
        exercise.allowOnlineIde = true;
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { allowOfflineIde: true });
        fixture.detectChanges();
        expect(section().hidden).toBe(false);
        expect(fixture.nativeElement.querySelector('jhi-programming-exercise-theia').hidden).toBe(true);
        expect(byId('field_allowOnlineEditor')).toBeNull();
    });

    it('names the group of the options only while it has one', () => {
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { participationMode: true });
        fixture.detectChanges();
        expect(section().hidden).toBe(false);
        expect(byId('where-students-work')).toBeNull();
        fixture.componentRef.setInput('isEditFieldDisplayedRecord', { participationMode: true, allowOfflineIde: true });
        fixture.detectChanges();
        expect(byId('where-students-work')).not.toBeNull();
    });

    describe('student branches', () => {
        beforeEach(() => fixture.detectChanges());

        const setAllowBranching = (allowed: boolean) => {
            exercise.buildConfig!.allowBranching = !allowed;
            fixture.debugElement.query(By.css('#field_allowBranching')).triggerEventHandler('change', { target: { checked: allowed } });
            fixture.detectChanges();
        };

        it.each([true, false])('stores whether students can create branches and then shows the allowed names: %s', (allowed) => {
            setAllowBranching(allowed);
            expect(exercise.buildConfig!.allowBranching).toBe(allowed);
            expect(!!byId('field_branchRegex')).toBe(allowed);
        });

        it('should not render branching configuration when edit field flag is disabled', () => {
            setAllowBranching(true);
            fixture.componentRef.setInput('isEditFieldDisplayedRecord', { allowBranching: false });
            fixture.detectChanges();
            expect(byId('field_allowBranching')).toBeNull();
            expect(byId('field_branchRegex')).toBeNull();
        });
    });
});
