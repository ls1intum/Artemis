import { Component, input, output } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { MockProvider } from 'ng-mocks';
import { TranslateService } from '@ngx-translate/core';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, vi } from 'vitest';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { ExerciseActionsComponent } from 'app/course/manage/exercises/exercise-row/exercise-actions.component';
import { ActionItem } from 'app/exercise/exercise-action-bar/exercise-action-bar.model';
import { Exercise, ExerciseMode, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { QuizExercise, QuizMode, QuizStatus } from 'app/quiz/shared/entities/quiz-exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ExerciseGenerationCapabilities } from 'app/openapi/model/exercise-generation-capabilities';
import { TextExerciseApi } from 'app/openapi/api/text-exercise-api';
import { FileUploadExerciseService } from 'app/fileupload/manage/services/file-upload-exercise.service';
import { QuizExerciseService } from 'app/quiz/manage/service/quiz-exercise.service';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { ModelingExerciseApi } from 'app/openapi/api/modeling-exercise-api';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { MockFeatureToggleService } from 'test/helpers/mocks/service/mock-feature-toggle.service';
import { MODULE_FEATURE_HYPERION, MODULE_FEATURE_HYPERION_EXERCISE_GENERATION, PROFILE_LOCALCI } from 'app/app.constants';
import { GenerationCapabilityRequestsService } from 'app/hyperion/exercise-generation/generation-capability-requests.service';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { QuizExerciseDeletionApi } from 'app/openapi/api/quiz-exercise-deletion-api';
import { EntityDeletionStatus, EntityDeletionType } from 'app/shared-ui/delete-dialog/entity-deletion-progress.model';
import { EntityDeletionService } from 'app/shared-ui/delete-dialog/service/entity-deletion.service';
import { MockEntityDeletionService } from 'test/helpers/mocks/service/mock-entity-deletion.service';
import { QuizExerciseLifecycleService } from 'app/quiz/manage/lifecyle-buttons/quiz-exercise-lifecycle.service';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';

@Component({ selector: 'jhi-quiz-exercise-lifecycle-buttons', template: '' })
class QuizLifecycleButtonsStubComponent {
    quizExercise = input.required<QuizExercise>();
    variant = input<'solid' | 'outlined'>('solid');
    batchesOnly = input(false);
    loadOne = output<number>();
    handleNewQuizExercise = output<QuizExercise>();
}

// The collapsing behavior itself is covered by exercise-action-bar.component.spec.ts; this spec only builds the items.
@Component({ selector: 'jhi-exercise-action-bar', template: '<ng-content select="[actionBarReserved]" />' })
class ExerciseActionBarStubComponent {
    items = input.required<ActionItem[]>();
    hasReservedContent = input(false);
    keepPriorityIds = input<string[]>([]);
    columnMinWidthChange = output<number>();
}

describe('ExerciseActionsComponent', () => {
    let fixture: ComponentFixture<ExerciseActionsComponent>;
    let component: ExerciseActionsComponent;
    let exerciseService: ExerciseService;
    let eventManager: EventManager;
    let textExerciseApi: TextExerciseApi;
    let fileUploadExerciseService: FileUploadExerciseService;
    let quizExerciseService: QuizExerciseService;
    let programmingExerciseService: ProgrammingExerciseService;
    let modelingExerciseApi: ModelingExerciseApi;

    const course = { id: 1, title: 'Course', testCourse: false } as Course;

    const textExercise = (overrides?: Partial<Exercise>): Exercise => ({ id: 1, type: ExerciseType.TEXT, title: 'Text', ...overrides }) as Exercise;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExerciseActionsComponent],
            providers: [
                { provide: EntityDeletionService, useClass: MockEntityDeletionService },
                provideRouter([]),
                { provide: TranslateService, useClass: MockTranslateService },
                MockProvider(ExerciseService),
                MockProvider(AlertService),
                EventManager,
                MockProvider(TextExerciseApi),
                MockProvider(FileUploadExerciseService),
                MockProvider(QuizExerciseService),
                MockProvider(QuizExerciseLifecycleService),
                MockProvider(ProgrammingExerciseService),
                MockProvider(ModelingExerciseApi),
                MockProvider(DeleteDialogService),
                { provide: ProfileService, useClass: MockProfileService },
                { provide: FeatureToggleService, useClass: MockFeatureToggleService },
                { provide: GenerationCapabilityRequestsService, useValue: { describe: vi.fn(() => of({ canCreateVariant: true })) } },
            ],
        })
            .overrideComponent(ExerciseActionsComponent, {
                set: { imports: [ExerciseActionBarStubComponent, QuizLifecycleButtonsStubComponent] },
            })
            .compileComponents();

        fixture = TestBed.createComponent(ExerciseActionsComponent);
        component = fixture.componentInstance;
        exerciseService = TestBed.inject(ExerciseService);
        eventManager = TestBed.inject(EventManager);
        textExerciseApi = TestBed.inject(TextExerciseApi);
        fileUploadExerciseService = TestBed.inject(FileUploadExerciseService);
        quizExerciseService = TestBed.inject(QuizExerciseService);
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
        modelingExerciseApi = TestBed.inject(ModelingExerciseApi);

        vi.spyOn(exerciseService, 'getDeletionSummary').mockReturnValue(of([]));

        fixture.componentRef.setInput('exercise', textExercise());
        fixture.componentRef.setInput('courseId', 1);
        fixture.componentRef.setInput('course', course);
    });

    afterEach(() => vi.restoreAllMocks());

    describe('on-demand AI variant preflight', () => {
        const programming = () => {
            const exercise = new ProgrammingExercise(course, undefined);
            exercise.id = 5;
            exercise.isAtLeastEditor = true;
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            exercise.projectType = ProjectType.PLAIN_GRADLE;
            return exercise;
        };
        const action = () => component.mainActions().find((item) => item.id === 'create-variant-ai');
        let requests: GenerationCapabilityRequestsService;
        let warning: ReturnType<typeof vi.spyOn>;

        beforeEach(() => {
            fixture.destroy();
            vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockImplementation(
                (feature) => feature === MODULE_FEATURE_HYPERION || feature === MODULE_FEATURE_HYPERION_EXERCISE_GENERATION,
            );
            fixture = TestBed.createComponent(ExerciseActionsComponent);
            component = fixture.componentInstance;
            fixture.componentRef.setInput('exercise', programming());
            fixture.componentRef.setInput('courseId', 1);
            fixture.componentRef.setInput('course', course);
            requests = TestBed.inject(GenerationCapabilityRequestsService);
            warning = vi.spyOn(TestBed.inject(AlertService), 'warning');
        });

        it('renders rows without requests and leaves quiz variants synchronous', () => {
            TestBed.tick();
            expect(action()).toBeDefined();
            expect(requests.describe).not.toHaveBeenCalled();
            fixture.componentRef.setInput('exercise', { id: 8, type: ExerciseType.QUIZ, isAtLeastEditor: true } as QuizExercise);
            action()!.onClick!();
            expect(component['aiVariantModalVisible']()).toBe(true);
            expect(requests.describe).not.toHaveBeenCalled();
        });

        it('checks once on click, ignores rapid clicks, and opens only after approval', () => {
            const response = new Subject<ExerciseGenerationCapabilities>();
            vi.mocked(requests.describe).mockReturnValue(response);
            const originalAction = action()!;
            originalAction.onClick!();
            originalAction.onClick!();
            expect(requests.describe).toHaveBeenCalledExactlyOnceWith(5);
            expect(action()!.disabled).toBe(true);
            expect(component.mainActions().find((item) => item.id === 'edit')!.disabled).not.toBe(true);
            expect(component['aiVariantModalVisible']()).toBe(false);
            response.next({ canCreateVariant: true });
            expect(component['aiVariantModalVisible']()).toBe(true);
            expect(action()!.disabled).not.toBe(true);
            originalAction.onClick!();
            expect(requests.describe).toHaveBeenCalledTimes(1);
            expect(warning).not.toHaveBeenCalled();
        });

        it.each(['denied', 'error'])('keeps the wizard closed and clears pending when the preflight is %s', (outcome) => {
            vi.mocked(requests.describe).mockReturnValue(
                outcome === 'denied' ? of({ canCreateVariant: false, restriction: 'generationHarnessUnsupported' }) : throwError(() => new HttpErrorResponse({ status: 503 })),
            );
            action()!.onClick!();
            expect(requests.describe).toHaveBeenCalledExactlyOnceWith(5);
            expect(component['aiVariantModalVisible']()).toBe(false);
            expect(action()!.disabled).not.toBe(true);
            expect(warning).toHaveBeenCalledExactlyOnceWith(`artemisApp.hyperion.generation.blocker.${outcome === 'denied' ? 'harnessUnsupported' : 'capabilitiesUnavailable'}`);
        });

        it('does not open a different row after its input changes during the request', () => {
            const response = new Subject<ExerciseGenerationCapabilities>();
            vi.mocked(requests.describe).mockReturnValue(response);
            action()!.onClick!();
            fixture.componentRef.setInput('exercise', { ...programming(), id: 9 });
            response.next({ canCreateVariant: true });
            expect(component['aiVariantModalVisible']()).toBe(false);
            expect(action()!.disabled).not.toBe(true);
            expect(warning).not.toHaveBeenCalled();
        });

        it('unsubscribes on destruction without opening a wizard', () => {
            const response = new Subject<ExerciseGenerationCapabilities>();
            vi.mocked(requests.describe).mockReturnValue(response);
            action()!.onClick!();
            fixture.destroy();
            response.next({ canCreateVariant: true });
            expect(component['aiVariantModalVisible']()).toBe(false);
            expect(warning).not.toHaveBeenCalled();
        });

        it.each([
            [ProgrammingLanguage.PYTHON, undefined],
            [ProgrammingLanguage.C, ProjectType.GCC],
            [ProgrammingLanguage.OCAML, undefined],
        ] as const)('offers %s variants to editors without a capability request on render', (language, projectType) => {
            const exercise = programming();
            exercise.programmingLanguage = language;
            exercise.projectType = projectType;
            fixture.componentRef.setInput('exercise', exercise);
            expect(action()).toBeDefined();
            expect(requests.describe).not.toHaveBeenCalled();
            action()!.onClick!();
            expect(requests.describe).toHaveBeenCalledExactlyOnceWith(exercise.id);
        });

        it('keeps authorization and project prefilters without capability requests', () => {
            const unauthorized = programming();
            unauthorized.isAtLeastEditor = false;
            fixture.componentRef.setInput('exercise', unauthorized);
            expect(action()).toBeUndefined();
            const unsupported = programming();
            unsupported.programmingLanguage = ProgrammingLanguage.C;
            unsupported.projectType = ProjectType.FACT;
            fixture.componentRef.setInput('exercise', unsupported);
            expect(action()).toBeUndefined();
            expect(requests.describe).not.toHaveBeenCalled();
        });
    });

    describe('mainActions', () => {
        it('offers the AI variant action for programming exercises only when Hyperion is enabled', () => {
            const programming = textExercise({ id: 5, type: ExerciseType.PROGRAMMING, isAtLeastEditor: true });
            Object.assign(programming, { programmingLanguage: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_GRADLE });
            fixture.componentRef.setInput('exercise', programming);
            expect(component.mainActions().map((a) => a.id)).not.toContain('create-variant-ai');

            vi.spyOn(TestBed.inject(ProfileService), 'isModuleFeatureActive').mockImplementation(
                (feature) => feature === MODULE_FEATURE_HYPERION || feature === MODULE_FEATURE_HYPERION_EXERCISE_GENERATION,
            );
            const hyperionFixture = TestBed.createComponent(ExerciseActionsComponent);
            hyperionFixture.componentRef.setInput('exercise', programming);
            hyperionFixture.componentRef.setInput('courseId', 1);
            hyperionFixture.componentRef.setInput('course', course);
            TestBed.tick();
            expect(TestBed.inject(GenerationCapabilityRequestsService).describe).not.toHaveBeenCalled();
            const variantAction = hyperionFixture.componentInstance.mainActions().find((a) => a.id === 'create-variant-ai');
            expect(variantAction).toBeDefined();
            variantAction!.onClick!();
            expect(TestBed.inject(GenerationCapabilityRequestsService).describe).toHaveBeenCalledExactlyOnceWith(5);
            expect(hyperionFixture.componentInstance['aiVariantModalVisible']()).toBe(true);

            hyperionFixture.componentRef.setInput('exercise', textExercise({ id: 5, type: ExerciseType.PROGRAMMING, isAtLeastEditor: false }));
            expect(hyperionFixture.componentInstance.mainActions().map((a) => a.id)).not.toContain('create-variant-ai');
        });

        it('includes teams only for team exercises', () => {
            fixture.componentRef.setInput('exercise', textExercise({ mode: ExerciseMode.TEAM }));
            expect(component.mainActions().map((a) => a.id)).toContain('teams');

            fixture.componentRef.setInput('exercise', textExercise({ mode: ExerciseMode.INDIVIDUAL }));
            expect(component.mainActions().map((a) => a.id)).not.toContain('teams');
        });

        it('always includes participations, which also hold the scores', () => {
            const ids = component.mainActions().map((a) => a.id);
            expect(ids).toContain('participations');
            expect(ids).not.toContain('scores');
        });

        it('adds quiz-specific actions', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, isAtLeastInstructor: true, quizEnded: true } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            const ids = component.mainActions().map((a) => a.id);
            expect(ids).toEqual(expect.arrayContaining(['statistics', 'preview', 'solution']));
        });

        it.each([
            [true, 're-evaluate'],
            [false, 'edit'],
        ])('opens the right page when an instructor edits a quiz (ended: %s)', (quizEnded, page) => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, isAtLeastEditor: true, isAtLeastInstructor: true, quizEnded, isEditable: !quizEnded } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            const edits = component.mainActions().filter((a) => a.labelKey === 'entity.action.edit');
            expect(edits).toHaveLength(1);
            expect(edits[0].disabled).toBeUndefined();
            expect(edits[0].disabledTooltip).toBeUndefined();
            expect(edits[0].link?.at(-1)).toBe(page);
        });

        it('adds example submissions for modeling and text exercises with editor rights', () => {
            fixture.componentRef.setInput('exercise', textExercise({ type: ExerciseType.MODELING, isAtLeastEditor: true }));
            expect(component.mainActions().map((a) => a.id)).toContain('examples');

            fixture.componentRef.setInput('exercise', textExercise({ type: ExerciseType.PROGRAMMING, isAtLeastEditor: true }));
            expect(component.mainActions().map((a) => a.id)).not.toContain('examples');
        });

        it('hides example submissions from tutors but shows them to editors', () => {
            for (const type of [ExerciseType.TEXT, ExerciseType.MODELING]) {
                fixture.componentRef.setInput('exercise', textExercise({ type, isAtLeastEditor: false }));
                expect(component.mainActions().map((a) => a.id)).not.toContain('examples');

                fixture.componentRef.setInput('exercise', textExercise({ type, isAtLeastEditor: true }));
                expect(component.mainActions().map((a) => a.id)).toContain('examples');
            }
        });

        it('adds edit-in-editor only for programming exercises with editor rights', () => {
            fixture.componentRef.setInput('exercise', textExercise({ type: ExerciseType.PROGRAMMING, isAtLeastEditor: true }));
            expect(component.mainActions().map((a) => a.id)).toContain('edit-in-editor');

            fixture.componentRef.setInput('exercise', textExercise({ type: ExerciseType.PROGRAMMING, isAtLeastEditor: false }));
            expect(component.mainActions().map((a) => a.id)).not.toContain('edit-in-editor');
        });

        it('adds a plain edit action for non-quiz exercises with editor rights', () => {
            fixture.componentRef.setInput('exercise', textExercise({ isAtLeastEditor: true }));
            const edit = component.mainActions().find((a) => a.id === 'edit');
            expect(edit).toBeDefined();
            expect(edit?.disabled).toBeUndefined();
        });

        it('omits edit when lacking editor rights', () => {
            fixture.componentRef.setInput('exercise', textExercise({ isAtLeastEditor: false }));
            expect(component.mainActions().map((a) => a.id)).not.toContain('edit');
        });

        it('disables edit for editors when the quiz has ended', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, isAtLeastEditor: true, quizEnded: true, isEditable: true } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            const edit = component.mainActions().find((a) => a.id === 'edit');
            expect(edit?.disabled).toBe(true);
            expect(edit?.disabledTooltip).toBe('artemisApp.quizExercise.edit.editNotPossibleAfterEnd');
        });

        it('disables edit for an active quiz that is not editable', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, isAtLeastEditor: true, quizEnded: false, isEditable: false, status: QuizStatus.ACTIVE } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            const edit = component.mainActions().find((a) => a.id === 'edit');
            expect(edit?.disabled).toBe(true);
            expect(edit?.disabledTooltip).toBe('artemisApp.quizExercise.editNotPossibleDuringQuiz');
        });

        it('disables edit with the students-started tooltip when not editable and not active', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, isAtLeastEditor: true, quizEnded: false, isEditable: false, status: QuizStatus.VISIBLE } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            const edit = component.mainActions().find((a) => a.id === 'edit');
            expect(edit?.disabled).toBe(true);
            expect(edit?.disabledTooltip).toBe('artemisApp.quizExercise.editNotPossibleStudentsStarted');
        });

        it('enables edit for an editable quiz', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, isAtLeastEditor: true, quizEnded: false, isEditable: true, status: QuizStatus.VISIBLE } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            const edit = component.mainActions().find((a) => a.id === 'edit');
            expect(edit?.disabled).toBeUndefined();
        });

        it('adds delete only for instructors', () => {
            fixture.componentRef.setInput('exercise', textExercise({ isAtLeastInstructor: true }));
            expect(component.mainActions().map((a) => a.id)).toContain('delete');

            fixture.componentRef.setInput('exercise', textExercise({ isAtLeastInstructor: false }));
            expect(component.mainActions().map((a) => a.id)).not.toContain('delete');
        });

        it('disables edit-in-editor and delete while the ProgrammingExercises toggle is off', () => {
            const featureToggleService = TestBed.inject(FeatureToggleService) as unknown as MockFeatureToggleService;
            fixture.componentRef.setInput('exercise', textExercise({ type: ExerciseType.PROGRAMMING, isAtLeastEditor: true, isAtLeastInstructor: true }));

            const whileEnabled = component.mainActions();
            expect(whileEnabled.find((a) => a.id === 'edit-in-editor')?.disabled).toBeUndefined();
            expect(whileEnabled.find((a) => a.id === 'delete')?.disabled).toBeUndefined();

            featureToggleService.setFeatureToggleState(FeatureToggle.ProgrammingExercises, false);

            const whileDisabled = component.mainActions();
            const editInEditor = whileDisabled.find((a) => a.id === 'edit-in-editor');
            expect(editInEditor?.disabled).toBe(true);
            expect(editInEditor?.disabledTooltip).toBe('artemisApp.exerciseManagement.programmingFeatureDisabled');
            expect(whileDisabled.find((a) => a.id === 'delete')?.disabled).toBe(true);
            // Both actions stay in the list rather than being filtered out, so the overflow measurement is unaffected.
            expect(whileDisabled.map((a) => a.id)).toEqual(expect.arrayContaining(['edit-in-editor', 'delete']));
        });

        it('leaves non-programming exercises unaffected by the ProgrammingExercises toggle', () => {
            const featureToggleService = TestBed.inject(FeatureToggleService) as unknown as MockFeatureToggleService;
            featureToggleService.setFeatureToggleState(FeatureToggle.ProgrammingExercises, false);
            fixture.componentRef.setInput('exercise', textExercise({ isAtLeastEditor: true, isAtLeastInstructor: true }));

            expect(component.mainActions().find((a) => a.id === 'delete')?.disabled).toBeUndefined();
            expect(component.mainActions().find((a) => a.id === 'edit')?.disabled).toBeUndefined();
        });
    });

    describe('hasQuizButtons', () => {
        it('is false for non-quiz exercises', () => {
            expect(component.hasQuizButtons()).toBe(false);
        });

        const actionIds = () => component.mainActions().map((action) => action.id);

        it('offers making an invisible quiz visible as a row action, not as reserved content', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, status: QuizStatus.INVISIBLE, isAtLeastEditor: true, visibleToStudents: false } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            expect(component.hasQuizButtons()).toBe(false);
            expect(actionIds()).toContain('set-visible');
        });

        it('offers starting a synchronized quiz as the first row action', () => {
            const quiz = {
                id: 2,
                type: ExerciseType.QUIZ,
                status: QuizStatus.VISIBLE,
                quizMode: QuizMode.SYNCHRONIZED,
                isAtLeastEditor: true,
                quizStarted: false,
            } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            expect(component.hasQuizButtons()).toBe(false);
            expect(actionIds()[0]).toBe('start-quiz');
        });

        it('is true for a batched quiz that can show batches', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, status: QuizStatus.ACTIVE, quizMode: QuizMode.BATCHED } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            expect(component.hasQuizButtons()).toBe(true);
        });

        it('offers ending an unsynchronized quiz as a row action with an end-now confirmation', () => {
            const quiz = {
                id: 2,
                type: ExerciseType.QUIZ,
                status: QuizStatus.ACTIVE,
                quizMode: QuizMode.INDIVIDUAL,
                isAtLeastInstructor: true,
                quizEnded: false,
            } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            expect(component.hasQuizButtons()).toBe(false);
            const end = component.mainActions().find((action) => action.id === 'end-quiz');
            expect(end?.kind).toBe('delete');
            expect(end?.delete?.actionType).toBe(ActionType.EndNow);
        });

        it('starts the quiz through the lifecycle service and relays the updated quiz', () => {
            const quiz = {
                id: 2,
                type: ExerciseType.QUIZ,
                status: QuizStatus.VISIBLE,
                quizMode: QuizMode.SYNCHRONIZED,
                isAtLeastEditor: true,
                quizStarted: false,
            } as QuizExercise;
            const started = { ...quiz, status: QuizStatus.ACTIVE } as QuizExercise;
            const startQuiz = vi.spyOn(TestBed.inject(QuizExerciseLifecycleService), 'startQuiz').mockReturnValue(of(started));
            vi.spyOn(quizExerciseService, 'getStatus').mockReturnValue(QuizStatus.ACTIVE);
            const emitted: Exercise[] = [];
            component.exerciseUpdated.subscribe((exercise) => emitted.push(exercise));
            fixture.componentRef.setInput('exercise', quiz);

            component.mainActions().find((action) => action.id === 'start-quiz')!.onClick!();

            expect(startQuiz).toHaveBeenCalledExactlyOnceWith(quiz);
            expect(emitted).toEqual([started]);
            expect(started.quizStarted).toBe(true);
        });

        it('disables the quiz lifecycle actions while one of their requests runs', () => {
            const quiz = {
                id: 2,
                type: ExerciseType.QUIZ,
                status: QuizStatus.INVISIBLE,
                quizMode: QuizMode.SYNCHRONIZED,
                isAtLeastEditor: true,
                visibleToStudents: false,
                quizStarted: false,
            } as QuizExercise;
            const response = new Subject<QuizExercise>();
            vi.spyOn(TestBed.inject(QuizExerciseLifecycleService), 'setVisible').mockReturnValue(response);
            vi.spyOn(component.exerciseUpdated, 'emit');
            fixture.componentRef.setInput('exercise', quiz);
            const disabledOf = (id: string) => component.mainActions().find((action) => action.id === id)?.disabled;

            component.mainActions().find((action) => action.id === 'set-visible')!.onClick!();
            expect(disabledOf('start-quiz')).toBe(true);
            expect(disabledOf('set-visible')).toBe(true);

            response.next({ ...quiz, visibleToStudents: true } as QuizExercise);
            response.complete();
            expect(disabledOf('start-quiz')).toBeUndefined();
        });

        it('is false when none of the button conditions apply', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ, status: QuizStatus.OPEN_FOR_PRACTICE } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            expect(component.hasQuizButtons()).toBe(false);
        });
    });

    describe('deletionSummary / deleteTranslateValues', () => {
        it('delegates to the exercise service for the deletion summary', () => {
            component.deletionSummary();
            expect(exerciseService.getDeletionSummary).toHaveBeenCalledWith(component.exercise());
        });

        it('resolves the course type translation for the delete confirmation', () => {
            const values = component.deleteTranslateValues();
            expect(values.courseTitle).toBe('Course');
            expect(values.courseType).toBe('artemisApp.exercise.delete.realCourse');
        });

        it('uses the test-course translation for test courses', () => {
            fixture.componentRef.setInput('course', { ...course, testCourse: true });
            const values = component.deleteTranslateValues();
            expect(values.courseType).toBe('artemisApp.exercise.delete.testCourse');
        });
    });

    describe('onQuizLifecycleUpdate', () => {
        it('recomputes client-derived quiz status and emits the exercise', () => {
            vi.spyOn(quizExerciseService, 'getStatus').mockReturnValue(QuizStatus.ACTIVE);
            const quiz = { id: 2, type: ExerciseType.QUIZ } as QuizExercise;
            const emitted: Exercise[] = [];
            component.exerciseUpdated.subscribe((e) => emitted.push(e));

            component['onQuizLifecycleUpdate'](quiz);

            expect(quiz.status).toBe(QuizStatus.ACTIVE);
            expect(quiz.quizStarted).toBe(true);
            expect(emitted).toEqual([quiz]);
        });
    });

    describe('onQuizReload', () => {
        it('does nothing when the exercise has no id', () => {
            fixture.componentRef.setInput('exercise', textExercise({ id: undefined }));
            const findSpy = vi.spyOn(quizExerciseService, 'find');
            component['onQuizReload']();
            expect(findSpy).not.toHaveBeenCalled();
        });

        it('reloads the quiz and emits it on success', () => {
            const quiz = { id: 2, type: ExerciseType.QUIZ } as QuizExercise;
            fixture.componentRef.setInput('exercise', quiz);
            vi.spyOn(quizExerciseService, 'getStatus').mockReturnValue(QuizStatus.VISIBLE);
            vi.spyOn(quizExerciseService, 'find').mockReturnValue(of(quiz));
            const emitted: Exercise[] = [];
            component.exerciseUpdated.subscribe((e) => emitted.push(e));

            component['onQuizReload']();

            expect(emitted).toEqual([quiz]);
        });

        it('surfaces an error via dialogError$ when the reload fails', () => {
            fixture.componentRef.setInput('exercise', { id: 2, type: ExerciseType.QUIZ } as QuizExercise);
            vi.spyOn(quizExerciseService, 'find').mockReturnValue(throwError(() => new HttpErrorResponse({ error: 'boom' })));
            const errors: string[] = [];
            component.dialogError$.subscribe((e) => errors.push(e));

            component['onQuizReload']();

            expect(errors).toHaveLength(1);
        });
    });

    describe('onDelete', () => {
        it('does nothing when the exercise has no id', () => {
            fixture.componentRef.setInput('exercise', textExercise({ id: undefined }));
            const deleteSpy = vi.spyOn(textExerciseApi, 'deleteTextExercise');
            component['onDelete']({});
            expect(deleteSpy).not.toHaveBeenCalled();
        });

        it.each([
            [ExerciseType.TEXT, 'textExerciseListModification'],
            [ExerciseType.FILE_UPLOAD, 'fileUploadExerciseListModification'],
            [ExerciseType.QUIZ, 'quizExerciseListModification'],
            [ExerciseType.MODELING, 'modelingExerciseListModification'],
        ])('deletes a %s exercise and broadcasts %s', (type, eventName) => {
            // Quiz and modeling delete through the generated client, whose methods carry the operation name instead of `delete`.
            const deleters: Record<string, [Record<string, (id: number) => unknown>, string]> = {
                [ExerciseType.TEXT]: [textExerciseApi as never, 'deleteTextExercise'],
                [ExerciseType.FILE_UPLOAD]: [fileUploadExerciseService as never, 'delete'],
                [ExerciseType.QUIZ]: [TestBed.inject(QuizExerciseDeletionApi) as never, 'deleteQuizExercise'],
                [ExerciseType.MODELING]: [modelingExerciseApi as never, 'deleteModelingExercise'],
            };
            const [service, method] = deleters[type];
            const deleteSpy = vi.spyOn(service, method).mockReturnValue(of(new HttpResponse<void>()));
            const broadcastSpy = vi.spyOn(eventManager, 'broadcast');
            const exercise = textExercise({ id: 3, type });
            fixture.componentRef.setInput('exercise', exercise);
            const deleted: Exercise[] = [];
            component.exerciseDeleted.subscribe((e) => deleted.push(e));

            component['onDelete']({});

            expect(deleteSpy).toHaveBeenCalledWith(3);
            expect(broadcastSpy).toHaveBeenCalledWith({ name: eventName, content: 'Deleted an exercise' });
            expect(deleted).toEqual([exercise]);
        });

        it('hands the exercise to the background deletion with the target of that exercise', () => {
            vi.spyOn(textExerciseApi, 'deleteTextExercise').mockReturnValue(of(undefined));
            fixture.componentRef.setInput('exercise', textExercise({ id: 3, type: ExerciseType.TEXT, title: 'Sorting' }));

            component['onDelete']({});

            const deletionService = TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService;
            expect(deletionService.delete).toHaveBeenCalledWith(
                { entityType: EntityDeletionType.EXERCISE, entityId: 3, title: 'Sorting', successAlertKey: 'artemisApp.textExercise.deleted' },
                expect.anything(),
            );
        });

        it('keeps the exercise in the list when the background deletion failed', () => {
            (TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService).status = EntityDeletionStatus.FAILED;
            vi.spyOn(textExerciseApi, 'deleteTextExercise').mockReturnValue(of(undefined));
            const broadcastSpy = vi.spyOn(eventManager, 'broadcast');
            fixture.componentRef.setInput('exercise', textExercise({ id: 3, type: ExerciseType.TEXT }));
            const deleted: Exercise[] = [];
            component.exerciseDeleted.subscribe((e) => deleted.push(e));

            component['onDelete']({});

            expect(broadcastSpy).not.toHaveBeenCalled();
            expect(deleted).toEqual([]);
        });

        it('asks the list to reload instead of removing the exercise when it is not known how the background deletion ended', () => {
            (TestBed.inject(EntityDeletionService) as unknown as MockEntityDeletionService).status = EntityDeletionStatus.UNKNOWN;
            vi.spyOn(textExerciseApi, 'deleteTextExercise').mockReturnValue(of(undefined));
            fixture.componentRef.setInput('exercise', textExercise({ id: 3, type: ExerciseType.TEXT }));
            const deleted: Exercise[] = [];
            let reloads = 0;
            component.exerciseDeleted.subscribe((e) => deleted.push(e));
            component.exerciseDeletionOutcomeUnknown.subscribe(() => reloads++);

            component['onDelete']({});

            // The exercise may still exist, so it is not removed as if the deletion was confirmed; the list is read from the server again.
            expect(deleted).toEqual([]);
            expect(reloads).toBe(1);
        });

        it('reports a refused deletion, e.g. one that is already running, to the confirmation dialog', () => {
            vi.spyOn(textExerciseApi, 'deleteTextExercise').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 409, statusText: 'Conflict' })));
            const errors: string[] = [];
            component.dialogError$.subscribe((message) => errors.push(message));
            fixture.componentRef.setInput('exercise', textExercise({ id: 3, type: ExerciseType.TEXT }));

            component['onDelete']({});

            expect(errors).toHaveLength(1);
            expect(errors[0]).not.toBe('');
        });

        it('deletes a programming exercise with the repo/build-plan flags', () => {
            const deleteSpy = vi.spyOn(programmingExerciseService, 'delete').mockReturnValue(of(new HttpResponse<void>()));
            fixture.componentRef.setInput('exercise', textExercise({ id: 4, type: ExerciseType.PROGRAMMING }));

            component['onDelete']({ deleteStudentReposBuildPlans: true, deleteBaseReposBuildPlans: false });

            expect(deleteSpy).toHaveBeenCalledWith(4, true, false);
        });

        it('offers the repo/build-plan cleanup checks for programming exercises when LocalCI is inactive', () => {
            fixture.componentRef.setInput('exercise', textExercise({ id: 4, type: ExerciseType.PROGRAMMING }));

            expect(component.deleteAdditionalChecks()).toEqual({
                deleteStudentReposBuildPlans: 'artemisApp.programmingExercise.delete.studentReposBuildPlans',
                deleteBaseReposBuildPlans: 'artemisApp.programmingExercise.delete.baseReposBuildPlans',
            });
        });

        it('hides the cleanup checks when LocalCI is active', () => {
            const profileService = TestBed.inject(ProfileService);
            vi.spyOn(profileService, 'isProfileActive').mockImplementation((profile) => profile === PROFILE_LOCALCI);
            const localCIFixture = TestBed.createComponent(ExerciseActionsComponent);
            localCIFixture.componentRef.setInput('exercise', textExercise({ id: 4, type: ExerciseType.PROGRAMMING }));
            localCIFixture.componentRef.setInput('courseId', 1);
            localCIFixture.componentRef.setInput('course', course);

            expect(localCIFixture.componentInstance.deleteAdditionalChecks()).toEqual({});
        });

        it('offers no cleanup checks for non-programming exercises', () => {
            fixture.componentRef.setInput('exercise', textExercise({ id: 3, type: ExerciseType.TEXT }));

            expect(component.deleteAdditionalChecks()).toEqual({});
        });

        it('surfaces an error via dialogError$ when deletion fails', () => {
            vi.spyOn(textExerciseApi, 'deleteTextExercise').mockReturnValue(throwError(() => new HttpErrorResponse({ error: 'boom' })));
            fixture.componentRef.setInput('exercise', textExercise({ id: 3, type: ExerciseType.TEXT }));
            const errors: string[] = [];
            component.dialogError$.subscribe((e) => errors.push(e));

            component['onDelete']({});

            expect(errors).toHaveLength(1);
        });
    });
});
