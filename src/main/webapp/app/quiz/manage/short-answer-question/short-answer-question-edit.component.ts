import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiSelectButtonComponent } from '@tumaet/ui-angular/select-button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { QuestionReevaluationActionsComponent } from '../question-reevaluation-actions/question-reevaluation-actions.component';
import {
    AfterViewInit,
    Component,
    ElementRef,
    Injector,
    OnInit,
    ViewEncapsulation,
    afterNextRender,
    computed,
    effect,
    inject,
    input,
    output,
    signal,
    viewChild,
} from '@angular/core';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { ShortAnswerMapping } from 'app/quiz/shared/entities/short-answer-mapping.model';
import { QuizQuestionEdit } from 'app/quiz/manage/interfaces/quiz-question-edit.interface';
import { ShortAnswerSpot } from 'app/quiz/shared/entities/short-answer-spot.model';
import { ShortAnswerSolution } from 'app/quiz/shared/entities/short-answer-solution.model';
import { QuizQuestion, ScoringType } from 'app/quiz/shared/entities/quiz-question.model';
import { markdownForHtml } from 'app/foundation/util/markdown.conversion.util';
import { generateExerciseHintExplanation, parseExerciseHintExplanation } from 'app/foundation/util/markdown.util';
import { faAngleDown } from '@fortawesome/free-solid-svg-icons/faAngleDown';
import { faAngleRight } from '@fortawesome/free-solid-svg-icons/faAngleRight';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faBars } from '@fortawesome/free-solid-svg-icons/faBars';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { faUndo } from '@fortawesome/free-solid-svg-icons/faUndo';
import { faUnlink } from '@fortawesome/free-solid-svg-icons/faUnlink';
import { MAX_QUIZ_QUESTION_LENGTH_THRESHOLD, MAX_QUIZ_QUESTION_POINTS, MAX_QUIZ_SHORT_ANSWER_TEXT_LENGTH } from 'app/foundation/constants/input.constants';
import { MarkdownEditorHeight, MarkdownEditorMonacoComponent } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { BoldAction } from 'app/editor/monaco-editor/model/actions/bold.action';
import { ItalicAction } from 'app/editor/monaco-editor/model/actions/italic.action';
import { UnderlineAction } from 'app/editor/monaco-editor/model/actions/underline.action';
import { CodeAction } from 'app/editor/monaco-editor/model/actions/code.action';
import { UrlAction } from 'app/editor/monaco-editor/model/actions/url.action';
import { OrderedListAction } from 'app/editor/monaco-editor/model/actions/ordered-list.action';
import { BulletedListAction } from 'app/editor/monaco-editor/model/actions/bulleted-list.action';
import { StrikethroughAction } from 'app/editor/monaco-editor/model/actions/strikethrough.action';
import { InsertShortAnswerSpotAction } from 'app/editor/monaco-editor/model/actions/quiz/insert-short-answer-spot.action';
import { TextEditorAction } from 'app/editor/monaco-editor/model/actions/text-editor-action.model';
import { InsertShortAnswerOptionAction } from 'app/editor/monaco-editor/model/actions/quiz/insert-short-answer-option.action';
import { SHORT_ANSWER_QUIZ_QUESTION_EDITOR_OPTIONS } from 'app/editor/monaco-editor/monaco-editor-option.helper';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { FormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { TranslateService } from '@ngx-translate/core';
import { QuizScoringInfoModalComponent } from '../quiz-scoring-info-modal/quiz-scoring-info-modal.component';
import { MatchPercentageInfoModalComponent } from '../match-percentage-info-modal/match-percentage-info-modal.component';
import { CdkDrag, CdkDragDrop, CdkDragPlaceholder, CdkDragPreview, CdkDropList, CdkDropListGroup } from '@angular/cdk/drag-drop';
import { NgClass } from '@angular/common';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { deepClone } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-short-answer-question-edit',
    templateUrl: './short-answer-question-edit.component.html',
    styleUrls: ['./short-answer-question-edit.component.css', '../exercise/quiz-exercise.css', '../../../quiz/shared/quiz.css'],
    encapsulation: ViewEncapsulation.None,
    imports: [
        TumAetUiButtonDirective,
        QuestionReevaluationActionsComponent,
        FaIconComponent,
        FormsModule,
        TranslateDirective,
        TumAetUiTooltipDirective,
        QuizScoringInfoModalComponent,
        MatchPercentageInfoModalComponent,
        MarkdownEditorMonacoComponent,
        CdkDropListGroup,
        CdkDropList,
        NgClass,
        CdkDrag,
        CdkDragPlaceholder,
        CdkDragPreview,
        ArtemisTranslatePipe,
        TumAetUiSelectComponent,
        TumAetUiSelectButtonComponent,
        TumAetUiCheckboxComponent,
        TumAetUiInputDirective,
        PointsInputComponent,
    ],
})
export class ShortAnswerQuestionEditComponent implements OnInit, AfterViewInit, QuizQuestionEdit {
    shortAnswerQuestionUtil = inject(ShortAnswerQuestionUtil);
    private injector = inject(Injector);
    private translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly scoringTypeOptions = computed(() => {
        this.currentLocale();
        return [
            { label: this.translateService.instant('artemisApp.quizExercise.scoringType.all_or_nothing'), value: ScoringType.ALL_OR_NOTHING },
            { label: this.translateService.instant('artemisApp.quizExercise.scoringType.proportional_with_penalty'), value: ScoringType.PROPORTIONAL_WITH_PENALTY },
            { label: this.translateService.instant('artemisApp.quizExercise.scoringType.proportional_without_penalty'), value: ScoringType.PROPORTIONAL_WITHOUT_PENALTY },
        ];
    });

