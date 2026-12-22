import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { MockComponent, MockDirective, MockPipe } from 'ng-mocks';
import { Subject, of, throwError } from 'rxjs';
import { type Mock, beforeEach, describe, expect, it, vi } from 'vitest';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { QuestionThreadComponent } from 'app/metis/manage/dashboard/question-thread/question-thread.component';
import { MetisCheckDTO, MetisCheckStatus, MetisQuestionDTO } from 'app/metis/shared/entities/metis.model';
import { FocusChipComponent } from 'app/metis/shared/focus-chip/focus-chip.component';
import { MetisTextComponent } from 'app/metis/shared/metis-text/metis-text.component';
import { RatingSquareComponent } from 'app/metis/shared/rating-square/rating-square.component';
import { MetisService } from 'app/metis/shared/services/metis.service';

const check: MetisCheckDTO = { id: 22, participationId: 2, status: MetisCheckStatus.IN_PROGRESS };

function question(overrides: Partial<MetisQuestionDTO> & Pick<MetisQuestionDTO, 'id' | 'questionOrder'>): MetisQuestionDTO {
    return {
        checkId: 22,
        questionText: `Question ${overrides.id}`,
        timeLimitSeconds: 240,
        regenerationCount: 0,
        focusFilePath: 'BubbleSort.java',
        focusFileChangedLines: 12,
        ...overrides,
    };
}

/** Ben answered the first question and is on its follow-up; the second main question is still ahead. */
function createQuestions(): MetisQuestionDTO[] {
    return [
        question({
            id: 201,
            questionOrder: 1,
            llmScore: 3,
            answerText: 'The big numbers move to the back.',
            answeredAt: dayjs('2026-11-03T10:22:00'),
            llmRationale: 'Partly correct.',
        }),
        question({ id: 202, questionOrder: 2, parentQuestionId: 201, shownAt: dayjs('2026-11-03T10:24:00') }),
        question({ id: 203, questionOrder: 3, focusFilePath: 'src/de/tum/in/www1/example/SortUtils.java' }),
    ];
}

