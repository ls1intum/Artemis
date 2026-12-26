import { Location } from '@angular/common';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ChangeDetectorRef } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, ActivatedRouteSnapshot, Router, convertToParamMap } from '@angular/router';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TranslateService } from '@ngx-translate/core';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exercise, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { DragAndDropMapping } from 'app/quiz/shared/entities/drag-and-drop-mapping.model';
import { DragAndDropQuestion } from 'app/quiz/shared/entities/drag-and-drop-question.model';
import { DragItem } from 'app/quiz/shared/entities/drag-item.model';
import { DropLocation } from 'app/quiz/shared/entities/drop-location.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { QuizBatch, QuizExercise, QuizMode, QuizStatus } from 'app/quiz/shared/entities/quiz-exercise.model';
import { QuizQuestion, QuizQuestionType } from 'app/quiz/shared/entities/quiz-question.model';
import { ShortAnswerMapping } from 'app/quiz/shared/entities/short-answer-mapping.model';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { ShortAnswerSolution } from 'app/quiz/shared/entities/short-answer-solution.model';
import { ShortAnswerSpot } from 'app/quiz/shared/entities/short-answer-spot.model';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { QuizExerciseUpdateComponent } from 'app/quiz/manage/update/quiz-exercise-update.component';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import dayjs from 'dayjs/esm';
import { AlertService } from 'app/foundation/service/alert.service';
import { Subject, of, throwError } from 'rxjs';
import { MockRouter } from 'src/test/javascript/spec/helpers/mocks/mock-router';
import { MockTranslateService } from 'src/test/javascript/spec/helpers/mocks/service/mock-translate.service';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { MockProvider } from 'ng-mocks';
import { Duration } from 'app/quiz/manage/interfaces/quiz-exercise-interfaces';
import { QuizQuestionListEditComponent } from 'app/quiz/manage/list-edit/quiz-question-list-edit.component';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { GeneratedQuestion } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';
import { MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';
import { QuizQuestionHandoffService } from 'app/quiz/manage/update/quiz-question-handoff.service';

describe('QuizExerciseUpdateComponent', () => {
    let comp: QuizExerciseUpdateComponent;
    let exerciseGroupService: ExerciseGroupService;
    let courseManagementService: CourseManagementService;
    let quizExerciseService: QuizExerciseService;
    let exerciseService: ExerciseService;
    let fixture: ComponentFixture<QuizExerciseUpdateComponent>;
    let router: Router;
    let alertService: AlertService;
    let dragAndDropQuestionUtil: DragAndDropQuestionUtil;
    let shortAnswerQuestionUtil: ShortAnswerQuestionUtil;

    const course: Course = { id: 123 } as Course;
    const quizExercise = new QuizExercise(course, undefined);
    const quizBatch = new QuizBatch();
    const mcQuestion = new MultipleChoiceQuestion();
    const answerOption = new AnswerOption();
    const exam = new Exam();
    exam.id = 1;

    const resetQuizExercise = () => {
        quizExercise.id = 456;
        quizExercise.title = 'test';
        quizExercise.duration = 600;
        answerOption.isCorrect = true;
        mcQuestion.title = 'test';
        mcQuestion.points = 10;
        mcQuestion.answerOptions = [answerOption];
        quizExercise.quizQuestions = [mcQuestion];
        quizExercise.quizBatches = [];
        quizExercise.releaseDate = undefined;
        quizExercise.dueDate = undefined;
        quizExercise.quizMode = QuizMode.SYNCHRONIZED;
        quizExercise.categories = [];
    };

    resetQuizExercise();

    const route = {
        snapshot: {
            paramMap: convertToParamMap({ courseId: course.id, exerciseId: quizExercise.id }),
            pathFromRoot: [{ params: { courseId: course.id, exerciseId: quizExercise.id } }],
        },
        queryParams: of({}),
    } as any as ActivatedRoute;

    const createValidMCQuestion = () => {
        const question = new MultipleChoiceQuestion();
        question.title = 'test';
        const answerOption1 = new AnswerOption();
        answerOption1.text = 'right answer';
        answerOption1.explanation = 'right explanation';
        answerOption1.isCorrect = true;
        const answerOption2 = new AnswerOption();
        answerOption2.text = 'wrong answer';
        answerOption2.explanation = 'wrong explanation';
        answerOption2.hint = 'wrong hint';
        answerOption2.isCorrect = false;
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

    const createValidSAQuestion = () => {
        const question = new ShortAnswerQuestion();
        question.title = 'test';
        const shortAnswerSolution1 = new ShortAnswerSolution();
        shortAnswerSolution1.text = 'solution 1';
        const shortAnswerSolution2 = new ShortAnswerSolution();
        shortAnswerSolution2.text = 'solution 2';
        question.solutions = [shortAnswerSolution1, shortAnswerSolution2];
        const spot1 = new ShortAnswerSpot();
        spot1.question = question;
        spot1.spotNr = 1;
        spot1.width = 50;
        const spot2 = new ShortAnswerSpot();
        spot2.question = question;
        spot2.spotNr = 2;
        spot2.width = 70;
        question.spots = [spot1, spot2];
        const shortAnswerMapping1 = new ShortAnswerMapping(spot1, shortAnswerSolution1);
        const shortAnswerMapping2 = new ShortAnswerMapping(spot2, shortAnswerSolution2);
        question.correctMappings = [shortAnswerMapping1, shortAnswerMapping2];
        question.points = 10;
        return { question, shortAnswerMapping1, shortAnswerMapping2, spot1, spot2, shortAnswerSolution1, shortAnswerSolution2 };
    };

    const configureTestBed = async (testRoute?: ActivatedRoute) => {
        await TestBed.configureTestingModule({
            providers: [
                MockProvider(ChangeDetectorRef),
                MockProvider(DragAndDropQuestionUtil),
                MockProvider(ShortAnswerQuestionUtil),
                { provide: ActivatedRoute, useValue: testRoute || route },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                MockProvider(AlertService),
                MockProvider(CalendarService),
                MockProvider(ProfileService, {
                    isModuleFeatureActive: () => true,
                }),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideTemplate(QuizExerciseUpdateComponent, '')
            .compileComponents();
    };

    const configureFixtureAndServices = () => {
        fixture = TestBed.createComponent(QuizExerciseUpdateComponent);
        comp = fixture.componentInstance;
        courseManagementService = fixture.debugElement.injector.get(CourseManagementService);
        vi.spyOn(courseManagementService, 'findAllCategoriesOfCourse').mockReturnValue(of(new HttpResponse({ body: [] })));
        quizExerciseService = fixture.debugElement.injector.get(QuizExerciseService);
        router = fixture.debugElement.injector.get(Router);
        alertService = fixture.debugElement.injector.get(AlertService);
        dragAndDropQuestionUtil = fixture.debugElement.injector.get(DragAndDropQuestionUtil);
        shortAnswerQuestionUtil = fixture.debugElement.injector.get(ShortAnswerQuestionUtil);
        exerciseGroupService = fixture.debugElement.injector.get(ExerciseGroupService);
        exerciseService = fixture.debugElement.injector.get(ExerciseService);
    };

    describe('onInit', () => {
        let quizExerciseServiceStub: any;
        let courseManagementServiceStub: any;
        let exerciseGroupServiceStub: any;
        let initStub: any;
        const configureStubs = () => {
            quizExerciseServiceStub = vi.spyOn(quizExerciseService, comp['route'].snapshot.pathFromRoot.some((ancestor) => !!ancestor.params['examId']) ? 'findForExam' : 'find');
            courseManagementServiceStub = vi.spyOn(courseManagementService, 'findForManagement');
            exerciseGroupServiceStub = vi.spyOn(exerciseGroupService, 'find');
            initStub = vi.spyOn(comp, 'init');
            quizExerciseServiceStub.mockReturnValue(of(quizExercise));
            courseManagementServiceStub.mockReturnValue(of(new HttpResponse<Course>({ body: course })));
            exerciseGroupServiceStub.mockReturnValue(of(new ExerciseGroup()));
        };

        const configureFreshFixture = async (testRoute?: ActivatedRoute) => {
            resetQuizExercise();
            quizExercise.course = course;
            quizExercise.exerciseGroup = undefined;
            await configureTestBed(testRoute);
            configureFixtureAndServices();
            configureStubs();
        };

        it.each([
            ['true', false],
            ['false', true],
            [undefined, true],
        ])('loads import source %s before target exam context %s after reload', async (sourceFlag, targetIsExam) => {
            const snapshot = new ActivatedRouteSnapshot();
            snapshot.params = { courseId: 123, exerciseId: 456, ...(targetIsExam ? { examId: 7, exerciseGroupId: 8 } : {}) };
            snapshot.queryParams = sourceFlag === undefined ? {} : { sourceIsExamExercise: sourceFlag };
            vi.spyOn(snapshot, 'routeConfig', 'get').mockReturnValue({ path: 'quiz-exercises/:exerciseId/import' });
            vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([snapshot]);
            await configureTestBed({ snapshot, queryParams: of(snapshot.queryParams) } as ActivatedRoute);
            configureFixtureAndServices();
            vi.spyOn(courseManagementService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(new ExerciseGroup()));
            vi.spyOn(comp, 'init').mockImplementation(() => {});
            const courseFind = vi.spyOn(quizExerciseService, 'find').mockReturnValue(of(quizExercise));
            const examFind = vi.spyOn(quizExerciseService, 'findForExam').mockReturnValue(of(quizExercise));
            comp.ngOnInit();
            expect(sourceFlag === 'true' ? examFind : courseFind).toHaveBeenCalledExactlyOnceWith(456);
            expect(sourceFlag === 'true' ? courseFind : examFind).not.toHaveBeenCalled();
        });

        describe('without exam id', () => {
            beforeEach(async () => {
                await configureTestBed();
            });
            beforeEach(configureFixtureAndServices);
            it('should call courseExerciseService.find and quizExerciseService.find', () => {
                // GIVEN
                configureStubs();
                // WHEN
                comp.course = course;
                comp.ngOnInit();

                // THEN
                expect(quizExerciseServiceStub).toHaveBeenCalledOnce();
                expect(courseManagementServiceStub).toHaveBeenCalledOnce();
                expect(exerciseGroupServiceStub).not.toHaveBeenCalled();
                expect(initStub).toHaveBeenCalledOnce();
            });

            it('should default quizQuestions to an empty array when the server omits them', () => {
                // GIVEN a quiz without questions, whose empty collection is dropped during serialization
                configureStubs();
                resetQuizExercise();
                quizExercise.quizQuestions = undefined;

                // WHEN
                comp.course = course;
                comp.ngOnInit();

                // THEN the editor works on a real array (e.g. for the max score calculation)
                expect(comp.quizExercise().quizQuestions).toEqual([]);
                expect(comp.calculateMaxExerciseScore()).toBe(0);
                resetQuizExercise();
            });

            afterEach(() => {
                vi.clearAllMocks();
            });
        });

        describe('with exam id', () => {
            const testRoute = {
                snapshot: {
                    paramMap: convertToParamMap({ courseId: course.id, exerciseId: quizExercise.id, examId: 1, exerciseGroupId: 2 }),
                    pathFromRoot: [{ params: { courseId: course.id, exerciseId: quizExercise.id, examId: 1, exerciseGroupId: 2 } }],
                },
                queryParams: of({}),
            } as any as ActivatedRoute;

            beforeEach(async () => {
                await configureTestBed(testRoute);
            });
            beforeEach(configureFixtureAndServices);
            it('should call exerciseGroupService.find', () => {
                configureStubs();
                comp.course = course;
                comp.ngOnInit();
                expect(quizExerciseServiceStub).toHaveBeenCalledOnce();
                expect(courseManagementServiceStub).toHaveBeenCalledOnce();
                expect(exerciseGroupServiceStub).toHaveBeenCalledOnce();
                expect(initStub).toHaveBeenCalledOnce();
            });

            afterEach(() => {
                vi.clearAllMocks();
            });
        });

        describe('with exam id but without exercise id', () => {
            const testRoute = {
                snapshot: {
                    paramMap: convertToParamMap({ courseId: course.id, examId: 1, exerciseGroupId: 2 }),
                    pathFromRoot: [{ params: { courseId: course.id, examId: 1, exerciseGroupId: 2 } }],
                },
                queryParams: of({}),
            } as any as ActivatedRoute;
            beforeEach(async () => {
                await configureTestBed(testRoute);
            });
            beforeEach(configureFixtureAndServices);
            it('should call exerciseGroupService.find', () => {
                configureStubs();
                comp.course = course;
                comp.ngOnInit();
                expect(quizExerciseServiceStub).not.toHaveBeenCalled();
                expect(courseManagementServiceStub).toHaveBeenCalledOnce();
                expect(exerciseGroupServiceStub).toHaveBeenCalledOnce();
                expect(initStub).toHaveBeenCalledOnce();
            });

            afterEach(() => {
                vi.clearAllMocks();
            });
        });

        describe('without exam id and exercise id', () => {
            const testRoute = {
                snapshot: { paramMap: convertToParamMap({ courseId: course.id }), pathFromRoot: [{ params: { courseId: course.id } }] },
                queryParams: of({}),
            } as any as ActivatedRoute;
            beforeEach(async () => {
                await configureTestBed(testRoute);
            });
            beforeEach(configureFixtureAndServices);
            it('should call exerciseGroupService.find', () => {
                configureStubs();
                comp.course = course;
                comp.ngOnInit();
                expect(quizExerciseServiceStub).not.toHaveBeenCalled();
                expect(courseManagementServiceStub).toHaveBeenCalledOnce();
                expect(exerciseGroupServiceStub).not.toHaveBeenCalled();
                expect(initStub).toHaveBeenCalledOnce();
            });

            afterEach(() => {
                vi.clearAllMocks();
            });
        });

        describe('with exercise id and exam with test runs', () => {
            const testRoute = {
                snapshot: {
                    paramMap: convertToParamMap({ courseId: course.id, exerciseId: quizExercise.id, examId: 1, exerciseGroupId: 2 }),
                    pathFromRoot: [{ params: { courseId: course.id, exerciseId: quizExercise.id, examId: 1, exerciseGroupId: 2 } }],
                },
                queryParams: of({}),
            } as any as ActivatedRoute;
            beforeEach(async () => {
                await configureTestBed(testRoute);
            });
            beforeEach(configureFixtureAndServices);

            it('should not call alert service', () => {
                configureStubs();
                comp.course = course;
                comp.isImport.set(true);
                quizExercise.testRunParticipationsExist = true;

                const alertServiceStub = vi.spyOn(alertService, 'warning');
                comp.ngOnInit();

                expect(alertServiceStub).not.toHaveBeenCalled();
            });

            it('should call alert service', () => {
                configureStubs();
                comp.course = course;
                comp.isImport.set(false);
                quizExercise.testRunParticipationsExist = true;

                const alertServiceStub = vi.spyOn(alertService, 'warning');
                comp.ngOnInit();

                expect(alertServiceStub).toHaveBeenCalledOnce();
            });

            afterEach(() => {
                vi.clearAllMocks();
            });
        });

        describe('validate dates', () => {
            // setup
            beforeEach(() => {
                resetQuizExercise();
                comp.course = course;
                comp.init();
                comp.quizState.set(quizExercise);
                comp.duration = new Duration(5, 15);
                comp.scheduleQuizStart = true;
            });

            it.each([[QuizMode.SYNCHRONIZED], [QuizMode.BATCHED], [QuizMode.INDIVIDUAL]])('should set errors to false for valid dates for %s mode', (quizMode) => {
                comp.quizExercise().quizMode = quizMode;
                comp.updateSchedule();

                if (quizMode !== QuizMode.SYNCHRONIZED) {
                    comp.quizExercise().quizBatches = [...(comp.quizExercise().quizBatches ?? []), new QuizBatch()];
                }

                const now = dayjs();
                comp.quizExercise().releaseDate = now;

                comp.validateDate();
                expect(comp.quizExercise().dueDateError).toBeFalsy();
                expect(comp.hasErrorInQuizBatches()).toBe(false);

                comp.quizExercise()!.quizBatches![0].startTime = now.add(1, 'days');

                comp.validateDate();
                expect(comp.quizExercise().dueDateError).toBeFalsy();
                expect(comp.hasErrorInQuizBatches()).toBe(false);

                comp.quizExercise().dueDate = now.add(2, 'days');

                comp.validateDate();
                expect(comp.quizExercise().dueDateError).toBeFalsy();
                expect(comp.hasErrorInQuizBatches()).toBe(false);
            });

            it.each([[QuizMode.SYNCHRONIZED], [QuizMode.BATCHED], [QuizMode.INDIVIDUAL]])('should set errors to true for invalid dates for %s mode', (quizMode) => {
                comp.quizExercise().quizMode = quizMode;
                comp.updateSchedule();
                // A saved start time does not apply once every student starts individually.
                const checksBatches = quizMode !== QuizMode.INDIVIDUAL;

                if (quizMode !== QuizMode.SYNCHRONIZED) {
                    // Only a saved batch counts in these modes.
                    comp.quizExercise().quizBatches = [Object.assign(new QuizBatch(), { id: 1 })];
                }

                const now = dayjs();
                comp.quizExercise().releaseDate = now;

                comp.quizExercise()!.quizBatches![0].startTime = now.add(-1, 'days');

                comp.validateDate();
                expect(comp.quizExercise().dueDateError).toBeFalsy();
                expect(comp.hasErrorInQuizBatches()).toBe(checksBatches);

                comp.quizExercise().dueDate = now.add(-2, 'days');

                comp.validateDate();
                // A joint start has no field for the due date, so a kept one is not checked.
                expect(comp.quizExercise().dueDateError).toBe(quizMode !== QuizMode.SYNCHRONIZED);
                expect(comp.hasErrorInQuizBatches()).toBe(checksBatches);

                comp.quizExercise()!.quizBatches![0].startTime = now.add(1, 'days');
                comp.quizExercise().dueDate = now.add(1, 'days');

                comp.validateDate();
                expect(comp.quizExercise().dueDateError).toBeFalsy();
                if (quizMode !== QuizMode.SYNCHRONIZED) {
                    // dueDate for SYNCHRONIZED quizzes are calculated so no need to validate.
                    expect(comp.hasErrorInQuizBatches()).toBe(checksBatches);
                }
            });
        });

        describe('date change handlers', () => {
            beforeEach(() => {
                resetQuizExercise();
                comp.course = course;
                comp.init();
                comp.quizState.set(quizExercise);
                comp.duration = new Duration(5, 15);
            });

            it('should store a picked release date and validate afterwards', () => {
                const updateScheduleSpy = vi.spyOn(comp, 'updateSchedule');
                const releaseDate = dayjs('2030-06-01T12:00:00');

                comp.onReleaseDateChange(releaseDate);

                expect(comp.quizExercise().releaseDate).toBe(releaseDate);
                expect(updateScheduleSpy).toHaveBeenCalledOnce();

                comp.onReleaseDateChange(undefined);

                expect(comp.quizExercise().releaseDate).toBeUndefined();
            });

            it('should flag a due date before the release date as soon as it is picked', () => {
                comp.quizExercise().quizMode = QuizMode.INDIVIDUAL;
                comp.onReleaseDateChange(dayjs('2030-06-02T12:00:00'));
                expect(comp.quizExercise().dueDateError).toBeFalsy();

                comp.onDueDateChange(dayjs('2030-06-01T12:00:00'));

                expect(comp.quizExercise().dueDate!.isSame(dayjs('2030-06-01T12:00:00'))).toBe(true);
                expect(comp.quizExercise().dueDateError).toBe(true);

                comp.onDueDateChange(dayjs('2030-06-03T12:00:00'));

                expect(comp.quizExercise().dueDateError).toBeFalsy();
            });

            it('should flag a start time before the release date as soon as it is picked', () => {
                comp.quizExercise().quizMode = QuizMode.SYNCHRONIZED;
                comp.scheduleQuizStart = true;
                comp.updateSchedule();
                const batch = comp.quizExercise().quizBatches![0];
                comp.onReleaseDateChange(dayjs('2030-06-02T12:00:00'));

                comp.onBatchStartTimeChange(batch, dayjs('2030-06-01T12:00:00'));

                expect(batch.startTime!.isSame(dayjs('2030-06-01T12:00:00'))).toBe(true);
                expect(batch.startTimeError).toBe(true);
                expect(comp.hasErrorInQuizBatches()).toBe(true);

                comp.onBatchStartTimeChange(batch, dayjs('2030-06-03T12:00:00'));

                expect(batch.startTimeError).toBe(false);
            });

            it('should not treat a missing date picker text as invalid without any picker', () => {
                expect(comp.hasInvalidDateText()).toBe(false);
            });
        });

        describe('set isEditable', () => {
            const testRoute = {
                snapshot: {
                    paramMap: convertToParamMap({ courseId: course.id, exerciseId: quizExercise.id, examId: 1, exerciseGroupId: 2 }),
                    pathFromRoot: [{ params: { courseId: course.id, exerciseId: quizExercise.id, examId: 1, exerciseGroupId: 2 } }],
                },
                queryParams: of({}),
            } as any as ActivatedRoute;
            beforeEach(async () => {
                await configureTestBed(testRoute);
            });
            beforeEach(configureFixtureAndServices);
            beforeEach(() => {
                comp.quizState.set(new QuizExercise(undefined, undefined));
                comp.quizExercise().id = 1;
                comp.quizExercise().title = 'test';
                comp.quizExercise().duration = 600;
                const { question } = createValidMCQuestion();
                comp.quizExercise().quizQuestions = [question];
                comp.quizExercise().quizMode = QuizMode.SYNCHRONIZED;
                comp.quizExercise().status = QuizStatus.VISIBLE;
                comp.quizExercise().isAtLeastEditor = true;
                comp.quizExercise().quizEnded = false;
            });

            it('should set isEditable to true if new quiz', () => {
                comp.init();
                comp.quizExercise().id = undefined;
                expect(comp.quizExercise().isEditable).toBe(true);
            });

            it('should set isEditable to true if existing quiz is synchronized, not active and not over', () => {
                comp.init();
                expect(comp.quizExercise().isEditable).toBe(true);
            });

            it('should set isEditable to true if existing quiz is batched, no batch exists, not active and not over', () => {
                comp.quizExercise().quizMode = QuizMode.BATCHED;
                comp.quizExercise().quizBatches = undefined;
                comp.init();
                expect(comp.quizExercise().isEditable).toBe(true);
            });

            it('should set isEditable to false if existing quiz is batched, batch exists, not active and not over', () => {
                comp.quizExercise().quizMode = QuizMode.BATCHED;
                comp.quizExercise().quizBatches = [new QuizBatch()];
                comp.init();
                expect(comp.quizExercise().isEditable).toBe(false);
            });

            it('should set isEditable to false if existing quiz is synchronized, active, and not over', () => {
                comp.quizExercise().quizMode = QuizMode.SYNCHRONIZED;
                comp.quizExercise().status = QuizStatus.ACTIVE;
                comp.init();
                expect(comp.quizExercise().isEditable).toBe(false);
            });

            it('should set isEditable to false if existing quiz is synchronized, not active, and over', () => {
                comp.quizExercise().quizMode = QuizMode.SYNCHRONIZED;
                comp.quizExercise().quizEnded = true;
                comp.init();
                expect(comp.quizExercise().isEditable).toBe(false);
            });
        });

        it('should set isImport to true when route contains /import', async () => {
            await configureFreshFixture();
            vi.spyOn(router, 'url', 'get').mockReturnValue('/course-management/123/quiz-exercises/import');

            comp.ngOnInit();

            expect(comp.isImport()).toBeTruthy();
        });

        it('should import a quiz read from a file on the route of a new quiz', async () => {
            const snapshot = new ActivatedRouteSnapshot();
            snapshot.params = { courseId: course.id };
            vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([snapshot]);
            await configureFreshFixture({ snapshot, queryParams: of({}) } as ActivatedRoute);
            const fromFile = new QuizExercise(undefined, undefined);
            fromFile.id = 9;
            fromFile.title = 'From file';
            fromFile.quizQuestions = [];
            history.replaceState({ exerciseForImportFromFile: fromFile }, '');

            comp.ngOnInit();
            history.replaceState(null, '');

            expect(quizExerciseServiceStub).not.toHaveBeenCalled();
            expect(comp.isImport()).toBe(true);
            expect(comp.quizExercise().title).toBe('From file');
            expect(comp.quizExercise().id).toBeUndefined();
            expect(comp.quizExercise().course).toEqual(course);
        });

        it('should assign exerciseGroup to existing quizExercise in exam mode', async () => {
            const snapshot = new ActivatedRouteSnapshot();
            snapshot.params = { courseId: course.id, exerciseId: 456, examId: 1, exerciseGroupId: 2 };
            vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([snapshot]);
            await configureFreshFixture({ snapshot, queryParams: of({}) } as ActivatedRoute);
            comp.quizState.set(new QuizExercise(undefined, undefined));
            comp.savedEntity = new QuizExercise(undefined, undefined);

            const exerciseGroup = new ExerciseGroup();
            exerciseGroup.id = 2;
            exerciseGroupServiceStub.mockReturnValue(of(exerciseGroup));

            comp.ngOnInit();

            expect(quizExerciseServiceStub).toHaveBeenCalledExactlyOnceWith(456);
            expect(comp.quizExercise().exerciseGroup).toEqual(exerciseGroup);
        });

        it('should assign course to existing quizExercise in course mode', async () => {
            const snapshot = new ActivatedRouteSnapshot();
            snapshot.params = { courseId: course.id, exerciseId: 456 };
            vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([snapshot]);
            await configureFreshFixture({ snapshot, queryParams: of({}) } as ActivatedRoute);
            comp.quizState.set(new QuizExercise(undefined, undefined));
            comp.savedEntity = new QuizExercise(undefined, undefined);

            comp.ngOnInit();

            expect(quizExerciseServiceStub).toHaveBeenCalledExactlyOnceWith(456);
            expect(comp.quizExercise().course).toEqual(course);
        });

        it('should updateCategories properly by making category available for selection again when removing it', async () => {
            await configureFreshFixture();
            comp.quizState.set(quizExercise);
            comp.exerciseCategories.set([]);
            const newCategories = [new ExerciseCategory('Easy', undefined), new ExerciseCategory('Hard', undefined)];

            comp.updateCategories(newCategories);

            expect(comp.quizExercise().categories).toEqual(newCategories);
            expect(comp.exerciseCategories()).toEqual(newCategories);
        });
    });

    describe('without routeChange', () => {
        beforeEach(async () => {
            await configureTestBed();
        });
        beforeEach(configureFixtureAndServices);

        describe('init', () => {
            let exerciseServiceCategoriesAsStringStub: any;
            let courseServiceStub: any;
            const testExistingCategories = [
                { exerciseId: 1, category: 'eCategory1', color: 'eColor1' },
                { exerciseId: 2, category: 'eCategory2', color: 'eColor2' },
            ];
            let prepareEntitySpy: any;
            let alertServiceStub: any;
            beforeEach(() => {
                comp.course = course;
                comp.courseId.set(course.id);
                courseServiceStub = vi.spyOn(courseManagementService, 'findAllCategoriesOfCourse');
                courseServiceStub.mockReturnValue(of(new HttpResponse<string[]>({ body: ['category1', 'category2'] })));
                exerciseServiceCategoriesAsStringStub = vi.spyOn(exerciseService, 'convertExerciseCategoriesAsStringFromServer');
                exerciseServiceCategoriesAsStringStub.mockReturnValue(testExistingCategories);
                prepareEntitySpy = vi.spyOn(comp, 'prepareEntity');
                alertServiceStub = vi.spyOn(alertService, 'error');
            });

            it('should set quizExercise to entity if quiz exercise not defined', () => {
                expect(comp.quizExercise()).toBeUndefined();
                comp.init();
                expect(comp.quizExercise()).toBeDefined();
                expect(prepareEntitySpy).toHaveBeenCalledWith(comp.quizExercise());
                expect(comp.savedEntity).toEqual(new QuizExercise(undefined, undefined));
                expect(comp.quizExercise().course).toEqual(course);
                expect(courseServiceStub).not.toHaveBeenCalled();
                comp.editorMode.select(false);
                TestBed.tick();
                expect(courseServiceStub).toHaveBeenCalledWith(course.id);
                expect(comp.existingCategories()).toEqual(testExistingCategories);
            });

            it('should set entity to quiz exercise if quiz exercise defined', () => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                comp.quizExercise().course = course;
                comp.init();
                expect(comp.savedEntity).toEqual(quizExercise);
            });

            it('should set quizExercise exercise group if exam and it does not have one', () => {
                comp.isExamMode.set(true);
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                expect(comp.quizExercise().exerciseGroup).toBeUndefined();
                comp.exerciseGroup = new ExerciseGroup();
                comp.init();
                expect(comp.quizExercise().exerciseGroup).toEqual(comp.exerciseGroup);
            });

            it('should report failure to load category suggestions in Advanced mode', () => {
                courseServiceStub.mockReturnValue(throwError(() => ({ status: 404 })));
                comp.init();
                comp.editorMode.select(false);
                TestBed.tick();
                expect(alertServiceStub).toHaveBeenCalledOnce();
            });

            it('should force includedInOverallScore to INCLUDED_COMPLETELY if exam mode and currently NOT_INCLUDED', () => {
                comp.isExamMode.set(true);
                comp.quizState.set(quizExercise);
                comp.quizExercise().includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;

                comp.init();
                expect(comp.quizExercise().includedInOverallScore).toBe(IncludedInOverallScore.INCLUDED_COMPLETELY);
            });

            it('should not change includedInOverallScore if exam mode but already INCLUDED_AS_BONUS', () => {
                comp.isExamMode.set(true);
                comp.quizState.set(quizExercise);
                comp.quizExercise().includedInOverallScore = IncludedInOverallScore.INCLUDED_AS_BONUS;

                comp.init();
                expect(comp.quizExercise().includedInOverallScore).toBe(IncludedInOverallScore.INCLUDED_AS_BONUS);
            });

            it('should not change includedInOverallScore if not exam mode, even if NOT_INCLUDED', () => {
                comp.isExamMode.set(false);
                comp.quizState.set(quizExercise);
                comp.quizExercise().includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;

                comp.init();
                expect(comp.quizExercise().includedInOverallScore).toBe(IncludedInOverallScore.NOT_INCLUDED);
            });

            it('should overwrite exercise group in exam mode if isImport is true, even if exercise group is already set', () => {
                comp.isExamMode.set(true);
                comp.isImport.set(true);

                const oldGroup = { id: 1 } as ExerciseGroup;
                const newGroup = { id: 2 } as ExerciseGroup;

                comp.exerciseGroup = newGroup;
                comp.quizState.set(quizExercise);
                comp.quizExercise().exerciseGroup = oldGroup;

                comp.init();

                expect(comp.quizExercise().exerciseGroup).toEqual(newGroup);
                expect(comp.quizExercise().course).toBeUndefined();
            });
        });

        describe('onDurationChange', () => {
            // setup
            beforeEach(() => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
            });

            it('should update duration and quizExercise.duration with same values', () => {
                comp.duration = { minutes: 15, seconds: 30 };
                comp.onDurationChange();

                // compare duration with quizExercise.duration
                const durationAsSeconds = dayjs.duration(comp.duration).asSeconds();
                expect(durationAsSeconds).toEqual(comp.quizExercise().duration);
            });

            it('should support week-long durations', () => {
                comp.duration = { hours: 7 * 24, minutes: 0, seconds: 0 };
                comp.onDurationChange();

                expect(comp.quizExercise().duration).toBe(7 * 24 * 60 * 60);
                expect(comp.duration.hours).toBe(7 * 24);
                expect(comp.duration.minutes).toBe(0);
                expect(comp.duration.seconds).toBe(0);
            });

            it('should keep entered duration fields stable while updating the stored duration', () => {
                comp.duration = { hours: 24, minutes: 59, seconds: 59 };
                comp.onDurationChange();

                expect(comp.quizExercise().duration).toBe(24 * 60 * 60 + 59 * 60 + 59);
                expect(comp.duration.hours).toBe(24);
                expect(comp.duration.minutes).toBe(59);
                expect(comp.duration.seconds).toBe(59);
            });

            it('should set duration to due date release date difference', () => {
                comp.isExamMode.set(true);
                comp.quizExercise().releaseDate = dayjs();
                comp.quizExercise().dueDate = dayjs().add(1530, 's');
                comp.onDurationChange();
                expect(comp.quizExercise().duration).toBe(1530);
                comp.isExamMode.set(false);
            });

            it('should display long persisted durations using total hours', () => {
                comp.duration = new Duration(0, 0);
                comp.quizExercise().duration = 7 * 24 * 60 * 60 + 2 * 60 * 60 + 3 * 60 + 4;

                comp.updateDuration();

                expect(comp.duration.hours).toBe(7 * 24 + 2);
                expect(comp.duration.minutes).toBe(3);
                expect(comp.duration.seconds).toBe(4);
            });

            it('should ignore a saved joint start once the students start individually, because it has no field then', () => {
                const now = dayjs();
                comp.quizExercise().quizMode = QuizMode.INDIVIDUAL;
                comp.quizExercise().releaseDate = now.add(1, 'hour');
                comp.quizExercise().quizBatches = [{ id: 1, startTime: now, startTimeError: true } as QuizBatch];

                comp.validateDate();

                expect(comp.quizExercise().quizBatches![0].startTimeError).toBe(false);
            });

            it('should validate batch start times against long durations', () => {
                const now = dayjs();
                comp.quizExercise().quizMode = QuizMode.BATCHED;
                comp.quizExercise().releaseDate = now.subtract(1, 'hour');
                comp.quizExercise().dueDate = now.add(6, 'days');
                comp.quizExercise().duration = 7 * 24 * 60 * 60;
                comp.quizExercise().quizBatches = [{ id: 1, startTime: now } as QuizBatch];

                comp.validateDate();

                expect(comp.quizExercise().quizBatches![0].startTimeError).toBe(true);

                comp.quizExercise().dueDate = now.add(8, 'days');
                comp.validateDate();

                expect(comp.quizExercise().quizBatches![0].startTimeError).toBe(false);
            });
        });

        describe('updateCategories', () => {
            it('should update categories to given categories', () => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                const exerciseCategory1 = new ExerciseCategory('category1', 'color1');
                const exerciseCategory2 = new ExerciseCategory('category1', 'color1');
                const expected = [exerciseCategory1, exerciseCategory2];
                comp.updateCategories([exerciseCategory1, exerciseCategory2]);
                expect(comp.quizExercise().categories).toEqual(expected);
            });
        });

        describe('categories after the quiz has ended', () => {
            const categories = [new ExerciseCategory('Week 2', '#6ae8ac')];

            const setEndedCourseQuiz = () => {
                const endedQuiz = new QuizExercise(course, undefined);
                endedQuiz.id = 789;
                endedQuiz.quizEnded = true;
                endedQuiz.isEditable = false;
                comp.quizState.set(endedQuiz);
            };

            it('offers only the categories for an ended course quiz', () => {
                setEndedCourseQuiz();
                expect(comp.canEditCategoriesAfterEnd()).toBe(true);

                comp.isExamMode.set(true);
                expect(comp.canEditCategoriesAfterEnd()).toBe(false);
            });

            it('tracks unsaved category changes and blocks leaving the page', () => {
                setEndedCourseQuiz();
                comp.updateCategories(categories);
                expect(comp.categoriesChangedAfterEnd()).toBe(true);
                expect(comp.canDeactivate()).toBe(false);
            });

            it('saves only the categories', () => {
                setEndedCourseQuiz();
                const updateCategoriesStub = vi.spyOn(quizExerciseService, 'updateCategoriesAfterEnd').mockReturnValue(of(undefined));
                const fullUpdateStub = vi.spyOn(quizExerciseService, 'update');
                const successStub = vi.spyOn(alertService, 'success');
                comp.updateCategories(categories);

                comp.saveCategoriesAfterEnd();

                expect(updateCategoriesStub).toHaveBeenCalledExactlyOnceWith(789, categories);
                expect(fullUpdateStub).not.toHaveBeenCalled();
                expect(successStub).toHaveBeenCalledOnce();
                expect(comp.categoriesChangedAfterEnd()).toBe(false);
                expect(comp.isSaving()).toBe(false);
                expect(comp.canDeactivate()).toBe(true);
            });

            it('keeps the changes when saving fails', () => {
                setEndedCourseQuiz();
                vi.spyOn(quizExerciseService, 'updateCategoriesAfterEnd').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));
                comp.updateCategories(categories);

                comp.saveCategoriesAfterEnd();

                expect(comp.categoriesChangedAfterEnd()).toBe(true);
                expect(comp.isSaving()).toBe(false);
            });

            it('keeps a change made while the save is in flight', () => {
                setEndedCourseQuiz();
                const response = new Subject<void>();
                vi.spyOn(quizExerciseService, 'updateCategoriesAfterEnd').mockReturnValue(response);
                comp.updateCategories(categories);

                comp.saveCategoriesAfterEnd();
                comp.updateCategories([]);
                response.next();

                expect(comp.categoriesChangedAfterEnd()).toBe(true);
                expect(comp.canDeactivate()).toBe(false);
            });
        });

        describe('show dropdown', () => {
            const resetQuizExerciseAndSet = () => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                quizExercise.quizBatches = [quizBatch];
            };

            it('should return isVisibleBeforeStart if no quizExercise', () => {
                expect(comp.quizExercise()).toBeUndefined();
                expect(comp.showDropdown).toBe('isVisibleBeforeStart');
            });

            it('should return isVisibleBeforeStart if quizExercise not planned to start', () => {
                resetQuizExerciseAndSet();
                quizExercise.quizBatches = [];
                expect(comp.showDropdown).toBe('isVisibleBeforeStart');
            });

            it('should return if end of exercise is in the past', () => {
                resetQuizExerciseAndSet();
                comp.quizExercise().quizStarted = true;
                comp.quizExercise().quizEnded = true;
                expect(comp.showDropdown).toBe('isOpenForPractice');
            });

            it('should return if end of exercise is in the future but release date is in the past', () => {
                resetQuizExerciseAndSet();
                comp.quizExercise().quizStarted = true;
                comp.quizExercise().quizEnded = false;
                expect(comp.showDropdown).toBe('active');
            });
        });

        describe('unloading notification and can deactivate', () => {
            beforeEach(() => {
                comp.quizState.set(new QuizExercise(undefined, undefined));
                comp.quizExercise().isEditable = true;
            });

            it('should allow leaving once the current changes have been saved', () => {
                comp.savedEntity = new QuizExercise(undefined, undefined);
                expect(comp.canDeactivate()).toBe(false);
                comp.savedEntity = comp.quizExercise();
                expect(comp.canDeactivate()).toBe(true);
            });

            it('should not deactivate with pending changes', () => {
                comp.savedEntity = new QuizExercise(undefined, undefined);
                const canDeactivate = comp.canDeactivate();
                expect(canDeactivate).toBe(false);
            });

            it('should deactivate with no pending changes', () => {
                comp.savedEntity = comp.quizExercise();
                const canDeactivate = comp.canDeactivate();
                expect(canDeactivate).toBe(true);
            });

            it('should always deactivate when quiz is not editable', () => {
                comp.quizExercise().isEditable = false;
                comp.savedEntity = new QuizExercise(undefined, undefined);
                expect(comp.canDeactivate()).toBe(true);
            });
        });

        describe('calculating max exercise score', () => {
            it('should return sum of scores of the questions', () => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                const { question: multiQuestion } = createValidMCQuestion();
                multiQuestion.points = 1;
                comp.quizState.patch('quizQuestions', [multiQuestion]);
                expect(comp.calculateMaxExerciseScore()).toBe(1);
                const { question: dndQuestion } = createValidDnDQuestion();
                dndQuestion.points = 2;
                comp.quizState.patch('quizQuestions', [multiQuestion, dndQuestion]);
                expect(comp.calculateMaxExerciseScore()).toBe(3);
                const { question: saQuestion } = createValidSAQuestion();
                saQuestion.points = 3;
                comp.quizState.patch('quizQuestions', [multiQuestion, dndQuestion, saQuestion]);
                expect(comp.calculateMaxExerciseScore()).toBe(6);
            });

            it('should return 0 when the quiz has no questions (server omits empty collections)', () => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                comp.quizState.patch('quizQuestions', undefined);
                expect(comp.calculateMaxExerciseScore()).toBe(0);
                resetQuizExercise();
            });
        });

        describe('quiz validity', () => {
            // setup
            const removeQuestionTitleAndExpectInvalidQuiz = (question: QuizQuestion) => {
                question.title = '';
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            };

            const removeCorrectMappingsAndExpectInvalidQuiz = (question: DragAndDropQuestion | ShortAnswerQuestion) => {
                question.correctMappings = [];
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            };

            beforeEach(() => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
            });

            it('should be valid with default test setting', () => {
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid without a quiz title', () => {
                quizExercise.title = '';
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            describe('unknown question type', () => {
                let question: MultipleChoiceQuestion;
                beforeEach(() => {
                    const multiChoiceQuestion = createValidMCQuestion();
                    question = multiChoiceQuestion.question;
                    question.type = undefined;
                    comp.quizExercise().quizQuestions = [question];
                });

                it('should be valid if a question has unknown type and a title', () => {
                    question.title = 'test';
                    comp.quizState.set(comp.quizExercise());
                    expect(comp.quizIsValid()).toBe(true);
                });

                it('should not be valid if a question has unknown type and no title', () => {
                    question.title = '';
                    comp.quizState.set(comp.quizExercise());
                    expect(comp.quizIsValid()).toBe(false);
                });
            });

            it('should not be valid if a question has negative score', () => {
                const { question } = createValidMCQuestion();
                question.points = -1;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be valid with valid MC question', () => {
                const { question } = createValidMCQuestion();
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if MC question has no title', () => {
                const { question } = createValidMCQuestion();
                removeQuestionTitleAndExpectInvalidQuiz(question);
            });

            it('should not be valid if MC question has no correct answer', () => {
                const { question } = createValidMCQuestion();
                question.answerOptions = [];
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be valid if MC question hint is <= 255 characters', () => {
                const { question } = createValidMCQuestion();
                question.hint = 'This is an example hint';
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should be valid if MC question explanation is <= 500 characters', () => {
                const { question } = createValidMCQuestion();
                question.explanation = 'This is an example explanation';
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should be valid if MC question hint has exactly 255 characters', () => {
                const { question } = createValidMCQuestion();
                question.hint = 'f'.repeat(255);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should be valid if MC question explanation has exactly the explanation limit', () => {
                const { question } = createValidMCQuestion();
                question.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if MC question hint has more than 255 characters', () => {
                const { question } = createValidMCQuestion();
                question.hint = 'f'.repeat(255 + 1);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should not be valid if MC question explanation exceeds the explanation limit', () => {
                const { question } = createValidMCQuestion();
                question.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be valid if MC answer option hint has exactly 255 characters', () => {
                const { question } = createValidMCQuestion();
                question.answerOptions![0]!.hint = 'f'.repeat(255);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should be valid if MC answer option explanation has exactly the explanation limit', () => {
                const { question } = createValidMCQuestion();
                question.answerOptions![0]!.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if MC answer option hint has more than 255 characters', () => {
                const { question } = createValidMCQuestion();
                question.answerOptions![0]!.hint = 'f'.repeat(255 + 1);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should not be valid if MC answer option explanation exceeds the explanation limit', () => {
                const { question } = createValidMCQuestion();
                question.answerOptions![0]!.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be valid if MC question has scoring type single choice', () => {
                const { question } = createValidMCQuestion();
                question.singleChoice = true;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if MC single choice question has multiple correct answers', () => {
                const { question } = createValidMCQuestion();
                question.singleChoice = true;
                question.answerOptions![1]!.isCorrect = true;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be valid with valid DnD question', () => {
                const { question } = createValidDnDQuestion();
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if DnD question has no title', () => {
                const { question } = createValidDnDQuestion();
                removeQuestionTitleAndExpectInvalidQuiz(question);
            });

            it('should not be valid if DnD question has no correct mapping', () => {
                const { question } = createValidDnDQuestion();
                removeCorrectMappingsAndExpectInvalidQuiz(question);
            });

            it('should be valid if DnD question hint has exactly 255 characters', () => {
                const { question } = createValidDnDQuestion();
                question.hint = 'f'.repeat(255);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should be valid if DnD question explanation has exactly the explanation limit', () => {
                const { question } = createValidDnDQuestion();
                question.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if DnD question hint has more than 255 characters', () => {
                const { question } = createValidDnDQuestion();
                question.hint = 'f'.repeat(255 + 1);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should not be valid if DnD question explanation exceeds the explanation limit', () => {
                const { question } = createValidDnDQuestion();
                question.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should be valid with valid SA question', () => {
                const { question } = createValidSAQuestion();
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });

            it('should not be valid if SA question has no title', () => {
                const { question } = createValidSAQuestion();
                removeQuestionTitleAndExpectInvalidQuiz(question);
            });

            it('should not be valid with SA question with too long answer option', () => {
                const { question } = createValidSAQuestion();
                // @ts-ignore
                question.solutions[0].text = 'a'.repeat(250);
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should not be valid if SA question has no correct mapping', () => {
                const { question } = createValidSAQuestion();
                removeCorrectMappingsAndExpectInvalidQuiz(question);
            });

            it('should be valid for synchronized mode when dueDate is less than releaseDate', () => {
                const now = dayjs();
                comp.quizExercise().quizMode = QuizMode.SYNCHRONIZED;
                comp.scheduleQuizStart = true;
                comp.quizExercise().quizBatches = [new QuizBatch()];
                comp.quizExercise().releaseDate = now;
                comp.quizExercise().startDate = now.add(1, 'day');
                comp.quizExercise().dueDate = now.add(-1, 'day');
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizExercise().dueDateError).toBeFalsy();
                expect(comp.quizExercise().dueDate!.isSame(now.add(-1, 'day'))).toBe(true);
            });

            it('should not be valid if question point is not in valid range', () => {
                let { question } = createValidMCQuestion();
                question.points = 10000;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
                question = createValidDnDQuestion().question;
                question.points = 0;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
                question = createValidSAQuestion().question;
                question.points = -1;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(false);
            });

            it('should not be valid if question point is in valid range', () => {
                let { question } = createValidMCQuestion();
                question.points = 9999;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
                question = createValidDnDQuestion().question;
                question.points = 100;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
                question = createValidSAQuestion().question;
                question.points = 1;
                comp.quizExercise().quizQuestions = [question];
                comp.quizState.set(comp.quizExercise());
                expect(comp.quizIsValid()).toBe(true);
            });
        });

        it('should delete a question', () => {
            const mcQuestion = createValidMCQuestion().question;
            const dndQuestion = createValidDnDQuestion().question;
            comp.quizState.set({ ...quizExercise, quizQuestions: [mcQuestion, dndQuestion] } as QuizExercise);
            comp.deleteQuestion(dndQuestion);
            expect(comp.quizExercise().quizQuestions).toEqual([mcQuestion]);
        });

        describe('saving', () => {
            let quizExerciseServiceCreateStub: any;
            let quizExerciseServiceUpdateStub: any;
            let exerciseSanitizeSpy: any;
            let refreshSpy: any;

            const saveQuizWithPendingChangesCache = () => {
                comp.quizState.set(comp.quizExercise());
                comp.savedEntity = new QuizExercise(undefined, undefined);
                if (comp.courseId()) {
                    const childFixture = TestBed.createComponent(QuizQuestionListEditComponent);
                    (comp as any).quizQuestionListEditComponent = () => childFixture.componentInstance;
                    vi.spyOn(comp, 'quizQuestionListEditComponent').mockReturnValue(childFixture.componentInstance);
                    vi.spyOn(comp.quizQuestionListEditComponent(), 'parseAllQuestions').mockImplementation(() => {});
                }
                comp.save();
            };

            const saveAndExpectAlertService = () => {
                console.error = vi.fn();
                const alertServiceStub = vi.spyOn(alertService, 'error');
                saveQuizWithPendingChangesCache();
                expect(alertServiceStub).toHaveBeenCalledOnce();
                expect(comp.isSaving()).toBe(false);
            };

            beforeEach(() => {
                comp.course = course;
                comp.courseId.set(course.id!);
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                quizExerciseServiceCreateStub = vi.spyOn(quizExerciseService, 'create');
                quizExerciseServiceCreateStub.mockReturnValue(of(quizExercise));
                quizExerciseServiceUpdateStub = vi.spyOn(quizExerciseService, 'update');
                quizExerciseServiceUpdateStub.mockReturnValue(of(quizExercise));
                const calendarService = TestBed.inject(CalendarService);
                refreshSpy = vi.spyOn(calendarService, 'reloadEvents');
                exerciseSanitizeSpy = vi.spyOn(Exercise, 'sanitize');
            });

            afterEach(() => {
                vi.clearAllMocks();
            });

            it('should call create if valid and quiz exercise no id', () => {
                comp.quizExercise().id = undefined;
                saveQuizWithPendingChangesCache();
                expect(exerciseSanitizeSpy).toHaveBeenCalledWith(comp.quizExercise());
                expect(quizExerciseServiceCreateStub).toHaveBeenCalledOnce();
                expect(quizExerciseServiceUpdateStub).not.toHaveBeenCalled();
                expect(refreshSpy).toHaveBeenCalled();
            });

            it('returns a newly created quiz to preparation with its server ID and keeps the saved question mappings intact', () => {
                const location = TestBed.inject(Location);
                vi.spyOn(location, 'getState').mockReturnValue({ preparationCourseId: course.id });
                const replaceUrl = vi.spyOn(location, 'replaceState');
                comp.quizExercise().id = undefined;
                const saved = new QuizExercise(course, undefined);
                saved.id = 42;
                const drag = createValidDnDQuestion();
                drag.dragItem1.id = 5;
                drag.dropLocation.id = 7;
                drag.correctDragAndDropMapping.dragItem = { id: 5 } as DragItem;
                drag.correctDragAndDropMapping.dropLocation = { id: 7 } as DropLocation;
                const short = createValidSAQuestion().question;
                short.solutions![0].id = 3;
                short.spots![0].id = 4;
                short.correctMappings![0].solution = { id: 3 } as ShortAnswerSolution;
                short.correctMappings![0].spot = { id: 4 } as ShortAnswerSpot;
                saved.quizQuestions = [drag.question, short];
                quizExerciseServiceCreateStub.mockReturnValue(of(saved));

                saveQuizWithPendingChangesCache();

                expect(router.navigate).toHaveBeenCalledWith(['/course-management', course.id, 'onboarding'], { queryParams: { exercise: saved.id }, replaceUrl: true });
                expect(replaceUrl).not.toHaveBeenCalled();
                expect(refreshSpy).toHaveBeenCalledOnce();
                expect(drag.correctDragAndDropMapping.dragItem).toBe(drag.dragItem1);
                expect(drag.correctDragAndDropMapping.dropLocation).toBe(drag.dropLocation);
                expect(short.correctMappings![0].solution).toBe(short.solutions![0]);
                expect(short.correctMappings![0].spot).toBe(short.spots![0]);
            });

            it('should call not update if testruns exist in exam mode', () => {
                comp.quizExercise().testRunParticipationsExist = true;
                comp.isExamMode.set(true);
                saveQuizWithPendingChangesCache();
                expect(exerciseSanitizeSpy).not.toHaveBeenCalledWith(comp.quizExercise());
                expect(quizExerciseServiceCreateStub).not.toHaveBeenCalled();
                expect(quizExerciseServiceUpdateStub).not.toHaveBeenCalled();
                expect(refreshSpy).not.toHaveBeenCalled();
            });

            it('should update if valid and quiz exercise has id', () => {
                saveQuizWithPendingChangesCache();
                expect(exerciseSanitizeSpy).toHaveBeenCalledWith(comp.quizExercise());
                expect(quizExerciseServiceCreateStub).not.toHaveBeenCalled();
                expect(quizExerciseServiceUpdateStub).toHaveBeenCalledExactlyOnceWith(comp.quizExercise().id, comp.quizExercise(), new Map<string, Blob>(), undefined);
                expect(refreshSpy).toHaveBeenCalled();
            });

            it('should import if valid and quiz exercise has id and flag', () => {
                comp.isImport.set(true);
                comp.quizExercise().id = undefined;
                saveQuizWithPendingChangesCache();
                expect(exerciseSanitizeSpy).toHaveBeenCalledWith(comp.quizExercise());
                expect(quizExerciseServiceCreateStub).toHaveBeenCalledExactlyOnceWith(comp.quizExercise(), new Map<string, Blob>());
                expect(quizExerciseServiceUpdateStub).not.toHaveBeenCalled();
                expect(refreshSpy).toHaveBeenCalled();
            });

            it('should not save if not valid', () => {
                vi.spyOn(comp, 'isValidQuiz').mockReturnValue(false);
                comp.savedEntity = new QuizExercise(undefined, undefined);
                comp.save();
                expect(exerciseSanitizeSpy).not.toHaveBeenCalled();
                expect(quizExerciseServiceCreateStub).not.toHaveBeenCalled();
                expect(quizExerciseServiceUpdateStub).not.toHaveBeenCalled();
                expect(refreshSpy).not.toHaveBeenCalled();
            });

            it('should call update with notification text if there is one', () => {
                comp.notificationText = 'test';
                saveQuizWithPendingChangesCache();
                expect(exerciseSanitizeSpy).toHaveBeenCalledWith(comp.quizExercise());
                expect(quizExerciseServiceCreateStub).not.toHaveBeenCalled();
                expect(quizExerciseServiceUpdateStub).toHaveBeenCalledWith(comp.quizExercise().id, comp.quizExercise(), new Map<string, Blob>(), 'test');
                expect(refreshSpy).toHaveBeenCalled();
            });

            it('should call alert service if create fails', () => {
                comp.quizExercise().id = undefined;
                quizExerciseServiceCreateStub.mockReturnValue(throwError(() => ({ status: 404 })));
                saveAndExpectAlertService();
            });

            it('should call alert service if update fails', () => {
                quizExerciseServiceUpdateStub.mockReturnValue(throwError(() => ({ status: 404 })));
                saveAndExpectAlertService();
            });

            it('should call alert service if import fails', () => {
                comp.isImport.set(true);
                comp.quizExercise().id = undefined;
                quizExerciseServiceCreateStub.mockReturnValue(throwError(() => ({ status: 404 })));
                saveAndExpectAlertService();
            });

            it('should assign exercise group on import if one exists (Exam Import)', () => {
                comp.isImport.set(true);
                comp.quizExercise().id = undefined;

                const exerciseGroup = new ExerciseGroup();
                exerciseGroup.id = 123;
                comp.exerciseGroup = exerciseGroup;

                saveQuizWithPendingChangesCache();

                expect(comp.quizExercise().exerciseGroup).toEqual(exerciseGroup);
                expect(quizExerciseServiceCreateStub).toHaveBeenCalled();
            });

            it('should keep the edit screen visible after saving a not-yet-started quiz when the server response omits isEditable', () => {
                // Server DTOs use @JsonInclude(NON_EMPTY), so create/update responses do not carry the isEditable flag.
                // The component must recompute it client-side; otherwise the "quiz has started" banner appears incorrectly.
                const savedResponse = new QuizExercise(course, undefined);
                savedResponse.id = 456;
                savedResponse.title = 'test';
                savedResponse.duration = 600;
                savedResponse.quizMode = QuizMode.SYNCHRONIZED;
                savedResponse.status = QuizStatus.VISIBLE;
                savedResponse.quizEnded = false;
                savedResponse.quizBatches = [];
                savedResponse.isAtLeastEditor = true;
                savedResponse.isEditable = undefined;
                quizExerciseServiceUpdateStub.mockReturnValue(of(savedResponse));

                saveQuizWithPendingChangesCache();

                expect(comp.quizExercise().isEditable).toBe(true);
            });

            it('should respect a server-provided isEditable=false flag after save (e.g. exam-date-aware)', () => {
                // When the server authoritatively says the quiz is no longer editable (e.g. exam start date has passed),
                // the client must not override it to true via the local check.
                const savedResponse = new QuizExercise(course, undefined);
                savedResponse.id = 456;
                savedResponse.title = 'test';
                savedResponse.duration = 600;
                savedResponse.quizMode = QuizMode.SYNCHRONIZED;
                savedResponse.status = QuizStatus.VISIBLE;
                savedResponse.quizEnded = false;
                savedResponse.quizBatches = [];
                savedResponse.isAtLeastEditor = true;
                savedResponse.isEditable = false;
                quizExerciseServiceUpdateStub.mockReturnValue(of(savedResponse));

                saveQuizWithPendingChangesCache();

                expect(comp.quizExercise().isEditable).toBe(false);
            });

            it('should call alert service with specific error title if provided on save error', () => {
                comp.quizExercise().id = undefined;
                const mockErrorResponse = {
                    error: {
                        title: 'Test Error Title',
                        message: 'Test Error Message',
                        params: { someParam: 'value' },
                    },
                };

                quizExerciseServiceCreateStub.mockReturnValue(throwError(() => mockErrorResponse));
                const addErrorAlertSpy = vi.spyOn(alertService, 'addErrorAlert');

                saveQuizWithPendingChangesCache();

                expect(addErrorAlertSpy).toHaveBeenCalledExactlyOnceWith('Test Error Title', 'Test Error Message', { someParam: 'value' });
                expect(comp.isSaving()).toBeFalsy();
            });
        });

        describe('routing', () => {
            let routerSpy: any;

            beforeEach(() => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
                routerSpy = vi.spyOn(router, 'navigate');
            });

            afterEach(() => {
                vi.clearAllMocks();
            });

            it('should go back to quiz exercise page on cancel', () => {
                comp.quizExercise().course = course;
                comp.previousState();
                expect(routerSpy).toHaveBeenCalledWith(['/course-management', course.id, 'exercises']);
            });

            it('should go back to quiz exercise page on cancel (exam)', () => {
                comp.quizExercise().exerciseGroup = { id: 4, exam: { id: 5, course } };
                comp.previousState();
                expect(routerSpy).toHaveBeenCalledWith(['/course-management', course.id, 'exams', 5, 'exercise-groups']);
            });

            it('should return correct re-evaluate URL for course quiz', () => {
                comp.quizExercise().id = 456;
                comp.courseId.set(123);
                comp.isExamMode.set(false);
                expect(comp.reEvaluateUrl()).toEqual(['/course-management', '123', 'quiz-exercises', '456', 're-evaluate']);
            });

            it('should return correct re-evaluate URL for exam quiz', () => {
                comp.quizExercise().id = 456;
                comp.courseId.set(123);
                comp.examId = 789;
                comp.isExamMode.set(true);
                const testRoute = {
                    snapshot: {
                        paramMap: convertToParamMap({ courseId: 123, examId: 789, exerciseGroupId: 111, exerciseId: 456 }),
                        pathFromRoot: [{ params: { courseId: 123, examId: 789, exerciseGroupId: 111, exerciseId: 456 } }],
                    },
                    queryParams: of({}),
                } as any as ActivatedRoute;
                (comp as any).route = testRoute;
                expect(comp.reEvaluateUrl()).toEqual(['/course-management', '123', 'exams', '789', 'exercise-groups', '111', 'quiz-exercises', '456', 're-evaluate']);
            });
        });

        describe('prepare entity', () => {
            beforeEach(() => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
            });

            it('should set duration to 10 if not given', () => {
                comp.quizExercise().duration = undefined;
                comp.prepareEntity(comp.quizExercise());
                expect(comp.quizExercise().duration).toBe(10);
            });

            it('should set release date to dayjs release date if exam mode', () => {
                comp.isExamMode.set(true);
                const now = dayjs();
                comp.quizExercise().releaseDate = now;
                comp.prepareEntity(comp.quizExercise());
                expect(comp.quizExercise().releaseDate).toEqual(dayjs(now));
            });

            it('should handle undefined quizQuestions gracefully (cover ?? [])', () => {
                comp.quizExercise().quizQuestions = undefined;

                comp.prepareEntity(comp.quizExercise());

                expect(comp.quizExercise().quizQuestions).toBeUndefined();
            });

            it('should call shortAnswerQuestionUtil for SHORT_ANSWER questions', () => {
                const saQuestion = new ShortAnswerQuestion();
                saQuestion.type = QuizQuestionType.SHORT_ANSWER;
                comp.quizExercise().quizQuestions = [saQuestion];

                const prepareSpy = vi.spyOn(shortAnswerQuestionUtil, 'prepareShortAnswerQuestion');

                comp.prepareEntity(comp.quizExercise());

                expect(prepareSpy).toHaveBeenCalledWith(saQuestion);
            });

            describe('hasSavedQuizStarted', () => {
                beforeEach(() => {
                    comp.savedEntity = new QuizExercise(undefined, undefined);
                });

                it('should return false if savedEntity is undefined', () => {
                    comp.savedEntity = undefined as any;
                    expect(comp.hasSavedQuizStarted).toBeFalsy();
                });

                it('should return false if quizBatches is undefined', () => {
                    comp.savedEntity.quizBatches = undefined;
                    expect(comp.hasSavedQuizStarted).toBeFalsy();
                });

                it('should return false if quizBatches is empty', () => {
                    comp.savedEntity.quizBatches = [];
                    expect(comp.hasSavedQuizStarted).toBeFalsy();
                });

                it('should return false if no batch has started (future date)', () => {
                    const batch = new QuizBatch();
                    batch.startTime = dayjs().add(1, 'hour');
                    comp.savedEntity.quizBatches = [batch];
                    expect(comp.hasSavedQuizStarted).toBeFalsy();
                });

                it('should return true if a batch has started (past date)', () => {
                    const batch = new QuizBatch();
                    batch.startTime = dayjs().subtract(1, 'hour');
                    comp.savedEntity.quizBatches = [batch];
                    expect(comp.hasSavedQuizStarted).toBeTruthy();
                });
            });

            describe('isSaveDisabled', () => {
                beforeEach(() => {
                    comp.isSaving.set(false);
                    comp.savedEntity = new QuizExercise(undefined, undefined);
                    vi.spyOn(comp, 'isValidQuiz').mockReturnValue(true);
                    comp.quizState.set(quizExercise);
                    comp.quizExercise().dueDateError = false;
                    comp.quizExercise().isEditable = true;

                    vi.spyOn(comp, 'hasSavedQuizStarted', 'get').mockReturnValue(false);
                    vi.spyOn(comp, 'hasErrorInQuizBatches').mockReturnValue(false);
                });

                it('should be enabled (return false) when all conditions are valid', () => {
                    expect(comp.isSaveDisabled()).toBeFalsy();
                });

                it('should be disabled if currently saving', () => {
                    comp.isSaving.set(true);
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });

                it('should be disabled if there are no pending changes', () => {
                    comp.savedEntity = comp.quizExercise();
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });

                it('should be disabled if quiz validation failed', () => {
                    vi.spyOn(comp, 'isValidQuiz').mockReturnValue(false);
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });

                it('should be disabled if the saved quiz has already started', () => {
                    vi.spyOn(comp, 'hasSavedQuizStarted', 'get').mockReturnValue(true);
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });

                it('should be disabled if quiz is not editable', () => {
                    comp.quizExercise().isEditable = false;
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });

                it('should be disabled if there is a due date error', () => {
                    comp.quizExercise().dueDateError = true;
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });

                it('should be disabled if there is an error in quiz batches', () => {
                    vi.spyOn(comp, 'hasErrorInQuizBatches').mockReturnValue(true);
                    expect(comp.isSaveDisabled()).toBeTruthy();
                });
            });

            // isSaveDisabled() reads the clock, so an editor left open past a saved batch's start time would
            // otherwise block saving with nothing to explain why.
            describe('explanation when a saved batch starts under an open editor', () => {
                beforeEach(() => {
                    vi.useFakeTimers();
                    comp.isSaving.set(false);
                    comp.savedEntity = new QuizExercise(undefined, undefined);
                    vi.spyOn(comp, 'isValidQuiz').mockReturnValue(true);
                    vi.spyOn(comp, 'computeInvalidReasons').mockReturnValue([]);
                    comp.quizState.set(quizExercise);
                    comp.quizExercise().dueDateError = false;
                    comp.quizExercise().isEditable = true;
                    comp.quizExercise().quizEnded = false;
                    vi.spyOn(comp, 'hasErrorInQuizBatches').mockReturnValue(false);

                    const batch = new QuizBatch();
                    batch.startTime = dayjs().add(1, 'minute');
                    comp.savedEntity = new QuizExercise(undefined, undefined);
                    comp.savedEntity.quizBatches = [batch];
                    comp['watchSavedQuizStart']();
                });

                afterEach(() => {
                    vi.runOnlyPendingTimers();
                    vi.useRealTimers();
                });

                it('should stay silent while the batch is still ahead', () => {
                    expect(comp.isSaveDisabled()).toBeFalsy();
                    expect(comp.saveBlockedReasons()).toEqual([]);
                    expect(comp.isSaveTooltipDisabled()).toBeTruthy();
                });

                it('should explain the block as soon as the start time passes', () => {
                    vi.advanceTimersByTime(60_001);

                    expect(comp.isSaveDisabled()).toBeTruthy();
                    expect(comp.saveBlockedReasons()).toEqual(['artemisApp.quizExercise.edit.editNotPossibleDuringQuiz']);
                    expect(comp.isSaveTooltipDisabled()).toBeFalsy();
                });

                // setTimeout truncates its delay to a signed 32-bit int, so a far-future batch must not fire early.
                it('should not declare a batch more than 24.8 days out as started', () => {
                    comp.savedEntity.quizBatches![0].startTime = dayjs().add(60, 'days');
                    comp['watchSavedQuizStart']();

                    vi.advanceTimersByTime(30 * 24 * 60 * 60 * 1000);
                    expect(comp.saveBlockedReasons()).toEqual([]);

                    vi.advanceTimersByTime(31 * 24 * 60 * 60 * 1000);
                    expect(comp.saveBlockedReasons()).toEqual(['artemisApp.quizExercise.edit.editNotPossibleDuringQuiz']);
                });
            });

            describe('resetQuizQuestionForImport (via init)', () => {
                beforeEach(() => {
                    comp.isImport.set(true);
                    resetQuizExercise();
                    comp.quizState.set(quizExercise);
                });

                it('should reset IDs for generic questions (Multiple Choice)', () => {
                    const mcQuestion = createValidMCQuestion().question;
                    mcQuestion.id = 100;
                    comp.quizExercise().quizQuestions = [mcQuestion];

                    comp.init();

                    expect(comp.quizExercise().quizQuestions![0].id).toBeUndefined();
                });

                it('should fully reset Drag and Drop questions (IDs, TempIDs, Mappings)', () => {
                    // GIVEN
                    const dndQuestion = new DragAndDropQuestion();
                    dndQuestion.id = 100;
                    dndQuestion.type = QuizQuestionType.DRAG_AND_DROP;

                    const dragItem = new DragItem();
                    dragItem.id = 1;
                    dragItem.text = 'Item 1';

                    const dropLocation = new DropLocation();
                    dropLocation.id = 2;
                    dropLocation.posX = 10;

                    dndQuestion.dragItems = [dragItem];
                    dndQuestion.dropLocations = [dropLocation];

                    const dragItemCopy = new DragItem();
                    dragItemCopy.id = 1;
                    const dropLocationCopy = new DropLocation();
                    dropLocationCopy.id = 2;

                    const mapping = new DragAndDropMapping(dragItemCopy, dropLocationCopy);
                    dndQuestion.correctMappings = [mapping];

                    comp.quizExercise().quizQuestions = [dndQuestion];

                    comp.init();

                    const processedQuestion = comp.quizExercise().quizQuestions![0] as DragAndDropQuestion;

                    expect(processedQuestion.id).toBeUndefined();

                    const processedItem = processedQuestion.dragItems![0];
                    expect(processedItem.id).toBeUndefined();
                    expect(processedItem.tempID).toBeDefined();

                    const processedLocation = processedQuestion.dropLocations![0];
                    expect(processedLocation.id).toBeUndefined();
                    expect(processedLocation.tempID).toBeDefined();

                    expect(processedQuestion.correctMappings![0].dragItem).toBe(processedItem);
                    expect(processedQuestion.correctMappings![0].dropLocation).toBe(processedLocation);
                });

                it('should fully reset Short Answer questions (IDs, TempIDs, Mappings)', () => {
                    const saQuestion = new ShortAnswerQuestion();
                    saQuestion.id = 200;
                    saQuestion.type = QuizQuestionType.SHORT_ANSWER;

                    const solution = new ShortAnswerSolution();
                    solution.id = 10;
                    solution.text = 'Solution 1';

                    const spot = new ShortAnswerSpot();
                    spot.id = 20;
                    spot.spotNr = 1;

                    saQuestion.solutions = [solution];
                    saQuestion.spots = [spot];

                    const solutionCopy = new ShortAnswerSolution();
                    solutionCopy.id = 10;
                    const spotCopy = new ShortAnswerSpot();
                    spotCopy.id = 20;

                    const mapping = new ShortAnswerMapping(spotCopy, solutionCopy);
                    saQuestion.correctMappings = [mapping];

                    comp.quizExercise().quizQuestions = [saQuestion];

                    comp.init();

                    const processedQuestion = comp.quizExercise().quizQuestions![0] as ShortAnswerQuestion;

                    expect(processedQuestion.id).toBeUndefined();

                    const processedSolution = processedQuestion.solutions![0];
                    expect(processedSolution.id).toBeUndefined();
                    expect(processedSolution.tempID).toBeDefined();

                    const processedSpot = processedQuestion.spots![0];
                    expect(processedSpot.id).toBeUndefined();
                    expect(processedSpot.tempID).toBeDefined();

                    expect(processedQuestion.correctMappings![0].solution).toBe(processedSolution);
                    expect(processedQuestion.correctMappings![0].spot).toBe(processedSpot);
                });

                it('should handle missing or empty lists in Drag and Drop gracefully', () => {
                    // GIVEN
                    const dndQuestion = new DragAndDropQuestion();
                    dndQuestion.type = QuizQuestionType.DRAG_AND_DROP;
                    dndQuestion.dragItems = undefined;
                    dndQuestion.dropLocations = undefined;
                    dndQuestion.correctMappings = undefined;

                    comp.quizExercise().quizQuestions = [dndQuestion];
                    comp.init();

                    expect(comp.quizExercise().quizQuestions![0].id).toBeUndefined();
                });

                it('should handle empty lists in Short Answer gracefully', () => {
                    const saQuestion = new ShortAnswerQuestion();
                    saQuestion.type = QuizQuestionType.SHORT_ANSWER;
                    saQuestion.solutions = [];
                    saQuestion.spots = [];
                    saQuestion.correctMappings = [];

                    comp.quizExercise().quizQuestions = [saQuestion];
                    comp.init();

                    expect(comp.quizExercise().quizQuestions![0].id).toBeUndefined();
                });

                it('should handle undefined IDs in sub-elements gracefully', () => {
                    const dndQuestion = new DragAndDropQuestion();
                    dndQuestion.type = QuizQuestionType.DRAG_AND_DROP;

                    const item = new DragItem();
                    item.id = undefined;
                    dndQuestion.dragItems = [item];

                    const mapping = new DragAndDropMapping(undefined, undefined);
                    dndQuestion.correctMappings = [mapping];

                    comp.quizExercise().quizQuestions = [dndQuestion];

                    comp.init();
                    expect(dndQuestion.dragItems[0].id).toBeUndefined();
                });
            });
        });

        describe('quiz mode', () => {
            beforeEach(() => {
                resetQuizExercise();
                comp.quizState.set(quizExercise);
            });

            it('should manage batches for synchronized mode', () => {
                comp.updateSchedule();
                expect(quizExercise.quizBatches).toHaveLength(0);
                comp.scheduleQuizStart = true;
                comp.updateSchedule();
                expect(quizExercise.quizBatches).toHaveLength(1);
                comp.scheduleQuizStart = false;
                comp.updateSchedule();
                expect(quizExercise.quizBatches).toHaveLength(0);
            });
        });

        describe('checkItemCountDragAndDrop', () => {
            it('should return false if input is undefined', () => {
                expect(comp.checkItemCountDragAndDrop(undefined as any)).toBeFalsy();
            });

            it('should return false if input is empty', () => {
                expect(comp.checkItemCountDragAndDrop([])).toBeFalsy();
            });

            it('should return false if complexity is below limit (13^3)', () => {
                const question = new DragAndDropQuestion();
                // 10 * 10 * 10 = 1000 < 2197
                question.dragItems = new Array(10).fill(new DragItem());
                question.dropLocations = new Array(10).fill(new DropLocation());
                question.correctMappings = new Array(10).fill(new DragAndDropMapping(undefined, undefined));

                expect(comp.checkItemCountDragAndDrop([question])).toBeFalsy();
            });

            it('should return true if complexity exceeds limit (13^3)', () => {
                const question = new DragAndDropQuestion();
                // 14 * 13 * 13 = 2366 > 2197
                question.dragItems = new Array(14).fill(new DragItem());
                question.dropLocations = new Array(13).fill(new DropLocation());
                question.correctMappings = new Array(13).fill(new DragAndDropMapping(undefined, undefined));

                expect(comp.checkItemCountDragAndDrop([question])).toBeTruthy();
            });

            it('should default undefined arrays to length 1 (cover nullish coalescing)', () => {
                const question = new DragAndDropQuestion();
                question.dragItems = undefined;
                question.dropLocations = undefined;
                question.correctMappings = undefined;

                // calculation becomes 1 * 1 * 1 = 1
                expect(comp.checkItemCountDragAndDrop([question])).toBeFalsy();
            });
        });

        describe('checkItemCountShortAnswer', () => {
            it('should return false if input is undefined', () => {
                expect(comp.checkItemCountShortAnswer(undefined as any)).toBeFalsy();
            });

            it('should return false if input is empty', () => {
                expect(comp.checkItemCountShortAnswer([])).toBeFalsy();
            });

            it('should return false if complexity is below limit (13^3)', () => {
                const question = new ShortAnswerQuestion();
                // 10 * 10 * 10 = 1000 < 2197
                question.solutions = new Array(10).fill(new ShortAnswerSolution());
                question.spots = new Array(10).fill(new ShortAnswerSpot());
                question.correctMappings = new Array(10).fill(new ShortAnswerMapping(undefined, undefined));

                expect(comp.checkItemCountShortAnswer([question])).toBeFalsy();
            });

            it('should return true if complexity exceeds limit (13^3)', () => {
                const question = new ShortAnswerQuestion();
                // 14 * 13 * 13 = 2366 > 2197
                question.solutions = new Array(14).fill(new ShortAnswerSolution());
                question.spots = new Array(13).fill(new ShortAnswerSpot());
                question.correctMappings = new Array(13).fill(new ShortAnswerMapping(undefined, undefined));

                expect(comp.checkItemCountShortAnswer([question])).toBeTruthy();
            });

            it('should default undefined arrays to length 1 (cover nullish coalescing)', () => {
                const question = new ShortAnswerQuestion();
                question.solutions = undefined;
                question.spots = undefined;
                question.correctMappings = undefined;

                // calculation becomes 1 * 1 * 1 = 1
                expect(comp.checkItemCountShortAnswer([question])).toBeFalsy();
            });
        });

        describe('validateItemLimit', () => {
            let confirmationService: TumAetUiConfirmationService;
            let saveSpy: any;

            beforeEach(() => {
                confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
                saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => {}); // Prevent actual save logic
                comp.quizState.set(quizExercise);
            });

            it('should save immediately if no limits are exceeded', () => {
                vi.spyOn(comp, 'checkItemCountDragAndDrop').mockReturnValue(false);
                vi.spyOn(comp, 'checkItemCountShortAnswer').mockReturnValue(false);

                comp.validateItemLimit();

                expect(confirmationService.request(undefined)).toBeUndefined();
                expect(saveSpy).toHaveBeenCalledExactlyOnceWith();
            });

            it('should ask for confirmation and save if confirmed when the limit is exceeded', () => {
                vi.spyOn(comp, 'checkItemCountDragAndDrop').mockReturnValue(true);

                comp.validateItemLimit();

                const request = confirmationService.request(undefined);
                expect(request).toEqual(
                    expect.objectContaining({
                        header: 'artemisApp.quizWarning.title',
                        acceptLabel: 'artemisApp.quizWarning.confirmButton',
                        rejectLabel: 'entity.action.cancel',
                    }),
                );
                expect(saveSpy).not.toHaveBeenCalled();

                request!.accept();
                expect(saveSpy).toHaveBeenCalledExactlyOnceWith();
            });

            it('should ask for confirmation and NOT save if cancelled', () => {
                vi.spyOn(comp, 'checkItemCountShortAnswer').mockReturnValue(true);

                comp.validateItemLimit();

                const request = confirmationService.request(undefined);
                expect(request).toBeDefined();

                request!.reject?.();
                expect(saveSpy).not.toHaveBeenCalled();
            });
        });

        describe('invalid reasons', () => {
            const filterReasonAndExpectMoreThanOneInArray = (translateKey: string) => {
                const invalidReasons = comp.computeInvalidReasons().filter((reason) => reason.translateKey === translateKey);
                expect(invalidReasons.length).toBeGreaterThan(0);
            };

            const checkForInvalidFlaggedQuestionAndReason = () => {
                filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionHasInvalidFlaggedElements');
            };

            describe('should include right reasons in reasons array for quiz', () => {
                beforeEach(() => {
                    resetQuizExercise();
                    comp.quizState.set(quizExercise);
                });

                it('should put reason for no title', () => {
                    quizExercise.title = '';
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.quizTitle');
                });

                it('should put reason for too long title', () => {
                    quizExercise.title = 'a'.repeat(250);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.quizTitleLength');
                });

                it('should put reason for no duration', () => {
                    quizExercise.duration = 0;
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.quizDuration');
                });

                it('should put reason for no questions', () => {
                    quizExercise.quizQuestions = [];
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.noQuestion');
                });
            });

            describe('should include right reasons in reasons array for MC and general', () => {
                let question: MultipleChoiceQuestion;
                let answerOption1: AnswerOption;
                let answerOption2: AnswerOption;

                beforeEach(() => {
                    resetQuizExercise();
                    comp.quizState.set(quizExercise);
                    const multiChoiceQuestion = createValidMCQuestion();
                    question = multiChoiceQuestion.question;
                    answerOption1 = multiChoiceQuestion.answerOption1;
                    answerOption2 = multiChoiceQuestion.answerOption2;
                    comp.quizExercise().quizQuestions = [question];
                });

                it('should put reason for undefined score', () => {
                    question.points = undefined;
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionScore');
                });

                it('should put reason for negative score', () => {
                    question.points = -1;
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionScoreInvalid');
                });

                it('should put reason for score in invalid range', () => {
                    question.points = 99999999999;
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionScoreInvalid');
                });

                it('should put reason for no title', () => {
                    question.title = '';
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionTitle');
                });

                it('should put reason for no correct answer for MC', () => {
                    answerOption1.isCorrect = false;
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionCorrectAnswerOption');
                });

                it('should put reason for no correct explanation for MC', () => {
                    answerOption1.explanation = '';
                    answerOption2.explanation = '';
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.explanationIsMissing');
                });

                it('should put reason for too long title', () => {
                    question.title = 'a'.repeat(250);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionTitleLength');
                });

                it('should put reason if question title is included in invalid flagged question', () => {
                    answerOption1.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });

                it('should put reason if question explanation is too long', () => {
                    question.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionExplanationLength');
                });

                it('should put reason if question hint is too long', () => {
                    question.hint = 'f'.repeat(255 + 1);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionHintLength');
                });

                it('should put reason if answer option explanation is too long', () => {
                    answerOption1.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.answerExplanationLength');
                });

                it('should put reason if answer option hint is too long', () => {
                    answerOption1.hint = 'f'.repeat(255 + 1);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.answerHintLength');
                });

                it('should put reason exactly once if more than one answer option explanation is too long', () => {
                    answerOption1.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                    answerOption2.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                    const invalidReasonsAnswerOptions = comp
                        .computeInvalidReasons()
                        .filter((reason) => reason.translateKey === 'artemisApp.quizExercise.invalidReasons.answerExplanationLength');
                    expect(invalidReasonsAnswerOptions).toHaveLength(1);
                });

                it('should put reason exactly once if more than one answer option hint is too long', () => {
                    answerOption1.hint = 'f'.repeat(255 + 1);
                    answerOption2.hint = 'f'.repeat(255 + 1);
                    const invalidReasonsAnswerOptions = comp
                        .computeInvalidReasons()
                        .filter((reason) => reason.translateKey === 'artemisApp.quizExercise.invalidReasons.answerHintLength');
                    expect(invalidReasonsAnswerOptions).toHaveLength(1);
                });
            });

            describe('should include right reasons in reasons array for DnD', () => {
                let question: DragAndDropQuestion;
                let dragItem1: DragItem;
                let dropLocation: DropLocation;
                let correctDragAndDropMapping: DragAndDropMapping;

                beforeEach(() => {
                    resetQuizExercise();
                    comp.quizState.set(quizExercise);
                    const dndQuestion = createValidDnDQuestion();
                    question = dndQuestion.question;
                    dragItem1 = dndQuestion.dragItem1;
                    correctDragAndDropMapping = dndQuestion.correctDragAndDropMapping;
                    dropLocation = dndQuestion.dropLocation;
                    comp.quizExercise().quizQuestions = [question];
                });

                afterEach(() => {
                    vi.restoreAllMocks();
                });

                it('should put reason for no correct mappings', () => {
                    question.correctMappings = [];
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionCorrectMapping');
                });

                it('should put reason for unsolvable', () => {
                    vi.spyOn(dragAndDropQuestionUtil, 'solve').mockReturnValue([]);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionUnsolvable');
                });

                it('should put reason for misleading correct mappings', () => {
                    vi.spyOn(dragAndDropQuestionUtil, 'validateNoMisleadingCorrectMapping').mockReturnValue(false);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.misleadingCorrectMapping');
                });

                it('should put reason and flag as invalid if a drag item is invalid', () => {
                    dragItem1.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });

                it('should put reason and flag as invalid if a correct mapping is invalid', () => {
                    correctDragAndDropMapping.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });

                it('should put reason and flag as invalid if a drop location is invalid', () => {
                    dropLocation.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });

                it('should put reason if question explanation is too long', () => {
                    question.explanation = 'f'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionExplanationLength');
                });

                it('should put reason if question hint is too long', () => {
                    question.hint = 'f'.repeat(255 + 1);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionHintLength');
                });
            });

            describe('should include right reasons in reasons array for SA', () => {
                let question: ShortAnswerQuestion;
                let shortAnswerSolution1: ShortAnswerSolution;
                let shortAnswerMapping1: ShortAnswerMapping;
                let spot1: ShortAnswerSpot;

                beforeEach(() => {
                    resetQuizExercise();
                    comp.quizState.set(quizExercise);
                    const saQuestion = createValidSAQuestion();
                    question = saQuestion.question;
                    shortAnswerSolution1 = saQuestion.shortAnswerSolution1;
                    shortAnswerMapping1 = saQuestion.shortAnswerMapping1;
                    spot1 = saQuestion.spot1;
                    comp.quizExercise().quizQuestions = [question];
                });

                afterEach(() => {
                    vi.restoreAllMocks();
                });

                it('should put reason for no correct mappings', () => {
                    question.correctMappings = [];
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.questionCorrectMapping');
                });

                it('should put reason for misleading correct mappings', () => {
                    vi.spyOn(shortAnswerQuestionUtil, 'validateNoMisleadingShortAnswerMapping').mockReturnValue(false);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.misleadingCorrectMapping');
                });

                it('should put reason when every spot has a solution', () => {
                    vi.spyOn(shortAnswerQuestionUtil, 'everySpotHasASolution').mockReturnValue(false);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.shortAnswerQuestionEverySpotHasASolution');
                });

                it('should put reason when every mapped solution has a spot', () => {
                    vi.spyOn(shortAnswerQuestionUtil, 'everyMappedSolutionHasASpot').mockReturnValue(false);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.shortAnswerQuestionEveryMappedSolutionHasASpot');
                });

                it('should put reason when there is an empty solution', () => {
                    shortAnswerSolution1.text = '';
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.shortAnswerQuestionSolutionHasNoValue');
                });

                it('should put reason for too long answer option', () => {
                    shortAnswerSolution1.text = 'a'.repeat(250);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.quizAnswerOptionLength');
                });

                it('should put reason when duplicate mappings', () => {
                    vi.spyOn(shortAnswerQuestionUtil, 'hasMappingDuplicateValues').mockReturnValue(true);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.shortAnswerQuestionDuplicateMapping');
                });

                it('should put reason for not many solutions as spots', () => {
                    vi.spyOn(shortAnswerQuestionUtil, 'atLeastAsManySolutionsAsSpots').mockReturnValue(false);
                    filterReasonAndExpectMoreThanOneInArray('artemisApp.quizExercise.invalidReasons.shortAnswerQuestionUnsolvable');
                });

                it('should put reason and flag as invalid if a solution is invalid', () => {
                    shortAnswerSolution1.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });

                it('should put reason and flag as invalid if a answer mapping is invalid', () => {
                    shortAnswerMapping1.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });

                it('should put reason and flag as invalid if a spot is invalid', () => {
                    spot1.invalid = true;
                    checkForInvalidFlaggedQuestionAndReason();
                });
            });
        });
        describe('unloadNotification', () => {
            let event: BeforeUnloadEvent;
            let translateSpy: any;

            beforeEach(() => {
                event = { preventDefault: vi.fn() } as unknown as BeforeUnloadEvent;
                const translateService = TestBed.inject(TranslateService);
                translateSpy = vi.spyOn(translateService, 'instant');
                comp.quizState.set(new QuizExercise(undefined, undefined));
                comp.quizExercise().isEditable = true;
            });

            it('should prevent default and return warning text when changes are pending', () => {
                comp.savedEntity = new QuizExercise(undefined, undefined);
                translateSpy.mockReturnValue('Unsaved changes detected');

                const result = comp.unloadNotification(event);

                expect(event.preventDefault).toHaveBeenCalled();
                expect(translateSpy).toHaveBeenCalledWith('pendingChanges');
                expect(result).toBe('Unsaved changes detected');
            });

            it('should return true and not prevent default when no changes are pending', () => {
                comp.savedEntity = comp.quizExercise();
                const result = comp.unloadNotification(event);

                expect(event.preventDefault).not.toHaveBeenCalled();
                expect(result).toBeTruthy();
            });
        });
    });

    describe('AI Quiz Generation', () => {
        beforeEach(async () => {
            await configureTestBed();
            configureFixtureAndServices();
            comp.quizState.set(quizExercise);
            comp.quizExercise().isEditable = true;
            comp.courseId.set(course.id);
            comp.isImport.set(false);
            comp.isExamMode.set(false);
            comp.hyperionEnabled = true;
        });

        it('should show AI generation button in edit/create contexts when requirements are met', () => {
            expect(comp.canShowAiGenerationButton()).toBe(true);
        });

        it('should not show AI generation button when Hyperion is disabled', () => {
            comp.hyperionEnabled = false;

            expect(comp.canShowAiGenerationButton()).toBe(false);
        });

        it('should not show AI generation button in import mode', () => {
            comp.isImport.set(true);

            expect(comp.canShowAiGenerationButton()).toBe(false);
        });

        it('should not show AI generation button in exam mode', () => {
            comp.isExamMode.set(true);

            expect(comp.canShowAiGenerationButton()).toBe(false);
        });

        it('should not show AI generation button without courseId', () => {
            comp.courseId.set(undefined);

            expect(comp.canShowAiGenerationButton()).toBe(false);
        });

        it('should not show AI generation button when quiz is not editable', () => {
            comp.quizExercise().isEditable = false;

            expect(comp.canShowAiGenerationButton()).toBe(false);
        });

        it('should open AI generation modal', () => {
            comp.aiGenerationModalVisible = false;

            comp.openAiGenerationModal();

            expect(comp.aiGenerationModalVisible).toBe(true);
        });

        it('should append questions handed over from another page when a new quiz is initialised', () => {
            vi.spyOn(comp, 'handleQuestionChanged').mockImplementation(() => {});
            const handoffService = TestBed.inject(QuizQuestionHandoffService);
            const handedOver: GeneratedQuestion[] = [
                {
                    id: 'pool-1',
                    type: 'single-choice',
                    title: 'Pooled question',
                    questionText: 'From the pool',
                    options: [
                        { text: 'A', correct: true },
                        { text: 'B', correct: false },
                    ],
                },
            ];
            handoffService.offer(123, handedOver);
            const newQuiz = new QuizExercise(course, undefined);
            newQuiz.title = '';
            newQuiz.duration = 600;
            newQuiz.quizQuestions = [];
            newQuiz.isEditable = true;
            comp.quizState.set(newQuiz);
            comp.course = course;
            comp.courseId.set(123);

            comp.init();

            expect(comp.quizExercise().quizQuestions).toHaveLength(1);
            expect((comp.quizExercise().quizQuestions![0] as MultipleChoiceQuestion).title).toBe('Pooled question');
            expect(handoffService.take(123)).toEqual([]);
        });

        it('should leave handed-over questions alone when an existing quiz is initialised', () => {
            vi.spyOn(comp, 'handleQuestionChanged').mockImplementation(() => {});
            const handoffService = TestBed.inject(QuizQuestionHandoffService);
            handoffService.offer(123, [{ id: 'pool-1', type: 'single-choice', title: 'Pooled question', questionText: 'From the pool', options: [{ text: 'A', correct: true }] }]);
            comp.quizExercise().quizQuestions = [];
            comp.course = course;

            comp.init();

            expect(comp.quizExercise().quizQuestions).toHaveLength(0);
            expect(handoffService.take(123)).toHaveLength(1);
        });

        it('should append generated questions to existing quiz questions', () => {
            vi.spyOn(comp, 'handleQuestionChanged').mockImplementation(() => {});

            const existingQuestion = new MultipleChoiceQuestion();
            existingQuestion.title = 'Existing question';
            existingQuestion.points = 1;
            existingQuestion.answerOptions = [];
            comp.quizExercise().quizQuestions = [existingQuestion];
            const originalReference = comp.quizExercise().quizQuestions;

            const generatedQuestions: GeneratedQuestion[] = [
                {
                    id: 'q1',
                    type: 'single-choice',
                    title: 'Generated Title 1',
                    questionText: 'First generated question',
                    options: [
                        { text: 'A', correct: true },
                        { text: 'B', correct: false },
                    ],
                },
                {
                    id: 'q2',
                    type: 'multiple-choice',
                    title: 'Generated Title 2',
                    questionText: 'Second generated question',
                    options: [
                        { text: 'A', correct: true },
                        { text: 'B', correct: true },
                        { text: 'C', correct: false },
                    ],
                },
                {
                    id: 'q3',
                    type: 'true-false',
                    title: 'Generated Title 3',
                    questionText: 'Third generated question',
                    options: [
                        { text: 'True', correct: false },
                        { text: 'False', correct: true },
                    ],
                },
            ];

            comp.appendAiGeneratedQuestions(generatedQuestions);

            expect(comp.quizExercise().quizQuestions).toHaveLength(4);
            expect(comp.quizExercise().quizQuestions).not.toBe(originalReference);
            expect(comp.quizExercise().quizQuestions?.[0]).toBe(existingQuestion);
            expect((comp.quizExercise().quizQuestions![1] as MultipleChoiceQuestion).title).toBe('Generated Title 1');
            expect((comp.quizExercise().quizQuestions![1] as MultipleChoiceQuestion).text).toBe('First generated question');
            expect((comp.quizExercise().quizQuestions![1] as MultipleChoiceQuestion).singleChoice).toBe(true);
            expect((comp.quizExercise().quizQuestions![2] as MultipleChoiceQuestion).singleChoice).toBe(false);
            expect((comp.quizExercise().quizQuestions![3] as MultipleChoiceQuestion).singleChoice).toBe(true);
        });

        it('should keep the quiz serializable so that a titled quiz with generated questions becomes valid', () => {
            const quiz = new QuizExercise(undefined, undefined);
            quiz.title = 'Generated quiz';
            quiz.duration = 600;
            quiz.quizQuestions = [];
            comp.quizState.set(quiz);
            comp.savedEntity = new QuizExercise(undefined, undefined);

            comp.appendAiGeneratedQuestions([
                {
                    id: 'q1',
                    type: 'single-choice',
                    title: 'Generated Title',
                    questionText: 'Generated question',
                    options: [
                        { text: 'A', correct: true },
                        { text: 'B', correct: false },
                    ],
                },
            ]);

            expect(() => JSON.stringify(comp.quizExercise())).not.toThrow();
            expect(comp.pendingChanges()).toBe(true);
            expect(comp.invalidReasons().map((reason) => reason.translateKey)).not.toContain('artemisApp.quizExercise.invalidReasons.noQuestion');
            expect(comp.invalidReasons().map((reason) => reason.translateKey)).not.toContain('artemisApp.quizExercise.invalidReasons.quizTitle');
        });
    });
    describe('save tooltip', () => {
        beforeEach(() => {
            const exercise = new QuizExercise(undefined, undefined);
            exercise.isEditable = true;
            exercise.title = 'Quiz';
            exercise.duration = 60;
            exercise.quizQuestions = [createValidMCQuestion().question];
            comp.quizState.set(exercise);
        });

        it('updates validation on quiz replacement and after in-place question edits', () => {
            const exercise = new QuizExercise(undefined, undefined);
            exercise.title = 'Quiz';
            exercise.duration = 60;
            exercise.quizQuestions = [];
            comp.quizState.set(exercise);
            expect(comp.invalidReasons().map((reason) => reason.translateKey)).toContain('artemisApp.quizExercise.invalidReasons.noQuestion');
            expect(comp.quizIsValid()).toBe(false);

            const { question, answerOption1 } = createValidMCQuestion();
            exercise.quizQuestions.push(question);
            comp.quizState.set(comp.quizExercise());
            expect(comp.quizIsValid()).toBe(true);
            expect(comp.invalidReasons()).toEqual([]);
            expect(comp.hasWarnings()).toBe(false);

            answerOption1.explanation = '';
            comp.quizState.set(comp.quizExercise());
            expect(comp.hasWarnings()).toBe(true);
            expect(comp.invalidWarnings()).toHaveLength(1);
        });

        it('should be disabled for a valid, editable quiz', () => {
            expect(comp.isSaveTooltipDisabled()).toBe(true);
            expect(comp.uneditableReason()).toBe('');
        });

        // isSaveDisabled() honours dueDateError and hasErrorInQuizBatches(), which isValidQuiz() ignores, so
        // gating the tooltip on quizIsValid() alone left the button disabled with nothing to explain it.
        it('should be enabled for a quiz that is valid but has a date error, so its reason shows', () => {
            comp.quizExercise().dueDateError = true;
            comp.quizState.set(comp.quizExercise());
            expect(comp.quizIsValid()).toBe(true);

            expect(comp.isSaveTooltipDisabled()).toBe(false);
        });

        it('should report a due date error as an invalid reason', () => {
            const exercise = comp.quizExercise();
            exercise.title = 'Valid title';
            exercise.duration = 60;
            exercise.quizQuestions = [];
            exercise.dueDateError = true;
            comp.quizState.set(exercise);

            expect(comp.invalidReasons()).toContainEqual({
                translateKey: 'artemisApp.quizExercise.dueDateError',
                translateValues: {},
                field: { labelKey: 'artemisApp.exercise.dueDate', elementId: 'pick-dueDate-input' },
            });
        });

        it('should report a batch start time error as an invalid reason', () => {
            const exercise = comp.quizExercise();
            exercise.title = 'Valid title';
            exercise.duration = 60;
            exercise.quizQuestions = [];
            exercise.quizMode = QuizMode.BATCHED;
            exercise.quizBatches = [{ startTimeError: true } as QuizBatch];
            comp.quizState.set(exercise);

            expect(comp.invalidReasons()).toContainEqual({ translateKey: 'artemisApp.quizExercise.startTimeError', translateValues: {} });
        });

        it('should be enabled with no uneditable reason for an invalid quiz, so the reason list shows', () => {
            comp.quizExercise().title = '';
            comp.quizState.set(comp.quizExercise());

            expect(comp.isSaveTooltipDisabled()).toBe(false);
            expect(comp.uneditableReason()).toBe('');
        });

        it('should explain an uneditable quiz in preference to the validation reasons', () => {
            const exercise = comp.quizExercise();
            exercise.isEditable = false;
            exercise.title = '';
            exercise.quizEnded = true;
            comp.quizState.set(exercise);

            expect(comp.uneditableReason()).toBe('artemisApp.quizExercise.edit.editNotPossibleAfterEnd');
            expect(comp.isSaveTooltipDisabled()).toBe(false);
        });
    });
    it('clears a dismissed global refinement draft and its busy indicator', async () => {
        await configureTestBed();
        configureFixtureAndServices();
        comp.globalRefinementPrompt.set('Clarify all questions');
        comp.isGlobalRefining.set(true);
        comp.isRefinementFabOpen.set(true);
        comp.closeRefinementFab();
        expect(comp.globalRefinementPrompt()).toBe('');
        expect(comp.isGlobalRefining()).toBe(false);
        expect(comp.isRefinementFabOpen()).toBe(false);
    });
});