    private readonly questionEditor = viewChild.required<MarkdownEditorMonacoComponent>('questionEditor');
    readonly questionElement = viewChild.required<ElementRef>('question');

    readonly markdownActions = signal<TextEditorAction[]>(undefined!);
    insertShortAnswerOptionAction = new InsertShortAnswerOptionAction();
    insertShortAnswerSpotAction = new InsertShortAnswerSpotAction(this.insertShortAnswerOptionAction);

    // eslint-disable-next-line localRules/prefer-signal-template-state -- backs deep [(ngModel)] two-way targets (e.g. [(ngModel)]="shortAnswerQuestion.title") and in-template property writes (e.g. (click)="shortAnswerQuestion.invalid = true") whose in-place mutations cannot be intercepted to commit a signal rebuild
    shortAnswerQuestion!: ShortAnswerQuestion; // assigned in the constructor effect() once the question() input is present

    question = input<QuizQuestion>();
    questionIndex = input.required<number>();
    reEvaluationInProgress = input<boolean>();

    readonly questionUpdated = output<void>();
    readonly questionDeleted = output<void>();
    /** Question move up and down are used for re-evaluate **/
    readonly questionMoveUp = output<void>();
    readonly questionMoveDown = output<void>();

    readonly MAX_CHARACTER_COUNT = MAX_QUIZ_SHORT_ANSWER_TEXT_LENGTH;
    // Existing quiz validation rejects titles whose length reaches the shared threshold.
    readonly MAX_QUESTION_TITLE_LENGTH = MAX_QUIZ_QUESTION_LENGTH_THRESHOLD - 1;

    readonly questionEditorText = signal('');
    readonly showVisualMode = signal<boolean>(undefined!);
    protected readonly editorOptions = [
        { visual: false, labelKey: 'artemisApp.shortAnswerQuestion.editor.text', testId: 'short-answer-show-text' },
        { visual: true, labelKey: 'artemisApp.shortAnswerQuestion.editor.visual', testId: 'short-answer-show-visual' },
    ];

    /** Status boolean for collapse status **/
    readonly isQuestionCollapsed = signal<boolean>(undefined!);

    /** Variables needed for the setup of editorText **/
    // equals the highest spotNr
    numberOfSpot = 1;
    // has all solution options with their mapping (each spotNr)
    optionsWithID: string[] = [];

    /** For visual mode **/
    readonly textParts = signal<(string | undefined)[][]>([]);

    backupQuestion!: ShortAnswerQuestion; // set in the constructor effect() as a deep copy of the question input

    // Icons
    faBan = faBan;
    faTrash = faTrash;
    faUndo = faUndo;
    faBars = faBars;
    faUnlink = faUnlink;
    faAngleRight = faAngleRight;
    faAngleDown = faAngleDown;

    protected readonly MAX_POINTS = MAX_QUIZ_QUESTION_POINTS;
    protected readonly MarkdownEditorHeight = MarkdownEditorHeight;

    private firstChange = true;

    constructor() {
        effect(() => {
            if (!this.question()) {
                return;
            }
            this.shortAnswerQuestion = this.question() as ShortAnswerQuestion;

            this.backupQuestion = deepClone(this.shortAnswerQuestion);
            this.textParts.set(this.parseQuestionTextIntoTextBlocks(this.shortAnswerQuestion.text!));

            if (!this.firstChange) {
                this.questionUpdated.emit();
            }
            this.firstChange = false;
        });
    }

