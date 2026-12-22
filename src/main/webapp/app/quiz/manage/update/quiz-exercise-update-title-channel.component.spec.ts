import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, Router, convertToParamMap } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockProvider } from 'ng-mocks';
import { EMPTY, of } from 'rxjs';
import { NgModel } from '@angular/forms';
import { QuizExerciseUpdateComponent } from 'app/quiz/manage/update/quiz-exercise-update.component';
import { QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { DifficultyLevel } from 'app/exercise/shared/entities/exercise/exercise.model';
import { Course, CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { QuizQuestionListEditComponent } from 'app/quiz/manage/list-edit/quiz-question-list-edit.component';
import { QuizAiGenerationModalComponent } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation-modal.component';
import { MockRouter } from 'src/test/javascript/spec/helpers/mocks/mock-router';
import { MockTranslateService } from 'src/test/javascript/spec/helpers/mocks/service/mock-translate.service';
import { TitleBarTestComponent } from 'test/helpers/title-bar-test.component';

/** Keeps the real title/channel controls and quiz template; only unrelated heavy children are replaced. */
describe('QuizExerciseUpdateComponent editor modes and title validation', () => {
    let fixture: ComponentFixture<QuizExerciseUpdateComponent>;
    let comp: QuizExerciseUpdateComponent;
    let titleBar: ComponentFixture<TitleBarTestComponent>;
    const course: Course = { id: 123, courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_AND_MESSAGING };

    const createExercise = (quizMode: QuizMode) => {
        const exercise = new QuizExercise(course, undefined);
        exercise.id = 456;
        exercise.title = 'Original quiz';
        exercise.channelName = 'exercise-original-quiz';
        exercise.duration = 600;
        exercise.quizMode = quizMode;
        const question = new MultipleChoiceQuestion();
        question.title = 'test';
        question.points = 10;
        const option = new AnswerOption();
        option.isCorrect = true;
        question.answerOptions = [option];
        exercise.quizQuestions = [question];
        exercise.quizBatches = [];
        exercise.isAtLeastEditor = true;
        return exercise;
    };

    const controls = () => fixture.debugElement.query(By.directive(ExerciseTitleChannelNameComponent)).componentInstance as ExerciseTitleChannelNameComponent;
    const saveButton = () => fixture.nativeElement.querySelector('[data-testid="quiz-save"]') as HTMLButtonElement;
    const type = async (id: string, text: string) => {
        const input = fixture.nativeElement.querySelector(`#${id}`) as HTMLInputElement;
        input.value = text;
        input.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    };
    const open = async (options: { communicationDisabled?: boolean; exam?: boolean; imported?: boolean; configured?: boolean } = {}) => {
        const exercise = createExercise(QuizMode.INDIVIDUAL);
        if (options.communicationDisabled) {
            exercise.course = { id: 123, courseInformationSharingConfiguration: CourseInformationSharingConfiguration.DISABLED };
        }
        if (options.configured) {
            exercise.difficulty = DifficultyLevel.HARD;
            exercise.categories = [new ExerciseCategory('practice', '#237941')];
            exercise.competencyLinks = [{ competency: { id: 41, title: 'Reason about data' }, weight: 1 }];
            exercise.channelName = 'custom-quiz';
        }
        comp.isExamMode.set(!!options.exam);
        comp.isImport.set(!!options.imported);
        comp.course = exercise.course;
        comp.courseId.set(course.id);
        comp.quizExercise.set(exercise);
        comp.init();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    };
    const respondWithExistingTitles = (titles: string[]) => {
        TestBed.inject(HttpTestingController).expectOne('api/course/courses/123/existing-exercise-details?exerciseType=quiz').flush({ exerciseTitles: titles, shortNames: [] });
        fixture.detectChanges();
    };

    beforeEach(async () => {
        vi.spyOn(QuizExerciseUpdateComponent.prototype, 'ngOnInit').mockImplementation(() => {});
        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ courseId: course.id, exerciseId: 456 }) }, queryParams: of({}) } },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: Router, useClass: MockRouter },
                MockProvider(AlertService),
                MockProvider(CalendarService),
                MockProvider(DragAndDropQuestionUtil),
                MockProvider(ShortAnswerQuestionUtil),
                MockProvider(ProfileService, { isModuleFeatureActive: () => false }),
                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        })
            .overrideComponent(QuizExerciseUpdateComponent, {
                remove: {
                    imports: [CategorySelectorComponent, CompetencySelectionComponent, QuizQuestionListEditComponent, QuizAiGenerationModalComponent],
                },
                add: {
                    imports: [
                        MockComponent(CategorySelectorComponent),
                        MockComponent(CompetencySelectionComponent),
                        MockComponent(QuizQuestionListEditComponent),
                        MockComponent(QuizAiGenerationModalComponent),
                    ],
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(QuizExerciseUpdateComponent);
        comp = fixture.componentInstance;
        // The shell is rendered before the page in it, so the title bar must also cope with a quiz that is not loaded yet.
        titleBar = TestBed.createComponent(TitleBarTestComponent);
        titleBar.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    const inTitleBar = (selector: string) => titleBar.nativeElement.querySelector(selector) as HTMLElement | null;
    const modeSwitch = () => inTitleBar('[data-testid="editor-mode-switch"]');
    const changeMode = async () => {
        await titleBar.whenStable();
        const otherMode = modeSwitch()?.querySelector<HTMLButtonElement>('button[aria-pressed="false"]');
        expect(otherMode).toBeTruthy();
        otherMode!.click();
        fixture.detectChanges();
        await fixture.whenStable();
        await titleBar.whenStable();
        fixture.detectChanges();
    };
    const renderSavedQuiz = async (state: { isEditable: boolean; quizEnded: boolean }) => {
        await open();
        comp.quizExercise.update((quiz) => {
            quiz.isEditable = state.isEditable;
            quiz.quizEnded = state.quizEnded;
            return quiz;
        });
        await fixture.whenStable();
        await titleBar.whenStable();
    };

    it('keeps advanced settings out of the simple mode', async () => {
        await open({ configured: true });
        await titleBar.whenStable();
        expect(comp.editorMode.simple()).toBe(true);
        expect(fixture.nativeElement.querySelector('jhi-exercise-advanced-settings-summary')).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="switch-edit-mode-button"]')).toBeNull();
        expect(modeSwitch()).not.toBeNull();
    });

    it('puts the title and the guide into the title bar', async () => {
        await open();
        await titleBar.whenStable();
        expect(inTitleBar('h4#jhi-quiz-exercise-heading-edit')).not.toBeNull();
        expect(inTitleBar('jhi-documentation-button')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-documentation-button')).toBeNull();
    });

    it('names a new and an imported quiz in the title bar', async () => {
        await open({ imported: true });
        await titleBar.whenStable();
        expect(inTitleBar('h4#jhi-quiz-exercise-heading-import')).not.toBeNull();
        comp.isImport.set(false);
        await titleBar.whenStable();
        expect(inTitleBar('h4#jhi-quiz-exercise-heading-create')).not.toBeNull();
        expect(modeSwitch()).not.toBeNull();
    });

    it('follows the quiz when it is initialized after it was shown, as one read from a file is', async () => {
        const exercise = createExercise(QuizMode.INDIVIDUAL);
        exercise.isEditable = false;
        comp.courseId.set(course.id);
        comp.course = course;
        comp.isImport.set(true);
        comp.quizExercise.set(exercise);
        await fixture.whenStable();
        await titleBar.whenStable();
        expect(modeSwitch()).toBeNull();

        comp.init();
        await fixture.whenStable();
        await titleBar.whenStable();
        expect(modeSwitch()).not.toBeNull();
    });

    it.each([
        { isEditable: false, quizEnded: false },
        { isEditable: false, quizEnded: true },
    ])('offers no mode switch for a quiz that cannot be edited %o', async (state) => {
        await renderSavedQuiz(state);
        expect(inTitleBar('h4')).not.toBeNull();
        expect(modeSwitch()).toBeNull();
    });

    it('should keep quiz timing and questions available in Simple and defer the competency picker until Advanced', async () => {
        await open({ configured: true });
        const quiz = comp.quizExercise();
        const link = quiz.competencyLinks![0];
        const questionEditor = comp.quizQuestionListEditComponent();

        expect(fixture.nativeElement.querySelector('#competencies')).toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-category-selector')).toBeNull();
        expect(fixture.nativeElement.querySelector('#quiz-duration-minutes')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('#quizMode')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('#pick-releaseDate')).toBeTruthy();
        expect(controls().simpleMode()).toBe(true);
        await type('field_title', 'Renamed quiz');
        expect(quiz.channelName).toBe('custom-quiz');

        await changeMode();
        const competencyPicker = fixture.nativeElement.querySelector('#competencies');
        comp.courseCompetenciesCount.set(1);
        fixture.detectChanges();
        expect(competencyPicker).toBeTruthy();
        expect(competencyPicker.closest('[hidden]')).toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-category-selector')).toBeTruthy();
        const linked = [link, { competency: { id: 42, title: 'Choose a design' }, weight: 0.25 }];
        fixture.debugElement.query(By.css('#competencies')).injector.get(NgModel).viewToModelUpdate(linked);

        await changeMode();
        expect(fixture.nativeElement.querySelector('#competencies')).toBe(competencyPicker);
        expect(competencyPicker.closest('[hidden]')).toBeTruthy();
        expect(comp.quizQuestionListEditComponent()).toBe(questionEditor);
        expect(quiz.competencyLinks![0]).toBe(link);
        const update = vi.spyOn(TestBed.inject(QuizExerciseService), 'update').mockReturnValue(EMPTY);
        questionEditor.fileMap = new Map();
        comp.save();
        expect(update).toHaveBeenCalledWith(
            456,
            expect.objectContaining({
                channelName: 'custom-quiz',
                difficulty: DifficultyLevel.HARD,
                categories: [new ExerciseCategory('practice', '#237941')],
                competencyLinks: linked,
            }),
            new Map(),
            undefined,
        );
    });

    it('should keep import settings available when switching modes', async () => {
        await open({ configured: true, imported: true });
        expect(comp.quizExercise().channelName).toBe('custom-quiz');
        expect(comp.quizExercise().difficulty).toBe(DifficultyLevel.HARD);
        await changeMode();
        expect(comp.quizExercise().categories?.[0].category).toBe('practice');
        expect(comp.quizExercise().channelName).toBe('custom-quiz');
    });

    it('should keep exam quizzes on the full exam form', async () => {
        await open({ exam: true });
        await titleBar.whenStable();
        expect(inTitleBar('h4')).not.toBeNull();
        expect(modeSwitch()).toBeNull();
        expect(controls().simpleMode()).toBe(false);
        expect(fixture.nativeElement.querySelector('#competencies')).toBeNull();
        expect(fixture.nativeElement.querySelector('#quizMode')).toBeNull();
        expect(fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.exercise.difficulty"]')).toBeTruthy();
        expect(comp.quizQuestionListEditComponent()).toBeTruthy();
    });

    it('should block a duplicate title immediately when existing titles arrive, and unblock a unique title', async () => {
        await open();
        await type('field_title', 'Duplicate quiz');
        expect(comp.quizIsValid()).toBe(true);
        expect(saveButton().getAttribute('aria-disabled')).toBe('false');

        respondWithExistingTitles(['Duplicate quiz']);

        expect(controls().titleChannelNameComponent().isTitleDisallowed()).toBe(true);
        expect(comp.isSaveDisabled()).toBe(true);
        expect(saveButton().getAttribute('aria-disabled')).toBe('true');
        expect(comp.saveBlockedReasons()).toContain('artemisApp.exercise.form.title.disallowedValue');

        await type('field_title', 'Unique quiz');

        expect(comp.isSaveDisabled()).toBe(false);
        expect(comp.saveBlockedReasons()).toEqual([]);
    });

    it('should block an empty displayed channel and unblock a valid channel', async () => {
        await open();
        await type('field_channel_name', '');

        expect(controls().titleChannelNameComponent().isChannelFieldDisplayed()).toBe(true);
        expect(comp.quizIsValid()).toBe(true);
        expect(comp.isSaveDisabled()).toBe(true);
        expect(comp.saveBlockedReasons()).toContain('artemisApp.exercise.form.channelName.empty');

        await type('field_channel_name', 'valid-channel');

        expect(comp.isSaveDisabled()).toBe(false);
        expect(comp.saveBlockedReasons()).toEqual([]);
    });

    it.each([{ communicationDisabled: true }, { exam: true }])('should not require a hidden channel with %o', async (options) => {
        await open(options);
        await type('field_title', 'Changed quiz');
        controls().titleChannelNameComponent().channelName.set('');
        fixture.detectChanges();

        expect(controls().titleChannelNameComponent().isChannelFieldDisplayed()).toBe(false);
        expect(comp.isSaveDisabled()).toBe(false);
        expect(comp.saveBlockedReasons()).toEqual([]);
    });

    it('should keep an unchanged quiz disabled when the current title is already used', async () => {
        await open();
        respondWithExistingTitles(['Original quiz']);

        expect(controls().titleChannelNameComponent().isTitleDisallowed()).toBe(false);
        expect(comp.pendingChangesCache()).toBe(false);
        expect(comp.isSaveDisabled()).toBe(true);
        expect(comp.saveBlockedReasons()).toEqual([]);
    });

    it.each(['duplicate title', 'empty channel'])('should reject direct save with %s without sending a request', async (invalidField) => {
        await open();
        if (invalidField === 'duplicate title') {
            await type('field_title', 'Duplicate quiz');
            respondWithExistingTitles(['Duplicate quiz']);
        } else {
            await type('field_channel_name', '');
        }
        expect(comp.quizIsValid()).toBe(true);
        expect(comp.pendingChangesCache()).toBe(true);
        const http = TestBed.inject(HttpTestingController);
        const questionEditor = comp.quizQuestionListEditComponent();
        questionEditor.fileMap = new Map();

        comp.save();

        expect(comp.isSaving()).toBe(false);
        http.expectNone((request) => request.method === 'POST' || request.method === 'PUT');
    });
});
