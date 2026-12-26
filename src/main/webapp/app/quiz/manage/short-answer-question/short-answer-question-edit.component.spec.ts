import { typeIntoInputNumber } from 'src/test/javascript/spec/helpers/input-number-test-helpers';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ApplicationRef } from '@angular/core';
import { MockComponent, MockDirective, MockModule } from 'ng-mocks';
import { FormsModule } from '@angular/forms';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { ShortAnswerQuestionEditComponent } from 'app/quiz/manage/short-answer-question/short-answer-question-edit.component';
import { QuizScoringInfoModalComponent } from 'app/quiz/manage/quiz-scoring-info-modal/quiz-scoring-info-modal.component';
import { MatchPercentageInfoModalComponent } from 'app/quiz/manage/match-percentage-info-modal/match-percentage-info-modal.component';
import { CdkDrag, CdkDragHandle, CdkDragPlaceholder, CdkDropList, CdkDropListGroup } from '@angular/cdk/drag-drop';
import { ShortAnswerSpot } from 'app/quiz/shared/entities/short-answer-spot.model';
import { ShortAnswerSolution } from 'app/quiz/shared/entities/short-answer-solution.model';
import { CdkDragDrop } from '@angular/cdk/drag-drop';
import { ShortAnswerMapping } from 'app/quiz/shared/entities/short-answer-mapping.model';
import { ScoringType } from 'app/quiz/shared/entities/quiz-question.model';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import * as markdownConversionUtil from 'app/foundation/util/markdown.conversion.util';
import { MockTranslateService } from 'src/test/javascript/spec/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ThemeService } from 'app/core/theme/shared/theme.service';
import { MockThemeService } from 'src/test/javascript/spec/helpers/mocks/service/mock-theme.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { MAX_QUIZ_QUESTION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';
import { deepClone } from 'app/foundation/util/deep-clone.util';

const question = new ShortAnswerQuestion();
question.id = 1;
question.text = 'This is a text regarding this question';

const question2 = new ShortAnswerQuestion();
question2.id = 2;
question2.text = 'This is a second text regarding a question';

const shortAnswerSolution1 = new ShortAnswerSolution();
shortAnswerSolution1.id = 10;
shortAnswerSolution1.text = 'solution 1';

const shortAnswerSolution2 = new ShortAnswerSolution();
shortAnswerSolution2.id = 1;
shortAnswerSolution2.text = 'solution 2';

question.solutions = [shortAnswerSolution1, shortAnswerSolution2];

const spot1 = new ShortAnswerSpot();
spot1.spotNr = 0;

const spot2 = new ShortAnswerSpot();
spot2.spotNr = 1;

question.spots = [spot1, spot2];

const mapping1 = new ShortAnswerMapping(spot1, shortAnswerSolution1);
const mapping2 = new ShortAnswerMapping(spot2, shortAnswerSolution2);
question.correctMappings = [mapping1, mapping2];

