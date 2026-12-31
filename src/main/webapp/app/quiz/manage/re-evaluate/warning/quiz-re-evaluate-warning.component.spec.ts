import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { provideHttpClient } from '@angular/common/http';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { DragAndDropQuestion } from 'app/quiz/shared/entities/drag-and-drop-question.model';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { QuizReEvaluateWarningComponent } from 'app/quiz/manage/re-evaluate/warning/quiz-re-evaluate-warning.component';
import { TumAetUiDialogConfig, TumAetUiDialogRef } from '@tumaet/ui-angular/dialog';
import { MockProvider } from 'ng-mocks';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { QuizExerciseCreationUpdateApi } from 'app/openapi/api/quiz-exercise-creation-update-api';
import { QuizQuestionType, ScoringType } from 'app/quiz/shared/entities/quiz-question.model';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';

describe('QuizExercise Re-evaluate Warning Component', () => {
    let comp: QuizReEvaluateWarningComponent;
    let fixture: ComponentFixture<QuizReEvaluateWarningComponent>;
    let quizService: QuizExerciseService;
    let quizExerciseCreationUpdateApi: QuizExerciseCreationUpdateApi;
    let dialogRef: TumAetUiDialogRef;
    let navigationUtilService: ArtemisNavigationUtilService;

    const course = { id: 123 } as Course;

    const createQuizExercise = (): QuizExercise => {
        const quizExercise = new QuizExercise(course, undefined);
        quizExercise.id = 456;
        quizExercise.title = 'MyQuiz';

        const mcQuestion = new MultipleChoiceQuestion();
        mcQuestion.id = 1;
        mcQuestion.type = QuizQuestionType.MULTIPLE_CHOICE;
        mcQuestion.invalid = false;
        mcQuestion.scoringType = ScoringType.ALL_OR_NOTHING;
        mcQuestion.answerOptions = [
            { id: 1, isCorrect: true, invalid: false },
            { id: 2, isCorrect: false, invalid: false },
        ];

        const dndQuestion = new DragAndDropQuestion();
        dndQuestion.id = 2;
        dndQuestion.type = QuizQuestionType.DRAG_AND_DROP;
        dndQuestion.invalid = false;
        dndQuestion.scoringType = ScoringType.PROPORTIONAL_WITH_PENALTY;
        dndQuestion.dragItems = [{ id: 1, invalid: false }];
        dndQuestion.dropLocations = [{ id: 1, invalid: false }];
        dndQuestion.correctMappings = [{ dragItem: { id: 1, invalid: false }, dropLocation: { id: 1, invalid: false }, invalid: false }];

        const saQuestion = new ShortAnswerQuestion();
        saQuestion.id = 3;
        saQuestion.type = QuizQuestionType.SHORT_ANSWER;
        saQuestion.invalid = false;
        saQuestion.scoringType = ScoringType.PROPORTIONAL_WITHOUT_PENALTY;
        saQuestion.solutions = [{ id: 1, invalid: false }];
        saQuestion.spots = [{ id: 1, invalid: false }];
        saQuestion.correctMappings = [{ solution: { id: 1, invalid: false }, spot: { id: 1, invalid: false }, invalid: false }];

        quizExercise.quizQuestions = [mcQuestion, dndQuestion, saQuestion];
        return quizExercise;
    };

    const dialogData = {} as { quizExercise: QuizExercise; files: Map<string, File>; includeCategories: boolean };
    const dialogConfig = new TumAetUiDialogConfig({ data: dialogData });

    beforeEach(async () => {
        const quizExercise = createQuizExercise();
        const files = new Map<string, File>();
        dialogData.quizExercise = quizExercise;
        dialogData.includeCategories = true;
        dialogData.files = files;

        await TestBed.configureTestingModule({
            providers: [
                MockProvider(TumAetUiDialogRef),
                { provide: TumAetUiDialogConfig, useValue: dialogConfig },
                MockProvider(QuizExerciseCreationUpdateApi),
                MockProvider(ArtemisNavigationUtilService),
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(QuizReEvaluateWarningComponent);
        comp = fixture.componentInstance;
        quizService = TestBed.inject(QuizExerciseService);
        quizExerciseCreationUpdateApi = TestBed.inject(QuizExerciseCreationUpdateApi);
        dialogRef = TestBed.inject(TumAetUiDialogRef);
        navigationUtilService = TestBed.inject(ArtemisNavigationUtilService);

        comp.quizExercise = quizExercise;
        vi.spyOn(quizService, 'find').mockReturnValue(of(createQuizExercise()));
    });

    afterEach(() => {
        vi.restoreAllMocks();
        vi.clearAllMocks();
    });

    it('should initialize quiz exercise', () => {
        comp.ngOnInit();
        expect(comp.backUpQuiz).toBeTruthy();
        expect(comp.isSaving).toBe(false);
    });

    it('does not claim that nothing changed or allow confirming before the saved quiz is loaded', () => {
        const saved = new Subject<QuizExercise>();
        vi.spyOn(quizService, 'find').mockReturnValue(saved);
        dialogData.quizExercise.quizQuestions![0].invalid = true;
        const element: HTMLElement = fixture.nativeElement;
        const confirm = () => element.querySelector<HTMLButtonElement>('button[type="submit"]')!;
        const noChanges = () => element.querySelector('[jhiTranslate="artemisApp.quizExercise.re-evaluate.warning.no_changes"]');

        fixture.detectChanges();
        expect(element.querySelector('[data-testid="changes-loading"]')).not.toBeNull();
        expect(noChanges()).toBeNull();
        expect(confirm().disabled).toBe(true);

        saved.next(createQuizExercise());
        fixture.detectChanges();
        expect(element.querySelector('[data-testid="changes-loading"]')).toBeNull();
        expect(noChanges()).toBeNull();
        expect(element.querySelector('[jhiTranslate="artemisApp.quizExercise.re-evaluate.warning.question_invalid"]')).not.toBeNull();
        expect(confirm().disabled).toBe(false);
    });

    it('loads the exam source backup via exam details', () => {
        dialogData.quizExercise.exerciseGroup = {};
        const examFind = vi.spyOn(quizService, 'findForExam').mockReturnValue(of(createQuizExercise()));
        comp.ngOnInit();
        expect(examFind).toHaveBeenCalledExactlyOnceWith(dialogData.quizExercise.id);
        expect(quizService.find).not.toHaveBeenCalled();
        expect(comp.backUpQuiz).toBeTruthy();
    });

    it('should close the dialog without a result on clear', () => {
        const closeSpy = vi.spyOn(dialogRef, 'close');
        comp.clear();
        expect(closeSpy).toHaveBeenCalledWith();
    });

    it('should detect question deleted', () => {
        comp.ngOnInit();

        // Remove a question from the current quiz
        comp.quizExercise.quizQuestions = comp.quizExercise.quizQuestions!.slice(0, 2);
        comp.loadQuizSuccess();

        expect(comp.questionDeleted()).toBe(true);
    });

    it('should detect question invalid change', () => {
        comp.ngOnInit();

        // Mark a question as invalid
        comp.quizExercise.quizQuestions![0].invalid = true;
        comp.loadQuizSuccess();

        expect(comp.questionInvalid()).toBe(true);
    });

    it('should detect scoring type change', () => {
        comp.ngOnInit();

        // Change scoring type
        comp.quizExercise.quizQuestions![0].scoringType = ScoringType.PROPORTIONAL_WITH_PENALTY;
        comp.loadQuizSuccess();

        expect(comp.scoringChanged()).toBe(true);
    });

    it('should detect MC answer option deleted', () => {
        comp.ngOnInit();

        // Remove an answer option
        const mcQuestion = comp.quizExercise.quizQuestions![0] as MultipleChoiceQuestion;
        mcQuestion.answerOptions = [{ id: 1, isCorrect: true, invalid: false }];
        comp.loadQuizSuccess();

        expect(comp.questionElementDeleted()).toBe(true);
    });

    it('should detect MC answer correctness changed', () => {
        comp.ngOnInit();

        // Change answer correctness
        const mcQuestion = comp.quizExercise.quizQuestions![0] as MultipleChoiceQuestion;
        mcQuestion.answerOptions![0].isCorrect = false;
        comp.loadQuizSuccess();

        expect(comp.questionCorrectness()).toBe(true);
    });

    it('should detect MC answer invalid change', () => {
        comp.ngOnInit();

        // Mark answer as invalid
        const mcQuestion = comp.quizExercise.quizQuestions![0] as MultipleChoiceQuestion;
        mcQuestion.answerOptions![0].invalid = true;
        comp.loadQuizSuccess();

        expect(comp.questionElementInvalid()).toBe(true);
    });

    it('should detect DnD drag item deleted', () => {
        comp.ngOnInit();

        // Remove a drag item
        const dndQuestion = comp.quizExercise.quizQuestions![1] as DragAndDropQuestion;
        dndQuestion.dragItems = [];
        comp.loadQuizSuccess();

        expect(comp.questionElementDeleted()).toBe(true);
    });

    it('should detect DnD drop location deleted', () => {
        comp.ngOnInit();

        // Remove a drop location
        const dndQuestion = comp.quizExercise.quizQuestions![1] as DragAndDropQuestion;
        dndQuestion.dropLocations = [];
        comp.loadQuizSuccess();

        expect(comp.questionElementDeleted()).toBe(true);
    });

    it('should detect DnD correct mappings changed', () => {
        comp.ngOnInit();

        // Change correct mappings
        const dndQuestion = comp.quizExercise.quizQuestions![1] as DragAndDropQuestion;
        dndQuestion.correctMappings = [{ dragItem: { id: 2, invalid: false }, dropLocation: { id: 2, invalid: false }, invalid: false }];
        comp.loadQuizSuccess();

        expect(comp.questionCorrectness()).toBe(true);
    });

    it('should detect DnD drag item invalid change', () => {
        comp.ngOnInit();

        // Mark drag item as invalid
        const dndQuestion = comp.quizExercise.quizQuestions![1] as DragAndDropQuestion;
        dndQuestion.dragItems![0].invalid = true;
        comp.loadQuizSuccess();

        expect(comp.questionElementInvalid()).toBe(true);
    });

    it('should detect DnD drop location invalid change', () => {
        comp.ngOnInit();

        // Mark drop location as invalid
        const dndQuestion = comp.quizExercise.quizQuestions![1] as DragAndDropQuestion;
        dndQuestion.dropLocations![0].invalid = true;
        comp.loadQuizSuccess();

        expect(comp.questionElementInvalid()).toBe(true);
    });

    it('should detect SA solution deleted', () => {
        comp.ngOnInit();

        // Remove a solution
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.solutions = [];
        comp.loadQuizSuccess();

        expect(comp.questionElementDeleted()).toBe(true);
    });

    it('should detect SA spot deleted', () => {
        comp.ngOnInit();

        // Remove a spot
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.spots = [];
        comp.loadQuizSuccess();

        expect(comp.questionElementDeleted()).toBe(true);
    });

    it('should detect SA solution added', () => {
        comp.ngOnInit();

        // Add a solution
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.solutions = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];
        comp.loadQuizSuccess();

        expect(comp.solutionAdded()).toBe(true);
    });

    it('should detect SA spot added', () => {
        comp.ngOnInit();

        // Add a spot
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.spots = [
            { id: 1, invalid: false },
            { id: 2, invalid: false },
        ];
        comp.loadQuizSuccess();

        expect(comp.solutionAdded()).toBe(true);
    });

    it('should detect SA correct mappings changed', () => {
        comp.ngOnInit();

        // Change correct mappings
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.correctMappings = [{ solution: { id: 2, invalid: false }, spot: { id: 2, invalid: false }, invalid: false }];
        comp.loadQuizSuccess();

        expect(comp.questionCorrectness()).toBe(true);
    });

    it('should detect SA solution invalid change', () => {
        comp.ngOnInit();

        // Mark solution as invalid
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.solutions![0].invalid = true;
        comp.loadQuizSuccess();

        expect(comp.questionElementInvalid()).toBe(true);
    });

    it('should detect SA spot invalid change', () => {
        comp.ngOnInit();

        // Mark spot as invalid
        const saQuestion = comp.quizExercise.quizQuestions![2] as ShortAnswerQuestion;
        saQuestion.spots![0].invalid = true;
        comp.loadQuizSuccess();

        expect(comp.questionElementInvalid()).toBe(true);
    });

    it.each([
        ['the letter case setting', (question: ShortAnswerQuestion) => (question.matchLetterCase = true), 'scoring_change'],
        ['the similarity', (question: ShortAnswerQuestion) => (question.similarityValue = 70), 'scoring_change'],
        ['only the letter case of a solution', (question: ShortAnswerQuestion) => (question.solutions![0].text = 'LOG'), 'element_correctness'],
    ])('warns about recalculated points after changing %s', (_name, change, warning) => {
        const withSettings = (quizExercise: QuizExercise) => {
            const question = quizExercise.quizQuestions![2] as ShortAnswerQuestion;
            question.matchLetterCase = false;
            question.similarityValue = 85;
            question.solutions![0].text = 'log';
            return quizExercise;
        };
        vi.spyOn(quizService, 'find').mockReturnValue(of(withSettings(createQuizExercise())));
        change(withSettings(dialogData.quizExercise).quizQuestions![2] as ShortAnswerQuestion);
        const element: HTMLElement = fixture.nativeElement;

        fixture.detectChanges();

        expect(element.querySelector(`[jhiTranslate="artemisApp.quizExercise.re-evaluate.warning.${warning}"]`)).not.toBeNull();
        expect(element.querySelector('[jhiTranslate="artemisApp.quizExercise.re-evaluate.warning.no_changes"]')).toBeNull();
    });

    it('only announces problems if there are any, and not after the changes are applied', () => {
        vi.spyOn(quizExerciseCreationUpdateApi, 'updateQuizExercise').mockReturnValue(of({}));
        const element: HTMLElement = fixture.nativeElement;
        const isShown = (key: string) => !!element.querySelector(`[jhiTranslate="artemisApp.quizExercise.re-evaluate.warning.${key}"]`);

        fixture.detectChanges();
        expect(isShown('no_changes')).toBe(true);
        expect(isShown('problems')).toBe(false);

        comp.questionDeleted.set(true);
        fixture.detectChanges();
        expect(isShown('problems')).toBe(true);
        expect(isShown('warning')).toBe(true);

        comp.confirmChange();
        fixture.detectChanges();
        expect(isShown('succesfully_confirm')).toBe(true);
        expect(isShown('problems')).toBe(false);
        expect(isShown('warning')).toBe(false);
        expect(isShown('question_deleted')).toBe(false);
    });

    it('should confirm change successfully', () => {
        vi.spyOn(quizExerciseCreationUpdateApi, 'updateQuizExercise').mockReturnValue(of({}));
        comp.files = new Map([['new.png', new File(['image'], 'new.png')]]);

        comp.confirmChange();

        expect(quizExerciseCreationUpdateApi.updateQuizExercise).toHaveBeenCalledExactlyOnceWith(
            comp.quizExercise.id,
            expect.objectContaining({ type: 're-evaluate', title: comp.quizExercise.title }),
            undefined,
            [expect.objectContaining({ name: 'new.png' })],
        );

        expect(comp.busy()).toBe(false);
        expect(comp.successful()).toBe(true);
        expect(comp.failed()).toBe(false);
    });

    it('should handle confirm change error', () => {
        vi.spyOn(quizExerciseCreationUpdateApi, 'updateQuizExercise').mockReturnValue(throwError(() => new Error('error')));
        comp.files = new Map();

        comp.confirmChange();

        expect(comp.busy()).toBe(false);
        expect(comp.successful()).toBe(false);
        expect(comp.failed()).toBe(true);
    });

    it('should close and navigate', () => {
        vi.useFakeTimers();
        const closeSpy = vi.spyOn(dialogRef, 'close');
        const navigateSpy = vi.spyOn(navigationUtilService, 'navigateBackFromExerciseUpdate').mockImplementation(() => {});

        comp.closeAndNavigate();

        expect(closeSpy).toHaveBeenCalledOnce();
        expect(closeSpy).toHaveBeenCalledWith(true);

        vi.runAllTimers();
        expect(navigateSpy).toHaveBeenCalledWith(comp.quizExercise);

        vi.useRealTimers();
    });

    it('should have icons defined', () => {
        expect(comp.faBan).toBeDefined();
        expect(comp.faSpinner).toBeDefined();
        expect(comp.faTimes).toBeDefined();
        expect(comp.faCheck).toBeDefined();
        expect(comp.faCheckCircle).toBeDefined();
    });
});