describe('QuestionThreadComponent', () => {
    let fixture: ComponentFixture<QuestionThreadComponent>;
    let metisService: { questionsOfCheck: Mock };

    beforeEach(async () => {
        metisService = { questionsOfCheck: vi.fn().mockReturnValue(of(createQuestions())) };
        await TestBed.configureTestingModule({
            imports: [QuestionThreadComponent],
            providers: [{ provide: MetisService, useValue: metisService }],
        })
            .overrideComponent(QuestionThreadComponent, {
                remove: { imports: [TranslateDirective, ArtemisTranslatePipe, MetisTextComponent, RatingSquareComponent] },
                add: {
                    imports: [
                        MockDirective(TranslateDirective),
                        MockPipe(ArtemisTranslatePipe, (key: string) => key),
                        MockComponent(MetisTextComponent),
                        MockComponent(RatingSquareComponent),
                    ],
                },
            })
            .overrideComponent(FocusChipComponent, { remove: { imports: [TranslateDirective] }, add: { imports: [MockDirective(TranslateDirective)] } })
            .compileComponents();

        fixture = TestBed.createComponent(QuestionThreadComponent);
        fixture.componentRef.setInput('exerciseId', 5);
        fixture.componentRef.setInput('check', check);
        fixture.componentRef.setInput('points', 7);
    });

    /** Renders the thread after the read of its questions has answered. */
    async function settle(): Promise<void> {
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    }

    function element(testId: string): HTMLElement | null {
        return fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);
    }

    /** The text that the text component with the test id was given. */
    function shownText(testId: string): string | undefined {
        return fixture.debugElement.query(By.css(`[data-testid="${testId}"]`))?.componentInstance.text();
    }

    /** The entries of the thread that show the translation with the key. */
    function entriesWith(key: string): number[] {
        const entries: HTMLElement[] = Array.from(fixture.nativeElement.querySelectorAll('[data-testid="question-thread"] > li'));
        return entries.map((entry, index) => (entry.querySelector(`[jhiTranslate="${key}"]`) ? index : -1)).filter((index) => index >= 0);
    }

    it('should read the questions of the check and show them with their answers and ratings', async () => {
        await settle();

        expect(metisService.questionsOfCheck).toHaveBeenCalledOnce();
        expect(metisService.questionsOfCheck).toHaveBeenCalledWith(5, 22);
        expect(element('question-thread')?.children).toHaveLength(3);
        expect(shownText('dashboard-question-text-201')).toBe('Question 201');
        expect(shownText('dashboard-answer-text-201')).toBe('The big numbers move to the back.');
        expect(element('question-thread')?.textContent).toContain('Partly correct.');
        expect(entriesWith('artemisApp.metis.dashboard.table.followUp')).toEqual([1]);
        const squares = fixture.debugElement.queryAll(By.directive(RatingSquareComponent));
        expect(squares.map((square) => [square.componentInstance.score(), square.componentInstance.points()])).toEqual([[3, 7]]);
    });

    it('should say when a question has no answer yet', async () => {
        await settle();

        expect(entriesWith('artemisApp.metis.dashboard.notAnswered')).toEqual([1, 2]);
        expect(entriesWith('artemisApp.metis.dashboard.noAnswer')).toEqual([]);
        expect(element('dashboard-answer-text-202')).toBeNull();
    });

    it('should show the rating of an answer that did not come in time and say that none came', async () => {
        // A timer that ran out without a draft, or an answer after the grace, is stored empty with its time and rated 1 without the LLM; the server leaves
        // the empty text out, so the question arrives without one
        const tooLate = question({ id: 201, questionOrder: 1, answeredAt: dayjs('2026-11-03T10:22:00'), llmScore: 1, llmRationale: 'No answer was submitted.' });
        metisService.questionsOfCheck.mockReturnValue(of([tooLate]));

        await settle();

        expect(entriesWith('artemisApp.metis.dashboard.noAnswer')).toEqual([0]);
        expect(entriesWith('artemisApp.metis.dashboard.notAnswered')).toEqual([]);
        expect(element('question-thread')?.textContent).toContain('No answer was submitted.');
        expect(fixture.debugElement.query(By.directive(RatingSquareComponent)).componentInstance.score()).toBe(1);
    });

    it('should show the file name of a focus file in its chip and keep the full path as its tooltip', async () => {
        await settle();

        const chips = Array.from(element('question-thread')!.querySelectorAll<HTMLElement>('[data-testid="metis-focus-chip"]'));
        expect(chips).toHaveLength(3);
        expect(chips[0].querySelector('[data-testid="metis-focus-chip-file"]')?.textContent).toBe('BubbleSort.java');
        expect(chips[2].querySelector('[data-testid="metis-focus-chip-file"]')?.textContent).toBe('SortUtils.java');
        expect(chips[2].getAttribute('title')).toBe('src/de/tum/in/www1/example/SortUtils.java');
    });

    it('should show that it is loading until the questions are there', async () => {
        const read = new Subject<MetisQuestionDTO[]>();
        metisService.questionsOfCheck.mockReturnValue(read);

        fixture.detectChanges();

        expect(element('question-thread-loading')).not.toBeNull();
        expect(element('question-thread')).toBeNull();

        read.next(createQuestions());
        await settle();

        expect(element('question-thread-loading')).toBeNull();
        expect(element('question-thread')?.children).toHaveLength(3);
    });

    it('should read the questions again with every new read of the dashboard and show the last ones meanwhile', async () => {
        await settle();
        const secondRead = new Subject<MetisQuestionDTO[]>();
        metisService.questionsOfCheck.mockReturnValue(secondRead);

        // The same check, as the dashboard read it again
        fixture.componentRef.setInput('check', { ...check });
        fixture.detectChanges();

        expect(metisService.questionsOfCheck).toHaveBeenCalledTimes(2);
        expect(element('question-thread')?.children).toHaveLength(3);
        expect(element('dashboard-answer-text-202')).toBeNull();

        secondRead.next(createQuestions().map((entry) => (entry.id === 202 ? { ...entry, answerText: 'Line 12 swaps them.' } : entry)));
        await settle();

        expect(shownText('dashboard-answer-text-202')).toBe('Line 12 swaps them.');
    });

    it('should keep showing the last questions when they cannot be read again', async () => {
        await settle();
        metisService.questionsOfCheck.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));

        fixture.componentRef.setInput('check', { ...check });
        await settle();

        expect(metisService.questionsOfCheck).toHaveBeenCalledTimes(2);
        expect(element('question-thread')?.children).toHaveLength(3);
        expect(element('question-thread-error')).toBeNull();
    });

    it('should say so when the questions cannot be read, and read them again on request', async () => {
        metisService.questionsOfCheck.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        await settle();

        expect(element('question-thread-error')?.textContent).toContain('artemisApp.metis.questionsLoadFailed');
        expect(element('question-thread-loading')).toBeNull();

        metisService.questionsOfCheck.mockReturnValue(of(createQuestions()));
        element('question-thread-retry')!.querySelector('button')!.click();
        await settle();

        expect(metisService.questionsOfCheck).toHaveBeenCalledTimes(2);
        expect(element('question-thread-error')).toBeNull();
        expect(element('question-thread')?.children).toHaveLength(3);
    });
});