describe('ShortAnswerQuestionEditComponent', () => {
    let fixture: ComponentFixture<ShortAnswerQuestionEditComponent>;
    let component: ShortAnswerQuestionEditComponent;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [
                MockModule(FormsModule),
                MockDirective(CdkDropList),
                MockDirective(CdkDrag),
                MockDirective(CdkDragHandle),
                MockDirective(CdkDragPlaceholder),
                MockDirective(CdkDropListGroup),
                MockComponent(FaIconComponent),
                MockComponent(QuizScoringInfoModalComponent),
                MockComponent(MatchPercentageInfoModalComponent),
                ShortAnswerQuestionEditComponent,
            ],
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: ThemeService, useClass: MockThemeService },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(ShortAnswerQuestionEditComponent);
        component = fixture.componentInstance;
    });

    beforeEach(() => {
        vi.useFakeTimers();
        // Use cloneDeep to avoid tests modifying the shared question object
        component.shortAnswerQuestion = deepClone(question);
        fixture.componentRef.setInput('questionIndex', 0);
        fixture.componentRef.setInput('reEvaluationInProgress', false);
        fixture.detectChanges();
        // Note: Don't advance timers here - let each test control when setupQuestionEditor runs
        // Tests that need initialization complete should call vi.advanceTimersToNextFrame()
    });

    afterEach(() => {
        // Run any pending animation frame callbacks before destroying the component
        vi.advanceTimersToNextFrame();
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('should initialize with different question texts', () => {
        // test spots concatenated to other words
        const newQuestion1 = new ShortAnswerQuestion();
        newQuestion1.text = 'This is a[-spot 12]regarding this question.\nAnother [-spot 8] is in the line above';
        // Initialize arrays to avoid undefined errors in setupQuestionEditor
        newQuestion1.spots = [];
        newQuestion1.solutions = [];
        newQuestion1.correctMappings = [];
        fixture.componentRef.setInput('question', newQuestion1);
        fixture.detectChanges();

        let expectedTextParts = [
            ['This', 'is', 'a', '[-spot 12]', 'regarding', 'this', 'question.'],
            ['Another', '[-spot 8]', 'is', 'in', 'the', 'line', 'above'],
        ];
        expect(component.textParts()).toEqual(expectedTextParts);

        // test a long method with multiple indentations and concatenated words
        const newQuestion2 = deepClone(component.question() as ShortAnswerQuestion);
        newQuestion2.text =
            'Enter your long question if needed\n\n' +
            'Select a part of the[-spot 6]and click on Add Spot to automatically [-spot 9]an input field and the corresponding[-spot 16]\n\n' +
            'You can define a input field like this: This [-spot 1] an [-spot 2] field.\n' +
            'Code snippets should be correctly indented:\n' +
            '[-spot 5] method testIndentation() {\n' +
            "    System.out.[-spot 3]('Print this');\n" +
            '    const [-spot 4] Array = [\n' +
            '    first element = ({\n' +
            '        firstAttribute : (\n' +
            '            we need more attributes\n' +
            '            )\n' +
            '    });\n' +
            '    ]\n' +
            '}\n' +
            '\n' +
            'To define the solution for the input fields you need to create a mapping (multiple mapping also possible):';
        fixture.componentRef.setInput('question', newQuestion2);
        fixture.detectChanges();

        expectedTextParts = [
            ['Enter', 'your', 'long', 'question', 'if', 'needed'],
            [
                'Select',
                'a',
                'part',
                'of',
                'the',
                '[-spot 6]',
                'and',
                'click',
                'on',
                'Add',
                'Spot',
                'to',
                'automatically',
                '[-spot 9]',
                'an',
                'input',
                'field',
                'and',
                'the',
                'corresponding',
                '[-spot 16]',
            ],
            ['You', 'can', 'define', 'a', 'input', 'field', 'like', 'this:', 'This', '[-spot 1]', 'an', '[-spot 2]', 'field.'],
            ['Code', 'snippets', 'should', 'be', 'correctly', 'indented:'],
            ['[-spot 5]', 'method', 'testIndentation()', '{'],
            ['    System.out.', '[-spot 3]', "('Print", "this');"],
            ['    const', '[-spot 4]', 'Array', '=', '['],
            ['    first', 'element', '=', '({'],
            ['        firstAttribute', ':', '('],
            ['            we', 'need', 'more', 'attributes'],
            ['            )'],
            ['    });'],
            ['    ]'],
            ['}'],
            ['To', 'define', 'the', 'solution', 'for', 'the', 'input', 'fields', 'you', 'need', 'to', 'create', 'a', 'mapping', '(multiple', 'mapping', 'also', 'possible):'],
        ];
        expect(component.textParts()).toEqual(expectedTextParts);

        // tests simple indentation
        const newQuestion3 = deepClone(component.question() as ShortAnswerQuestion);
        newQuestion3.text =
            '[-spot 5]\n' + '    [-spot 6]\n' + '        [-spot 7]\n' + '            [-spot 8]\n' + '                [-spot 9]\n' + '                    [-spot 10]';
        fixture.componentRef.setInput('question', newQuestion3);
        fixture.detectChanges();

        expectedTextParts = [['[-spot 5]'], ['    [-spot 6]'], ['        [-spot 7]'], ['            [-spot 8]'], ['                [-spot 9]'], ['                    [-spot 10]']];
        expect(component.textParts()).toEqual(expectedTextParts);

        // classic java main method test
        const newQuestion4 = deepClone(component.question() as ShortAnswerQuestion);
        newQuestion4.text =
            '[-spot 1] class [-spot 2] {\n' +
            '    public static void main([-spot 3][] args){\n' +
            '        System.out.println("This is the [-spot 4] method");\n' +
            '    }\n' +
            '}';
        fixture.componentRef.setInput('question', newQuestion4);
        fixture.detectChanges();

        expectedTextParts = [
            ['[-spot 1]', 'class', '[-spot 2]', '{'],
            ['    public', 'static', 'void', 'main(', '[-spot 3]', '[]', 'args){'],
            ['        System.out.println("This', 'is', 'the', '[-spot 4]', 'method");'],
            ['    }'],
            ['}'],
        ];
        expect(component.textParts()).toEqual(expectedTextParts);

        // test multiple line parameter for method header
        const newQuestion5 = deepClone(component.question() as ShortAnswerQuestion);
        newQuestion5.text =
            'private[-spot 1] methodCallWithMultipleLineParameter (\n' +
            '    int number,\n' +
            '    [-spot 2] secondNumber,\n' +
            '    [-spot 3] thirdString,\n' +
            '    boolean doesWork) {\n' +
            '        System.out.[-spot 4]("[-spot 5]");\n' +
            '}';
        fixture.componentRef.setInput('question', newQuestion5);
        fixture.detectChanges();

        expectedTextParts = [
            ['private', '[-spot 1]', 'methodCallWithMultipleLineParameter', '('],
            ['    int', 'number,'],
            ['    [-spot 2]', 'secondNumber,'],
            ['    [-spot 3]', 'thirdString,'],
            ['    boolean', 'doesWork)', '{'],
            ['        System.out.', '[-spot 4]', '("', '[-spot 5]', '");'],
            ['}'],
        ];
        expect(component.textParts()).toEqual(expectedTextParts);

        // test nested arrays
        const newQuestion6 = deepClone(component.question() as ShortAnswerQuestion);
        newQuestion6.text =
            'const manyArrayFields = [\n' + "    ['test1'],\n" + "    ['test2'],\n" + "    ['[-spot 1]'],\n" + "    ['middleField'],\n" + "    ['[-spot 2]'],\n" + '];';
        fixture.componentRef.setInput('question', newQuestion6);
        fixture.detectChanges();

        expectedTextParts = [
            ['const', 'manyArrayFields', '=', '['],
            ["    ['test1'],"],
            ["    ['test2'],"],
            ["    ['", '[-spot 1]', "'],"],
            ["    ['middleField'],"],
            ["    ['", '[-spot 2]', "'],"],
            ['];'],
        ];
        expect(component.textParts()).toEqual(expectedTextParts);

        // test textual enumeration
        const newQuestion7 = deepClone(component.question() as ShortAnswerQuestion);
        newQuestion7.text =
            'If we want a enumeration, we can also [-spot 1] this:\n' +
            '- first major point\n' +
            '    - first not so major point\n' +
            '    - second not so major point\n' +
            '- second major point\n' +
            '- third major point\n' +
            '        - first very not major point, super indented';
        fixture.componentRef.setInput('question', newQuestion7);
        fixture.detectChanges();

        expectedTextParts = [
            ['If', 'we', 'want', 'a', 'enumeration,', 'we', 'can', 'also', '[-spot 1]', 'this:'],
            ['-', 'first', 'major', 'point'],
            ['    -', 'first', 'not', 'so', 'major', 'point'],
            ['    -', 'second', 'not', 'so', 'major', 'point'],
            ['-', 'second', 'major', 'point'],
            ['-', 'third', 'major', 'point'],
            ['        -', 'first', 'very', 'not', 'major', 'point,', 'super', 'indented'],
        ];
        expect(component.textParts()).toEqual(expectedTextParts);
    });

    it('should update shortAnswerQuestion and emit questionUpdated on question input change', () => {
        const emitSpy = vi.spyOn(component.questionUpdated, 'emit');

        // Check essential properties instead of deep equality (parseMarkdown modifies internal structure)
        expect(component.shortAnswerQuestion.id).toEqual(question.id);
        expect(component.shortAnswerQuestion.text).toEqual(question.text);

        fixture.componentRef.setInput('question', question2);

        fixture.detectChanges();

        expect(component.shortAnswerQuestion.id).toEqual(question2.id);
        expect(component.shortAnswerQuestion.text).toEqual(question2.text);

        expect(emitSpy).toHaveBeenCalledTimes(0);

        fixture.componentRef.setInput('question', question);

        fixture.detectChanges();

        expect(component.shortAnswerQuestion.id).toEqual(question.id);
        expect(component.shortAnswerQuestion.text).toEqual(question.text);

        expect(emitSpy).toHaveBeenCalledOnce();
    });

    it('should take points with a decimal separator and cut off the fraction after three digits', () => {
        const input: HTMLInputElement = fixture.nativeElement.querySelector('input#score');

        typeIntoInputNumber(input, '5.5555');

        expect(input.value).toBe('5.555');
        expect(component.shortAnswerQuestion.points).toBe(5.555);
    });

    describe('telling the parent when validity changes', () => {
        // The quiz reads whether it is valid live but keeps the reasons it explains a blocked save with cached, so a
        // change that is not announced leaves Save refusing to submit under an empty tooltip.
        function spotWithSolutionAndMapping() {
            const spot = new ShortAnswerSpot();
            spot.id = 1;
            spot.spotNr = 1;
            const solution = new ShortAnswerSolution();
            solution.id = 10;
            solution.text = 'solution';
            component.shortAnswerQuestion.spots = [spot];
            component.shortAnswerQuestion.solutions = [solution];
            component.shortAnswerQuestion.correctMappings = [new ShortAnswerMapping(spot, solution)];
            component.shortAnswerQuestion.text = 'Some text [-spot 1]';
            fixture.detectChanges();
            return { spot, solution, mapping: component.shortAnswerQuestion.correctMappings[0] };
        }

        it('should announce a deleted spot, which takes its mappings with it', () => {
            const { spot } = spotWithSolutionAndMapping();
            const emitSpy = vi.spyOn(component.questionUpdated, 'emit');

            component.deleteSpot(spot);

            expect(component.shortAnswerQuestion.spots).toHaveLength(0);
            expect(component.shortAnswerQuestion.correctMappings).toHaveLength(0);
            expect(emitSpy).toHaveBeenCalledOnce();
        });

        it('should announce a deleted solution, which takes its mappings with it', () => {
            const { solution } = spotWithSolutionAndMapping();
            const emitSpy = vi.spyOn(component.questionUpdated, 'emit');

            component.deleteSolution(solution);

            expect(component.shortAnswerQuestion.solutions).toHaveLength(0);
            expect(component.shortAnswerQuestion.correctMappings).toHaveLength(0);
            expect(emitSpy).toHaveBeenCalledOnce();
        });

        it('should announce an unlinked mapping, which can leave a spot without a solution', () => {
            const { mapping } = spotWithSolutionAndMapping();
            const emitSpy = vi.spyOn(component.questionUpdated, 'emit');

            component.deleteMapping(mapping);

            expect(component.shortAnswerQuestion.correctMappings).toHaveLength(0);
            expect(emitSpy).toHaveBeenCalledOnce();
        });
    });

    it('should react to a solution being dropped on a spot', () => {
        const questionUpdatedSpy = vi.spyOn(component.questionUpdated, 'emit');
        // Create fresh test data to avoid issues with parseMarkdown modifying objects
        const testSolution1 = new ShortAnswerSolution();
        testSolution1.id = 10;
        testSolution1.text = 'solution 1';
        const testSpot1 = new ShortAnswerSpot();
        testSpot1.id = 1;
        testSpot1.spotNr = 1;
        const testSpot2 = new ShortAnswerSpot();
        testSpot2.id = 2;
        testSpot2.spotNr = 2;
        const dropSpot = new ShortAnswerSpot();
        dropSpot.id = 3;
        dropSpot.spotNr = 3;

        // Set up the component with our test data - all spots used in mappings must be in the spots array
        component.shortAnswerQuestion.solutions = [testSolution1];
        component.shortAnswerQuestion.spots = [testSpot1, testSpot2, dropSpot];

        // Use only spots that are in the spots array for mappings
        const mapping1 = new ShortAnswerMapping(testSpot1, testSolution1);
        const mapping2 = new ShortAnswerMapping(testSpot2, testSolution1);
        component.shortAnswerQuestion.correctMappings = [mapping1, mapping2];
        const event = {
            item: {
                data: testSolution1,
            },
        } as unknown as CdkDragDrop<ShortAnswerSolution>;

        fixture.detectChanges();
        component.onDragDrop(dropSpot, event);

        const expectedMapping = new ShortAnswerMapping(dropSpot, testSolution1);
        expect(component.shortAnswerQuestion.correctMappings.pop()).toEqual(expectedMapping);
        expect(questionUpdatedSpy).toHaveBeenCalledOnce();
    });

    it('should setup question editor', () => {
        // Create fresh test data
        const testSpot1 = new ShortAnswerSpot();
        testSpot1.id = 1;
        testSpot1.spotNr = 0;
        const testSpot2 = new ShortAnswerSpot();
        testSpot2.id = 2;
        testSpot2.spotNr = 1;
        const testSolution1 = new ShortAnswerSolution();
        testSolution1.id = 10;
        testSolution1.text = 'solution 1';
        const testSolution2 = new ShortAnswerSolution();
        testSolution2.id = 11;
        testSolution2.text = 'solution 2';

        component.shortAnswerQuestion.spots = [testSpot1, testSpot2];
        component.shortAnswerQuestion.solutions = [testSolution1, testSolution2];
        const mapping1 = new ShortAnswerMapping(testSpot1, testSolution1);
        const mapping2 = new ShortAnswerMapping(testSpot2, testSolution2);
        component.shortAnswerQuestion.correctMappings = [mapping1, mapping2];

        fixture.detectChanges();

        component.setupQuestionEditor();
        component.setQuestionEditorValue('[-spot 1] [-spot 2]');
        expect(component.numberOfSpot).toBe(3);
        expect(component.optionsWithID).toEqual(['[-option 0]', '[-option 1]']);
    });

    it('should add spot to cursor and increase the spot number', () => {
        const questionUpdatedSpy = vi.spyOn(component.questionUpdated, 'emit');
        // Mock console methods to prevent test failures
        vi.spyOn(console, 'error').mockImplementation(() => {});
        vi.spyOn(console, 'warn').mockImplementation(() => {});

        // Mock the action to simulate inserting a spot
        vi.spyOn(component.insertShortAnswerSpotAction, 'executeInCurrentEditor').mockImplementation(() => {
            component.questionEditorText.set(`[-spot 1]${component.questionEditorText()}`);
            component.numberOfSpot++;
            component.questionUpdated.emit();
        });

        component.addSpotAtCursor();

        expect(questionUpdatedSpy).toHaveBeenCalled();
        const text: string = component.questionEditorText();
        const firstLine = text.split('\n')[0];
        expect(firstLine).toContain('[-spot 1]');
        expect(component.numberOfSpot).toBe(2);
    });

    it('should add option', () => {
        const questionUpdatedSpy = vi.spyOn(component.questionUpdated, 'emit');
        // Mock console methods to prevent test failures
        vi.spyOn(console, 'error').mockImplementation(() => {});
        vi.spyOn(console, 'warn').mockImplementation(() => {});

        // Mock the action to simulate inserting an option
        vi.spyOn(component.insertShortAnswerOptionAction, 'executeInCurrentEditor').mockImplementation(() => {
            component.questionEditorText.set(`${component.questionEditorText()}\n[-option 1]`);
            component.questionUpdated.emit();
        });

        component.addOption();

        expect(questionUpdatedSpy).toHaveBeenCalled();
        const text: string = component.questionEditorText();
        const lastLine = text.split('\n').last();
        expect(lastLine).toContain('[-option');
    });

    it('should add text solution', () => {
        // Setup text
        component.questionEditorText.set('');
        component.addOptionToSpot(1, shortAnswerSolution1.text!);
        component.addOptionToSpot(2, shortAnswerSolution2.text!);

        expect(component.shortAnswerQuestion.solutions).toHaveLength(2);
        component.shortAnswerQuestion.spots = [spot1, spot2];
        const mapping1 = new ShortAnswerMapping(spot1, shortAnswerSolution1);
        const mapping2 = new ShortAnswerMapping(spot2, shortAnswerSolution2);
        component.shortAnswerQuestion.correctMappings = [mapping1, mapping2];

        // Mock the action to simulate adding a solution
        vi.spyOn(component.insertShortAnswerOptionAction, 'executeInCurrentEditor').mockImplementation(() => {
            const solution = new ShortAnswerSolution();
            solution.text = 'Option';
            component.shortAnswerQuestion.solutions!.push(solution);
        });

        component.addTextSolution();
        expect(component.shortAnswerQuestion.solutions).toHaveLength(3);
    });

    it('should delete text solution', () => {
        component.shortAnswerQuestion.solutions = [shortAnswerSolution1, shortAnswerSolution2];
        component.deleteSolution(shortAnswerSolution1);
        expect(component.shortAnswerQuestion.solutions).toEqual([shortAnswerSolution2]);
    });

    it('should add spot at cursor visual mode', () => {
        const textParts = [['text part 0'], ['text part 1']];
        const shortAnswerQuestionUtil = TestBed.inject(ShortAnswerQuestionUtil);
        vi.spyOn(shortAnswerQuestionUtil, 'divideQuestionTextIntoTextParts').mockReturnValue(textParts);
        vi.spyOn(shortAnswerQuestionUtil, 'transformTextPartsIntoHTML').mockReturnValue(textParts);

        const node = {} as Node;

        const questionElement = {
            contains(other: Node | null): boolean {
                return true;
            },
        } as unknown as HTMLElement;
        const questionElementMock = { nativeElement: questionElement };
        // Use Object.defineProperty to mock the signal getter since vi.spyOn doesn't work with Angular signals
        Object.defineProperty(component, 'questionElement', {
            value: () => questionElementMock,
            configurable: true,
        });

        const range = {
            cloneRange(): Range {
                return {
                    selectNodeContents(node1: Node) {},
                    setEnd(node2: Node, offset: number) {},
                    cloneContents() {
                        return document.createDocumentFragment();
                    },
                } as unknown as Range;
            },
            endContainer: {} as Node,
            endOffset: 0,
        } as Range;

        const nodeValue = {
            anchorNode: node,
            focusNode: {
                parentNode: {
                    parentElement: {
                        id: '0-0-0-0',
                        firstElementChild: document.createElement('span'),
                    },
                },
            },
            getRangeAt(index: number): Range {
                return range as Range;
            },
            toString() {
                return '';
            },
        } as unknown as Selection;
        vi.spyOn(window, 'getSelection').mockReturnValue(nodeValue);

        vi.spyOn(markdownConversionUtil, 'markdownForHtml').mockReturnValue('');

        // Mock the questionEditor signal to return a mock monaco editor
        const mockMonacoEditor = {
            getText: vi.fn().mockReturnValue('Question text [-option 1]'),
        };
        const mockQuestionEditor = {
            monacoEditor: () => mockMonacoEditor,
            applyOptionPreset: vi.fn(),
        };
        // Use Object.defineProperty to mock the signal getter since vi.spyOn doesn't work with Angular signals
        Object.defineProperty(component, 'questionEditor', {
            value: () => mockQuestionEditor,
            configurable: true,
        });

        // Mock setQuestionEditorValue and parseMarkdown
        vi.spyOn(component, 'setQuestionEditorValue').mockImplementation(() => {});
        vi.spyOn(component, 'parseMarkdown').mockImplementation(() => {});
        vi.spyOn(component, 'generateMarkdown').mockReturnValue('');
        vi.spyOn(component, 'addOptionToSpot').mockImplementation(() => {});

        const questionUpdated = vi.spyOn(component.questionUpdated, 'emit');

        component.shortAnswerQuestion.spots = [spot1, spot2];
        component.shortAnswerQuestion.correctMappings = [new ShortAnswerMapping(spot1, shortAnswerSolution1), new ShortAnswerMapping(spot2, shortAnswerSolution2)];
        component.numberOfSpot = 1;
        component.textParts.set(textParts);

        component.addSpotAtCursorVisualMode();

        // The method should emit questionUpdated once at the end
        expect(questionUpdated).toHaveBeenCalled();
        // numberOfSpot stays at 1 because we're just using currentSpotNumber, not incrementing
        expect(component.numberOfSpot).toBe(1);
    });

    it('should delete question', () => {
        const questionDeleted = vi.spyOn(component.questionDeleted, 'emit');
        component.deleteQuestion();
        expect(questionDeleted).toHaveBeenCalledOnce();
    });

    it('should toggle preview', () => {
        component.shortAnswerQuestion.text = 'This is the text of a question';
        component.showVisualMode.set(false);
        component.shortAnswerQuestion.spots = [spot1, spot2];
        component.shortAnswerQuestion.correctMappings = [];
        let mapping = new ShortAnswerMapping(spot1, shortAnswerSolution1);
        component.shortAnswerQuestion.correctMappings.push(mapping);
        mapping = new ShortAnswerMapping(spot2, shortAnswerSolution2);
        component.shortAnswerQuestion.correctMappings.push(mapping);

        component.togglePreview();
        expect(component.textParts()).toHaveLength(1);
        const firstElement = component.textParts().pop();
        expect(firstElement).toHaveLength(1);
        expect(firstElement).toEqual(['<p>This is the text of a question</p>']);
    });

    it('switches between the text and the visual editor', async () => {
        const options = () => Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('.toolbar tumaet-ui-select-button button'));
        const pressed = () => options().map((option) => option.getAttribute('aria-pressed'));
        const render = async () => {
            fixture.detectChanges();
            await vi.advanceTimersByTimeAsync(0);
            fixture.detectChanges();
        };
        const toggle = vi.spyOn(component, 'togglePreview');
        component.shortAnswerQuestion.text = 'This is the text of a question';
        await render();
        expect(pressed()).toEqual(['true', 'false']);

        // The current editor stays when it is chosen again.
        options()[0].click();
        expect(toggle).not.toHaveBeenCalled();

        fixture.nativeElement.querySelector('[data-testid="short-answer-show-visual"]').click();
        await render();
        expect(component.showVisualMode()).toBe(true);
        expect(pressed()).toEqual(['false', 'true']);

        options()[0].click();
        await render();
        expect(component.showVisualMode()).toBe(false);
        expect(toggle).toHaveBeenCalledTimes(2);
    });

    it('should move the question in different ways', () => {
        const eventUpSpy = vi.spyOn(component.questionMoveUp, 'emit');
        const eventDownSpy = vi.spyOn(component.questionMoveDown, 'emit');

        component.moveUp();
        component.moveDown();

        expect(eventUpSpy).toHaveBeenCalledOnce();
        expect(eventDownSpy).toHaveBeenCalledOnce();
    });

    it('should reset the question title and notify the parent', () => {
        const backup = new ShortAnswerQuestion();
        backup.title = 'backupQuestion';
        component.backupQuestion = backup;
        component.shortAnswerQuestion.title = 'edited title';
        const questionUpdatedSpy = vi.spyOn(component.questionUpdated, 'emit');

        component.resetQuestionTitle();

        expect(component.shortAnswerQuestion.title).toBe(backup.title);
        // re-evaluate recomputes its cached validity from this event; a programmatic model change does not
        // trigger the template's (ngModelChange), so the component has to emit it explicitly
        expect(questionUpdatedSpy).toHaveBeenCalledOnce();
    });

    it('should reset the question', () => {
        const backup = new ShortAnswerQuestion();
        backup.title = 'backupQuestion';
        backup.invalid = false;
        backup.randomizeOrder = false;
        backup.scoringType = ScoringType.ALL_OR_NOTHING;
        backup.solutions = [];
        backup.correctMappings = [];
        backup.spots = [];
        backup.text = 'This is the text of a backup question';
        backup.explanation = 'I dont know';
        backup.hint = 'hint';
        component.backupQuestion = backup;
        component.shortAnswerQuestion.title = 'edited title';
        let stateAtEmit: { title?: string; text?: string } | undefined;
        const questionUpdatedSpy = vi.spyOn(component.questionUpdated, 'emit').mockImplementation(() => {
            stateAtEmit = { title: component.shortAnswerQuestion.title, text: component.shortAnswerQuestion.text };
        });

        component.resetQuestion();

        expect(component.shortAnswerQuestion.title).toBe(backup.title);
        expect(component.shortAnswerQuestion.text).toBe(backup.text);
        // once, and only after every field is back: the parent reads the question during this event
        expect(questionUpdatedSpy).toHaveBeenCalledOnce();
        expect(stateAtEmit).toEqual({ title: backup.title, text: backup.text });
    });

    it('should notify the parent after resetting the question text', () => {
        const backup = new ShortAnswerQuestion();
        backup.text = 'This is the text of a backup question';
        backup.explanation = 'I dont know';
        backup.hint = 'hint';
        backup.spots = [];
        component.backupQuestion = backup;
        component.shortAnswerQuestion.text = 'edited text';
        const questionUpdatedSpy = vi.spyOn(component.questionUpdated, 'emit');

        component.resetQuestionText();

        expect(component.shortAnswerQuestion.text).toBe(backup.text);
        expect(questionUpdatedSpy).toHaveBeenCalledOnce();
    });

    it('should reset spot', () => {
        const backup = new ShortAnswerQuestion();
        component.backupQuestion = backup;
        component.backupQuestion.spots = [spot1, spot2];
        const modifiedSpot = deepClone(spot1);
        modifiedSpot.spotNr = 10; // initial spotNr was 0
        component.shortAnswerQuestion.spots = [modifiedSpot, spot2];

        const questionUpdated = vi.spyOn(component.questionUpdated, 'emit');
        component.resetSpot(modifiedSpot);

        expect(questionUpdated).toHaveBeenCalledOnce();
        expect(component.shortAnswerQuestion.spots[0].spotNr).toBe(0);
    });

    it('should delete spot', () => {
        component.shortAnswerQuestion.spots = [spot1, spot2];

        component.deleteSpot(spot1);

        expect(component.shortAnswerQuestion.spots).toHaveLength(1);
        expect(component.shortAnswerQuestion.spots[0]).toEqual(spot2);
    });

    it('should set question text', async () => {
        const text = 'This is a text for a test';
        const returnValue = { value: text } as unknown as HTMLElement;
        const getNavigationSpy = vi.spyOn(document, 'getElementById').mockReturnValue(returnValue);
        const array = ['0'];
        component.textParts.set([array, array]);
        fixture.changeDetectorRef.detectChanges();

        component.setQuestionText('0-0-0-0');
        expect(getNavigationSpy).toHaveBeenCalledOnce();
        // Restore the global getElementById mock, then run a tick so the deferred (afterNextRender) refill executes.
        getNavigationSpy.mockRestore();
        TestBed.inject(ApplicationRef).tick();

        const splitString = ['This', 'is', 'a', 'text', 'for', 'a', 'test'];
        expect(component.textParts().pop()).toEqual(splitString);
    });

    it('should toggle exact match', () => {
        const questionUpdated = vi.spyOn(component.questionUpdated, 'emit');

        component.toggleExactMatchCheckbox(true);

        expect(component.shortAnswerQuestion.similarityValue).toBe(100);
        expect(questionUpdated).toHaveBeenCalledOnce();
    });

    it('should enforce the title maxlength on the short answer question input', () => {
        const titleInput: HTMLInputElement | null = fixture.nativeElement.querySelector('#short-answer-question-title');

        expect(titleInput).not.toBeNull();
        expect(titleInput?.getAttribute('maxlength')).toBe(String(MAX_QUIZ_QUESTION_LENGTH_THRESHOLD - 1));
    });

    it('should show visual feedback when the short answer question title limit is reached', () => {
        component.shortAnswerQuestion.title = 'a'.repeat(MAX_QUIZ_QUESTION_LENGTH_THRESHOLD - 1);
        fixture.detectChanges();

        const titleInput: HTMLInputElement | null = fixture.nativeElement.querySelector('#short-answer-question-title');
        const feedback: HTMLElement | null = fixture.nativeElement.querySelector('.question-title small');

        expect(titleInput?.getAttribute('aria-invalid')).toBe('true');
        expect(feedback).not.toBeNull();
    });

    it('should show visual feedback when the re-evaluation short answer question title limit is reached', () => {
        vi.advanceTimersToNextFrame();
        fixture.componentRef.setInput('reEvaluationInProgress', true);
        component.shortAnswerQuestion.title = 'a'.repeat(MAX_QUIZ_QUESTION_LENGTH_THRESHOLD - 1);
        fixture.detectChanges();

        const titleInput: HTMLInputElement | null = fixture.nativeElement.querySelector('.question-reevaluation-title input');
        const feedback: HTMLElement | null = fixture.nativeElement.querySelector('.question-reevaluation-title small');

        expect(titleInput).not.toBeNull();
        expect(titleInput?.getAttribute('maxlength')).toBe(String(MAX_QUIZ_QUESTION_LENGTH_THRESHOLD - 1));
        expect(titleInput?.getAttribute('aria-invalid')).toBe('true');
        expect(feedback).not.toBeNull();
    });

    it('should return highest spot number', () => {
        expect(component.getHighestSpotNumbers(`[-spot 1]`)).toBe(1);
        expect(component.getHighestSpotNumbers(`hello [-spot 1] [-spot 3] [-spot 2]`)).toBe(3);
        expect(
            component.getHighestSpotNumbers(`hello
        [-spot 1] [-spot 3]
        [-spot 2]`),
        ).toBe(3);
        expect(component.getHighestSpotNumbers(`hello`)).toBe(0);
        expect(component.getHighestSpotNumbers(`[-spot ]]`)).toBe(0);
        expect(component.getHighestSpotNumbers(`[-spot x]]`)).toBe(0);
    });
});
