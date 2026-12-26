import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, ActivatedRouteSnapshot, Router } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockComponent, MockProvider } from 'ng-mocks';
import { of } from 'rxjs';
import dayjs from 'dayjs/esm';
import { TumAetUiDatePickerComponent } from '@tumaet/ui-angular/date-picker';
import { QuizExerciseUpdateComponent } from 'app/quiz/manage/update/quiz-exercise-update.component';
import { QuizBatch, QuizExercise, QuizMode } from 'app/quiz/shared/entities/quiz-exercise.model';
import { MultipleChoiceQuestion } from 'app/quiz/shared/entities/multiple-choice-question.model';
import { AnswerOption } from 'app/quiz/shared/entities/answer-option.model';
import { Course } from 'app/course/shared/entities/course.model';
import { AlertService } from 'app/foundation/service/alert.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { DragAndDropQuestionUtil } from 'app/quiz/shared/service/drag-and-drop-question-util.service';
import { ShortAnswerQuestionUtil } from 'app/quiz/shared/service/short-answer-question-util.service';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { QuizQuestionListEditComponent } from 'app/quiz/manage/list-edit/quiz-question-list-edit.component';
import { QuizAiGenerationModalComponent } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation-modal.component';
import { MockRouter } from 'src/test/javascript/spec/helpers/mocks/mock-router';
import { MockTranslateService } from 'src/test/javascript/spec/helpers/mocks/service/mock-translate.service';

