import { type Mock, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Subject, asyncScheduler, of } from 'rxjs';
import { observeOn } from 'rxjs/operators';
import { provideHttpClient } from '@angular/common/http';
import { ActivatedRoute, ActivatedRouteSnapshot, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { QuizExerciseCreationUpdateApi } from 'app/openapi/api/quiz-exercise-creation-update-api';
import { QuizExercise } from 'app/quiz/shared/entities/quiz-exercise.model';
import { MockTranslateService } from 'src/test/javascript/spec/helpers/mocks/service/mock-translate.service';
import { Course } from 'app/course/shared/entities/course.model';
import { QuizReEvaluateComponent } from 'app/quiz/manage/re-evaluate/quiz-re-evaluate.component';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { MockRouter } from 'src/test/javascript/spec/helpers/mocks/mock-router';
import { MockProvider } from 'ng-mocks';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { DragAndDropQuestion } from 'app/quiz/shared/entities/drag-and-drop-question.model';
import { QuizQuestionType } from 'app/quiz/shared/entities/quiz-question.model';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { DragItem } from 'app/quiz/shared/entities/drag-item.model';
import { DropLocation } from 'app/quiz/shared/entities/drop-location.model';
import { DragAndDropMapping } from 'app/quiz/shared/entities/drag-and-drop-mapping.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ReEvaluateDragAndDropQuestionComponent } from 'app/quiz/manage/re-evaluate/drag-and-drop-question/re-evaluate-drag-and-drop-question.component';
import { ReEvaluateMultipleChoiceQuestionComponent } from 'app/quiz/manage/re-evaluate/multiple-choice-question/re-evaluate-multiple-choice-question.component';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'src/test/javascript/spec/helpers/mocks/service/mock-account.service';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';

describe('QuizExercise Re-evaluate Component', () => {
    let comp: QuizReEvaluateComponent;
    let fixture: ComponentFixture<QuizReEvaluateComponent>;
    let quizService: QuizExerciseService;
    let quizServiceFindStub: ReturnType<typeof vi.spyOn>;

    const course = { id: 123 } as Course;
    const quizExercise = new QuizExercise(course, undefined);
    quizExercise.id = 456;
    quizExercise.title = 'MyQuiz';

    const route = { params: of({ exerciseId: 123 }), snapshot: { pathFromRoot: [{ params: {} }] } } as any as ActivatedRoute;

    const createValidMCQuestion = () => {
        const question = new MultipleChoiceQuestion();
        question.title = 'test';
        const answerOption1 = new AnswerOption();
        answerOption1.text = 'wrong answer';
        answerOption1.explanation = 'wrong explanation';
        answerOption1.hint = 'wrong hint';
        answerOption1.isCorrect = false;
        const answerOption2 = new AnswerOption();
        answerOption1.text = 'right answer';
        answerOption1.explanation = 'right explanation';
        answerOption1.isCorrect = true;
        question.answerOptions = [answerOption1, answerOption2];
        question.points = 10;
        return { question, answerOption1, answerOption2 };
    };

    const createValidDnDQuestion = () => {
        const question = new DragAndDropQuestion();
        question.title = 'test';
        const dragItem1 = new DragItem();
        dragItem1.text = 'dragItem 1';
        dragItem1.pictureFilePath = 'test';
        const dragItem2 = new DragItem();
        dragItem2.text = 'dragItem 1';
        question.dragItems = [dragItem1, dragItem2];
        const dropLocation = new DropLocation();
        dropLocation.posX = 50;
        dropLocation.posY = 60;
        dropLocation.width = 70;
        dropLocation.height = 80;
        question.dropLocations = [dropLocation];
        const correctDragAndDropMapping = new DragAndDropMapping(dragItem1, dropLocation);
        question.correctMappings = [correctDragAndDropMapping];
        question.points = 10;
        return { question, dragItem1, dragItem2, dropLocation, correctDragAndDropMapping };
    };

    beforeEach(async () => {
        const courseSnapshot = new ActivatedRouteSnapshot();
        courseSnapshot.params = {};
        vi.spyOn(courseSnapshot, 'pathFromRoot', 'get').mockReturnValue([courseSnapshot]);
        route.snapshot = courseSnapshot;
        vi.useFakeTimers();
        await TestBed.configureTestingModule({
            providers: [
                MockProvider(TumAetUiDialogService),
                { provide: ActivatedRoute, useValue: route },
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                { provide: AccountService, useClass: MockAccountService },
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideTemplate(QuizReEvaluateComponent, '')
            .compileComponents();

        fixture = TestBed.createComponent(QuizReEvaluateComponent);
        comp = fixture.componentInstance;
        quizService = TestBed.inject(QuizExerciseService);
        const { question: quizQuestion1 } = createValidMCQuestion();
        const { question: quizQuestion2 } = createValidDnDQuestion();
        quizExercise.quizQuestions = [quizQuestion1, quizQuestion2];
        // Use asyncScheduler to ensure ngOnInit initializes duration before the subscription callback runs
        quizServiceFindStub = vi.spyOn(quizService, 'find').mockReturnValue(of(quizExercise).pipe(observeOn(asyncScheduler)));
    });

    afterEach(() => {
        vi.useRealTimers();
        vi.restoreAllMocks();
    });

    it('loads exam re-evaluation details from route context', () => {
        const previousSnapshot = route.snapshot;
        const examSnapshot = new ActivatedRouteSnapshot();
        examSnapshot.params = { examId: 7 };
        vi.spyOn(examSnapshot, 'pathFromRoot', 'get').mockReturnValue([examSnapshot]);
        route.snapshot = examSnapshot;
        const examFind = vi.spyOn(quizService, 'findForExam').mockReturnValue(of(quizExercise).pipe(observeOn(asyncScheduler)));
        fixture.detectChanges();
        vi.advanceTimersByTime(0);
        expect(examFind).toHaveBeenCalledWith(123);
        expect(quizServiceFindStub).not.toHaveBeenCalled();
        expect(comp.quizExercise()).toEqual(quizExercise);
        route.snapshot = previousSnapshot;
    });

    it('should initialize quiz exercise', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        expect(comp.isValidQuiz()).toBe(true);
        expect(comp.quizExercise()).toEqual(quizExercise);
        expect(quizServiceFindStub).toHaveBeenCalled();
    });

    it('should display long durations as total hours', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        comp.quizExercise().duration = 7 * 24 * 60 * 60 + 2 * 60 * 60 + 3 * 60 + 30;

        comp.updateDuration();

        expect(comp.duration().hours).toBe(7 * 24 + 2);
        expect(comp.duration().minutes).toBe(3);
        expect(comp.duration().seconds).toBe(30);
    });

    it('should delete quiz question', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        expect(comp.quizExercise().quizQuestions).toHaveLength(2);
        comp.deleteQuestion(comp.quizExercise().quizQuestions![0]);
        expect(comp.quizExercise().quizQuestions).toHaveLength(1);
    });

    it('should update and reset quiz questions', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        comp.quizExercise().title = 'New Title';
        comp.quizExercise().quizQuestions![0].points = 5;
        // update question
        comp.onQuestionUpdated();
        expect(comp.quizExercise()).toEqual(quizExercise);
        // reset title
        comp.resetQuizTitle();
        expect(comp.quizExercise().title).toBe(comp.savedEntity.title);
        // reset all
        comp.resetAll();
        expect(comp.quizExercise()).toEqual(comp.savedEntity);
    });

    it('updates validity when resetting the quiz title', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        comp.quizExercise().title = '';
        comp.quizState.set(comp.quizExercise());
        expect(comp.quizIsValid()).toBe(false);

        comp.resetQuizTitle();

        expect(comp.quizExercise().title).toBe(comp.savedEntity.title);
        expect(comp.quizIsValid()).toBe(true);
        expect(comp.invalidReasons()).toHaveLength(0);
    });

    it('should clear invalid state after deleting and restoring the only question via resetAll', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        // Delete all questions so the quiz becomes invalid
        const questions = [...comp.quizExercise().quizQuestions!];
        questions.forEach((q) => comp.deleteQuestion(q));
        expect(comp.quizExercise().quizQuestions).toHaveLength(0);
        expect(comp.quizIsValid()).toBe(false);
        // Restore questions via resetAll
        comp.resetAll();
        expect(comp.quizExercise().quizQuestions!.length).toBeGreaterThan(0);
        expect(comp.quizIsValid()).toBe(true);
    });

    it('should have pending changes', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        comp.quizExercise().quizQuestions![0].points = 5;
        expect(comp.pendingChanges()).toBe(true);
    });

    it('enables saving when marking a question invalid is the only change', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        const question = comp.quizExercise().quizQuestions![0];
        const editor = TestBed.createComponent(ReEvaluateMultipleChoiceQuestionComponent);
        editor.componentRef.setInput('question', question);
        editor.componentRef.setInput('questionIndex', 1);
        editor.componentInstance.questionUpdated.subscribe(() => comp.onQuestionUpdated());
        editor.detectChanges();
        expect(comp.isSaveDisabled()).toBe(true);

        editor.nativeElement.querySelector('button[jhiTranslate="artemisApp.quizExercise.re-evaluate.setQuestionInvalid"]').click();

        expect(question.invalid).toBe(true);
        expect(comp.pendingChanges()).toBe(true);
        expect(comp.isSaveDisabled()).toBe(false);
    });

    it('should move down the quiz question', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        expect(comp.quizExercise().quizQuestions![0].type).toEqual(QuizQuestionType.MULTIPLE_CHOICE);
        comp.moveDown(comp.quizExercise().quizQuestions![0]);
        expect(comp.quizExercise().quizQuestions![1].type).toEqual(QuizQuestionType.MULTIPLE_CHOICE);
    });

    it('should move up the quiz question', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        expect(comp.quizExercise().quizQuestions![1].type).toEqual(QuizQuestionType.DRAG_AND_DROP);
        comp.moveUp(comp.quizExercise().quizQuestions![1]);
        expect(comp.quizExercise().quizQuestions![0].type).toEqual(QuizQuestionType.DRAG_AND_DROP);
    });

    it('prepares the quiz entity on init', () => {
        const prepareEntitySpy = vi.spyOn(comp, 'prepareEntity');
        comp.ngOnInit();
        vi.advanceTimersByTime(0);

        expect(prepareEntitySpy).toHaveBeenCalledOnce();
    });

    describe('Quiz question validation', () => {
        beforeEach(() => {
            comp.ngOnInit();
            vi.advanceTimersByTime(0);
        });
        afterEach(() => {
            comp.resetAll();
            comp.onQuestionUpdated();
        });

        describe('Quiz mc question validation', () => {
            let mcQuestion: MultipleChoiceQuestion;
            let answerOption1: AnswerOption;
            beforeEach(() => {
                mcQuestion = comp.quizExercise().quizQuestions![0] as MultipleChoiceQuestion;
                answerOption1 = mcQuestion.answerOptions![0];
            });

            it('should be invalid if quiz hint is too long', () => {
                mcQuestion.hint = new Array(256 + 1).join('x');
                expect(mcQuestion.hint).toHaveLength(256);

                comp.onQuestionUpdated();

                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be invalid if quiz explanation is too long', () => {
                mcQuestion.explanation = 'x'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                expect(mcQuestion.explanation).toHaveLength(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);

                comp.onQuestionUpdated();

                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be invalid if answer option hint is too long', () => {
                answerOption1.hint = new Array(501 + 1).join('x');

                comp.onQuestionUpdated();

                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be invalid if answer option explanation is too long', () => {
                answerOption1.explanation = 'x'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);

                comp.onQuestionUpdated();

                expect(comp.quizIsValid()).toBe(false);
            });
        });

        describe('Quiz dnd question validation', () => {
            let dndQuestion: DragAndDropQuestion;
            beforeEach(() => {
                dndQuestion = comp.quizExercise().quizQuestions![1] as DragAndDropQuestion;
            });

            it('should be invalid if question hint is invalid', () => {
                dndQuestion.hint = new Array(256 + 1).join('x');
                expect(dndQuestion.hint).toHaveLength(256);

                comp.onQuestionUpdated();

                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be invalid if question explanation is invalid', () => {
                dndQuestion.explanation = 'x'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                expect(dndQuestion.explanation).toHaveLength(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);

                comp.onQuestionUpdated();

                expect(comp.quizIsValid()).toBe(false);
            });
        });
    });

    it('should change score calculation type', () => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        expect(comp.quizExercise().includedInOverallScore).toEqual(IncludedInOverallScore.INCLUDED_COMPLETELY);
        comp.includedInOverallScoreChange(IncludedInOverallScore.INCLUDED_AS_BONUS);
        expect(comp.quizExercise().includedInOverallScore).toEqual(IncludedInOverallScore.INCLUDED_AS_BONUS);
    });

    it('should be valid when mc option is marked as invalid', () => {
        quizExercise.title = 'Test';
        quizExercise.duration = 100;
        const question = new MultipleChoiceQuestion();
        question.title = 'Test Question';
        question.singleChoice = false;
        const answerOption1 = new AnswerOption();
        answerOption1.isCorrect = true;
        const answerOption2 = new AnswerOption();
        answerOption2.isCorrect = true;
        const answerOption3 = new AnswerOption();
        answerOption3.isCorrect = false;
        answerOption1.invalid = true;
        question.answerOptions = [answerOption1, answerOption2, answerOption3];
        question.points = 100;
        quizExercise.quizQuestions = [question];
        comp.quizState.set(quizExercise);
        expect(comp.isValidQuiz()).toBe(true);
    });
    it.each([false, true])('merges files into the warning dialog and commits only a confirmed change=%s', async (confirmed) => {
        const fresh = new QuizExercise(course, undefined);
        fresh.id = 456;
        fresh.title = 'Fresh quiz';
        fresh.duration = 60;
        fresh.quizQuestions = [createValidMCQuestion().question];
        quizServiceFindStub.mockReturnValue(of(fresh).pipe(observeOn(asyncScheduler)));
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        const child = TestBed.runInInjectionContext(() => new ReEvaluateDragAndDropQuestionComponent());
        const file = new File(['image'], 'diagram.png', { type: 'image/png' });
        child.handleAddFile({ fileName: 'diagram.png', file });
        vi.spyOn(comp, 'reEvaluateDragAndDropQuestionComponents').mockReturnValue([child]);
        const close = new Subject<boolean>();
        const dialog = Object.assign(new TumAetUiDialogRef(vi.fn(), vi.fn()), { onClose: close });
        const open = vi.spyOn(comp.popupService, 'open').mockResolvedValue(dialog);
        comp.quizExercise().title = 'Changed title';
        comp.quizState.set(comp.quizExercise());
        expect(comp.pendingChanges()).toBe(true);
        comp.save();
        await Promise.resolve();
        expect(open).toHaveBeenCalledWith(expect.anything(), comp.quizExercise(), new Map([['diagram.png', file]]), false);
        close.next(confirmed);
        expect(comp.pendingChanges()).toBe(!confirmed);
        expect(comp.savedEntity.title).toBe(confirmed ? 'Changed title' : 'Fresh quiz');
        expect(comp.quizIsValid()).toBe(comp.isValidQuiz());
    });

    it.each([false, true])('leaves the page when the dialog is dismissed only if the changes were saved=%s', async (saved) => {
        comp.ngOnInit();
        vi.advanceTimersByTime(0);
        const close = new Subject<undefined>();
        const dialog = Object.assign(new TumAetUiDialogRef(vi.fn(), vi.fn()), { onClose: close, componentInstance: { successful: () => saved } });
        vi.spyOn(comp.popupService, 'open').mockResolvedValue(dialog);
        const back = vi.spyOn(comp, 'back').mockImplementation(() => {});
        comp.quizState.patch('title', `Title changed, saved=${saved}`);
        expect(comp.pendingChanges()).toBe(true);

        comp.save();
        await Promise.resolve();
        close.next(undefined);
        vi.advanceTimersByTime(0);

        expect(comp.pendingChanges()).toBe(!saved);
        expect(back).toHaveBeenCalledTimes(saved ? 1 : 0);
    });

    describe('Category changes', () => {
        const initWithCategories = () => {
            const quiz = new QuizExercise(course, undefined);
            quiz.id = 456;
            quiz.title = 'Quiz with categories';
            quiz.duration = 60;
            quiz.quizQuestions = [createValidMCQuestion().question];
            quiz.categories = [new ExerciseCategory('easy', '#00ff00'), new ExerciseCategory('week 1', '#0000ff')];
            quizServiceFindStub.mockReturnValue(of(quiz).pipe(observeOn(asyncScheduler)));
            comp.ngOnInit();
            vi.advanceTimersByTime(0);
        };

        const spyOnSave = () => vi.spyOn(TestBed.inject(QuizExerciseCreationUpdateApi), 'updateQuizExercise') as unknown as Mock;

        it('saves only changed categories without a confirmation', () => {
            initWithCategories();
            const save = spyOnSave().mockReturnValue(of(undefined));
            const open = vi.spyOn(comp.popupService, 'open');
            const newCategories = [new ExerciseCategory('hard', '#ff0000')];

            comp.updateCategories(newCategories);
            expect(comp.onlyCategoriesChanged()).toBe(true);
            comp.save();

            expect(save).toHaveBeenCalledExactlyOnceWith(456, { type: 're-evaluate', categories: [JSON.stringify(newCategories[0])] });
            expect(open).not.toHaveBeenCalled();
            expect(comp.pendingChanges()).toBe(false);
            expect(comp.isSaving()).toBe(false);
        });

        it('does not count categories in another order as a change', () => {
            initWithCategories();
            comp.updateCategories([...comp.quizExercise().categories!].reverse());

            expect(comp.categoriesChanged()).toBe(false);
            expect(comp.onlyCategoriesChanged()).toBe(false);
            expect(comp.pendingChanges()).toBe(false);
        });

        it('warns before leaving with unsaved categories until they are saved', () => {
            initWithCategories();
            spyOnSave().mockReturnValue(of(undefined));
            const reload = () => {
                const event = new Event('beforeunload', { cancelable: true });
                window.dispatchEvent(event);
                return event;
            };
            expect(comp.canDeactivate()).toBe(true);

            comp.updateCategories([new ExerciseCategory('hard', '#ff0000')]);
            expect(comp.canDeactivate()).toBe(false);
            expect(reload().defaultPrevented).toBe(true);

            comp.save();
            expect(comp.canDeactivate()).toBe(true);
            expect(reload().defaultPrevented).toBe(false);
        });

        it('sends changed categories with a re-evaluation when other parts changed as well', async () => {
            initWithCategories();
            const save = spyOnSave();
            const open = vi.spyOn(comp.popupService, 'open').mockResolvedValue(undefined);

            comp.updateCategories([new ExerciseCategory('hard', '#ff0000')]);
            comp.quizState.patch('title', 'Changed title');
            expect(comp.onlyCategoriesChanged()).toBe(false);
            comp.save();
            await Promise.resolve();

            expect(save).not.toHaveBeenCalled();
            expect(open).toHaveBeenCalledWith(expect.anything(), comp.quizExercise(), new Map(), true);
        });
    });
});
