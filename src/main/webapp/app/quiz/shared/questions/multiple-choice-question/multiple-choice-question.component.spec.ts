import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { readFileSync } from 'node:fs';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MultipleChoiceQuestionComponent } from 'app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component';
import { MockComponent, MockPipe } from 'ng-mocks';
import { QuizScoringInfoStudentModalComponent } from 'app/quiz/shared/questions/quiz-scoring-infostudent-modal/quiz-scoring-info-student-modal.component';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { ScoringType } from 'app/quiz/shared/entities/quiz-question.model';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('MultipleChoiceQuestionComponent', () => {
    let fixture: ComponentFixture<MultipleChoiceQuestionComponent>;
    let component: MultipleChoiceQuestionComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FontAwesomeModule, MultipleChoiceQuestionComponent, MockPipe(ArtemisTranslatePipe), MockComponent(QuizScoringInfoStudentModalComponent)],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();
        fixture = TestBed.createComponent(MultipleChoiceQuestionComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('selectedAnswerOptions', []);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    const element = (): HTMLElement => fixture.nativeElement;

    async function waitForHtml(html: () => string | undefined, expected: string): Promise<void> {
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect(html()).toBe(expected);
        }, 5000);
    }

    function openTooltip(trigger: Element): void {
        ['pointerenter', 'mouseenter', 'mouseover'].forEach((type) => trigger.dispatchEvent(new MouseEvent(type, { bubbles: true })));
    }

    const tooltipHtml = () => document.querySelector('[role="tooltip"] div')?.innerHTML;

    const questionWithMarkdown: MultipleChoiceQuestion = {
        id: 1,
        text: 'some **text**',
        hint: 'some *hint*',
        explanation: 'some-explanation',
        exportQuiz: false,
        randomizeOrder: true,
        invalid: false,
        answerOptions: [
            { id: 1, explanation: 'answer-explanation', hint: 'answer-hint', text: 'answer `text`', invalid: false },
            { id: 2, text: 'false', invalid: false },
        ],
    };

    it('should render the Markdown of the question and its answers', async () => {
        fixture.componentRef.setInput('question', questionWithMarkdown);
        fixture.detectChanges();

        await waitForHtml(() => element().querySelector('.mc-question > p')?.innerHTML, '<p>some <strong>text</strong></p>');
        await waitForHtml(() => element().querySelector('#answer-option-0 .text')?.innerHTML, '<p>answer <code>text</code></p>');
        await waitForHtml(() => element().querySelector('#answer-option-1 .text')?.innerHTML, '<p>false</p>');
        expect(element().querySelector('#answer-option-0 .hint fa-icon')).not.toBeNull();
        expect(element().querySelector('#answer-option-1 .hint fa-icon')).toBeNull();
    });

    it('should render the Markdown of the answers in the result', async () => {
        fixture.componentRef.setInput('question', questionWithMarkdown);
        fixture.componentRef.setInput('showResult', true);
        fixture.detectChanges();

        await waitForHtml(() => element().querySelector('#answer-option-0 .text')?.innerHTML, '<p>answer <code>text</code></p>');
        expect(element().querySelectorAll('#answer-option-0 .hint fa-icon')).toHaveLength(2);
        expect(element().querySelectorAll('#answer-option-1 .hint fa-icon')).toHaveLength(0);
    });

    it('should show the rendered hint in the tooltip', async () => {
        fixture.componentRef.setInput('question', questionWithMarkdown);
        fixture.detectChanges();
        await waitForHtml(() => element().querySelector('.mc-question > .hint > div')?.innerHTML, '<p>some <em>hint</em></p>');

        openTooltip(element().querySelector('.mc-question > .hint > span')!);

        await waitForHtml(tooltipHtml, '<p>some <em>hint</em></p>');
    });

    it('should fill a tooltip that is already open when its text arrives', async () => {
        const rendered = Promise.withResolvers<string>();
        vi.spyOn(TestBed.inject(MarkdownRenderService), 'render').mockReturnValue(rendered.promise);
        fixture.componentRef.setInput('question', questionWithMarkdown);
        fixture.detectChanges();

        openTooltip(element().querySelector('.mc-question > .hint > span')!);
        await vi.waitFor(() => expect(tooltipHtml()).toContain('statement-source'), 5000);
        rendered.resolve('<p>late hint</p>');

        await waitForHtml(tooltipHtml, '<p>late hint</p>');
    });

    it('should not show the text of the previous question while the next one is rendered', async () => {
        fixture.componentRef.setInput('question', questionWithMarkdown);
        fixture.detectChanges();
        await waitForHtml(() => element().querySelector('.mc-question > p')?.innerHTML, '<p>some <strong>text</strong></p>');

        fixture.componentRef.setInput('question', { ...questionWithMarkdown, id: 2, text: 'next' });
        fixture.detectChanges();

        expect(element().querySelector('.mc-question > p')?.innerHTML).toBe('<span class="statement-source">next</span>');
        await waitForHtml(() => element().querySelector('.mc-question > p')?.innerHTML, '<p>next</p>');
    });

    it('should not hard-code the color of the invalid hint icon, so it stays readable in the dark theme', () => {
        const question: MultipleChoiceQuestion = {
            id: 1,
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions: [{ id: 1, text: 'answer-text', invalid: true }],
        };

        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('showResult', true);
        fixture.changeDetectorRef.detectChanges();

        const icon: HTMLElement | null = fixture.nativeElement.querySelector('.answer-options-result td.solution fa-icon');
        expect(icon).toBeTruthy();
        expect(icon!.getAttribute('style') ?? '').not.toContain('color');
    });

    it('should return true is if the answer option was selected', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
            { id: 3, invalid: false },
        ];

        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[0], answerOptions[2]]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(true);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[2])).toBe(true);
    });

    it('should not toggle anything on disabled click', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
            { id: 3, invalid: false },
        ];

        const question: MultipleChoiceQuestion = {
            id: 1,
            text: 'some-text',
            hint: 'some-hint',
            explanation: 'some-explanation',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions: [{ id: 1, explanation: 'answer-explanation', hint: 'answer-hint', text: 'answer-text', invalid: false }],
        };

        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('clickDisabled', true);
        fixture.changeDetectorRef.detectChanges();
        component.toggleSelection(answerOptions[1]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[2])).toBe(false);
    });

    it('should toggle answer options', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];

        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };

        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', []);
        fixture.changeDetectorRef.detectChanges();

        component.selectedAnswerOptionsChange.subscribe((v) => {
            fixture.componentRef.setInput('selectedAnswerOptions', v ?? []);
            fixture.changeDetectorRef.detectChanges();
        });

        component.toggleSelection(answerOptions[1]);

        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(true);

        // Re-toggle
        component.toggleSelection(answerOptions[1]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);

        component.toggleSelection(answerOptions[1]);
        component.toggleSelection(answerOptions[0]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(true);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(true);

        component.toggleSelection(answerOptions[0]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(true);

        component.toggleSelection(answerOptions[1]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);
    });

    it('should correctly select and toggle options with id 0', () => {
        const answerOptions: AnswerOption[] = [
            { id: 0, invalid: false },
            { id: 1, invalid: false },
        ];
        const question: MultipleChoiceQuestion = { text: 'text', exportQuiz: false, randomizeOrder: true, invalid: false, answerOptions, scoringType: ScoringType.ALL_OR_NOTHING };
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', []);
        fixture.changeDetectorRef.detectChanges();

        component.toggleSelection(answerOptions[0]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(true);

        fixture.componentRef.setInput('selectedAnswerOptions', [{ id: 0, invalid: false }]);
        fixture.changeDetectorRef.detectChanges();
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(true);

        component.toggleSelection(answerOptions[0]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
    });

    it('should keep pre-existing selections when adding another option (multi-select)', () => {
        // Regression test for answer loss in exams: when the component is initialized with
        // already-selected options (e.g. a resumed exam, a page reload, or a recreated
        // component after hand-in-early), selecting a further option must keep the existing
        // selections instead of replacing them with only the newly clicked one.
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
            { id: 3, invalid: false },
        ];

        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };

        fixture.componentRef.setInput('question', question);
        // Pre-existing selections, as if loaded from a previously saved submission.
        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[0], answerOptions[1]]);
        fixture.changeDetectorRef.detectChanges();

        let emitted: AnswerOption[] | undefined;
        component.selectedAnswerOptionsChange.subscribe((v) => (emitted = v));

        // Add a third option.
        component.toggleSelection(answerOptions[2]);

        expect(emitted).toBeDefined();
        const emittedIds = emitted!.map((option) => option.id).sort((a, b) => (a ?? 0) - (b ?? 0));
        expect(emittedIds).toEqual([1, 2, 3]);
    });

    it('should accumulate rapid successive toggles before the input round-trips (no answer loss)', () => {
        // In zoneless mode the input only updates on the next change-detection cycle, so two toggles dispatched within
        // the same frame both read the same (not-yet-updated) input. Without an in-frame working copy the second toggle
        // would drop the option added by the first. This asserts both additions are kept.
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
            { id: 3, invalid: false },
            { id: 4, invalid: false },
        ];
        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[0], answerOptions[1]]);
        fixture.changeDetectorRef.detectChanges();

        const emissions: AnswerOption[][] = [];
        component.selectedAnswerOptionsChange.subscribe((v) => emissions.push(v));

        // Two toggles WITHOUT re-feeding the input in between (clicks within one change-detection frame).
        component.toggleSelection(answerOptions[2]);
        component.toggleSelection(answerOptions[3]);

        expect(emissions).toHaveLength(2);
        expect(emissions[0].map((o) => o.id).sort((a, b) => (a ?? 0) - (b ?? 0))).toEqual([1, 2, 3]);
        expect(emissions[1].map((o) => o.id).sort((a, b) => (a ?? 0) - (b ?? 0))).toEqual([1, 2, 3, 4]);
    });

    it('should reset the working copy when the input changes, then build on the new input', () => {
        // After the parent round-trips (or the submission is reloaded), the working copy must be discarded so the next
        // toggle starts from the authoritative input.
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
            { id: 3, invalid: false },
        ];
        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[0]]);
        fixture.changeDetectorRef.detectChanges();

        let emitted: AnswerOption[] | undefined;
        component.selectedAnswerOptionsChange.subscribe((v) => (emitted = v));

        component.toggleSelection(answerOptions[1]);
        expect(emitted!.map((o) => o.id).sort((a, b) => (a ?? 0) - (b ?? 0))).toEqual([1, 2]);

        // The authoritative input is replaced (e.g. a reload restoring only option 3); the next toggle must build on it.
        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[2]]);
        fixture.changeDetectorRef.detectChanges();
        component.toggleSelection(answerOptions[0]);
        expect(emitted!.map((o) => o.id).sort((a, b) => (a ?? 0) - (b ?? 0))).toEqual([1, 3]);
    });

    it('should remove a pre-existing option when toggled off (multi-select)', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];
        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[0], answerOptions[1]]);
        fixture.changeDetectorRef.detectChanges();

        let emitted: AnswerOption[] | undefined;
        component.selectedAnswerOptionsChange.subscribe((v) => (emitted = v));

        component.toggleSelection(answerOptions[0]);
        expect(emitted!.map((o) => o.id)).toEqual([2]);
    });

    it('should not mutate the input array when toggling', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];
        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };
        const input = [answerOptions[0]];
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', input);
        fixture.changeDetectorRef.detectChanges();

        component.toggleSelection(answerOptions[1]);
        expect(input).toEqual([answerOptions[0]]);
    });

    it('should handle answer options without an id by reference identity', () => {
        const a: AnswerOption = { invalid: false };
        const b: AnswerOption = { invalid: false };
        const answerOptions: AnswerOption[] = [a, b];
        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', [a]);
        fixture.changeDetectorRef.detectChanges();

        let emitted: AnswerOption[] | undefined;
        component.selectedAnswerOptionsChange.subscribe((v) => (emitted = v));

        component.toggleSelection(b);
        expect(emitted).toEqual([a, b]);

        fixture.componentRef.setInput('selectedAnswerOptions', emitted!);
        fixture.changeDetectorRef.detectChanges();
        component.toggleSelection(a);
        expect(emitted).toEqual([b]);
    });

    it('should not emit when click is disabled', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];
        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
        };
        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', [answerOptions[0]]);
        fixture.componentRef.setInput('clickDisabled', true);
        fixture.changeDetectorRef.detectChanges();

        let emitted = false;
        component.selectedAnswerOptionsChange.subscribe(() => (emitted = true));
        component.toggleSelection(answerOptions[1]);
        expect(emitted).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);
    });

    it('should toggle answer options, but only allow one to be selected for single choice questions', () => {
        const answerOptions: AnswerOption[] = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];

        const question: MultipleChoiceQuestion = {
            text: 'some-text',
            exportQuiz: false,
            randomizeOrder: true,
            invalid: false,
            answerOptions,
            scoringType: ScoringType.ALL_OR_NOTHING,
            singleChoice: true,
        };

        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('selectedAnswerOptions', []);
        fixture.changeDetectorRef.detectChanges();

        component.selectedAnswerOptionsChange.subscribe((v) => {
            fixture.componentRef.setInput('selectedAnswerOptions', v ?? []);
            fixture.changeDetectorRef.detectChanges();
        });

        component.toggleSelection(answerOptions[1]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(true);

        // Re-toggle
        component.toggleSelection(answerOptions[1]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);

        component.toggleSelection(answerOptions[1]);
        component.toggleSelection(answerOptions[0]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(true);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);

        component.toggleSelection(answerOptions[0]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(false);

        component.toggleSelection(answerOptions[1]);
        expect(component.isAnswerOptionSelected(answerOptions[0])).toBe(false);
        expect(component.isAnswerOptionSelected(answerOptions[1])).toBe(true);
    });

    // Regression test for issue #8927: KaTeX marks the output of \text and \texttt with the class "text", which the
    // answer option styling (padding and font size of the answer's own text element) used to match as well.
    // Vitest does not apply component styles, so the stylesheet of the component is read and attached to the document here.
    describe('answer option styling', () => {
        let styleElement: HTMLStyleElement;

        beforeEach(() => {
            const css = readFileSync('src/main/webapp/app/quiz/shared/questions/multiple-choice-question/multiple-choice-question.component.css', 'utf8');
            styleElement = document.createElement('style');
            styleElement.textContent = css;
            document.head.appendChild(styleElement);
        });

        afterEach(() => styleElement.remove());

        it.each([
            ['answer options', false, '.answer-options .answer-option .content > .text'],
            ['result table', true, '.answer-options-result .answer-option .content > .text'],
        ])('should not apply the answer text styling to KaTeX text elements in the %s', async (_name, showResult, answerTextSelector) => {
            const question: MultipleChoiceQuestion = {
                text: 'some-text',
                exportQuiz: false,
                randomizeOrder: true,
                invalid: false,
                answerOptions: [{ id: 1, text: '$$\\texttt{x}$$', invalid: false }],
                scoringType: ScoringType.ALL_OR_NOTHING,
            };
            fixture.componentRef.setInput('question', question);
            fixture.componentRef.setInput('showResult', showResult);
            fixture.changeDetectorRef.detectChanges();

            const answerText = fixture.nativeElement.querySelector(answerTextSelector) as HTMLElement;
            await vi.waitFor(() => {
                fixture.detectChanges();
                expect(answerText.querySelector('.katex .text')).not.toBeNull();
            }, 5000);
            const katexText = answerText.querySelector('.katex .text') as HTMLElement;

            // The answer's own text element keeps its styling (this also proves that the styles are applied).
            expect(getComputedStyle(answerText).paddingRight).toBe('8px');
            // KaTeX text elements must not get the answer's padding. The font size cannot be asserted here: jsdom has no
            // KaTeX stylesheet and does not resolve the variable of the size. The same selector applies both declarations.
            expect(getComputedStyle(katexText).paddingRight).not.toBe('8px');
        });
    });
});
