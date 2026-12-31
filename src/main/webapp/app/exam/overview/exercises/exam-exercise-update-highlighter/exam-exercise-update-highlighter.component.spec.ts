import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockPipe } from 'ng-mocks';
import { BehaviorSubject, of } from 'rxjs';
import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { ExamExerciseUpdate, ExamExerciseUpdateService } from 'app/exam/manage/services/exam-exercise-update.service';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExamExerciseUpdateHighlighterComponent } from 'app/exam/overview/exercises/exam-exercise-update-highlighter/exam-exercise-update-highlighter.component';
import { htmlForMarkdown } from 'app/foundation/util/markdown.conversion.util';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ExamExerciseUpdateHighlighterComponent', () => {
    let fixture: ComponentFixture<ExamExerciseUpdateHighlighterComponent>;
    let component: ExamExerciseUpdateHighlighterComponent;

    let examExerciseIdAndProblemStatementSourceMock: BehaviorSubject<ExamExerciseUpdate>;
    let mockExamExerciseUpdateService: any;

    const oldProblemStatement = 'problem statement with errors';
    const updatedProblemStatement = 'new updated ProblemStatement';
    beforeEach(async () => {
        const textExerciseDummy = { id: 42, problemStatement: oldProblemStatement } as Exercise;
        examExerciseIdAndProblemStatementSourceMock = new BehaviorSubject<ExamExerciseUpdate>({ exerciseId: -1, problemStatement: 'initialProblemStatementValue' });
        mockExamExerciseUpdateService = {
            currentExerciseIdAndProblemStatement: examExerciseIdAndProblemStatementSourceMock.asObservable(),
        };

        await TestBed.configureTestingModule({
            imports: [MockPipe(ArtemisTranslatePipe), ExamExerciseUpdateHighlighterComponent],
            providers: [
                { provide: ExamExerciseUpdateService, useValue: mockExamExerciseUpdateService },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        })
            .compileComponents()
            .then(() => {
                fixture = TestBed.createComponent(ExamExerciseUpdateHighlighterComponent);
                component = fixture.componentInstance;

                fixture.componentRef.setInput('exercise', textExerciseDummy);
                const exerciseId = component.exercise().id!;
                const update = { exerciseId, problemStatement: updatedProblemStatement };

                fixture.detectChanges();
                examExerciseIdAndProblemStatementSourceMock.next(update);
            });
        await vi.waitFor(() => expect(component.isHidden()).toBe(false), 5000);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should update problem statement', () => {
        const result = component.updatedProblemStatement;
        expect(result).toEqual(updatedProblemStatement);
        expect(result).not.toEqual(oldProblemStatement);
    });

    it('should highlight differences', () => {
        const result =
            '<p><del class="diffmod">problem</del><ins class="diffmod">new</ins> <del class="diffmod">statement</del><ins class="diffmod">updated</ins> <del class="diffmod">with errors</del><ins class="diffmod">ProblemStatement</ins></p>';
        expect((component.updatedProblemStatementWithHighlightedDifferencesHTML as any).changingThisBreaksApplicationSecurity).toEqual(result);
    });

    it('should display different problem statement after toggle method is called', () => {
        const mouseEvent = new MouseEvent('click');
        const stopPropagationSpy = vi.spyOn(mouseEvent, 'stopPropagation');
        const problemStatementBeforeClick = htmlForMarkdown(component.exercise().problemStatement);
        expect((component.updatedProblemStatementHTML as any).changingThisBreaksApplicationSecurity).toEqual(problemStatementBeforeClick);

        component.toggleHighlightedProblemStatement(mouseEvent);

        const problemStatementAfterClick = component.exercise().problemStatement;
        expect(problemStatementAfterClick).toEqual(updatedProblemStatement);
        expect(problemStatementAfterClick).not.toEqual(component.updatedProblemStatementWithHighlightedDifferencesHTML);
        expect(problemStatementAfterClick).not.toEqual(problemStatementBeforeClick);
        expect(stopPropagationSpy).toHaveBeenCalledOnce();
    });

    it('should show the update banner and switch between the views with its button', () => {
        fixture.detectChanges();
        const banner = fixture.nativeElement.querySelector('[data-testid="problem-statement-update-banner"]');
        expect(banner).not.toBeNull();
        expect(component.showHighlightedDifferences()).toBe(true);

        const emitSpy = vi.spyOn(component.problemStatementUpdateEvent, 'emit');
        const button: HTMLButtonElement = banner.querySelector('#highlightDiffButton');
        button.click();
        expect(component.showHighlightedDifferences()).toBe(false);
        expect(emitSpy).toHaveBeenLastCalledWith(component.updatedProblemStatementHTML);

        button.click();
        expect(component.showHighlightedDifferences()).toBe(true);
        expect(emitSpy).toHaveBeenLastCalledWith(component.updatedProblemStatementWithHighlightedDifferencesHTML);
    });

    it('should compare the statements that the server rendered', async () => {
        const renderer = TestBed.inject(ProblemStatementRenderService);
        vi.spyOn(renderer, 'enabled').mockReturnValue(true);
        vi.spyOn(renderer, 'render').mockImplementation((markdown) => of(`<p>Server ${markdown}</p><div class="artemis-diagram"><img src="${markdown}.svg"></div>`));
        const emitSpy = vi.spyOn(component.problemStatementUpdateEvent, 'emit');

        component.outdatedProblemStatement = 'old';
        component.updatedProblemStatement = 'new';
        await component.highlightProblemStatementDifferences();

        const html = (component.updatedProblemStatementWithHighlightedDifferencesHTML as any).changingThisBreaksApplicationSecurity;
        expect(html).toContain('Server <del class="diffmod">old</del><ins class="diffmod">new</ins>');
        expect(html).toContain('new.svg');
        expect(html).not.toContain('old.svg');
        expect(emitSpy).toHaveBeenCalledOnce();
    });

    it('should let the browser render both statements when the server renders only one', async () => {
        const renderer = TestBed.inject(ProblemStatementRenderService);
        vi.spyOn(renderer, 'enabled').mockReturnValue(true);
        vi.spyOn(renderer, 'render').mockImplementation((markdown) => of(markdown === 'old' ? undefined : '<p>Server new</p>'));
        component.outdatedProblemStatement = 'old';
        component.updatedProblemStatement = 'new';
        await component.highlightProblemStatementDifferences();

        expect((component.updatedProblemStatementHTML as any).changingThisBreaksApplicationSecurity).toBe('<p>new</p>');
    });

    describe('ExamExerciseUpdateHighlighterComponent for programming exercises', () => {
        const programmingExerciseDummy = { id: 42, problemStatement: oldProblemStatement, type: ExerciseType.PROGRAMMING } as Exercise;
        beforeEach(async () => {
            TestBed.resetTestingModule();
            await TestBed.configureTestingModule({
                imports: [MockPipe(ArtemisTranslatePipe), ExamExerciseUpdateHighlighterComponent],
                providers: [
                    { provide: ExamExerciseUpdateService, useValue: mockExamExerciseUpdateService },
                    { provide: TranslateService, useClass: MockTranslateService },
                ],
            }).compileComponents();
            fixture = TestBed.createComponent(ExamExerciseUpdateHighlighterComponent);
            component = fixture.componentInstance;

            fixture.componentRef.setInput('exercise', programmingExerciseDummy);
            const exerciseId = component.exercise().id!;
            const update = { exerciseId, problemStatement: updatedProblemStatement };

            fixture.detectChanges();
            examExerciseIdAndProblemStatementSourceMock.next(update);
        });
        it('should not highlight differences for programming exercise', () => {
            // For programming exercises, the highlighting of differences is handled in the programming-exercise-instruction.component.ts.
            // Therefore, the highlightProblemStatementDifferences method is not called and updatedProblemStatementWithHighlightedDifferencesHTML
            // and updatedProblemStatementHTML remain undefined
            const highlightDifferencesSpy = vi.spyOn(component, 'highlightProblemStatementDifferences');
            expect(highlightDifferencesSpy).not.toHaveBeenCalled();
            expect(component.updatedProblemStatementWithHighlightedDifferencesHTML).toBeUndefined();
            expect(component.updatedProblemStatementHTML).toBeUndefined();
        });
    });
});