/** Renders the real template of the schedule section: the heavy children are replaced, the date fields are not. */
describe('QuizExerciseUpdateComponent schedule section', () => {
    let fixture: ComponentFixture<QuizExerciseUpdateComponent>;
    let comp: QuizExerciseUpdateComponent;
    const course = { id: 123 } as Course;

    const createExercise = (quizMode: QuizMode) => {
        const exercise = new QuizExercise(course, undefined);
        exercise.id = 456;
        exercise.title = 'test';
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

    const pickers = () => fixture.debugElement.queryAll(By.directive(TumAetUiDatePickerComponent)).map((element) => element.componentInstance as TumAetUiDatePickerComponent);
    const picker = (inputId: string) => pickers().find((candidate) => candidate.inputId() === inputId)!;
    const type = async (inputId: string, text: string) => {
        const input: HTMLInputElement = fixture.nativeElement.querySelector(`#${inputId}`);
        input.value = text;
        input.dispatchEvent(new Event('input'));
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    };
    const prepare = (quizMode: QuizMode, scheduleQuizStart = false, group = false) => {
        const exercise = createExercise(quizMode);
        if (group) {
            exercise.exerciseVariantGroup = { id: 7 } as QuizExercise['exerciseVariantGroup'];
        }
        comp.course = course;
        comp.quizState.set(exercise);
        comp.init();
        comp.scheduleQuizStart = scheduleQuizStart;
        comp.updateSchedule();
    };
    const open = async (quizMode: QuizMode, scheduleQuizStart = false, group = false) => {
        prepare(quizMode, scheduleQuizStart, group);
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
    };

    beforeEach(async () => {
        const snapshot = new ActivatedRouteSnapshot();
        snapshot.params = { courseId: String(course.id), exerciseId: '456' };
        snapshot.queryParams = {};
        vi.spyOn(snapshot, 'pathFromRoot', 'get').mockReturnValue([snapshot]);
        vi.spyOn(snapshot, 'routeConfig', 'get').mockReturnValue({ path: 'quiz-exercises/:exerciseId/edit' });

        await TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: { snapshot, params: of(snapshot.params), queryParams: of(snapshot.queryParams) } },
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
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should show the release and due date, but no start time, outside the synchronized mode', async () => {
        await open(QuizMode.INDIVIDUAL);

        expect(pickers().map((candidate) => candidate.inputId())).toEqual(['pick-releaseDate-input', 'pick-dueDate-input']);
    });

    it('should show the release date and, once scheduled, the start time in the synchronized mode', async () => {
        await open(QuizMode.SYNCHRONIZED);
        expect(pickers().map((candidate) => candidate.inputId())).toEqual(['pick-releaseDate-input']);

        await open(QuizMode.SYNCHRONIZED, true);
        expect(pickers().map((candidate) => candidate.inputId())).toEqual(['pick-releaseDate-input', 'quiz-batch-start-time-0']);
    });

    it('should write picked dates to the quiz and validate them', async () => {
        await open(QuizMode.INDIVIDUAL);
        const updateScheduleSpy = vi.spyOn(comp, 'updateSchedule');

        picker('pick-releaseDate-input').value.set(dayjs('2030-06-02T12:00:00'));
        expect(comp.quizExercise().releaseDate!.isSame(dayjs('2030-06-02T12:00:00'))).toBe(true);
        expect(updateScheduleSpy).toHaveBeenCalledOnce();

        picker('pick-dueDate-input').value.set(dayjs('2030-06-01T12:00:00'));
        fixture.detectChanges();

        expect(comp.quizExercise().dueDate!.isSame(dayjs('2030-06-01T12:00:00'))).toBe(true);
        expect(comp.quizExercise().dueDateError).toBe(true);
        expect(picker('pick-dueDate-input').invalid()).toBe(true);
        expect(fixture.nativeElement.textContent).toContain('artemisApp.quizExercise.dueDateError');
    });

    it('should show a start time that the server sent as an ISO string', async () => {
        const exercise = createExercise(QuizMode.SYNCHRONIZED);
        const batch = new QuizBatch();
        // the server sends the start time as a string, not as a dayjs object
        batch.startTime = '2030-06-02T10:00:00.000Z' as unknown as dayjs.Dayjs;
        exercise.quizBatches = [batch];
        comp.course = course;
        comp.quizState.set(exercise);
        comp.init();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        expect(dayjs.isDayjs(comp.quizExercise().quizBatches![0].startTime)).toBe(true);
        expect(picker('quiz-batch-start-time-0').value()!.isSame(dayjs('2030-06-02T10:00:00.000Z'))).toBe(true);
        expect(fixture.nativeElement.querySelector('#quiz-batch-start-time-0').value).not.toBe('');
    });

    it('should mark a start time before the release date invalid and explain it', async () => {
        await open(QuizMode.SYNCHRONIZED, true);
        picker('pick-releaseDate-input').value.set(dayjs('2030-06-02T12:00:00'));

        picker('quiz-batch-start-time-0').value.set(dayjs('2030-06-01T12:00:00'));
        fixture.detectChanges();

        expect(comp.quizExercise().quizBatches![0].startTime!.isSame(dayjs('2030-06-01T12:00:00'))).toBe(true);
        expect(picker('quiz-batch-start-time-0').invalid()).toBe(true);
        expect(fixture.nativeElement.textContent).toContain('artemisApp.quizExercise.startTimeErrorSynchronized');
        expect(comp.isSaveDisabled()).toBe(true);
    });

    it('should keep the fields editable and show no notice while the quiz is not in a variant group', async () => {
        await open(QuizMode.INDIVIDUAL);

        expect(picker('pick-releaseDate-input').disabled()).toBe(false);
        expect(picker('pick-dueDate-input').disabled()).toBe(false);
        expect(fixture.nativeElement.querySelector('[data-testid="exercise-group-date-notice"]')).toBeNull();
    });

    it('should lock the dates and offer to edit the group while the quiz is in a variant group', async () => {
        await open(QuizMode.INDIVIDUAL, false, true);

        expect(picker('pick-releaseDate-input').disabled()).toBe(true);
        expect(picker('pick-dueDate-input').disabled()).toBe(true);
        expect(fixture.nativeElement.querySelector('[data-testid="exercise-group-date-notice"]')).not.toBeNull();
    });

    it('keeps a saved batch clean when opening the quiz and reverting a start time change', () => {
        const exercise = createExercise(QuizMode.SYNCHRONIZED);
        const startTime = dayjs().add(1, 'day');
        exercise.quizBatches = [{ id: 1, startTime } as QuizBatch];
        comp.course = course;
        comp.quizState.set(exercise);
        comp.init();

        expect(comp.pendingChanges()).toBe(false);
        const batch = comp.quizExercise().quizBatches![0];
        comp.onBatchStartTimeChange(batch, startTime.add(1, 'hour'));
        expect(comp.pendingChanges()).toBe(true);
        comp.onBatchStartTimeChange(batch, startTime);
        expect(comp.pendingChanges()).toBe(false);
    });

    it('reports a missing quiz title even when the title property is absent', () => {
        const exercise = createExercise(QuizMode.SYNCHRONIZED);
        exercise.title = undefined;
        comp.quizState.set(exercise);
        expect(comp.quizIsValid()).toBe(false);
        expect(comp.invalidReasons().some((reason) => reason.field?.elementId === 'field_title')).toBe(true);
    });

    describe('join mode', () => {
        const options = () => Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('#quizMode button'));
        const selected = () => options().map((option) => option.getAttribute('aria-pressed'));

        it('offers the three modes and shows the one of the quiz without changing it', async () => {
            prepare(QuizMode.BATCHED);
            const updateSchedule = vi.spyOn(comp, 'updateSchedule');
            const onQuizModeChange = vi.spyOn(comp, 'onQuizModeChange');
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();

            expect(options().map((option) => option.textContent!.trim())).toEqual([
                'artemisApp.quizExercise.quizMode.synchronized',
                'artemisApp.quizExercise.quizMode.batched',
                'artemisApp.quizExercise.quizMode.individual',
            ]);
            expect(selected()).toEqual(['false', 'true', 'false']);
            expect(onQuizModeChange).not.toHaveBeenCalled();
            expect(updateSchedule).not.toHaveBeenCalled();
            expect(comp.pendingChanges()).toBe(false);
        });

        it('changes the mode only when the user picks another one', async () => {
            await open(QuizMode.INDIVIDUAL);
            const updateSchedule = vi.spyOn(comp, 'updateSchedule');
            options()[2].click();
            expect(updateSchedule).not.toHaveBeenCalled();

            options()[0].click();
            await fixture.whenStable();

            expect(comp.quizExercise().quizMode).toBe(QuizMode.SYNCHRONIZED);
            expect(updateSchedule).toHaveBeenCalledOnce();
            expect(selected()).toEqual(['true', 'false', 'false']);
            expect(pickers().map((candidate) => candidate.inputId())).toEqual(['pick-releaseDate-input']);
        });

        it.each([
            { scheduled: false, batches: 0 },
            { scheduled: true, batches: 1 },
        ])('keeps the duration and hides the due date for a joint start (scheduled: $scheduled)', async ({ scheduled, batches }) => {
            await open(QuizMode.INDIVIDUAL, scheduled);
            comp.quizExercise().dueDate = dayjs('2030-06-02T12:00:00');
            options()[0].click();
            await fixture.whenStable();

            expect(comp.quizExercise().duration).toBe(600);
            expect(comp.duration).toEqual({ hours: 0, minutes: 10, seconds: 0 });
            fixture.detectChanges();
            // The server sets the due date of such a quiz, and one batch holds its start time.
            expect(picker('pick-dueDate-input')).toBeUndefined();
            expect(comp.quizExercise().quizBatches).toHaveLength(batches);
        });

        it('keeps the duration, the start time and the due date between the other modes', async () => {
            await open(QuizMode.SYNCHRONIZED, true);
            const [batch] = comp.quizExercise().quizBatches!;
            batch.startTime = dayjs('2030-06-02T12:00:00');
            options()[1].click();
            await fixture.whenStable();
            expect(comp.quizExercise().quizMode).toBe(QuizMode.BATCHED);
            expect(comp.quizExercise().quizBatches).toEqual([batch]);

            comp.onDueDateChange(dayjs('2030-07-02T12:00:00'));
            options()[2].click();
            await fixture.whenStable();
            expect(comp.quizExercise().quizMode).toBe(QuizMode.INDIVIDUAL);
            expect(comp.quizExercise().dueDate!.isSame(dayjs('2030-07-02T12:00:00'))).toBe(true);
            expect(comp.quizExercise().quizBatches).toEqual([batch]);
            expect(comp.quizExercise().duration).toBe(600);
        });

        describe('dates of the mode that is not chosen', () => {
            const releaseDate = dayjs('2030-06-01T12:00:00');
            const startTime = dayjs('2030-06-02T12:00:00');
            const dueDate = dayjs('2030-07-02T12:00:00');
            const [together, inBatches, individually] = [0, 1, 2];
            const pick = async (mode: number) => {
                options()[mode].click();
                await fixture.whenStable();
                fixture.detectChanges();
            };
            const openForSaving = async (kind: 'create' | 'edit' | 'import') => {
                const exercise = createExercise(QuizMode.SYNCHRONIZED);
                if (kind === 'create') {
                    exercise.id = undefined;
                }
                comp.isImport.set(kind === 'import');
                comp.course = course;
                comp.quizState.set(exercise);
                comp.init();
                fixture.detectChanges();
                await fixture.whenStable();
                Object.assign(comp.quizQuestionListEditComponent(), { fileMap: new Map() });
                comp.scheduleQuizStart = true;
                comp.onReleaseDateChange(releaseDate);
                comp.onBatchStartTimeChange(comp.quizExercise().quizBatches![0], startTime);
                await fixture.whenStable();
                fixture.detectChanges();
            };
            const sent = async (kind: 'create' | 'edit' | 'import') => {
                comp.save();
                const request = TestBed.inject(HttpTestingController).expectOne(({ method }) => method === (kind === 'edit' ? 'PUT' : 'POST'));
                return JSON.parse(await ((request.request.body as FormData).get('exercise') as Blob).text());
            };

            it.each([
                ['create', inBatches, QuizMode.BATCHED],
                ['create', individually, QuizMode.INDIVIDUAL],
                ['edit', inBatches, QuizMode.BATCHED],
                ['edit', individually, QuizMode.INDIVIDUAL],
                ['import', inBatches, QuizMode.BATCHED],
                ['import', individually, QuizMode.INDIVIDUAL],
            ] as const)('does not send the start time with another mode (%s, option %s)', async (kind, mode, quizMode) => {
                await openForSaving(kind);
                await pick(mode);
                expect(await sent(kind)).toMatchObject({ quizMode, quizBatches: [] });
                expect(comp.quizExercise().quizBatches).toEqual([expect.objectContaining({ startTime })]);
            });

            it.each(['create', 'edit', 'import'] as const)('brings the start time back with the joint start and sends it then (%s)', async (kind) => {
                await openForSaving(kind);
                await pick(inBatches);
                await pick(individually);
                await pick(together);
                expect(picker('quiz-batch-start-time-0').value()!.isSame(startTime)).toBe(true);
                const { quizMode, quizBatches } = await sent(kind);
                expect(quizMode).toBe(QuizMode.SYNCHRONIZED);
                expect(quizBatches).toEqual([{ startTime: startTime.toJSON() }]);
            });

            it.each(['create', 'edit', 'import'] as const)('does not check the start time with another mode (%s)', async (kind) => {
                await openForSaving(kind);
                comp.onReleaseDateChange(startTime.add(1, 'day'));
                expect(comp.isSaveDisabled()).toBe(true);

                await pick(inBatches);
                expect(comp.saveBlockedReasons()).toEqual([]);
                expect(comp.isSaveDisabled()).toBe(false);
                expect((await sent(kind)).quizMode).toBe(QuizMode.BATCHED);

                await pick(together);
                expect(comp.hasErrorInQuizBatches()).toBe(true);
            });

            const openSaved = async (quizMode: QuizMode) => {
                const exercise = createExercise(quizMode);
                exercise.releaseDate = releaseDate;
                exercise.dueDate = dueDate;
                comp.course = course;
                comp.quizState.set(exercise);
                comp.init();
                fixture.detectChanges();
                await fixture.whenStable();
                Object.assign(comp.quizQuestionListEditComponent(), { fileMap: new Map() });
            };

            it.each(['create', 'edit', 'import'] as const)('keeps the due date for the way back, but does not send it for a joint start (%s)', async (kind) => {
                await openForSaving(kind);
                await pick(individually);
                comp.onDueDateChange(dueDate);
                await pick(together);
                expect(picker('pick-dueDate-input')).toBeUndefined();
                expect(await sent(kind)).not.toHaveProperty('dueDate');

                await pick(inBatches);
                expect(picker('pick-dueDate-input').value()!.isSame(dueDate)).toBe(true);
                expect((await sent(kind)).dueDate).toBe(dueDate.toJSON());
            });

            it('brings a saved due date back without a change to save', async () => {
                await openSaved(QuizMode.INDIVIDUAL);
                await pick(together);
                expect(comp.pendingChanges()).toBe(true);
                await pick(individually);
                expect(picker('pick-dueDate-input').value()!.isSame(dueDate)).toBe(true);
                expect(comp.pendingChanges()).toBe(false);
            });

            it('does not offer the due date that the server calculated for a joint start', async () => {
                await openSaved(QuizMode.SYNCHRONIZED);
                expect(comp.pendingChanges()).toBe(false);
                await pick(individually);
                expect(picker('pick-dueDate-input').value()).toBeUndefined();
                expect(await sent('edit')).not.toHaveProperty('dueDate');
            });

            it('does not offer the calculated due date after saving either', async () => {
                await openForSaving('edit');
                comp.save();
                const { id, title, duration, quizMode } = comp.quizExercise();
                TestBed.inject(HttpTestingController)
                    .expectOne(({ method }) => method === 'PUT')
                    .flush({ id, title, duration, quizMode, quizQuestions: [], dueDate: dueDate.toJSON() });
                await pick(individually);
                expect(picker('pick-dueDate-input').value()).toBeUndefined();
            });

            it('does not check the due date for a joint start', async () => {
                await openSaved(QuizMode.INDIVIDUAL);
                comp.onReleaseDateChange(dueDate.add(1, 'day'));
                expect(comp.isSaveDisabled()).toBe(true);
                await pick(together);
                expect(comp.saveBlockedReasons()).toEqual([]);
                expect(comp.isSaveDisabled()).toBe(false);
                await pick(individually);
                expect(comp.quizExercise().dueDateError).toBe(true);
            });

            it('checks and sends a saved batch', async () => {
                await openForSaving('edit');
                comp.quizExercise().quizBatches = [Object.assign(new QuizBatch(), { id: 7, startTime })];
                await pick(inBatches);
                expect((await sent('edit')).quizBatches).toEqual([{ id: 7, startTime: startTime.toJSON() }]);
                comp.onReleaseDateChange(startTime.add(1, 'day'));
                expect(comp.hasErrorInQuizBatches()).toBe(true);
            });
        });

        it('is named by its label', async () => {
            await open(QuizMode.INDIVIDUAL);
            const group = fixture.nativeElement.querySelector('#quizMode') as HTMLElement;
            expect(fixture.nativeElement.querySelector(`#${group.getAttribute('aria-labelledby')}`).textContent).toContain('artemisApp.quizExercise.quizMode.title');
        });
    });

    describe('mark of the schedule', () => {
        const isEmpty = () => comp.formSections().find((section) => section.title.endsWith('.schedule'))!.empty;

        it('is only there while a date is set', async () => {
            // The form suggests a release date.
            await open(QuizMode.INDIVIDUAL);
            expect(isEmpty()).toBe(false);
            picker('pick-releaseDate-input').value.set(undefined);
            await fixture.whenStable();
            expect(isEmpty()).toBe(true);

            picker('pick-dueDate-input').value.set(dayjs('2030-06-03T12:00:00'));
            await fixture.whenStable();
            expect(isEmpty()).toBe(false);
        });

        it('counts the start time of a synchronized quiz', async () => {
            await open(QuizMode.SYNCHRONIZED, true);
            picker('pick-releaseDate-input').value.set(undefined);
            await fixture.whenStable();
            expect(isEmpty()).toBe(true);
            picker('quiz-batch-start-time-0').value.set(dayjs('2030-06-02T12:00:00'));
            await fixture.whenStable();
            expect(isEmpty()).toBe(false);
        });

        it('leaves out the dates that the chosen mode does not show', async () => {
            const pick = async (mode: number) => {
                fixture.nativeElement.querySelectorAll('#quizMode button')[mode].click();
                await fixture.whenStable();
                fixture.detectChanges();
            };
            await open(QuizMode.SYNCHRONIZED, true);
            picker('pick-releaseDate-input').value.set(undefined);
            picker('quiz-batch-start-time-0').value.set(dayjs('2030-06-02T12:00:00'));
            await fixture.whenStable();
            expect(isEmpty()).toBe(false);

            // The start time stays in the quiz for the way back, but has no field.
            await pick(2);
            expect(comp.quizExercise().quizBatches![0].startTime).toBeDefined();
            expect(isEmpty()).toBe(true);
            picker('pick-dueDate-input').value.set(dayjs('2030-06-03T12:00:00'));
            await fixture.whenStable();
            expect(isEmpty()).toBe(false);

            comp.quizExercise().quizBatches = [];
            comp.scheduleQuizStart = false;
            await pick(0);
            expect(picker('pick-dueDate-input')).toBeUndefined();
            expect(isEmpty()).toBe(true);
        });
    });

    describe('section and field to correct', () => {
        const invalidSections = () =>
            comp
                .formSections()
                .filter((section) => !section.valid)
                .map((section) => section.title.split('.').at(-1));
        const hintLabel = () => (fixture.nativeElement.querySelector('[data-testid="form-footer-hint"] button') as HTMLElement | null)?.textContent;

        it('marks the schedule for an invalid due date and names it', async () => {
            await open(QuizMode.INDIVIDUAL);
            expect(invalidSections()).toEqual([]);
            picker('pick-releaseDate-input').value.set(dayjs('2030-06-02T12:00:00'));
            picker('pick-dueDate-input').value.set(dayjs('2030-06-01T12:00:00'));
            await fixture.whenStable();
            expect(invalidSections()).toEqual(['schedule']);
            expect(hintLabel()).toContain('artemisApp.exercise.dueDate');
        });

        it('marks the schedule for an invalid start time and names it', async () => {
            await open(QuizMode.SYNCHRONIZED, true);
            picker('pick-releaseDate-input').value.set(dayjs('2030-06-02T12:00:00'));
            picker('quiz-batch-start-time-0').value.set(dayjs('2030-06-01T12:00:00'));
            await fixture.whenStable();
            expect(invalidSections()).toEqual(['schedule']);
            expect(hintLabel()).toContain('artemisApp.quizExercise.startTime');
        });

        it('asks for the start time of a scheduled joint start and blocks saving without it', async () => {
            const missing = 'artemisApp.quizExercise.startTimeMissing';
            await open(QuizMode.SYNCHRONIZED);
            comp.quizExercise().title = 'changed';
            // A release date in the future must not turn the missing time into a wrong one.
            picker('pick-releaseDate-input').value.set(dayjs('2030-06-01T12:00:00'));
            await fixture.whenStable();
            expect(comp.isSaveDisabled()).toBe(false);

            comp.scheduleQuizStart = true;
            comp.updateSchedule();
            await fixture.whenStable();
            fixture.detectChanges();
            expect(comp.isSaveDisabled()).toBe(true);
            expect(comp.saveBlockedReasons()).toEqual([missing]);
            expect(comp.invalidReasons()).toEqual([
                { translateKey: missing, translateValues: {}, field: { labelKey: 'artemisApp.quizExercise.startTime', elementId: 'quiz-batch-start-time-0' } },
            ]);
            expect(invalidSections()).toEqual(['schedule']);
            expect(hintLabel()).toContain('artemisApp.quizExercise.startTime');

            picker('quiz-batch-start-time-0').value.set(dayjs('2030-06-02T12:00:00'));
            await fixture.whenStable();
            expect(comp.isSaveDisabled()).toBe(false);
            expect(comp.saveBlockedReasons()).toEqual([]);
        });

        it.each([
            { otherwise: 'the start is not scheduled any more', change: () => (comp.scheduleQuizStart = false) },
            { otherwise: 'students join in batches', change: () => (comp.quizExercise().quizMode = QuizMode.BATCHED) },
            { otherwise: 'the quiz is part of an exam', change: () => comp.isExamMode.set(true) },
        ])('does not ask for a start time when $otherwise', async ({ change }) => {
            await open(QuizMode.SYNCHRONIZED, true);
            comp.quizExercise().title = 'changed';
            comp.updateSchedule();
            expect(comp.isSaveDisabled()).toBe(true);

            change();
            comp.updateSchedule();
            expect(comp.isSaveDisabled()).toBe(false);
            expect(comp.saveBlockedReasons()).toEqual([]);
        });

        it('leads to the schedule for a batch without a field on the page', async () => {
            await open(QuizMode.BATCHED);
            const savedBatch = Object.assign(new QuizBatch(), { id: 7, startTime: dayjs('2020-06-01T12:00:00') });
            comp.quizExercise().quizBatches = [savedBatch];
            comp.updateSchedule();
            await fixture.whenStable();
            expect(invalidSections()).toEqual(['schedule']);
            expect(hintLabel()).toContain('artemisApp.exercise.form.sections.schedule');
        });

        it('names every date that is not a date, the topmost first, and gives the reason once', async () => {
            await open(QuizMode.INDIVIDUAL);
            await type('pick-dueDate-input', 'not a date');
            expect(invalidSections()).toEqual(['schedule']);
            expect(hintLabel()).toContain('artemisApp.exercise.dueDate');

            await type('pick-releaseDate-input', 'not a date');
            expect(hintLabel()).toContain('artemisApp.quizExercise.releaseDate');
            expect(fixture.nativeElement.querySelector('[data-testid="form-footer-hint"]').textContent).toContain('fieldsToCorrect');
            expect(comp.saveBlockedReasons()).toHaveLength(1);
        });
    });

    describe('text that is not a date', () => {
        it('should block saving and explain why while a date field holds such text', async () => {
            await open(QuizMode.INDIVIDUAL);
            comp.savedEntity = new QuizExercise(undefined, undefined);
            comp.updateSchedule();
            expect(comp.hasInvalidDateText()).toBe(false);
            const releaseDate = comp.quizExercise().releaseDate;

            await type('pick-releaseDate-input', 'not a date');

            expect(comp.hasInvalidDateText()).toBe(true);
            expect(comp.isSaveDisabled()).toBe(true);
            expect(comp.saveBlockedReasons().some((reason) => reason.includes('entity.dateMissingOrNotValidGeneric'))).toBe(true);
            // the picker keeps the last valid date, which is why saving has to be blocked
            expect(comp.quizExercise().releaseDate).toBe(releaseDate);

            await type('pick-releaseDate-input', '');

            expect(comp.hasInvalidDateText()).toBe(false);
            expect(comp.saveBlockedReasons().some((reason) => reason.includes('entity.dateMissingOrNotValidGeneric'))).toBe(false);
        });

        it('should not count an external date error as text that is not a date', async () => {
            await open(QuizMode.INDIVIDUAL);

            picker('pick-releaseDate-input').value.set(dayjs('2030-06-02T12:00:00'));
            picker('pick-dueDate-input').value.set(dayjs('2030-06-01T12:00:00'));
            fixture.detectChanges();

            expect(picker('pick-dueDate-input').invalid()).toBe(true);
            expect(comp.hasInvalidDateText()).toBe(false);
        });

        it('should forget invalid text once its field is gone', async () => {
            await open(QuizMode.INDIVIDUAL);
            await type('pick-dueDate-input', 'not a date');
            expect(comp.hasInvalidDateText()).toBe(true);

            comp.quizExercise().quizMode = QuizMode.SYNCHRONIZED;
            comp.updateSchedule();
            fixture.detectChanges();

            expect(comp.hasInvalidDateText()).toBe(false);
        });
    });
});