    ngOnInit(): void {
        this.markdownActions.set([
            new BoldAction(),
            new ItalicAction(),
            new UnderlineAction(),
            new StrikethroughAction(),
            new CodeAction(),
            new UrlAction(),
            new BulletedListAction(),
            new OrderedListAction(),
            this.insertShortAnswerSpotAction,
            this.insertShortAnswerOptionAction,
        ]);

        /** Assign status booleans and strings **/
        this.showVisualMode.set(false);
        this.isQuestionCollapsed.set(false);
    }

    /**
     * @function ngAfterViewInit
     * @desc Setup the question editor
     */
    ngAfterViewInit(): void {
        if (!this.reEvaluationInProgress()) {
            requestAnimationFrame(this.setupQuestionEditor.bind(this));
        }
    }

    isQuestionTitleLengthLimitReached(): boolean {
        return (this.shortAnswerQuestion.title?.length ?? 0) >= this.MAX_QUESTION_TITLE_LENGTH;
    }

    /**
     * Parses the text taken as parameter into text blocks
     * @param text the text which should be parsed
     */
    private parseQuestionTextIntoTextBlocks(text: string): string[][] {
        const returnValue: string[][] = [];
        const lineText = text.split(/\n+/g);
        lineText.forEach((line) => {
            const textParts = this.shortAnswerQuestionUtil.divideQuestionTextIntoTextParts(line)[0];
            let parsedLine: string[] = [];
            textParts.forEach((block) => {
                if (block.includes('[-spot ', 0)) {
                    parsedLine.push(block);
                } else {
                    let blockSplit = block.split(/\s+/g);
                    blockSplit = blockSplit.filter((ele) => ele !== '');
                    if (blockSplit.length > 0) {
                        parsedLine = parsedLine.concat(blockSplit);
                    }
                }
            });
            // add indentation
            if (parsedLine.length > 0) {
                const indentation = this.shortAnswerQuestionUtil.getIndentation(line);
                parsedLine[0] = indentation.concat(parsedLine[0]);
            }
            returnValue.push(parsedLine);
        });
        return returnValue;
    }

    /**
     * @function setupQuestionEditor
     * @desc Set up Question text editor
     */
    setupQuestionEditor(): void {
        // Sets the counter to the highest spotNr and generates solution options with their mapping (each spotNr)
        this.numberOfSpot = this.shortAnswerQuestion.spots!.length + 1;
        this.questionEditor().applyOptionPreset(SHORT_ANSWER_QUIZ_QUESTION_EDITOR_OPTIONS);
        // Generate markdown from question and show result in editor
        this.questionEditorText.set(this.generateMarkdown());
        this.parseMarkdown(this.questionEditorText());
        this.questionUpdated.emit();
    }

    /**
     * @function setOptionsWithID
     * @desc Set up of all solution option with their mapping (spotNr)
     */
    setOptionsWithID() {
        this.optionsWithID = [];
        this.shortAnswerQuestion.solutions!.forEach((solution) => {
            let option = '[-option ';
            let firstSolution = true;
            const spotsForSolution = this.shortAnswerQuestionUtil.getAllSpotsForSolutions(this.shortAnswerQuestion.correctMappings, solution);
            spotsForSolution!.forEach((spotForSolution) => {
                if (!spotForSolution) {
                    return;
                }
                if (firstSolution) {
                    option += this.shortAnswerQuestion.spots?.filter((spot) => this.shortAnswerQuestionUtil.isSameSpot(spot, spotForSolution))[0].spotNr;
                    firstSolution = false;
                } else {
                    option += ',' + this.shortAnswerQuestion.spots?.filter((spot) => this.shortAnswerQuestionUtil.isSameSpot(spot, spotForSolution))[0].spotNr;
                }
            });
            option += option === '[-option ' ? '#]' : ']';
            this.optionsWithID.push(option);
        });
    }

    /**
     * @function generateMarkdown
     * @desc Generate the markdown text for this question
     * 1. First the question text, hint, and explanation are added using ArtemisMarkdown
     * 2. After an empty line, the solutions are added
     * 3. For each solution: text is added using ArtemisMarkdown
     */
    generateMarkdown(): string {
        this.setOptionsWithID();
        let markdownText = generateExerciseHintExplanation(this.shortAnswerQuestion);

        if (this.shortAnswerQuestion.solutions?.length) {
            markdownText += '\n\n\n' + this.shortAnswerQuestion.solutions.map((solution, index) => this.optionsWithID[index] + ' ' + solution.text!.trim()).join('\n');
        }
        return markdownText;
    }

