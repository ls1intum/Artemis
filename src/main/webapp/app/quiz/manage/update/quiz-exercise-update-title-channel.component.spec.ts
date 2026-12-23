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
import dayjs from 'dayjs/esm';
import { QuizBatch, QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { ShortAnswerQuestion } from 'app/quiz/shared/entities/short-answer-question.model';
import { QuizQuestion } from 'app/quiz/shared/entities/quiz-question.model';
import { MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD, MAX_QUIZ_QUESTION_LENGTH_THRESHOLD } from 'app/foundation/constants/input.constants';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { DifficultyLevel, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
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
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { scrollToFormField, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';

vi.mock('app/shared-ui/form/form-section/form-section-scroll', async (importOriginal) => {
    const original = await importOriginal<typeof import('app/shared-ui/form/form-section/form-section-scroll')>();
    return Object.assign({}, original, { scrollToFormField: vi.fn(() => true), scrollToFormSection: vi.fn() });
});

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
        // The title bar comes first, as in the shell. It must cope with a quiz that is not loaded yet, and only the last fixture stays in the document.
        titleBar = TestBed.createComponent(TitleBarTestComponent);
        titleBar.detectChanges();
        fixture = TestBed.createComponent(QuizExerciseUpdateComponent);
        comp = fixture.componentInstance;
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
        expect(fixture.nativeElement.querySelector('[data-testid="difficulty-picker"]')!.closest('[hidden]')).not.toBeNull();
        expect(modeSwitch()).not.toBeNull();
    });

    it('puts the title and the guide into the title bar', async () => {
        await open();
        await titleBar.whenStable();
        expect(inTitleBar('h5#jhi-quiz-exercise-heading-edit')).not.toBeNull();
        expect(inTitleBar('jhi-documentation-button')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('jhi-documentation-button')).toBeNull();
    });

    it('names a new and an imported quiz in the title bar', async () => {
        await open({ imported: true });
        await titleBar.whenStable();
        expect(inTitleBar('h5#jhi-quiz-exercise-heading-import')).not.toBeNull();
        comp.isImport.set(false);
        await titleBar.whenStable();
        expect(inTitleBar('h5#jhi-quiz-exercise-heading-create')).not.toBeNull();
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
        expect(inTitleBar('h5')).not.toBeNull();
        expect(modeSwitch()).toBeNull();
    });

    describe('sections', () => {
        const names = (titles: string[]) => titles.map((title) => title.split('.').at(-1));
        const sections = () => names(comp.formSections().map((section) => section.title));
        const invalidSections = () =>
            names(
                comp
                    .formSections()
                    .filter((section) => !section.valid)
                    .map((section) => section.title),
            );
        const headings = () => names(Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('jhi-form-section h3')).map((heading) => heading.id));
        const query = <T extends HTMLElement>(selector: string) => fixture.nativeElement.querySelector(selector) as T | null;
        /** Changes the quiz in place, like the form does. */
        const quiz = async (changes: Partial<QuizExercise>) => {
            Object.assign(comp.quizExercise(), changes);
            comp.cacheValidation();
            await fixture.whenStable();
        };
        const useTakenTitle = async () => {
            await type('field_title', 'Duplicate quiz');
            respondWithExistingTitles(['Duplicate quiz']);
            await fixture.whenStable();
        };
        const hint = () => query('[data-testid="form-footer-hint"]');

        beforeEach(() => {
            vi.mocked(scrollToFormField).mockClear().mockReturnValue(true);
            vi.mocked(scrollToFormSection).mockClear();
        });

        it('shows the sections in the agreed order', async () => {
            await open();
            expect(sections()).toEqual(['general', 'questions', 'schedule', 'grading']);
            expect(headings()).toEqual(sections());
            expect(invalidSections()).toEqual([]);
            const navigation = fixture.debugElement.query(By.directive(FormSectionNavigationComponent)).componentInstance as FormSectionNavigationComponent;
            expect(navigation.sections()).toBe(comp.formSections());
        });

        it('has no schedule in exams', async () => {
            await open({ exam: true });
            expect(sections()).toEqual(['general', 'questions', 'grading']);
            expect(headings()).toEqual(sections());
        });

        it('marks the questions when there is none', async () => {
            await open();
            await quiz({ quizQuestions: [] });
            expect(invalidSections()).toEqual(['questions']);
        });

        it('marks the questions for an invalid question', async () => {
            await open();
            comp.quizExercise().quizQuestions![0].title = '';
            comp.handleQuestionChanged();
            expect(invalidSections()).toEqual(['questions']);
        });

        describe('exactly when it blocks saving', () => {
            const multipleChoice = (changes: Partial<MultipleChoiceQuestion> = {}, option: Partial<AnswerOption> = {}) => {
                const answerOption = Object.assign(new AnswerOption(), { isCorrect: true, explanation: 'Because', invalid: false }, option);
                return Object.assign(new MultipleChoiceQuestion(), { id: 1, title: 'Patterns', points: 2, answerOptions: [answerOption] }, changes);
            };
            const shortAnswer = (changes: Partial<ShortAnswerQuestion> = {}) =>
                Object.assign(new ShortAnswerQuestion(), { id: 1, title: 'Patterns', points: 2, correctMappings: [{}], solutions: [{ text: 'Strategy' }], spots: [{}] }, changes);
            const tooLong = 'a'.repeat(MAX_QUIZ_QUESTION_EXPLANATION_LENGTH_THRESHOLD + 1);

            beforeEach(() => {
                const util = comp['shortAnswerQuestionUtil'];
                vi.spyOn(util, 'validateNoMisleadingShortAnswerMapping').mockReturnValue(true);
                vi.spyOn(util, 'everySpotHasASolution').mockReturnValue(true);
                vi.spyOn(util, 'everyMappedSolutionHasASpot').mockReturnValue(true);
                vi.spyOn(util, 'atLeastAsManySolutionsAsSpots').mockReturnValue(true);
                vi.spyOn(util, 'hasMappingDuplicateValues').mockReturnValue(false);
            });

            it.each<[string, () => QuizQuestion, boolean]>([
                ['an empty explanation', () => multipleChoice({}, { explanation: '' }), false],
                ['an answer option that was marked as invalid', () => multipleChoice({}, { invalid: true }), false],
                ['a long title of a short answer question', () => shortAnswer({ title: 'a'.repeat(MAX_QUIZ_QUESTION_LENGTH_THRESHOLD) }), false],
                ['a long title of a multiple choice question', () => multipleChoice({ title: 'a'.repeat(MAX_QUIZ_QUESTION_LENGTH_THRESHOLD) }), true],
                ['no title', () => multipleChoice({ title: '' }), true],
                ['no points', () => multipleChoice({ points: undefined }), true],
                ['invalid points', () => multipleChoice({ points: -1 }), true],
                ['no correct answer', () => multipleChoice({}, { isCorrect: false }), true],
                ['a long explanation', () => multipleChoice({ explanation: tooLong }), true],
                ['a long explanation of an answer', () => multipleChoice({}, { explanation: tooLong }), true],
                ['a short answer question without a mapping', () => shortAnswer({ correctMappings: [] }), true],
                ['a solution without a text', () => shortAnswer({ solutions: [{ text: ' ' }] as ShortAnswerQuestion['solutions'] }), true],
            ])('marks the questions for %s', async (_case, question, blocks) => {
                await open();
                await quiz({ title: 'Changed quiz', quizQuestions: [question()] });
                expect(comp.invalidReasons().length).toBeGreaterThan(0);
                expect(comp.isSaveDisabled()).toBe(blocks);
                expect(invalidSections()).toEqual(blocks ? ['questions'] : []);
                expect(!!hint()).toBe(blocks);
            });

            it.each([
                { duration: 0, blocks: true },
                { duration: undefined, blocks: false },
            ])('marks the schedule for the duration $duration', async ({ duration, blocks }) => {
                await open();
                await quiz({ title: 'Changed quiz', duration });
                expect(comp.isSaveDisabled()).toBe(blocks);
                expect(invalidSections()).toEqual(blocks ? ['schedule'] : []);
                expect(!!hint()).toBe(blocks);
            });

            it('does not count a remark about a question with an error', async () => {
                await open();
                await quiz({ quizQuestions: [multipleChoice({ title: '' }, { explanation: '' })] });
                expect(hint()!.textContent).toContain('artemisApp.exercise.form.footer.fieldToCorrect');
                // The list of the save button still has both, as before.
                expect(comp.saveBlockedReasons()).toHaveLength(2);
            });
        });

        it('marks the schedule for an invalid duration', async () => {
            await open();
            await quiz({ duration: 0 });
            expect(invalidSections()).toEqual(['schedule']);
        });

        it('marks general for a title that is already used', async () => {
            await open();
            await useTakenTitle();
            expect(invalidSections()).toEqual(['general']);
        });

        it('marks general without a title and without a channel name', async () => {
            await open();
            await type('field_title', '');
            expect(invalidSections()).toEqual(['general']);
            await type('field_title', 'Unique quiz');
            expect(invalidSections()).toEqual([]);
            await type('field_channel_name', '');
            expect(invalidSections()).toEqual(['general']);
        });

        it('returns the same array while no section changed', async () => {
            await open();
            const before = comp.formSections();
            await type('field_title', 'Another title');
            expect(comp.formSections()).toBe(before);
        });

        it.each([
            { isEditable: false, quizEnded: false, message: 'artemisApp.quizExercise.edit.quizHasStarted' },
            { isEditable: false, quizEnded: true, message: 'artemisApp.quizExercise.edit.editNotPossibleAfterEnd' },
        ])('shows a message and no navigation for a quiz that cannot be edited %o', async ({ message, isEditable, quizEnded }) => {
            await renderSavedQuiz({ isEditable, quizEnded });
            expect(query(`[jhiTranslate="${message}"]`)).not.toBeNull();
            expect(query('jhi-form-section-navigation')).toBeNull();
            expect(query('[data-testid="form-footer"]')).toBeNull();
            expect(query('jhi-form-section')!.closest('[hidden]')).not.toBeNull();
        });

        // These hosts only hold dialogs, which open in an overlay. With a box they would add a gap between the sections.
        it('gives the hosts of the dialogs no box', async () => {
            await open();
            expect(query('jhi-exercise-group-timeline-lock')!.classList).toContain('hidden');
            expect(query('jhi-quiz-ai-generation-modal')!.classList).toContain('hidden');
        });

        describe('hint in the footer', () => {
            it('names the title before the questions and jumps to it', async () => {
                await open();
                await quiz({ quizQuestions: [], duration: 0 });
                await type('field_title', '');
                expect(hint()!.textContent).toContain('artemisApp.exercise.form.footer.fieldsToCorrect');
                expect(hint()!.querySelector('button')!.textContent).toContain('artemisApp.lecture.title');
                hint()!.querySelector('button')!.click();
                expect(scrollToFormField).toHaveBeenCalledExactlyOnceWith('field_title');
            });

            it.each([
                ['a title that is already used', useTakenTitle, 'artemisApp.lecture.title', 'field_title'],
                ['a missing channel name', () => type('field_channel_name', ''), 'artemisApp.lecture.channelName', 'field_channel_name'],
                ['a missing duration', () => quiz({ duration: 0 }), 'artemisApp.quizExercise.duration', 'quiz-duration-hours'],
            ])('names the field for %s', async (_case, makeInvalid, label, elementId) => {
                await open();
                await makeInvalid();
                expect(hint()!.querySelector('button')!.textContent).toContain(label);
                hint()!.querySelector('button')!.click();
                expect(scrollToFormField).toHaveBeenCalledExactlyOnceWith(elementId);
            });

            it('leads to the topmost section for a reason without a field', async () => {
                const section = 'artemisApp.exercise.form.sections.questions';
                await open();
                await quiz({ quizQuestions: [], duration: 0 });
                expect(hint()!.querySelector('button')!.textContent).toContain(section);
                hint()!.querySelector('button')!.click();
                expect(scrollToFormSection).toHaveBeenCalledExactlyOnceWith(section);
            });

            it('gives the reason itself in an exam, which has no schedule to lead to', async () => {
                await open({ exam: true });
                await quiz({ duration: 0 });
                expect(invalidSections()).toEqual([]);
                expect(hint()!.querySelector('button')).toBeNull();
                expect(hint()!.textContent).toContain('artemisApp.quizExercise.invalidReasons.quizDuration');
            });

            it('counts the same problem of two questions twice and names the first question', async () => {
                await open();
                const translate = vi.spyOn(TestBed.inject(TranslateService), 'get');
                const [first] = comp.quizExercise().quizQuestions!;
                const [second, third] = [new MultipleChoiceQuestion(), new MultipleChoiceQuestion()];
                [second, third].forEach((question) => Object.assign(question, { title: '', points: 1, answerOptions: (first as MultipleChoiceQuestion).answerOptions }));
                await quiz({ quizQuestions: [first, second, third] });
                expect(hint()!.textContent).toContain('artemisApp.exercise.form.footer.fieldsToCorrect');
                expect(translate).toHaveBeenCalledWith('artemisApp.exercise.form.footer.fieldsToCorrect', { count: 2 });
                expect(hint()!.querySelector('button')!.textContent).toContain('artemisApp.exercise.form.footer.question');
                expect(translate).toHaveBeenCalledWith('artemisApp.exercise.form.footer.question', { index: 2 });
                hint()!.querySelector('button')!.click();
                expect(scrollToFormSection).toHaveBeenCalledExactlyOnceWith('artemisApp.exercise.form.sections.questions');
            });

            it('gives the reason itself for submissions of a test run, which no section can correct', async () => {
                await open({ exam: true });
                await quiz({ testRunParticipationsExist: true });
                expect(comp.isSaveDisabled()).toBe(true);
                expect(invalidSections()).toEqual([]);
                expect(hint()!.querySelector('button')).toBeNull();
                expect(hint()!.textContent).toContain('artemisApp.quizExercise.edit.testRunSubmissionsExist');
                expect(comp.saveBlockedReasons()).toEqual(['artemisApp.quizExercise.edit.testRunSubmissionsExist']);
            });

            it('names what can be corrected before the submissions of a test run', async () => {
                await open({ exam: true });
                await quiz({ testRunParticipationsExist: true, quizQuestions: [] });
                expect(invalidSections()).toEqual(['questions']);
                expect(hint()!.querySelector('button')!.textContent).toContain('artemisApp.exercise.form.sections.questions');
            });

            it('is gone when nothing is to correct, and keeps the save status', async () => {
                await open();
                expect(hint()).toBeNull();
                expect(query('.save-status')!.textContent).toContain('artemisApp.quizExercise.edit.saved');
                await type('field_title', 'Changed quiz');
                expect(hint()).toBeNull();
                expect(query('.save-status')!.textContent).toContain('artemisApp.quizExercise.edit.pendingChanges');
            });

            it('asks for no correction once the saved quiz has started, because there is none', async () => {
                await open();
                await quiz({ quizQuestions: [] });
                expect(hint()).not.toBeNull();
                comp.savedEntity.quizBatches = [{ startTime: dayjs().subtract(1, 'minute') } as QuizBatch];
                comp['watchSavedQuizStart']();
                await fixture.whenStable();
                expect(hint()).toBeNull();
                expect(comp.saveBlockedReasons()).toEqual(['artemisApp.quizExercise.edit.editNotPossibleDuringQuiz']);
            });
        });

        it('sets the random order with a checkbox in the questions', async () => {
            await open();
            const checkbox = query<HTMLInputElement>('#field_randomizeQuestionOrder')!;
            expect(names([checkbox.closest('section')!.getAttribute('aria-labelledby')!])).toEqual(['questions']);
            expect(checkbox.checked).toBe(true);
            checkbox.click();
            await fixture.whenStable();
            expect(comp.quizExercise().randomizeQuestionOrder).toBe(false);
            expect(comp.pendingChangesCache()).toBe(true);
        });

        it('folds the competencies in the questions and sums them up', async () => {
            await open({ configured: true });
            expect(query('jhi-form-fold')).toBeNull();
            await changeMode();
            const fold = query('jhi-form-fold')!;
            expect(fold.hidden).toBe(true);
            comp.courseCompetenciesCount.set(3);
            await fixture.whenStable();
            expect(fold.hidden).toBe(false);
            expect(names([fold.closest('section')!.getAttribute('aria-labelledby')!])).toEqual(['questions']);
            expect((fixture.debugElement.query(By.directive(FormFoldComponent)).componentInstance as FormFoldComponent).summary()).toContain(
                'artemisApp.exercise.form.folds.linked',
            );
        });

        it('saves the difficulty and the score option the user picks', async () => {
            await open();
            const difficulty = fixture.debugElement.query(By.directive(DifficultyPickerComponent)).componentInstance as DifficultyPickerComponent;
            difficulty.setDifficulty(DifficultyLevel.HARD);
            expect(comp.quizExercise().difficulty).toBe(DifficultyLevel.HARD);
            expect(comp.pendingChangesCache()).toBe(true);
            const score = fixture.debugElement.query(By.directive(IncludedInOverallScorePickerComponent)).componentInstance as IncludedInOverallScorePickerComponent;
            expect(score.allowNotIncluded()).toBe(true);
            score.includedInOverallScoreChange.emit(IncludedInOverallScore.INCLUDED_AS_BONUS);
            expect(comp.quizExercise().includedInOverallScore).toBe(IncludedInOverallScore.INCLUDED_AS_BONUS);
        });

        it('shows the maximum score in the header of the grading', async () => {
            await open();
            const maxScore = query('[data-testid="quiz-max-score"]')!;
            expect(names([maxScore.closest('section')!.getAttribute('aria-labelledby')!])).toEqual(['grading']);
            expect(maxScore.closest('.form-section-actions')).not.toBeNull();
            expect(maxScore.textContent).toContain('10');
        });

        describe('with AI support', () => {
            beforeEach(() => (comp.hyperionEnabled = true));

            it('offers to generate questions in the header of the questions', async () => {
                await open();
                const generate = query<HTMLButtonElement>('[data-testid="quiz-generate-with-ai"]')!;
                expect(names([generate.closest('section')!.getAttribute('aria-labelledby')!])).toEqual(['questions']);
                expect(generate.closest('.form-section-actions')).not.toBeNull();
                generate.click();
                expect(comp.aiGenerationModalVisible).toBe(true);
            });

            it.each([{ exam: true }, { imported: true }])('does not offer it with %o', async (options) => {
                await open(options);
                expect(query('[data-testid="quiz-generate-with-ai"]')).toBeNull();
            });
        });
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
        expect(inTitleBar('h5')).not.toBeNull();
        expect(modeSwitch()).toBeNull();
        expect(controls().simpleMode()).toBe(false);
        expect(fixture.nativeElement.querySelector('#competencies')).toBeNull();
        expect(fixture.nativeElement.querySelector('#quizMode')).toBeNull();
        expect(fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.exercise.difficulty"]').closest('[hidden]')).toBeNull();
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
