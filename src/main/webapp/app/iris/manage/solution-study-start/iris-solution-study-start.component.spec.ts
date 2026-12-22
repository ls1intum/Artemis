import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { MockPipe, MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { IrisSolutionStudyStartComponent } from 'app/iris/manage/solution-study-start/iris-solution-study-start.component';
import { MockJhiTranslateDirective } from 'test/helpers/mocks/directive/mock-jhi-translate-directive.directive';

describe('IrisSolutionStudyStartComponent', () => {
    let fixture: ComponentFixture<IrisSolutionStudyStartComponent>;
    const startExerciseForStudent = vi.fn().mockReturnValue(of(undefined));
    const studentsAwaitingStart = vi.fn().mockReturnValue(
        of([
            { id: 1, name: 'Ada Lovelace' },
            { id: 2, name: 'Alan Turing' },
        ]),
    );

    function render(active: boolean) {
        TestBed.configureTestingModule({
            imports: [IrisSolutionStudyStartComponent, MockPipe(ArtemisTranslatePipe), MockJhiTranslateDirective],
            providers: [
                { provide: IrisSolutionStudyService, useValue: { startExerciseForStudent, studentsAwaitingStart } },
                MockProvider(AlertService),
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });
        fixture = TestBed.createComponent(IrisSolutionStudyStartComponent);
        fixture.componentRef.setInput('exercise', { id: 5, type: ExerciseType.PROGRAMMING, solutionStudyStatus: active ? 'ACTIVE' : undefined });
        fixture.detectChanges();
    }

    const element = (testId: string): HTMLElement | null => document.querySelector(`[data-testid="${testId}"]`);

    beforeEach(() => {
        startExerciseForStudent.mockClear();
        studentsAwaitingStart.mockClear();
    });

    it('renders nothing for an exercise outside the study', () => {
        render(false);
        expect(element('iris-solution-study-open')).toBeNull();
        expect(studentsAwaitingStart).not.toHaveBeenCalled();
    });

    it('lists the students who have not started, filters them and starts one', async () => {
        render(true);
        const started = vi.fn();
        fixture.componentInstance.started.subscribe(started);

        element('iris-solution-study-open')!.click();
        fixture.detectChanges();
        await fixture.whenStable();
        expect(studentsAwaitingStart).toHaveBeenCalledExactlyOnceWith(5);
        expect(element('iris-solution-study-start-1')?.parentElement?.querySelector('span')?.textContent).toBe('Ada Lovelace');

        fixture.componentInstance['filter'].set('turing');
        fixture.detectChanges();
        expect(element('iris-solution-study-start-1')).toBeNull();

        element('iris-solution-study-start-2')!.click();
        fixture.detectChanges();

        expect(startExerciseForStudent).toHaveBeenCalledExactlyOnceWith(5, 2);
        expect(started).toHaveBeenCalledOnce();
        expect(element('iris-solution-study-start-2')).toBeNull();
    });
});