    /**
     * @function parseMarkdown
     * @param text {string} the Markdown text to parse
     * @desc Parse the markdown and apply the result to the question's data
     * The markdown rules are as follows:
     *
     * 1. Text is split at [-option
     *    => The first part (any text before the first [-option ) is the question text
     * 2. The questionText is split further at [-spot to determine all spots and spotNr.
     * 3. The question text is split into text, hint, and explanation using ArtemisMarkdown
     * 4. For every solution (Parts after each "[-option " and "]":
     *    4.a) Same treatment as the question text for text, hint, and explanation
     *    4.b) Is used to create the mappings
     *
     * Note: Existing IDs for solutions and spots are reused in the original order.
     */
    parseMarkdown(text: string): void {
        // First split up by "[-option " tag and separate first part of the split as text and second part as solutionParts
        const questionParts = text.split(/\[-option /g);
        const questionText = questionParts[0];

        // Split into spots to generate this structure: {"1","2","3"}
        const spotParts = questionText
            .split(/\[-spot/g)
            .map((splitText) => splitText.split(/\]/g))
            .slice(1)
            .map((sliceText) => sliceText[0]);

        // Split new created Array by "]" to generate this structure: {"1,2", " SolutionText"}
        const solutionParts = questionParts.map((questionPart) => questionPart.split(/\]/g)).slice(1);

        // Split question into main text, hint and explanation
        parseExerciseHintExplanation(questionText, this.shortAnswerQuestion);

        // Extract existing solutions IDs
        const existingSolutionIDs = this.shortAnswerQuestion.solutions!.filter((solution) => solution.id !== undefined).map((solution) => solution.id);
        this.shortAnswerQuestion.solutions = [];
        this.shortAnswerQuestion.correctMappings = [];

        // Extract existing spot IDs
        const existingSpotIDs = this.shortAnswerQuestion.spots!.filter((spot) => spot.id !== undefined).map((spot) => spot.id);
        this.shortAnswerQuestion.spots = [];

        // setup spots
        for (const spotID of spotParts) {
            const spot = new ShortAnswerSpot();
            spot.width = 15;

            // Assign existing ID if available
            if (this.shortAnswerQuestion.spots.length < existingSpotIDs.length) {
                spot.id = existingSpotIDs[this.shortAnswerQuestion.spots.length];
                delete spot.tempID;
            }
            spot.spotNr = +spotID.trim();
            this.shortAnswerQuestion.spots.push(spot);
        }

        // Work on solution
        for (const solutionText of solutionParts) {
            // Find the box (text in-between the parts)
            const solution = new ShortAnswerSolution();
            solution.text = solutionText[1].trim();

            // Assign existing ID if available
            if (this.shortAnswerQuestion.solutions.length < existingSolutionIDs.length) {
                solution.id = existingSolutionIDs[this.shortAnswerQuestion.solutions.length];
                delete solution.tempID;
            }
            this.shortAnswerQuestion.solutions.push(solution);

            // create mapping according to this structure: {spot(s), solution} -> {"1,2", " SolutionText"}
            this.createMapping(solutionText[0], solution);
        }
    }

    /**
     * This function creates the mapping. It differentiates 2 cases one solution To one spot (case 1) and
     * one solution to many spots.
     */
    private createMapping(spots: string, solution: ShortAnswerSolution) {
        const spotIds = spots.split(',').map(Number);

        for (const id of spotIds) {
            // eslint-disable-next-line @typescript-eslint/no-non-null-asserted-optional-chain
            const spotForMapping = this.shortAnswerQuestion.spots?.find((spot) => spot.spotNr === id)!;
            this.shortAnswerQuestion.correctMappings!.push(new ShortAnswerMapping(spotForMapping, solution));
        }
    }

    /**
     * @function addSpotAtCursor
     * @desc Add the markdown for a spot at the current cursor location and
     * an option connected to the spot below the last visible row
     */
    addSpotAtCursor(): void {
        this.insertShortAnswerSpotAction.executeInCurrentEditor({ spotNumber: this.numberOfSpot });
    }

    /**
     * add the markdown for a solution option below the last visible row, which is connected to a spot in the given editor
     *
     * @param numberOfSpot the number of the spot to which the option should be connected
     * @param optionText the text of the option
     */
    addOptionToSpot(numberOfSpot: number, optionText: string) {
        this.insertShortAnswerOptionAction.executeInCurrentEditor({ spotNumber: numberOfSpot, optionText });
    }

