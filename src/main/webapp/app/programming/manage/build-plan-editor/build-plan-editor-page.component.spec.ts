import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { of } from 'rxjs';
import dayjs from 'dayjs/esm';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';
import { MockComponent } from 'ng-mocks';

import { Exam } from 'app/exam/shared/entities/exam.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { BuildPlanEditorPageComponent } from 'app/programming/manage/build-plan-editor/build-plan-editor-page.component';
import { BuildPlanEditorComponent } from 'app/programming/manage/build-plan-editor/build-plan-editor.component';
import { LocalCIBuildPlanEditorComponent } from 'app/programming/manage/build-plan-editor/localci-build-plan-editor.component';

describe('BuildPlanEditorPageComponent', () => {
    const now = dayjs('2026-03-01T10:00:00Z');
    function createFixture(
        localCIActive: boolean,
        exercise: Partial<ProgrammingExercise> = { id: 1, releaseDate: now.subtract(1, 'day'), dueDate: now.add(1, 'day') },
    ): ComponentFixture<BuildPlanEditorPageComponent> {
        TestBed.configureTestingModule({
            imports: [BuildPlanEditorPageComponent],
            providers: [
                { provide: ProfileService, useValue: { isProfileActive: () => localCIActive } },
                { provide: ActivatedRoute, useValue: { data: of({ exercise }) } },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ArtemisServerDateService, useValue: { now: () => now } },
            ],
        });
        // Replace the two heavy child editors with lightweight mocks so branching can be asserted via the DOM.
        TestBed.overrideComponent(BuildPlanEditorPageComponent, {
            remove: { imports: [BuildPlanEditorComponent, LocalCIBuildPlanEditorComponent] },
            add: { imports: [MockComponent(BuildPlanEditorComponent), MockComponent(LocalCIBuildPlanEditorComponent)] },
        });
        const fixture = TestBed.createComponent(BuildPlanEditorPageComponent);
        fixture.detectChanges();
        return fixture;
    }

    it.each([true, false])('warns during the exercise without blocking the editor (LocalCI = %s)', (localCIActive) => {
        const fixture = createFixture(localCIActive);
        expect(fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]')).not.toBeNull();
        expect(fixture.componentInstance.canDeactivate()).toBe(true);
    });

    it('updates the warning at the participation start and due date while the editor stays open', () => {
        vi.useFakeTimers();
        try {
            const startDate = now.add(1, 'second');
            const dueDate = now.add(2, 'seconds');
            const fixture = createFixture(true, { id: 1, releaseDate: now.subtract(1, 'day'), startDate, dueDate });
            const warning = () => fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]');
            expect(warning()).toBeNull();

            const clock = vi.spyOn(TestBed.inject(ArtemisServerDateService), 'now').mockReturnValue(startDate);
            vi.advanceTimersByTime(1000);
            fixture.detectChanges();
            expect(warning()).not.toBeNull();

            clock.mockReturnValue(dueDate);
            vi.advanceTimersByTime(1000);
            fixture.detectChanges();
            expect(warning()).toBeNull();
        } finally {
            vi.useRealTimers();
        }
    });

    it('hides the warning before release', () => {
        const fixture = createFixture(true, { id: 1, releaseDate: now.add(1, 'day') });
        expect(fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]')).toBeNull();
    });

    it('warns for a released course exercise without a deadline', () => {
        const fixture = createFixture(true, { id: 1, releaseDate: now });
        expect(fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]')).not.toBeNull();
    });

    it.each([-1, 1])('uses the exam schedule when the exam starts %i hour(s) from now', (offset) => {
        const exam = new Exam();
        exam.startDate = now.add(offset, 'hour');
        exam.endDate = now.add(2, 'hours');
        const fixture = createFixture(true, { id: 1, exerciseGroup: { exam } });
        expect(!!fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]')).toBe(offset < 0);
    });

    it('hides the warning at the deadline', () => {
        const fixture = createFixture(true, { id: 1, releaseDate: now.subtract(1, 'day'), dueDate: now });
        expect(fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]')).toBeNull();
    });

    it('should render the structured LocalCI editor when LocalCI is active', () => {
        const fixture = createFixture(true);

        expect(fixture.componentInstance.isLocalCIActive()).toBe(true);
        expect(fixture.nativeElement.querySelector('jhi-localci-build-plan-editor')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-build-plan-editor')).toBeNull();
    });

    it('should render the script-based editor when LocalCI is not active', () => {
        const fixture = createFixture(false);

        expect(fixture.componentInstance.isLocalCIActive()).toBe(false);
        expect(fixture.nativeElement.querySelector('jhi-build-plan-editor')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-localci-build-plan-editor')).toBeNull();
    });

    it('should delegate the unsaved-changes check to the active LocalCI editor', () => {
        const fixture = createFixture(true);
        const editor = fixture.debugElement.query(By.directive(LocalCIBuildPlanEditorComponent)).componentInstance as LocalCIBuildPlanEditorComponent;
        const canDeactivateStub = vi.spyOn(editor, 'canDeactivate').mockReturnValue(false);

        expect(fixture.componentInstance.canDeactivate()).toBe(false);

        canDeactivateStub.mockReturnValue(true);
        expect(fixture.componentInstance.canDeactivate()).toBe(true);
    });

    it('should allow leaving when the external CI editor is shown', () => {
        const fixture = createFixture(false);

        // the external CI editor keeps no editable state here, so there is nothing to guard
        expect(fixture.componentInstance.canDeactivate()).toBe(true);
    });
});
