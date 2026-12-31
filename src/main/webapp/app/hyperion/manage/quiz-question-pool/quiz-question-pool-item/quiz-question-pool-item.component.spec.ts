import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizQuestionPoolItemComponent } from './quiz-question-pool-item.component';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { PoolQuestion, PoolQuestionView } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';

describe('QuizQuestionPoolItemComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolItemComponent>;
    let component: QuizQuestionPoolItemComponent;

    /** The view of question 7, the third of its list, with the given changes to the question and to the view. */
    function view(changes: Partial<PoolQuestion> = {}, viewChanges: Partial<PoolQuestionView> = {}): PoolQuestionView {
        return {
            question: {
                id: 7,
                competencies: [{ id: 9, title: 'Arrays' }],
                lectureUnitId: 4,
                lectureUnitName: 'Arrays in Java',
                language: 'en',
                questionType: 'single-choice',
                difficulty: 'MEDIUM',
                reviewState: 'PENDING',
                question: { id: 'pool-7', type: 'single-choice', title: 'Q7', questionText: 'What?', options: [{ text: 'A', correct: true }] },
                onFigureDescription: false,
                updatedAt: '2026-10-13T10:00:00Z',
                ...changes,
            },
            index: 2,
            collapsed: false,
            busy: false,
            ...viewChanges,
        };
    }

    function setup(item: PoolQuestionView, canReview = true): void {
        TestBed.configureTestingModule({
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        });
        fixture = TestBed.createComponent(QuizQuestionPoolItemComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('item', item);
        fixture.componentRef.setInput('canReview', canReview);
        fixture.detectChanges();
    }

    /** Sets the inputs and renders the change. */
    function change(inputs: Record<string, unknown>): void {
        for (const [name, value] of Object.entries(inputs)) {
            fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
    }

    function query(testId: string) {
        return fixture.debugElement.query(By.css(`[data-testid="${testId}"]`));
    }

    const studentView = () => fixture.debugElement.query(By.css('jhi-multiple-choice-question'));

    /** Hovers the element, or the element with the given test id, and returns the text of the tooltip that opens. */
    async function tooltipOf(target: string | HTMLElement): Promise<string | undefined> {
        vi.useFakeTimers();
        try {
            (typeof target === 'string' ? query(target).nativeElement : target).dispatchEvent(new MouseEvent('mouseenter'));
            await vi.advanceTimersByTimeAsync(200);
            fixture.detectChanges();
            return document.querySelector('.tumaet-ui-tooltip-bubble')?.textContent ?? undefined;
        } finally {
            vi.useRealTimers();
        }
    }

    it('should neither dim nor tag a question in use and offer to exclude it, without approval', () => {
        setup(view(), true);
        const emitted = vi.fn();
        component.review.subscribe(emitted);

        expect(query('pool-item-7').nativeElement.classList).not.toContain('opacity-60');
        for (const absent of ['pool-excluded-7', 'pool-approve-7', 'pool-include-7']) {
            expect(query(absent)).toBeNull();
        }
        query('pool-exclude-7').nativeElement.click();

        expect(emitted).toHaveBeenCalledWith({ questionId: 7, reviewState: 'EXCLUDED' });
    });

    it('should dim an excluded question, tag it and offer to include it again', async () => {
        setup(view({ reviewState: 'EXCLUDED' }));
        const emitted = vi.fn();
        component.review.subscribe(emitted);

        expect(query('pool-item-7').nativeElement.classList).toContain('opacity-60');
        expect(query('pool-excluded-7').nativeElement.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.excludedTag');
        expect(await tooltipOf('pool-excluded-7')).toContain('artemisApp.hyperion.quizQuestionPool.list.excludedHint');
        expect(query('pool-exclude-7')).toBeNull();
        const include = query('pool-include-7').nativeElement as HTMLButtonElement;
        expect(include.textContent).toContain('artemisApp.hyperion.quizQuestionPool.list.includeAgain');
        include.click();

        expect(emitted).toHaveBeenCalledWith({ questionId: 7, reviewState: 'PENDING' });
    });

    it('should disable the exclusion while the change is saved', () => {
        setup(view({}, { busy: true }));

        expect(query('pool-exclude-7').nativeElement.disabled).toBe(true);
    });

    it('should tag a question built on the description of a slide figure for the reviewer', async () => {
        setup(view());
        expect(query('pool-figure-description-7')).toBeNull();

        change({ item: view({ onFigureDescription: true }) });

        const tag = query('pool-figure-description-7');
        expect(tag).not.toBeNull();
        expect(tag.nativeElement.querySelector('[jhiTranslate="artemisApp.hyperion.quizQuestionPool.list.onFigureDescription"]')).not.toBeNull();
        expect(await tooltipOf('pool-figure-description-7')).toContain('artemisApp.hyperion.quizQuestionPool.list.onFigureDescriptionHint');
    });

    it('should offer deletion only to instructors and emit the question id', () => {
        setup(view());
        expect(fixture.debugElement.query(By.css('[data-testid="pool-delete-7"]'))).toBeNull();
        const deleted = vi.fn();
        component.delete.subscribe(deleted);

        fixture.componentRef.setInput('canDelete', true);
        fixture.detectChanges();
        fixture.debugElement.query(By.css('[data-testid="pool-delete-7"]')).nativeElement.click();

        expect(deleted).toHaveBeenCalledWith(7);

        fixture.componentRef.setInput('deletionBlocked', true);
        fixture.detectChanges();
        expect(fixture.debugElement.query(By.css('[data-testid="pool-delete-7"]')).nativeElement.disabled).toBe(true);
    });

    it('should explain in a tooltip why a question cannot be deleted while a build runs', async () => {
        setup(view());
        change({ canDelete: true, deletionBlocked: true });

        // The disabled button receives no pointer events, so the tooltip sits on the element around it.
        expect(await tooltipOf(query('pool-delete-7').nativeElement.parentElement)).toContain('artemisApp.hyperion.quizQuestionPool.list.deleteBlocked');
    });

    it('should show the competencies of the question', () => {
        setup(view());

        expect(query('pool-item-competency-7-9').nativeElement.textContent).toContain('Arrays');
    });

    it('should show the question as student practice does after an answer: its sample solution, without a selection or a toggle for explanations', async () => {
        setup(
            view({
                question: {
                    id: 'pool-7',
                    type: 'single-choice',
                    title: 'Loops',
                    questionText: 'What does `while` do?',
                    explanation: 'A loop repeats its body.',
                    options: [
                        { text: 'It repeats its body', correct: true, explanation: 'That is its purpose.' },
                        { text: 'It declares a variable', correct: false },
                    ],
                },
            }),
        );

        const student = fixture.debugElement.query(By.directive(MultipleChoiceQuestionComponent)).componentInstance as MultipleChoiceQuestionComponent;
        expect(student.showResult()).toBe(true);
        expect(student.forceSampleSolution()).toBe(true);
        expect(student.clickDisabled()).toBe(true);
        expect(student.selectedAnswerOptions()).toEqual([]);
        expect(student.questionIndex()).toBe(3);
        const question = student.question();
        expect(question).toBeInstanceOf(MultipleChoiceQuestion);
        expect(question.title).toBe('Loops');
        expect(question.text).toBe('What does `while` do?');
        expect(question.explanation).toBe('A loop repeats its body.');
        expect(question.points).toBe(1);
        expect(question.singleChoice).toBe(true);
        expect(question.answerOptions?.map((option) => [option.text, option.isCorrect, option.explanation])).toEqual([
            ['It repeats its body', true, 'That is its purpose.'],
            ['It declares a variable', false, undefined],
        ]);
        // The student component renders the Markdown, as in practice, and marks the correct option.
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(fixture.nativeElement.querySelector('.mc-question p code')?.textContent).toBe('while');
        }, 5000);
        expect(fixture.nativeElement.querySelector('#answer-option-0-correct')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('#answer-option-1-wrong')).not.toBeNull();
        expect(query('pool-toggle-explanations-7')).toBeNull();
    });

    it('should hide the student header, the points and the request to choose, only in the pool and without changing the shared component', () => {
        setup(view());
        const host = query('pool-student-view').nativeElement as HTMLElement;

        // The utilities hide exactly the elements of the shared component that the selectors name.
        expect(host.classList).toContain('[&_.mc-question>.question-score]:hidden');
        expect(host.classList).toContain('[&_.mc-question>h6]:hidden');
        expect(host.querySelector('.mc-question > .question-score')?.textContent).toContain('artemisApp.quizQuestion.score');
        expect(host.querySelector('.mc-question > h6')?.textContent).toContain('artemisApp.quizQuestion.singleOption');
    });

    it('should let a multiple-choice question allow several options', () => {
        const item = view();
        setup(view({ questionType: 'multiple-choice', question: { ...item.question.question!, type: 'multiple-choice' } }));

        expect(component.studentQuestion()?.singleChoice).toBe(false);
    });

    it('should keep the student view of a refreshed question whose content did not change and show a changed one anew', () => {
        setup(view());
        const shown = component.studentQuestion();

        change({ item: view() });
        expect(component.studentQuestion()).toBe(shown);

        change({ item: view({ question: { ...view().question.question!, questionText: 'Why?' } }) });
        expect(component.studentQuestion()).not.toBe(shown);
        expect(component.studentQuestion()?.text).toBe('Why?');
    });

    it('should show the whole question with a chevron that folds it', () => {
        setup(view());
        const toggled = vi.fn();
        component.toggleCollapsed.subscribe(toggled);

        const toggle = query('pool-item-toggle-7').nativeElement as HTMLButtonElement;
        expect(toggle.type).toBe('button');
        expect(toggle.getAttribute('aria-expanded')).toBe('true');
        expect(toggle.getAttribute('aria-controls')).toBe('pool-item-body-7');
        expect(fixture.debugElement.query(By.css('#pool-item-body-7'))).not.toBeNull();
        expect(studentView()).not.toBeNull();
        // The question shows the title already; the button keeps it only as its accessible name.
        const title = query('pool-item-title-7').nativeElement as HTMLElement;
        expect(title.classList).toContain('sr-only');
        expect(title.textContent?.trim()).toBe('3. Q7');

        toggle.click();

        expect(toggled).toHaveBeenCalledWith(7);
    });

    it('should fold a question to its title on a single line and keep focus on the same toggle', () => {
        setup(view());
        const toggle = query('pool-item-toggle-7').nativeElement as HTMLButtonElement;
        toggle.focus();

        change({ item: view({}, { collapsed: true }) });

        expect(query('pool-item-toggle-7').nativeElement).toBe(toggle);
        expect(document.activeElement).toBe(toggle);
        expect(toggle.getAttribute('aria-expanded')).toBe('false');
        expect(toggle.hasAttribute('aria-controls')).toBe(false);
        const title = query('pool-item-title-7').nativeElement as HTMLElement;
        expect(title.textContent?.trim()).toBe('3. Q7');
        expect(title.classList).toContain('truncate');
        expect(title.classList).not.toContain('sr-only');
        for (const hidden of ['#pool-item-body-7', 'jhi-multiple-choice-question', '[data-testid="pool-exclude-7"]']) {
            expect(fixture.debugElement.query(By.css(hidden))).toBeNull();
        }

        const toggled = vi.fn();
        component.toggleCollapsed.subscribe(toggled);
        toggle.click();
        expect(toggled).toHaveBeenCalledWith(7);
    });

    it.each([{ case: 'an excluded question', tags: ['excluded'], changes: { reviewState: 'EXCLUDED' } as const }])(
        'should tag $case in its folded title line',
        ({ tags, changes }) => {
            setup(view(changes, { collapsed: true }), true);
            for (const tag of tags) {
                expect(query(`pool-${tag}-collapsed-7`)).not.toBeNull();
            }

            change({ item: view({}, { collapsed: true }) });
            for (const tag of tags) {
                expect(query(`pool-${tag}-collapsed-7`)).toBeNull();
            }
        },
    );
});
