import { describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { QuizQuestionPoolItemEditorComponent } from './quiz-question-pool-item-editor.component';
import { QuizQuestionPoolService } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.service';
import { PoolQuestion } from 'app/hyperion/manage/quiz-question-pool/quiz-question-pool.types';
import { GeneratedQuestionType } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';
import { MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';

describe('QuizQuestionPoolItemEditorComponent', () => {
    let fixture: ComponentFixture<QuizQuestionPoolItemEditorComponent>;
    let component: QuizQuestionPoolItemEditorComponent;
    let editQuestion: ReturnType<typeof vi.fn>;

    function poolQuestion(type: GeneratedQuestionType = 'single-choice'): PoolQuestion {
        return {
            id: 7,
            competencies: [{ id: 9, title: 'Loops' }],
            lectureUnitId: 4,
            lectureUnitName: 'Loops in Java',
            language: 'en',
            questionType: type,
            difficulty: 'MEDIUM',
            reviewState: 'PENDING',
            question: {
                id: 'pool-7',
                type,
                title: 'Loops',
                questionText: 'What does a `while` loop do?',
                explanation: 'A loop repeats its body.',
                options: [
                    { text: 'It repeats its body', correct: true, explanation: 'That is its purpose.' },
                    { text: 'It declares a variable', correct: false },
                    { text: 'It defines a method', correct: false, explanation: 'That is a declaration.' },
                    { text: 'It imports a package', correct: false },
                ],
            },
            onFigureDescription: false,
            testedPages: [],
            updatedAt: '2026-12-06T10:00:00Z',
            version: 2,
        };
    }

    async function setup(question: PoolQuestion = poolQuestion()): Promise<void> {
        editQuestion = vi.fn();
        TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: QuizQuestionPoolService, useValue: { editQuestion } },
            ],
        }).overrideComponent(QuizQuestionPoolItemEditorComponent, {
            remove: { imports: [MarkdownEditorMonacoComponent] },
            add: { imports: [MockComponent(MarkdownEditorMonacoComponent)] },
        });
        fixture = TestBed.createComponent(QuizQuestionPoolItemEditorComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('question', question);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    }

    function element<T extends HTMLElement>(testId: string): T {
        return fixture.debugElement.query(By.css(`[data-testid="${testId}"]`))?.nativeElement;
    }

    /** The mocked Markdown editor inside the group with the given test id. */
    function markdownEditor(testId: string): MarkdownEditorMonacoComponent {
        return fixture.debugElement.query(By.css(`[data-testid="${testId}"] jhi-markdown-editor-monaco`)).componentInstance;
    }

    /** Writes into the Markdown editor inside the group with the given test id, as the editor reports a change. */
    function write(testId: string, value: string): void {
        markdownEditor(testId).markdownChange.emit(value);
        fixture.detectChanges();
    }

    function type(testId: string, value: string): void {
        const field = element<HTMLInputElement | HTMLTextAreaElement>(testId);
        field.value = value;
        field.dispatchEvent(new Event('input'));
        fixture.detectChanges();
    }

    /** The text of the elements the field's aria-labelledby names, which a screen reader announces as its name. */
    function accessibleName(testId: string): string | undefined {
        return element<HTMLElement>(testId)
            .getAttribute('aria-labelledby')
            ?.split(' ')
            .map((id) => document.getElementById(id)?.textContent?.trim())
            .join(' ');
    }

    /** Clicks the native control inside the correctness marker of one option. */
    function markCorrect(index: number): void {
        element<HTMLElement>(`pool-editor-correct-7-${index}`).querySelector('input')!.click();
        fixture.detectChanges();
    }

    it('should open with the question as shown and offer saving only after a change that leaves a title', async () => {
        await setup();

        expect(element<HTMLInputElement>('pool-editor-title-7').value).toBe('Loops');
        expect(markdownEditor('pool-editor-text-7').markdown()).toBe('What does a `while` loop do?');
        expect(markdownEditor('pool-editor-explanation-7').markdown()).toBe('A loop repeats its body.');
        expect(markdownEditor('pool-editor-text-7').enableFileUpload()).toBe(false);
        expect(element<HTMLTextAreaElement>('pool-editor-option-text-7-2').value).toBe('It defines a method');
        expect(element<HTMLTextAreaElement>('pool-editor-option-explanation-7-0').value).toBe('That is its purpose.');
        expect(element<HTMLElement>('pool-editor-correct-7-0').tagName.toLowerCase()).toBe('tumaet-ui-radio-button');
        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(true);

        type('pool-editor-title-7', 'While loops');

        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(false);

        type('pool-editor-title-7', '  ');

        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(true);
        component.save();
        expect(editQuestion).not.toHaveBeenCalled();
    });

    it('should save the edit on the version of the question it opened with, with one correct option of a single-choice question, and hand the stored question on', async () => {
        await setup();
        const stored: PoolQuestion = { ...poolQuestion(), editedAt: '2026-12-06T12:00:00Z' };
        editQuestion.mockReturnValue(of(stored));
        const saved = vi.fn();
        component.saved.subscribe(saved);

        type('pool-editor-title-7', 'While loops');
        type('pool-editor-option-text-7-1', 'It repeats its body while its condition holds');
        write('pool-editor-explanation-7', '   ');
        markCorrect(1);
        element<HTMLButtonElement>('pool-editor-save-7').click();

        expect(editQuestion).toHaveBeenCalledWith(1, 7, {
            title: 'While loops',
            questionText: 'What does a `while` loop do?',
            explanation: undefined,
            options: [
                { text: 'It repeats its body', correct: false, explanation: 'That is its purpose.' },
                { text: 'It repeats its body while its condition holds', correct: true, explanation: undefined },
                { text: 'It defines a method', correct: false, explanation: 'That is a declaration.' },
                { text: 'It imports a package', correct: false, explanation: undefined },
            ],
            version: 2,
        });
        expect(saved).toHaveBeenCalledWith(stored);
    });

    it('should save on the version it opened with although a refresh shows a newer version meanwhile, so the server refuses to overwrite it', async () => {
        await setup();
        editQuestion.mockReturnValue(of(poolQuestion()));

        type('pool-editor-title-7', 'While loops');
        // another instructor saved the question meanwhile, and the page refreshed the list
        fixture.componentRef.setInput('question', { ...poolQuestion(), version: 3, question: { ...poolQuestion().question!, title: 'Loops, edited elsewhere' } });
        fixture.detectChanges();
        element<HTMLButtonElement>('pool-editor-save-7').click();

        expect(editQuestion.mock.calls[0][2].version).toBe(2);
        expect(editQuestion.mock.calls[0][2].title).toBe('While loops');
    });

    it('should save what was typed into a Markdown editor within its pause before it reported the change', async () => {
        await setup();
        editQuestion.mockReturnValue(of(poolQuestion()));
        // the Markdown editor still holds the text the instructor typed and reports it only when asked to flush
        const textEditor = markdownEditor('pool-editor-text-7');
        vi.spyOn(textEditor, 'flushPendingTextChange').mockImplementation(() => textEditor.markdownChange.emit('What does a `do-while` loop do?'));

        component.save();

        expect(editQuestion.mock.calls[0][2].questionText).toBe('What does a `do-while` loop do?');
    });

    it('should mark any number of options correct with checkboxes for a multiple-choice question', async () => {
        await setup(poolQuestion('multiple-choice'));
        editQuestion.mockReturnValue(of(poolQuestion('multiple-choice')));

        expect(element<HTMLElement>('pool-editor-correct-7-0').tagName.toLowerCase()).toBe('tumaet-ui-checkbox');
        markCorrect(2);
        markCorrect(3);
        element<HTMLButtonElement>('pool-editor-save-7').click();

        expect(editQuestion.mock.calls[0][2].options.map((option: { correct: boolean }) => option.correct)).toEqual([true, false, true, true]);
    });

    it('should cancel without saving', async () => {
        await setup();
        const cancelled = vi.fn();
        component.cancelled.subscribe(cancelled);

        type('pool-editor-title-7', 'While loops');
        element<HTMLButtonElement>('pool-editor-cancel-7').click();

        expect(cancelled).toHaveBeenCalledOnce();
        expect(editQuestion).not.toHaveBeenCalled();
    });

    it('should show at the form why the server refused the edit and keep the editor open', async () => {
        await setup(poolQuestion('multiple-choice'));
        const refusal = { errorKey: 'invalidQuestion', params: { defect: 'CORRECT_COUNT', minCorrectOptions: 2, maxCorrectOptions: 3 } };
        editQuestion.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400, error: refusal })));
        const saved = vi.fn();
        component.saved.subscribe(saved);

        const instant = vi.spyOn(TestBed.inject(TranslateService), 'instant');

        type('pool-editor-title-7', 'While loops');
        element<HTMLButtonElement>('pool-editor-save-7').click();
        fixture.detectChanges();

        // the form shows the message of the failed check with the course's range of correct options
        expect(element<HTMLElement>('pool-editor-error-7').textContent).toContain('artemisApp.hyperion.quizQuestionPool.edit.defects.CORRECT_COUNT');
        expect(instant).toHaveBeenCalledWith('artemisApp.hyperion.quizQuestionPool.edit.defects.CORRECT_COUNT', { min: 2, max: 3 });
        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(false);
        expect(saved).not.toHaveBeenCalled();
    });

    it('should name the failed check, the single correct option, a conflict and other failures', async () => {
        await setup();
        type('pool-editor-title-7', 'While loops');
        const refuse = (status: number, error?: object) => {
            editQuestion.mockReturnValue(throwError(() => new HttpErrorResponse({ status, error })));
            component.save();
            return component.error()?.key;
        };

        expect(refuse(400, { errorKey: 'invalidQuestion', params: { defect: 'CORRECT_COUNT' } })).toBe(
            'artemisApp.hyperion.quizQuestionPool.edit.defects.CORRECT_COUNT_SINGLE_CHOICE',
        );
        expect(refuse(400, { errorKey: 'invalidQuestion', params: { defect: 'DUPLICATE_OPTIONS' } })).toBe('artemisApp.hyperion.quizQuestionPool.edit.defects.DUPLICATE_OPTIONS');
        expect(refuse(400, { errorKey: 'invalidQuestion', params: { defect: 'A_NEW_CHECK' } })).toBe('artemisApp.hyperion.quizQuestionPool.edit.defects.other');
        expect(refuse(400, { errorKey: 'notAccepted' })).toBe('artemisApp.hyperion.quizQuestionPool.edit.errors.notAccepted');
        expect(refuse(409)).toBe('artemisApp.hyperion.quizQuestionPool.edit.errors.conflict');
        expect(refuse(404)).toBe('artemisApp.hyperion.quizQuestionPool.edit.errors.notFound');
        expect(refuse(500)).toBe('artemisApp.hyperion.quizQuestionPool.edit.errors.saveFailed');
    });

    it('should refuse to save a question text or an explanation longer than the server accepts, which the Markdown editor does not limit', async () => {
        await setup();
        type('pool-editor-title-7', 'While loops');

        write('pool-editor-text-7', 'x'.repeat(5001));

        expect(component.textTooLong()).toBe(true);
        expect(element<HTMLElement>('pool-editor-text-error-7').textContent).toContain('artemisApp.hyperion.quizQuestionPool.edit.textTooLong');
        expect(markdownEditor('pool-editor-text-7').ariaInvalid()).toBe(true);
        expect(markdownEditor('pool-editor-text-7').ariaDescribedBy()).toBe('pool-editor-7-text-hint pool-editor-7-text-error');
        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(true);

        write('pool-editor-text-7', 'x'.repeat(5000));
        write('pool-editor-explanation-7', 'y'.repeat(2001));

        expect(element<HTMLElement>('pool-editor-text-error-7')).toBeUndefined();
        expect(element<HTMLElement>('pool-editor-explanation-error-7').textContent).toContain('artemisApp.hyperion.quizQuestionPool.edit.explanationTooLong');
        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(true);

        write('pool-editor-explanation-7', 'y'.repeat(2000));

        expect(element<HTMLButtonElement>('pool-editor-save-7').disabled).toBe(false);
    });

    it('should name the title and the text and explanation of every option by their visible labels', async () => {
        await setup();

        expect(accessibleName('pool-editor-title-7')).toBe('artemisApp.hyperion.quizQuestionPool.edit.title');
        expect(accessibleName('pool-editor-option-text-7-1')).toBe('artemisApp.hyperion.quizQuestionPool.edit.option');
        expect(accessibleName('pool-editor-option-explanation-7-1')).toBe('artemisApp.hyperion.quizQuestionPool.edit.optionExplanation');
        expect(document.querySelector('label[for="pool-editor-7-option-1"]')?.id).toBe('pool-editor-7-option-1-label');
    });

    it('should label the title and the explanation of every option through shared form fields and limit them as every quiz question', async () => {
        await setup();

        expect(document.querySelector('tumaet-ui-form-field label[for="pool-editor-7-title"]')?.textContent?.trim()).toBe('artemisApp.hyperion.quizQuestionPool.edit.title');
        expect(element<HTMLInputElement>('pool-editor-title-7').id).toBe('pool-editor-7-title');
        expect(element<HTMLInputElement>('pool-editor-title-7').maxLength).toBe(249);
        expect(document.querySelector('tumaet-ui-form-field label[for="pool-editor-7-option-explanation-1"]')?.textContent?.trim()).toBe(
            'artemisApp.hyperion.quizQuestionPool.edit.optionExplanation',
        );
        expect(element<HTMLTextAreaElement>('pool-editor-option-explanation-7-1').maxLength).toBe(2000);
        expect(element<HTMLTextAreaElement>('pool-editor-option-text-7-1').id).toBe('pool-editor-7-option-1');
    });
});
