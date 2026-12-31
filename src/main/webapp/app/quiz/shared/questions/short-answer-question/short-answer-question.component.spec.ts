import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockPipe } from 'ng-mocks';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ShortAnswerQuestionComponent } from 'app/quiz/shared/questions/short-answer-question/short-answer-question.component';
import { QuizScoringInfoStudentModalComponent } from 'app/quiz/shared/questions/quiz-scoring-infostudent-modal/quiz-scoring-info-student-modal.component';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { ShortAnswerSpot } from 'app/quiz/shared/entities/short-answer-spot.model';
import { ShortAnswerMapping } from 'app/quiz/shared/entities/short-answer-mapping.model';
import { ShortAnswerSolution } from 'app/quiz/shared/entities/short-answer-solution.model';
import { ShortAnswerSubmittedText } from 'app/quiz/shared/entities/short-answer-submitted-text.model';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

const question = new ShortAnswerQuestion();
question.id = 1;
question.text = 'Sample question text';

describe('ShortAnswerQuestionComponent', () => {
    let fixture: ComponentFixture<ShortAnswerQuestionComponent>;
    let component: ShortAnswerQuestionComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FontAwesomeModule, ShortAnswerQuestionComponent, MockPipe(ArtemisTranslatePipe), MockComponent(QuizScoringInfoStudentModalComponent)],
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        })
            .overrideComponent(ShortAnswerQuestionComponent, {
                remove: { imports: [QuizScoringInfoStudentModalComponent] },
                add: { imports: [MockComponent(QuizScoringInfoStudentModalComponent)] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ShortAnswerQuestionComponent);
        component = fixture.componentInstance;

        fixture.componentRef.setInput('question', question);
        fixture.componentRef.setInput('submittedTexts', []);
        fixture.componentRef.setInput('clickDisabled', false);
        fixture.componentRef.setInput('showResult', true);
        fixture.componentRef.setInput('questionIndex', 0);
        fixture.componentRef.setInput('score', 0);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should initialize', async () => {
        const alternativeQuestion = new ShortAnswerQuestion();
        alternativeQuestion.id = 10;
        const text = 'Please explain this question about stuff';
        alternativeQuestion.text = text;
        const hint = 'new Hint!';
        alternativeQuestion.hint = hint;
        const explanation = 'This is a very good explanation!';
        alternativeQuestion.explanation = explanation;
        const hideSampleSolutionSpy = vi.spyOn(component, 'hideSampleSolution');

        fixture.componentRef.setInput('question', alternativeQuestion);
        fixture.detectChanges();

        expect(component.textParts()).toStrictEqual([[text]]);
        expect(component.shortAnswerQuestion()).toStrictEqual(alternativeQuestion);
        await vi.waitFor(() => {
            fixture.detectChanges();
            const html = [...fixture.nativeElement.querySelectorAll('.short-answer-question-display__element > div, .hint > div')].map((element: HTMLElement) => element.innerHTML);
            expect(html).toEqual([`<p>${text}</p>`, `<p>${hint}</p>`, `<p>${explanation}</p>`]);
        }, 5000);
        expect(hideSampleSolutionSpy).toHaveBeenCalled();
        expect(component.showingSampleSolution()).toBeFalsy();
    });

    it.each([false, true])('should render the text parts around the input fields when showResult is %s', async (showResult) => {
        const spot = new ShortAnswerSpot();
        spot.spotNr = 1;
        const questionWithSpot = new ShortAnswerQuestion();
        questionWithSpot.id = 10;
        questionWithSpot.text = 'First line\n`  a` [-spot 1] **b**';
        questionWithSpot.spots = [spot];
        fixture.componentRef.setInput('question', questionWithSpot);
        fixture.componentRef.setInput('showResult', showResult);

        await vi.waitFor(() => {
            fixture.detectChanges();
            const lines: HTMLElement[] = [...fixture.nativeElement.querySelectorAll('.short-answer-question-display')];
            const content = lines.map((line) =>
                [...line.querySelectorAll('.short-answer-question-display__element')].map((part) => (part.querySelector('input') ? 'input' : part.firstElementChild!.innerHTML)),
            );
            expect(content).toEqual([['<p>First line</p>'], ['<p><code>&nbsp;&nbsp;a</code></p>', 'input', '<p><strong>b</strong></p>']]);
        }, 5000);
        // The answers are read by these ids
        expect(fixture.nativeElement.querySelector('#solution-1-1-10') !== null).toBe(!showResult);
    });

    it('should set submitted texts', () => {
        const alternativeQuestion = new ShortAnswerQuestion();
        alternativeQuestion.id = 10;
        const text = 'Please explain this question about [-spot 1]';
        alternativeQuestion.text = text;
        alternativeQuestion.hint = 'new Hint!';
        alternativeQuestion.explanation = 'This is a very good explanation!';
        const spot = new ShortAnswerSpot();
        spot.spotNr = 1;
        alternativeQuestion.spots = [spot];
        fixture.componentRef.setInput('fnOnSubmittedTextUpdate', () => {
            return true;
        });
        const returnValue = { value: text } as unknown as HTMLElement;
        const getNavigationStub = vi.spyOn(document, 'getElementById').mockReturnValue(returnValue);

        fixture.componentRef.setInput('question', alternativeQuestion);
        fixture.componentRef.setInput('submittedTexts', []);
        fixture.detectChanges();

        const sub = component.submittedTextsChange.subscribe((v) => {
            fixture.componentRef.setInput('submittedTexts', v ?? []);
            fixture.changeDetectorRef.detectChanges();
        });

        component.setSubmittedText();

        expect(getNavigationStub).toHaveBeenCalledOnce();
        expect(component.submittedTexts()).toHaveLength(1);
        expect(component.submittedTexts()[0].text).toStrictEqual(text);
        expect(component.submittedTexts()[0].spot).toStrictEqual(spot);
        sub.unsubscribe();
    });

    it('should show sample solution', () => {
        const alternativeQuestion = new ShortAnswerQuestion();
        alternativeQuestion.id = 10;
        alternativeQuestion.text = 'Please explain this question about stuff';
        alternativeQuestion.hint = 'new Hint!';
        alternativeQuestion.explanation = 'This is a very good explanation!';
        const spot = new ShortAnswerSpot();
        spot.spotNr = 1;
        alternativeQuestion.spots = [spot];
        const solution = new ShortAnswerSolution();
        const mapping = new ShortAnswerMapping(spot, solution);
        alternativeQuestion.correctMappings = [mapping];

        fixture.componentRef.setInput('question', alternativeQuestion);
        fixture.detectChanges();
        component.showSampleSolution();

        expect(component.sampleSolutions).toHaveLength(1);
        expect(component.sampleSolutions[0]).toStrictEqual(solution);
        expect(component.showingSampleSolution()).toBe(true);
    });

    it('should toggle show sample solution', () => {
        const alternativeQuestion = new ShortAnswerQuestion();
        alternativeQuestion.text = 'Some text';
        alternativeQuestion.spots = [];

        fixture.componentRef.setInput('question', alternativeQuestion);
        fixture.componentRef.setInput('showResult', true);
        component.showingSampleSolution.set(true);

        fixture.componentRef.setInput('forceSampleSolution', false);
        fixture.changeDetectorRef.detectChanges();
        fixture.componentRef.setInput('forceSampleSolution', true);
        fixture.changeDetectorRef.detectChanges();
        expect(component.showingSampleSolution()).toBeTruthy();

        fixture.componentRef.setInput('forceSampleSolution', false);
        fixture.changeDetectorRef.detectChanges();
        component.hideSampleSolution();

        expect(component.showingSampleSolution()).toBe(false);
    });

    it('should get submitted text size for spot', () => {
        const submitted = new ShortAnswerSubmittedText();
        const testQuestion = new ShortAnswerQuestion();
        testQuestion.id = 1;
        testQuestion.text = 'Some text';
        submitted.text = 'expectedReturnText';
        const spot = new ShortAnswerSpot();
        spot.spotNr = 1;
        submitted.spot = spot;
        const tag = '[-spot 1]';

        fixture.componentRef.setInput('question', testQuestion);
        fixture.componentRef.setInput('submittedTexts', [submitted]);
        fixture.detectChanges();

        expect(component.getSubmittedTextSizeForSpot(tag)).toBe(submitted.text.length + 2);
    });

    it('should get sample solution size for spot', () => {
        const alternativeQuestion = new ShortAnswerQuestion();
        alternativeQuestion.id = 10;
        alternativeQuestion.text = 'Some text';
        const spot = new ShortAnswerSpot();
        spot.spotNr = 1;
        alternativeQuestion.spots = [new ShortAnswerSpot(), spot];

        fixture.componentRef.setInput('question', alternativeQuestion);
        fixture.detectChanges();

        const solution = new ShortAnswerSolution();
        solution.text = 'expectedReturnText';
        component.sampleSolutions = [new ShortAnswerSolution(), solution];
        const tag = '[-spot 1]';

        expect(component.getSampleSolutionSizeForSpot(tag)).toBe(solution.text.length + 2);
    });

    it('should get background color for input field', () => {
        const text = 'This is the solution text for the ultimate solution';
        const submittedText = new ShortAnswerSubmittedText();
        const spot = new ShortAnswerSpot();
        spot.spotNr = 1;
        submittedText.spot = spot;
        submittedText.isCorrect = true;
        submittedText.text = text;
        const tag = '[-spot 1]';

        const alternativeQuestion = new ShortAnswerQuestion();
        alternativeQuestion.id = 10;
        alternativeQuestion.text = 'Some text';
        alternativeQuestion.spots = [spot];
        const solution = new ShortAnswerSolution();
        solution.id = 1;
        solution.text = text;
        const mapping = new ShortAnswerMapping(spot, solution);
        alternativeQuestion.correctMappings = [mapping];

        fixture.componentRef.setInput('question', alternativeQuestion);
        fixture.componentRef.setInput('submittedTexts', [submittedText]);
        fixture.detectChanges();
        expect(component.classifyInputField(tag)).toBe('completely-correct');
        submittedText.text += '!';
        expect(component.classifyInputField(tag)).toBe('correct');
        component.shortAnswerQuestion().correctMappings = [];
        expect(component.classifyInputField(tag)).toBe('correct');
        fixture.componentRef.setInput('submittedTexts', []);
        fixture.detectChanges();
        expect(component.classifyInputField(tag)).toBe('wrong');
        spot.invalid = true;
        expect(component.classifyInputField(tag)).toBe('invalid');
        spot.invalid = false;
        alternativeQuestion.invalid = true;
        expect(component.classifyInputField(tag)).toBe('invalid');
    });
});