    /**
     * @function addOption
     * @desc Add the markdown for a solution option below the last visible row
     */
    addOption(): void {
        this.insertShortAnswerOptionAction.executeInCurrentEditor();
    }

    /**
     * For Visual Mode
     */

    /**
     * @function addSpotAtCursorVisualMode
     * @desc Add an input field on the current selected location and add the solution option accordingly
     */
    addSpotAtCursorVisualMode(): void {
        // check if selection is on the correct div
        const wrapperDiv = this.questionElement().nativeElement;
        const selection = window.getSelection()!;
        const child = selection.anchorNode;

        if (!wrapperDiv.contains(child)) {
            return;
        }

        // ID 'element-row-column' is divided into array of [row, column]
        const selectedTextRowColumn = selection.focusNode!.parentNode!.parentElement!.id.split('-').slice(1);

        const row = Number(selectedTextRowColumn[0]);
        const column = Number(selectedTextRowColumn[1]);

        if (selectedTextRowColumn.length === 0) {
            return;
        }

        // get the right range for text with markdown
        const range = selection.getRangeAt(0);
        const preCaretRange = range.cloneRange();
        const element = selection.focusNode!.parentNode!.parentElement!.firstElementChild!;
        preCaretRange.selectNodeContents(element);
        preCaretRange.setEnd(range.endContainer, range.endOffset);

        // We need the innerHTML from the content of preCaretRange to create the overall startOfRage of the selected element
        const container = document.createElement('div');
        container.appendChild(preCaretRange.cloneContents());
        const htmlContent = container.innerHTML;

        const startOfRange = markdownForHtml(htmlContent).length - selection.toString().length;
        const endOfRange = startOfRange + selection.toString().length;

        const markedTextHTML = this.textParts()[row][column];
        const markedText = markdownForHtml(markedTextHTML!).substring(startOfRange, endOfRange);

        const currentSpotNumber = this.numberOfSpot;

        const monaco = this.questionEditor().monacoEditor();
        if (!monaco) return;

        // split text before first option tag
        const questionText = monaco
            .getText()
            .split(/\[-option /g)[0]
            .trim();
        this.textParts.set(this.shortAnswerQuestionUtil.divideQuestionTextIntoTextParts(questionText));
        const textOfSelectedRow = this.textParts()[row][column];
        this.textParts()[row][column] = textOfSelectedRow?.substring(0, startOfRange) + '[-spot ' + currentSpotNumber + ']' + textOfSelectedRow?.substring(endOfRange);

        // recreation of question text from array and update textParts and parse textParts to html
        this.shortAnswerQuestion.text = this.textParts()
            .map((textPart) => textPart.join(' '))
            .join('\n');
        const textParts = this.shortAnswerQuestionUtil.divideQuestionTextIntoTextParts(this.shortAnswerQuestion.text);
        this.textParts.set(this.shortAnswerQuestionUtil.transformTextPartsIntoHTML(textParts));
        this.setQuestionEditorValue(this.generateMarkdown());
        this.addOptionToSpot(currentSpotNumber, markedText);
        this.parseMarkdown(monaco.getText());

        this.questionUpdated.emit();
    }

    /**
     * @function addTextSolution
     * @desc Add an empty Text solution to the question
     */
    addTextSolution(): void {
        // Add solution to question
        if (!this.shortAnswerQuestion.solutions) {
            this.shortAnswerQuestion.solutions = [];
        }
        const solution = new ShortAnswerSolution();
        solution.text = InsertShortAnswerOptionAction.DEFAULT_TEXT_SHORT;
        // Add solution directly to the question if re-evaluation is in progress
        if (this.reEvaluationInProgress()) {
            this.shortAnswerQuestion.solutions.push(solution);
            this.questionUpdated.emit();
            // Use the editor to add the solution
        } else {
            this.insertShortAnswerOptionAction.executeInCurrentEditor({ optionText: solution.text });
            this.questionUpdated.emit();
        }
    }

    /**
     * @function deleteSolution
     * @desc Delete the solution from the question
     * @param solutionToDelete {object} the solution that should be deleted
     */
    deleteSolution(solutionToDelete: ShortAnswerSolution): void {
        this.shortAnswerQuestion.solutions = this.shortAnswerQuestion.solutions?.filter((solution) => solution !== solutionToDelete);
        this.deleteMappingsForSolution(solutionToDelete);
        this.questionEditorText.set(this.generateMarkdown());
        // The parent caches the reasons a blocked save explains itself with, but reads the validity itself live.
        // Changing one without telling it leaves Save refusing to submit under an empty tooltip.
        this.questionUpdated.emit();
    }

    /**
     * @function onDragDrop
     * @desc React to a solution being dropped on a spot
     * @param spot {object} the spot involved
     * @param dragEvent {object} the solution involved (may be a copy at this point)
     */
    onDragDrop(spot: ShortAnswerSpot, dragEvent: CdkDragDrop<ShortAnswerSolution>): void {
        let dragItem: ShortAnswerSolution | undefined = dragEvent.item.data;
        // Replace dragItem with original (because it may be a copy)
        dragItem = this.shortAnswerQuestion.solutions?.find((originalDragItem) =>
            dragItem!.id ? originalDragItem.id === dragItem!.id : originalDragItem.tempID === dragItem!.tempID,
        );

        if (!dragItem) {
            // Drag item was not found in question => do nothing
            return;
        }

        if (!this.shortAnswerQuestion.correctMappings) {
            this.shortAnswerQuestion.correctMappings = [];
        }

        // Check if this mapping already exists
        if (
            !this.shortAnswerQuestion.correctMappings.some(
                (existingMapping) =>
                    this.shortAnswerQuestionUtil.isSameSpot(existingMapping.spot, spot) && this.shortAnswerQuestionUtil.isSameSolution(existingMapping.solution, dragItem),
            )
        ) {
            this.removeMapping(this.getMappingsForSolution(dragItem).filter((mapping) => mapping.spot === undefined)[0]);
            // Mapping doesn't exit yet => add this mapping
            const saMapping = new ShortAnswerMapping(spot, dragItem);
            this.shortAnswerQuestion.correctMappings.push(saMapping);

            // Notify parent of changes
            this.questionUpdated.emit();
        }
        this.questionEditorText.set(this.generateMarkdown());
    }

    /**
     * @function getMappingIndex
     * @desc Get the mapping index for the given mapping
     * @param mapping {object} the mapping we want to get an index for
     * @return {number} the index of the mapping (starting with 1), or 0 if unassigned
     */
    getMappingIndex(mapping: ShortAnswerMapping): number {
        const visitedSpots: ShortAnswerSpot[] = [];
        // Save reference to this due to nested some calls
        if (
            this.shortAnswerQuestion.correctMappings?.some((correctMapping) => {
                if (
                    !visitedSpots.some((spot: ShortAnswerSpot) => {
                        return this.shortAnswerQuestionUtil.isSameSpot(spot, correctMapping.spot);
                    })
                ) {
                    visitedSpots.push(correctMapping.spot!);
                }
                return this.shortAnswerQuestionUtil.isSameSpot(correctMapping.spot, mapping.spot);
            })
        ) {
            return visitedSpots.length;
        } else {
            return 0;
        }
    }

    /**
     * @function getMappingsForSolution
     * @desc Get all mappings that involve the given solution
     * @param solution {object} the solution for which we want to get all mappings
     * @return {Array} all mappings that belong to the given solution
     */
    getMappingsForSolution(solution: ShortAnswerSolution): ShortAnswerMapping[] {
        if (!this.shortAnswerQuestion.correctMappings) {
            this.shortAnswerQuestion.correctMappings = [];
        }
        return (
            this.shortAnswerQuestion.correctMappings
                .filter((mapping) => this.shortAnswerQuestionUtil.isSameSolution(mapping.solution, solution))
                /** Moved the sorting from the template to the function call*/
                .sort((m1, m2) => this.getMappingIndex(m1) - this.getMappingIndex(m2))
        );
    }

    /**
     * @function deleteMappingsForSolution
     * @desc Delete all mappings for the given solution
     * @param solution {object} the solution for which we want to delete all mappings
     */
    deleteMappingsForSolution(solution: ShortAnswerSolution): void {
        if (!this.shortAnswerQuestion.correctMappings) {
            this.shortAnswerQuestion.correctMappings = [];
        }
        this.shortAnswerQuestion.correctMappings = this.shortAnswerQuestion.correctMappings.filter(
            (mapping) => !this.shortAnswerQuestionUtil.isSameSolution(mapping.solution, solution),
        );
    }

    /**
     * @function deleteMapping
     * @desc Delete the given mapping from the question
     * @param mappingToDelete {object} the mapping to delete
     */
    deleteMapping(mappingToDelete: ShortAnswerMapping): void {
        this.removeMapping(mappingToDelete);
        // The parent caches the reasons a blocked save explains itself with, but reads the validity itself live.
        // Changing one without telling it leaves Save refusing to submit under an empty tooltip.
        this.questionUpdated.emit();
    }

    /**
     * Removes the mapping without announcing it, for callers that go on to change more before they do.
     *
     * A drop deletes the old mapping and adds the new one; announcing between the two would have the parent judge a
     * question that is briefly missing both.
     */
    private removeMapping(mappingToDelete: ShortAnswerMapping): void {
        if (!this.shortAnswerQuestion.correctMappings) {
            this.shortAnswerQuestion.correctMappings = [];
        }
        this.shortAnswerQuestion.correctMappings = this.shortAnswerQuestion.correctMappings.filter((mapping) => mapping !== mappingToDelete);
        this.questionEditorText.set(this.generateMarkdown());
    }

    /**
     * @function deleteQuestion
     * @desc Delete this question from the quiz
     */
    deleteQuestion(): void {
        this.questionDeleted.emit();
    }

    /**
     * Toggles the collapsed state of the question card.
     */
    toggleQuestionCollapse(): void {
        this.isQuestionCollapsed.update((collapsed) => !collapsed);
    }

    /**
     * @function togglePreview
     * @desc Toggles the preview in the template
     */
    togglePreview(): void {
        this.showVisualMode.update((visual) => !visual);
        const textParts = this.shortAnswerQuestionUtil.divideQuestionTextIntoTextParts(this.shortAnswerQuestion.text!);
        this.textParts.set(this.shortAnswerQuestionUtil.transformTextPartsIntoHTML(textParts));

        this.setQuestionEditorValue(this.generateMarkdown());
    }

    /**
     * For Re-evaluate
     */

    /**
     * @function moveUp
     * @desc Move this question one position up so that it is visible further up in the UI
     */
    moveUp() {
        this.questionMoveUp.emit();
    }

    /**
     * @function moveDown
     * @desc Move this question one position down so that it is visible further down in the UI
     */
    moveDown() {
        this.questionMoveDown.emit();
    }

    /**
     * @function
     * @desc Resets the question title by using the title of the backupQuestion (which has the original title of the question)
     */
    resetQuestionTitle() {
        this.shortAnswerQuestion.title = this.backupQuestion.title;
        this.questionUpdated.emit();
    }

    /**
     * @function resetQuestionText
     * @desc Resets the question text by using the text of the backupQuestion (which has the original text of the question)
     */
    resetQuestionText() {
        this.restoreQuestionText();
        this.questionUpdated.emit();
    }

    /** Restores the text without notifying, so a full reset emits once when everything is back. */
    private restoreQuestionText() {
        this.shortAnswerQuestion.text = this.backupQuestion.text;
        this.shortAnswerQuestion.spots = deepClone(this.backupQuestion.spots);
        this.shortAnswerQuestion.explanation = this.backupQuestion.explanation;
        this.shortAnswerQuestion.hint = this.backupQuestion.hint;

        this.refillTextParts(this.shortAnswerQuestion.text!);
    }

    /**
     * @function resetQuestion
     * @desc Resets the whole question by using the backupQuestion (which is the original question)
     */
    resetQuestion() {
        this.shortAnswerQuestion.title = this.backupQuestion.title;
        this.shortAnswerQuestion.invalid = this.backupQuestion.invalid;
        this.shortAnswerQuestion.randomizeOrder = this.backupQuestion.randomizeOrder;
        this.shortAnswerQuestion.scoringType = this.backupQuestion.scoringType;
        this.shortAnswerQuestion.solutions = deepClone(this.backupQuestion.solutions);
        this.shortAnswerQuestion.correctMappings = deepClone(this.backupQuestion.correctMappings);
        this.shortAnswerQuestion.spots = deepClone(this.backupQuestion.spots);
        this.restoreQuestionText();
        this.questionUpdated.emit();
    }

    /**
     * @function resetSpot
     * @desc Resets the spot by using the spot of the backupQuestion (which has the original spot of the question)
     * @param spot {spot} the spot, which will be reset
     */
    resetSpot(spot: ShortAnswerSpot): void {
        // Find matching spot in backupQuestion
        const backupSpot = this.backupQuestion.spots!.find((currentSpot) => currentSpot.id === spot.id)!;
        // Find current index of our spot
        const spotIndex = this.shortAnswerQuestion.spots!.indexOf(spot);
        // Remove current spot at given index and insert the backup at the same position
        this.shortAnswerQuestion.spots!.splice(spotIndex, 1);
        this.shortAnswerQuestion.spots!.splice(spotIndex, 0, backupSpot);
        this.questionUpdated.emit();
    }

    /**
     * @function deleteSpot
     * @desc Delete the given spot by filtering every spot except the spot to be delete
     * @param spotToDelete {object} the spot to delete
     */
    deleteSpot(spotToDelete: ShortAnswerSpot): void {
        this.shortAnswerQuestion.spots = this.shortAnswerQuestion.spots?.filter((spot) => spot !== spotToDelete);
        this.deleteMappingsForSpot(spotToDelete);

        this.textParts.set(this.parseQuestionTextIntoTextBlocks(this.shortAnswerQuestion.text!));

        this.textParts.set(this.textParts().map((part) => part.filter((text) => !text || !text.includes('[-spot ' + spotToDelete.spotNr + ']'))));

        this.shortAnswerQuestion.text = this.textParts()
            .map((textPart) => textPart.join(' '))
            .join('\n');
        // The parent caches the reasons a blocked save explains itself with, but reads the validity itself live.
        // Changing one without telling it leaves Save refusing to submit under an empty tooltip.
        this.questionUpdated.emit();
    }

    /**
     * @function deleteMappingsForSpot
     * @desc Delete all mappings for the given spot by filtering all mappings which do not include the spot
     * @param spot {object} the spot for which we want to delete all mappings
     */
    deleteMappingsForSpot(spot: ShortAnswerSpot): void {
        if (!this.shortAnswerQuestion.correctMappings) {
            this.shortAnswerQuestion.correctMappings = [];
        }
        this.shortAnswerQuestion.correctMappings = this.shortAnswerQuestion.correctMappings.filter((mapping) => !this.shortAnswerQuestionUtil.isSameSpot(mapping.spot, spot));
    }

    /**
     * @function setQuestionText
     * @desc sets the new text as question.text and updates the UI (through textParts)
     * @param textPartId
     */
    setQuestionText(textPartId: string): void {
        const rowColumn: string[] = textPartId.split('-').slice(1);
        this.textParts()[Number(rowColumn[0])][Number(rowColumn[1])] = (document.getElementById(textPartId) as HTMLInputElement).value;
        this.shortAnswerQuestion.text = this.textParts()
            .map((textPart) => textPart.join(' '))
            .join('\n');

        this.refillTextParts(this.shortAnswerQuestion.text);
        // The parent caches the reasons a blocked save explains itself with, but reads the validity itself live.
        // Changing one without telling it leaves Save refusing to submit under an empty tooltip.
        this.questionUpdated.emit();
    }

    /**
     * Clears and refills textParts across two render passes. The @for tracks by index, so a plain
     * reassignment would reuse the existing input elements and [value] would not re-apply when the
     * re-parsed value equals the previously bound one (while the DOM may hold user-typed text).
     * Recreating the nodes guarantees the inputs reflect the parsed model.
     */
    private refillTextParts(text: string): void {
        this.textParts.set([]);
        afterNextRender(() => this.textParts.set(this.parseQuestionTextIntoTextBlocks(text)), { injector: this.injector });
    }

    /**
     * @function prepareForSave
     * @desc reset the question and calls the parsing method of the markdown editor
     */
    prepareForSave(): void {}

    /**
     * @function toggleExactMatchCheckbox
     * @desc Sets the similarity value to 100 if the checkbox was checked or to 85 if it was unchecked
     * @param checked
     */
    toggleExactMatchCheckbox(checked: boolean): void {
        this.shortAnswerQuestion.similarityValue = checked ? 100 : 85;
        this.questionUpdated.emit();
    }

    onTextChange(newText: string) {
        this.parseMarkdown(this.questionEditorText());
        this.numberOfSpot = this.getHighestSpotNumbers(newText) + 1;
        this.insertShortAnswerSpotAction.spotNumber = this.numberOfSpot;
        this.questionUpdated.emit();
    }

    getHighestSpotNumbers(text: string): number {
        const regex = /\[-spot (\d+)\]/g;
        let highest = 0;
        let result = regex.exec(text);
        while (result) {
            const currentNumber = +result[1];
            if (result.length > 0 && currentNumber > highest) {
                highest = currentNumber;
            }
            result = regex.exec(text);
        }
        return highest;
    }

    setQuestionEditorValue(text: string): void {
        this.questionEditor().setMarkdown(text);
    }
}
