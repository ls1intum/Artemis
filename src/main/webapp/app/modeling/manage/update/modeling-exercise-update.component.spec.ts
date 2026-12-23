import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { TitleBarTestComponent } from 'test/helpers/title-bar-test.component';
import { DifficultyLevel } from 'app/exercise/shared/entities/exercise/exercise.model';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { EditorModeSwitchComponent } from 'app/shared-ui/form/editor-mode-switch/editor-mode-switch.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse, HttpResponse, provideHttpClient } from '@angular/common/http';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { ActivatedRoute, Data, Params, Router, UrlSegment } from '@angular/router';

import { ModelingExerciseUpdateComponent } from 'app/modeling/manage/update/modeling-exercise-update.component';
import { ModelingExerciseService } from 'app/modeling/manage/services/modeling-exercise.service';
import { ModelingExercise } from 'app/modeling/shared/entities/modeling-exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import dayjs from 'dayjs/esm';
import { provideTranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockInstance } from 'ng-mocks';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { UMLDiagramType, UMLModel } from '@tumaet/apollon/model';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import * as Utils from 'app/exercise/course-exercises/course-utils';
import { Component, forwardRef, input, model, output, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { ExerciseMode, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseGroupTimelineLockStubComponent } from 'test/helpers/stubs/exercise/exercise-group-timeline-lock-stub.component';
import { TeamConfigFormGroupComponent } from 'app/exercise/team-config-form-group/team-config-form-group.component';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { PresentationScoreComponent } from 'app/exercise/presentation-score/presentation-score.component';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { AccountService } from 'app/core/auth/account.service';
import { CourseExerciseGeneralSettingsComponent } from 'app/exercise/course-exercise-editor/course-exercise-general-settings.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationRequest, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ExerciseTimelineComponent } from 'app/exercise/exercise-timeline/exercise-timeline.component';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';

class MockResizeObserverClass {
    observe = vi.fn();
    unobserve = vi.fn();
    disconnect = vi.fn();
    constructor(_callback?: ResizeObserverCallback) {}
}
global.ResizeObserver = MockResizeObserverClass as unknown as typeof ResizeObserver;

@Component({ selector: 'jhi-title-channel-name', template: '' })
class StubTitleChannelNameComponent {
    isValid = signal(true);
    isChannelFieldDisplayed = signal(true);
    isTitleDisallowed = signal(false);
}

// Provided under the real class, so that the host's viewChild(ExerciseTitleChannelNameComponent) finds it.
@Component({
    selector: 'jhi-exercise-title-channel-name',
    template: '<jhi-title-channel-name />',
    imports: [StubTitleChannelNameComponent],
    providers: [{ provide: ExerciseTitleChannelNameComponent, useExisting: forwardRef(() => StubExerciseTitleChannelNameComponent) }],
})
class StubExerciseTitleChannelNameComponent {
    exercise = input<ModelingExercise>();
    titlePattern = input<string>('');
    minTitleLength = input<number>(0);
    isExamMode = input<boolean>(false);
    isImport = input<boolean>(false);
    simpleMode = input(false);
    hideTitleLabel = input<boolean>(false);
    course = input<Course>();
    isEditFieldDisplayedRecord = input<Record<string, boolean>>();
    courseId = input<number>();
    onTitleChange = output<string>();
    onChannelNameChange = output<string>();
    exerciseChange = output<ModelingExercise>();
    readonly titleChannelNameComponent = viewChild.required(StubTitleChannelNameComponent);
}

@Component({ selector: 'jhi-modeling-editor', template: '<ng-content />' })
class StubModelingEditorComponent {
    umlModel = input<unknown>();
    diagramType = input<unknown>();
    readOnly = input<boolean>(false);
    scrollLock = input<boolean>(false);
    withExplanation = input<boolean>(false);
    problemStatement = input<string>();
    showProjectedBottomCenter = input<boolean>(true);
    onModelChanged = output<UMLModel>();
    apollonEditor = { nextRender: Promise.resolve() };
    currentModel = { elements: {}, relationships: {}, version: '3.0.0' } as unknown as UMLModel;

    getCurrentModel(): UMLModel {
        return this.currentModel;
    }
}

@Component({ selector: 'jhi-markdown-editor-monaco', template: '' })
class StubMarkdownEditorMonacoComponent {
    readonly statementPreviewRenderer = input<ProblemStatementRenderService>();
    readonly framed = input(false);
    markdown = input<string>('');
    domainActions = input<unknown[]>([]);
    initialEditorHeight = input<number>();
    resizableMinHeight = input<number>();
    externalHeight = input(false);
    enableResize = input(true);
    showMarkdownInfoText = input(true);
    markdownChange = output<string>();
    flushPendingTextChange = vi.fn();
}

@Component({ selector: 'jhi-modeling-markdown-explanation-editor', template: '<div class="modeling-markdown-explanation-editor__editor"></div>' })
class StubModelingMarkdownExplanationEditorComponent {
    markdown = model<string>();
    flushPendingTextChange = vi.fn();
    labelKey = input('artemisApp.modelingExercise.exampleSolutionExplanation');
    domainActions = input<unknown[]>([]);
}

describe('ModelingExerciseUpdateComponent', () => {
    let comp: ModelingExerciseUpdateComponent;
    let fixture: ComponentFixture<ModelingExerciseUpdateComponent>;
    let service: ModelingExerciseService;
    let courseService: CourseManagementService;

    const selectDiagramTypeOption = (index: number): void => {
        const trigger = fixture.nativeElement.querySelector('#field_diagramType') as HTMLButtonElement;
        trigger.click();
        fixture.detectChanges();
        const options = Array.from(document.querySelectorAll<HTMLElement>('[role="listbox"] [role="option"]'));
        options[index].click();
        fixture.detectChanges();
    };
    let exerciseService: ExerciseService;
    let calendarService: CalendarService;
    let alertService: AlertService;
    let navigationUtilService: ArtemisNavigationUtilService;

    const categories = [new ExerciseCategory('testCat', undefined), new ExerciseCategory('testCat2', undefined)];
    const categoriesStringified = categories.map((cat) => JSON.stringify(cat));

    let routeData$: BehaviorSubject<Data>;
    let routeUrl$: BehaviorSubject<UrlSegment[]>;
    let routeParams$: BehaviorSubject<Params>;

    const createCourse = (id = 1): Course => {
        const course = new Course();
        course.id = id;
        return course;
    };

    const createModelingExercise = (course?: Course, exerciseGroup?: ExerciseGroup): ModelingExercise => {
        const exercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, exerciseGroup);
        exercise.channelName = 'test';
        return exercise;
    };

    beforeEach(async () => {
        const course = createCourse();
        const modelingExercise = createModelingExercise(course);
        modelingExercise.id = 123;

        routeData$ = new BehaviorSubject<Data>({ modelingExercise });
        routeUrl$ = new BehaviorSubject([{ path: 'new' }] as UrlSegment[]);
        routeParams$ = new BehaviorSubject<Params>({ courseId: 1 });

        await TestBed.configureTestingModule({
            imports: [ModelingExerciseUpdateComponent],
            providers: [
                LocalStorageService,
                { provide: AccountService, useValue: { userIdentity: signal(undefined) } },
                SessionStorageService,
                {
                    provide: ActivatedRoute,
                    useValue: {
                        data: routeData$.asObservable(),
                        url: routeUrl$.asObservable(),
                        params: routeParams$.asObservable(),
                        snapshot: {
                            paramMap: {
                                get: () => 'mockValue',
                            },
                        },
                    },
                },
                { provide: Router, useClass: MockRouter },
                { provide: ProfileService, useClass: MockProfileService },
                {
                    provide: CourseManagementService,
                    useValue: {
                        findForManagement: vi.fn().mockReturnValue(of(new HttpResponse({ body: createCourse() }))),
                        findAllCategoriesOfCourse: vi.fn().mockReturnValue(of(new HttpResponse({ body: [] }))),
                    },
                },
                {
                    provide: ExerciseService,
                    useValue: {
                        validateDate: vi.fn(),
                        convertExerciseCategoriesAsStringFromServer: vi.fn().mockReturnValue([]),
                    },
                },
                {
                    provide: CalendarService,
                    useValue: {
                        reloadEvents: vi.fn(),
                    },
                },
                {
                    provide: TumAetUiDialogService,
                    useValue: {
                        open: vi.fn(),
                        hasOpenDialogs: vi.fn().mockReturnValue(false),
                    },
                },
                {
                    provide: ArtemisNavigationUtilService,
                    useValue: {
                        navigateBackFromExerciseUpdate: vi.fn(),
                        navigateForwardFromExerciseUpdateOrCreation: vi.fn(),
                    },
                },
                {
                    provide: ExerciseUpdateWarningService,
                    useValue: {
                        checkForExerciseUpdateWarning: vi.fn().mockReturnValue(of(undefined)),
                        checkExerciseBeforeUpdate: vi.fn().mockResolvedValue(undefined),
                        hasOpenDialogs: vi.fn().mockReturnValue(false),
                    },
                },
                {
                    provide: ExerciseGroupService,
                    useValue: {
                        find: vi.fn().mockReturnValue(of(new HttpResponse({ body: new ExerciseGroup() }))),
                    },
                },
                provideHttpClient(),
                provideHttpClientTesting(),
                provideTranslateService(),
            ],
        })
            .overrideComponent(ModelingExerciseUpdateComponent, {
                set: {
                    imports: [
                        FormsModule,
                        CourseTitleBarTitleDirective,
                        CourseTitleBarActionsDirective,
                        EditorModeSwitchComponent,
                        FormFoldComponent,
                        FormSectionComponent,
                        FormSectionNavigationComponent,
                        MockComponent(TeamConfigFormGroupComponent),
                        PointsInputComponent,
                        MockDirective(TranslateDirective),
                        FaIconComponent,
                        TumAetUiMessageComponent,
                        ArtemisTranslatePipe,
                        StubExerciseTitleChannelNameComponent,
                        CourseExerciseGeneralSettingsComponent,
                        MockComponent(IncludedInOverallScorePickerComponent),
                        MockComponent(PresentationScoreComponent),
                        MockComponent(GradingInstructionsDetailsComponent),
                        MockComponent(DocumentationButtonComponent),
                        MockComponent(FormFooterComponent),
                        MockComponent(CompetencySelectionComponent),
                        ExerciseTimelineComponent,
                        StubMarkdownEditorMonacoComponent,
                        StubModelingEditorComponent,
                        MockComponent(TumAetUiConfirmDialogComponent),
                        TumAetUiSelectComponent,
                        StubModelingMarkdownExplanationEditorComponent,
                        ExerciseGroupTimelineLockStubComponent,
                        MockComponent(ExerciseGroupDateNoticeComponent),
                    ],
                },
            })
            .overrideComponent(CourseExerciseGeneralSettingsComponent, {
                set: {
                    imports: [
                        FormSectionComponent,
                        MockDirective(TranslateDirective),
                        MockComponent(HelpIconComponent),
                        MockComponent(CategorySelectorComponent),
                        MockComponent(DifficultyPickerComponent),
                    ],
                },
            })
            .compileComponents();

        service = TestBed.inject(ModelingExerciseService);
        courseService = TestBed.inject(CourseManagementService);
        exerciseService = TestBed.inject(ExerciseService);
        calendarService = TestBed.inject(CalendarService);
        alertService = TestBed.inject(AlertService);
        navigationUtilService = TestBed.inject(ArtemisNavigationUtilService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
        if (fixture) {
            fixture.destroy();
        }
    });

    describe('form layout', () => {
        MockInstance.scope();

        let titleBar: ComponentFixture<TitleBarTestComponent>;
        const inTitleBar = (selector: string) => titleBar.nativeElement.querySelector(selector) as HTMLElement | null;
        const headingIds = () =>
            Array.from(fixture.nativeElement.querySelectorAll('jhi-form-section:not([hidden]) h3') as NodeListOf<HTMLElement>).map((heading) => heading.id.split('.').at(-1));

        const sections = () => comp.formSections().map((section) => section.title.split('.').at(-1));

        // The shell is rendered before the page in it, so the title bar must also cope with a page that is not initialized yet.
        const renderForm = async (path: string, exercise: ModelingExercise) => {
            routeData$.next({ modelingExercise: exercise });
            routeUrl$.next(path.split('/').map((segment) => ({ path: segment }) as UrlSegment));
            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            titleBar = TestBed.createComponent(TitleBarTestComponent);
            // The title bar took the place of the form in the document.
            document.body.append(fixture.nativeElement);
            titleBar.detectChanges();
            fixture.detectChanges();
            await update();
        };
        const update = async () => {
            await fixture.whenStable();
            await titleBar.whenStable();
        };

        it('keeps advanced settings out of the simple mode', async () => {
            const exercise = createModelingExercise(createCourse());
            exercise.difficulty = DifficultyLevel.HARD;
            exercise.startDate = dayjs();
            await renderForm('new', exercise);
            expect(fixture.nativeElement.querySelector('[data-testid="difficulty-picker"]')).toBeNull();
            expect(fixture.nativeElement.querySelectorAll('[data-testid="form-section-link"]').length).toBeGreaterThan(0);
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).not.toBeNull();
        });

        it('puts the title and the mode switch into the title bar, and every section into a panel', async () => {
            await renderForm('new', createModelingExercise(createCourse()));
            expect(inTitleBar('h5#jhi-modeling-exercise-heading-create')).not.toBeNull();
            expect(fixture.nativeElement.querySelectorAll('hr, h2')).toHaveLength(0);
            expect(headingIds()).toEqual(['general', 'problem', 'solution', 'schedule', 'grading']);

            const [, advanced] = Array.from(titleBar.nativeElement.querySelectorAll('[data-testid="editor-mode-switch"] button')) as HTMLButtonElement[];
            advanced.click();
            await update();
            expect(comp.editorMode.simple()).toBe(false);
            expect(headingIds()).toEqual(['general', 'problem', 'participation', 'solution', 'schedule', 'grading']);
        });

        it.each([
            ['edit', '#jhi-modeling-exercise-heading-edit'],
            ['import', '#jhi-modeling-exercise-heading-import'],
        ])('shows the title and the mode switch for %s', async (path, heading) => {
            const exercise = createModelingExercise(createCourse());
            exercise.id = 42;
            await renderForm(path, exercise);
            expect(inTitleBar(heading)).not.toBeNull();
            expect(titleBar.nativeElement.querySelectorAll('h5')).toHaveLength(1);
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).not.toBeNull();
        });

        it('offers no mode switch in an exam', async () => {
            await renderForm('exercise-groups', createModelingExercise(undefined, new ExerciseGroup()));
            expect(inTitleBar('h5')).not.toBeNull();
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).toBeNull();
        });

        it('has no participation and no schedule in exams', async () => {
            await renderForm('exercise-groups', createModelingExercise(undefined, new ExerciseGroup()));
            expect(sections()).toEqual(['general', 'problem', 'solution', 'grading']);
            expect(fixture.nativeElement.querySelector('jhi-team-config-form-group, jhi-exercise-timeline')).toBeNull();
        });

        it('shows participation in the simple mode while the team size is invalid', async () => {
            const exercise = createModelingExercise(createCourse());
            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = new TeamAssignmentConfig();
            exercise.teamAssignmentConfig.minTeamSize = 5;
            exercise.teamAssignmentConfig.maxTeamSize = 2;
            await renderForm('new', exercise);
            expect(comp.editorMode.simple()).toBe(true);
            expect(sections()).toContain('participation');
            expect(headingIds()).toEqual(sections());
            expect(comp.formSections().find((section) => section.title === formSectionKey('participation'))?.valid).toBe(false);
        });

        // The navigation finds a section by its heading, so a link without a heading would lead nowhere.
        it.each([
            { path: 'new', exam: false },
            { path: 'edit', exam: false },
            { path: 'import', exam: false },
            { path: 'exercise-groups', exam: true },
            { path: 'exercise-groups/import', exam: true },
        ])('links every heading of the page in its order for $path', async ({ path, exam }) => {
            const exercise = exam ? createModelingExercise(undefined, new ExerciseGroup()) : createModelingExercise(createCourse());
            exercise.id = path === 'new' || path === 'exercise-groups' ? undefined : 42;
            await renderForm(path, exercise);
            for (const simple of [true, false]) {
                comp.editorMode.select(simple);
                await update();
                const texts = (selector: string) => Array.from(fixture.nativeElement.querySelectorAll(selector) as NodeListOf<HTMLElement>).map((element) => element.textContent);
                expect(headingIds()).toEqual(sections());
                expect(texts('.form-section-link-title')).toEqual(texts('jhi-form-section:not([hidden]) h3'));
            }
        });

        it('names the first field to correct in the order of the page', async () => {
            const exercise = createModelingExercise(createCourse());
            exercise.title = '';
            exercise.mode = ExerciseMode.TEAM;
            exercise.maxPoints = undefined;
            exercise.dueDate = dayjs();
            exercise.releaseDate = exercise.dueDate.add(1, 'day');
            await renderForm('new', exercise);
            const fields = comp.invalidReasons().map((reason) => reason.field?.labelKey);
            expect([...new Set(fields)]).toEqual([
                'artemisApp.lecture.title',
                'artemisApp.exercise.teamAssignmentConfig.teamSize',
                'artemisApp.exercise.dueDate',
                'artemisApp.exercise.points',
            ]);
        });

        it('groups rarely used settings in folds that are closed at first', async () => {
            const exercise = createModelingExercise(createCourse());
            exercise.competencyLinks = [{ competency: { id: 7 }, weight: 1 }];
            exercise.gradingCriteria = [{ title: 'Structure', structuredGradingInstructions: [] }];
            await renderForm('new', exercise);
            comp.editorMode.select(false);
            await update();
            const fold = (selector: string) => (fixture.nativeElement.querySelector(selector) as HTMLElement).closest('jhi-form-fold') as HTMLElement;
            const heading = (element: HTMLElement) => element.closest('jhi-form-section')?.querySelector('h3')?.id;
            const competencies = fold('jhi-competency-selection');
            const instructions = fold('jhi-grading-instructions-details');
            expect(heading(competencies)).toBe(formSectionKey('problem'));
            expect(heading(instructions)).toBe(formSectionKey('grading'));
            for (const element of [competencies, instructions]) {
                expect(element.hidden).toBe(false);
                expect(element.querySelector('button')!.getAttribute('aria-expanded')).toBe('false');
                expect(element.querySelector('.form-fold-summary')).not.toBeNull();
            }
            // The course of the exercise does not use presentations.
            expect(fold('jhi-presentation-score-checkbox').hidden).toBe(true);

            fixture.debugElement.query(By.directive(CompetencySelectionComponent)).triggerEventHandler('availableCount', 0);
            await update();
            expect(competencies.hidden).toBe(true);
        });

        it('leads to the assessment instructions each time they cannot be saved, and marks them until they are corrected', async () => {
            const accepted = signal(true);
            MockInstance(GradingInstructionsDetailsComponent, 'isTextAccepted', () => accepted());
            await renderForm('new', createModelingExercise(createCourse()));
            comp.editorMode.select(false);
            await update();
            const trigger = () => fixture.nativeElement.querySelector('jhi-grading-instructions-details').closest('jhi-form-fold').querySelector('button') as HTMLElement;
            expect(trigger().getAttribute('aria-expanded')).toBe('false');
            const instructions = comp.gradingInstructionsDetails()!;
            vi.spyOn(instructions, 'prepareForSave').mockImplementation(accepted);
            const focusText = vi.spyOn(instructions, 'focusText');
            const content = fixture.nativeElement.querySelector('.page-scroll-layout__content') as HTMLElement;
            content.scrollTo = vi.fn();
            const grading = () => comp.formSections().find((section) => section.title === formSectionKey('grading'))?.valid;
            comp.exerciseState.patch('maxPoints', 10);
            expect(grading()).toBe(true);

            accepted.set(false);
            // The user may close the fold without a correction. The next attempt must lead there again.
            for (const attempt of [1, 2]) {
                comp.save();
                await update();
                await vi.waitFor(() => expect(focusText).toHaveBeenCalledTimes(attempt));
                expect(content.scrollTo).toHaveBeenCalledTimes(attempt);
                expect(trigger().getAttribute('aria-expanded')).toBe('true');
                expect(trigger().querySelector('.form-fold-summary')!.classList).toContain('text-state-danger');
                expect(grading()).toBe(false);
                trigger().click();
                await update();
                expect(trigger().getAttribute('aria-expanded')).toBe('false');
            }

            accepted.set(true);
            await update();
            expect(trigger().querySelector('.form-fold-summary')!.classList).not.toContain('text-state-danger');
            expect(grading()).toBe(true);
        });

        // These hosts only hold dialogs, which open in an overlay. With a box they would be items of the grid and add a gap above the first section.
        it('gives the hosts of the dialogs no box, and hands the sections to the footer', async () => {
            await renderForm('new', createModelingExercise(createCourse()));
            for (const host of fixture.nativeElement.querySelectorAll('jhi-exercise-group-timeline-lock, tumaet-ui-confirm-dialog') as NodeListOf<HTMLElement>) {
                expect(host.classList).toContain('hidden');
            }
            const footer = fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent;
            expect(footer.sections()).toEqual(comp.formSections());
        });
    });

    it('keeps the diagram available in Simple and preserves competency links across mode changes', async () => {
        const exercise = createModelingExercise(createCourse());
        exercise.id = 42;
        exercise.competencyLinks = [{ competency: { id: 7 }, weight: 1 }];
        routeData$.next({ modelingExercise: exercise });
        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const diagram = fixture.debugElement.query(By.directive(StubModelingEditorComponent)).componentInstance;
        const picker = () => fixture.nativeElement.querySelector('jhi-competency-selection');
        expect(comp.editorMode.simple()).toBe(true);
        expect(picker()).toBeNull();
        expect(fixture.nativeElement.querySelector('#field_diagramType')).not.toBeNull();

        comp.editorMode.select(!comp.editorMode.simple());
        fixture.detectChanges();
        expect(picker().closest('[hidden]')).toBeNull();
        comp.editorMode.select(!comp.editorMode.simple());
        fixture.detectChanges();
        expect(picker().closest('[hidden]')).not.toBeNull();
        expect(fixture.debugElement.query(By.directive(StubModelingEditorComponent)).componentInstance).toBe(diagram);
        expect(exercise.competencyLinks).toEqual([{ competency: { id: 7 }, weight: 1 }]);
    });

    it('enables editor scroll snap only while the modeling exercise form is mounted', () => {
        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();

        expect(document.documentElement.classList.contains('modeling-exercise-editor-scroll-snap')).toBe(true);
        expect(fixture.nativeElement.querySelector('.modeling-exercise-editor-snap-target jhi-modeling-editor')).not.toBeNull();

        fixture.destroy();
        expect(document.documentElement.classList.contains('modeling-exercise-editor-scroll-snap')).toBe(false);
    });

    it('places the editable diagram type selector in the general section', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        routeData$.next({ modelingExercise });
        routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const selector = fixture.nativeElement.querySelector('#field_diagramType') as HTMLButtonElement;
        const selectComponent = fixture.debugElement.query(By.directive(TumAetUiSelectComponent)).componentInstance as TumAetUiSelectComponent;

        expect(selector).not.toBeNull();
        expect(selector.closest('jhi-form-section')?.querySelector('h3')?.id).toBe(formSectionKey('general'));
        expect(fixture.nativeElement.querySelectorAll('#field_diagramType')).toHaveLength(1);
        expect(selector.disabled).toBe(false);
        expect(selectComponent.options()).toHaveLength(12);

        selectDiagramTypeOption(1);

        expect(comp.modelingExercise.diagramType).toBe(UMLDiagramType.ActivityDiagram);
    });

    it('keeps the diagram type selector available when editing an existing exercise', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        modelingExercise.id = 42;
        routeData$.next({ modelingExercise });
        routeUrl$.next([{ path: '42' }] as UrlSegment[]);

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        fixture.detectChanges();
        await fixture.whenStable();

        const selector = fixture.nativeElement.querySelector('#field_diagramType') as HTMLButtonElement;
        expect(selector).not.toBeNull();
        expect(selector.disabled).toBe(false);
    });

    it('requires explicit confirmation before a diagram type change clears a populated model', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        routeData$.next({ modelingExercise });
        routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const editor = fixture.debugElement.query(By.directive(StubModelingEditorComponent)).componentInstance as StubModelingEditorComponent;
        Object.defineProperty(comp, 'modelingEditor', { value: () => editor });
        editor.currentModel = {
            version: '3.0.0',
            elements: { class1: { id: 'class1', type: 'Class', name: 'Class' } },
            relationships: {},
        } as unknown as UMLModel;

        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        let request: TumAetUiConfirmationRequest | undefined;
        vi.spyOn(confirmationService, 'confirm').mockImplementation((nextRequest) => {
            request = nextRequest;
        });

        const selector = fixture.nativeElement.querySelector('#field_diagramType') as HTMLButtonElement;
        selectDiagramTypeOption(1);

        expect(request).toBeDefined();
        expect(request?.acceptSeverity).toBe('danger');
        expect(comp.modelingExercise.diagramType).toBe(UMLDiagramType.ClassDiagram);

        request?.reject?.();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
        expect(selector.textContent).toContain('ClassDiagram');
        expect(comp.modelingExercise.diagramType).toBe(UMLDiagramType.ClassDiagram);

        selectDiagramTypeOption(1);
        request?.accept();
        fixture.detectChanges();

        expect(comp.modelingExercise.diagramType).toBe(UMLDiagramType.ActivityDiagram);
        expect(comp.exampleSolution()).toBeUndefined();
    });

    it('changes the diagram type immediately when the model is empty', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        routeData$.next({ modelingExercise });
        routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();
        const confirmationService = fixture.debugElement.injector.get(TumAetUiConfirmationService);
        const confirmationSpy = vi.spyOn(confirmationService, 'confirm');

        selectDiagramTypeOption(1);

        expect(confirmationSpy).not.toHaveBeenCalled();
        expect(comp.modelingExercise.diagramType).toBe(UMLDiagramType.ActivityDiagram);
    });

    it('keeps the Markdown example-solution explanation persistently integrated in the editor', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        routeData$.next({ modelingExercise });
        routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const explanationEditor = fixture.debugElement.query(By.directive(StubModelingMarkdownExplanationEditorComponent));
        expect(explanationEditor).not.toBeNull();
        expect(explanationEditor.nativeElement.hasAttribute('modelingEditorBottomCenter')).toBe(true);
        expect(fixture.nativeElement.querySelector('.modeling-markdown-explanation-editor__editor')).not.toBeNull();
        expect(explanationEditor.componentInstance.labelKey()).toBe('artemisApp.modelingExercise.exampleSolutionExplanation');
    });

    it('binds an existing Markdown example-solution explanation into the persistent surface', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        modelingExercise.exampleSolutionExplanation = 'Instructor context';
        routeData$.next({ modelingExercise });
        routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        fixture.detectChanges();
        await fixture.whenStable();

        const explanationEditor = fixture.debugElement.query(By.directive(StubModelingMarkdownExplanationEditorComponent));
        expect(explanationEditor.componentInstance.markdown()).toBe('Instructor context');
    });

    it('should render one timeline containing all exercise dates', async () => {
        const modelingExercise = createModelingExercise(createCourse());
        modelingExercise.releaseDate = dayjs().add(1, 'hour');
        modelingExercise.startDate = dayjs().add(2, 'hours');
        modelingExercise.dueDate = dayjs().add(1, 'day');
        modelingExercise.assessmentDueDate = dayjs().add(2, 'days');
        modelingExercise.exampleSolutionPublicationDate = dayjs().add(3, 'days');
        routeData$.next({ modelingExercise });

        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const timelines = fixture.debugElement.queryAll(By.directive(ExerciseTimelineComponent));
        const timeline = timelines[0].componentInstance as ExerciseTimelineComponent;

        expect(timelines).toHaveLength(1);
        expect(timeline.releaseDate()).toBe(modelingExercise.releaseDate);
        expect(timeline.startDate()).toBe(modelingExercise.startDate);
        expect(timeline.dueDate()).toBe(modelingExercise.dueDate);
        expect(timeline.assessmentDueDate()).toBe(modelingExercise.assessmentDueDate);
        expect(timeline.exampleSolutionPublicationDate()).toBe(modelingExercise.exampleSolutionPublicationDate);
        expect(timeline.exampleSolutionPublicationDateErrorStringKey()).toBe('artemisApp.exercise.exampleSolutionPublicationDateRequiresExampleSolution');

        fixture.debugElement.query(By.directive(StubModelingMarkdownExplanationEditorComponent)).triggerEventHandler('markdownChange', 'Example solution explanation');
        fixture.detectChanges();
        expect(modelingExercise.exampleSolutionExplanation).toBe('Example solution explanation');
        expect(timeline.exampleSolutionPublicationDateErrorStringKey()).toBeUndefined();
    });

    it('should render the group date notice above the timeline', async () => {
        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const variantLock = fixture.debugElement.query(By.directive(ExerciseGroupTimelineLockStubComponent)).componentInstance as ExerciseGroupTimelineLockStubComponent;
        variantLock.locked = () => true;
        const openModalSpy = vi.spyOn(variantLock, 'openModal');
        fixture.detectChanges();

        const notice = fixture.debugElement.query(By.directive(ExerciseGroupDateNoticeComponent));

        expect((notice.nativeElement as HTMLElement).nextElementSibling?.localName).toBe('jhi-exercise-timeline');
        expect((notice.nativeElement as HTMLElement).closest('jhi-form-section')?.querySelector('h3')?.id).toBe(formSectionKey('schedule'));
        expect((notice.nativeElement as HTMLElement).classList).toContain('mb-4!');

        (notice.componentInstance as ExerciseGroupDateNoticeComponent).editGroupDates.emit();

        expect(openModalSpy).toHaveBeenCalledOnce();
    });

    it('validates the final diagram and pending explanation before saving a solution publication date in Simple', async () => {
        const exercise = createModelingExercise(createCourse());
        exercise.exampleSolutionExplanation = 'Draft explanation';
        exercise.exampleSolutionPublicationDate = dayjs().add(1, 'day');
        routeData$.next({ modelingExercise: exercise });
        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const explanation = fixture.debugElement.query(By.directive(StubModelingMarkdownExplanationEditorComponent))
            .componentInstance as StubModelingMarkdownExplanationEditorComponent;
        explanation.flushPendingTextChange.mockImplementationOnce(() => explanation.markdown.set(''));
        const create = vi.spyOn(service, 'create').mockReturnValue(of(new HttpResponse({ body: exercise })));
        comp.save();
        expect(exercise.exampleSolutionExplanation).toBe('');
        expect(create).not.toHaveBeenCalled();

        const model = { nodes: [{ id: 'class' }], edges: [], version: '4.0.0' } as unknown as UMLModel;
        const editor = fixture.debugElement.query(By.directive(StubModelingEditorComponent)).componentInstance as StubModelingEditorComponent;
        editor.currentModel = model;
        Object.defineProperty(comp, 'modelingEditor', { value: () => editor });
        comp.save();
        await fixture.whenStable();
        expect(create).toHaveBeenCalledOnce();
        expect(exercise.exampleSolutionModel).toBe(JSON.stringify(model));
    });

    describe('save', () => {
        describe('new exercise', () => {
            beforeEach(async () => {
                const course = createCourse();
                const modelingExercise = createModelingExercise(course);

                routeData$.next({ modelingExercise });
                routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment]);

                fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
                comp = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();
            });

            it('should call create service on save for new entity and refresh calendar events', async () => {
                const createdExercise = { ...comp.modelingExercise, id: 789 };
                vi.spyOn(service, 'create').mockReturnValue(of(new HttpResponse({ body: createdExercise })));
                const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');

                comp.save();
                await fixture.whenStable();

                expect(service.create).toHaveBeenCalledWith(expect.objectContaining({ channelName: 'test' }));
                expect(refreshSpy).toHaveBeenCalledOnce();
                expect(comp.isSaving()).toBe(false);
            });
        });

        describe('existing exercise', () => {
            beforeEach(async () => {
                const course = createCourse();
                const modelingExercise = createModelingExercise(course);
                modelingExercise.id = 123;

                routeData$.next({ modelingExercise });
                routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment]);

                fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
                comp = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();
            });

            it('should call update service on save for existing entity and refresh calendar events', async () => {
                const updatedExercise = { ...comp.modelingExercise };
                vi.spyOn(service, 'update').mockReturnValue(of(new HttpResponse({ body: updatedExercise })));
                const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');

                comp.save();
                await fixture.whenStable();

                expect(service.update).toHaveBeenCalledWith(expect.objectContaining({ id: 123 }), {});
                expect(refreshSpy).toHaveBeenCalledOnce();
                expect(comp.isSaving()).toBe(false);
            });

            it('should synchronize the current unsaved model for assessment criteria generation', () => {
                const currentModel = { elements: { unsaved: true }, relationships: {}, version: '3.0.0' };
                Object.defineProperty(comp, 'modelingEditor', { value: () => ({ getCurrentModel: () => currentModel }) });

                comp.synchronizeForAssessmentCriteriaGeneration();

                expect(comp.modelingExercise.exampleSolutionModel).toBe(JSON.stringify(currentModel));
            });

            it('should synchronize live diagram changes for assessment criteria context', () => {
                const changedModel = { nodes: [{ id: 'class' }], edges: [], version: '4.0.0' } as unknown as UMLModel;
                comp.exerciseState.patch('exampleSolutionExplanation', 'Explained');
                const solutionSection = () => comp.formSections().find((section) => section.title === formSectionKey('solution'));
                expect(solutionSection()?.empty).toBe(true);

                comp.onModelChanged(changedModel);

                expect(comp.modelingExercise.exampleSolutionModel).toBe(JSON.stringify(changedModel));
                expect(solutionSection()?.empty).toBe(false);
            });

            it('should provide all modeling-specific assessment criteria context', () => {
                comp.modelingExercise.diagramType = UMLDiagramType.ClassDiagram;
                comp.modelingExercise.exampleSolutionModel = '{"elements":{"class":{}}}';
                comp.modelingExercise.exampleSolutionExplanation = 'The classes use inheritance.';

                const context = comp.assessmentCriteriaAdditionalContext();
                expect(context).toContain('Diagram type:\nClassDiagram');
                expect(context).toContain('Serialized example solution model:\n{"elements":{"class":{}}}');
                expect(context).toContain('Example solution explanation:\nThe classes use inheritance.');
            });

            it('should show server error alert and reset saving state on save error', async () => {
                const error = new HttpErrorResponse({
                    error: {
                        title: 'modelingExercise.update.error',
                        message: 'modelingExercise.update.error.message',
                        params: { exerciseId: 123 },
                    },
                });
                vi.spyOn(service, 'update').mockReturnValue(throwError(() => error));
                const alertSpy = vi.spyOn(alertService, 'addErrorAlert').mockImplementation(() => undefined);

                comp.save();
                await fixture.whenStable();

                expect(alertSpy).toHaveBeenCalledWith('modelingExercise.update.error', 'modelingExercise.update.error.message', { exerciseId: 123 });
                expect(comp.isSaving()).toBe(false);
            });

            it('should show generic error alert when save error has no server title', async () => {
                vi.spyOn(service, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));
                const alertSpy = vi.spyOn(alertService, 'error').mockReturnValue({} as ReturnType<AlertService['error']>);

                comp.save();
                await fixture.whenStable();

                expect(alertSpy).toHaveBeenCalledWith('error.http.400');
                expect(comp.isSaving()).toBe(false);
            });
        });
    });

    describe('ngOnInit in import mode: Course to Course', () => {
        const courseIdImportingCourse = 1;

        beforeEach(async () => {
            const course = createCourse(123);
            const modelingExercise = createModelingExercise(course);
            modelingExercise.id = 1;
            modelingExercise.releaseDate = dayjs();
            modelingExercise.startDate = dayjs();
            modelingExercise.dueDate = dayjs();
            modelingExercise.assessmentDueDate = dayjs();
            modelingExercise.exampleSolutionPublicationDate = dayjs();

            routeData$.next({ modelingExercise });
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            routeParams$.next({ courseId: courseIdImportingCourse });
        });

        it('should set isImport and remove all dates', async () => {
            vi.spyOn(courseService, 'findAllCategoriesOfCourse').mockReturnValue(of(new HttpResponse({ body: categoriesStringified })));
            vi.spyOn(exerciseService, 'convertExerciseCategoriesAsStringFromServer').mockReturnValue(categories);

            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            comp.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.isImport()).toBe(true);
            expect(comp.isExamMode()).toBe(false);
            expect(comp.modelingExercise.assessmentDueDate).toBeUndefined();
            expect(comp.modelingExercise.releaseDate).toBeUndefined();
            expect(comp.modelingExercise.startDate).toBeUndefined();
            expect(comp.modelingExercise.dueDate).toBeUndefined();
            expect(comp.modelingExercise.exampleSolutionPublicationDate).toBeUndefined();
            expect(courseService.findAllCategoriesOfCourse).toHaveBeenLastCalledWith(courseIdImportingCourse);
            expect(comp.existingCategories()).toEqual(categories);
        });

        it('should load exercise categories', async () => {
            const loadExerciseCategoriesSpy = vi.spyOn(Utils, 'loadCourseExerciseCategories');

            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            comp.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(loadExerciseCategoriesSpy).toHaveBeenCalledOnce();
        });
    });

    describe('ngOnInit in import mode: Exam to Course', () => {
        const courseId = 1;

        beforeEach(async () => {
            const exerciseGroup = new ExerciseGroup();
            exerciseGroup.exam = new Exam();
            exerciseGroup.exam.course = createCourse(courseId);
            const modelingExercise = createModelingExercise(undefined, exerciseGroup);
            modelingExercise.id = 1;
            modelingExercise.releaseDate = dayjs();
            modelingExercise.dueDate = dayjs();
            modelingExercise.assessmentDueDate = dayjs();

            routeData$.next({ modelingExercise });
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            routeParams$.next({ courseId });
        });

        it('should set isImport and remove all dates', async () => {
            vi.spyOn(courseService, 'findAllCategoriesOfCourse').mockReturnValue(of(new HttpResponse({ body: categoriesStringified })));
            vi.spyOn(exerciseService, 'convertExerciseCategoriesAsStringFromServer').mockReturnValue(categories);

            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            comp.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.isImport()).toBe(true);
            expect(comp.isExamMode()).toBe(false);
            expect(comp.modelingExercise.assessmentDueDate).toBeUndefined();
            expect(comp.modelingExercise.releaseDate).toBeUndefined();
            expect(comp.modelingExercise.dueDate).toBeUndefined();
            expect(courseService.findAllCategoriesOfCourse).toHaveBeenLastCalledWith(courseId);
            expect(comp.existingCategories()).toEqual(categories);
        });
    });

    describe('ngOnInit in import mode: Course to Exam', () => {
        const groupId = 1;

        beforeEach(async () => {
            const modelingExercise = createModelingExercise(createCourse());
            modelingExercise.id = 1;
            modelingExercise.releaseDate = dayjs();
            modelingExercise.dueDate = dayjs();
            modelingExercise.assessmentDueDate = dayjs();

            routeData$.next({ modelingExercise });
            routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment, { path: 'import' } as UrlSegment]);
            routeParams$.next({ groupId });
        });

        it('should set isImport and isExamMode and remove all dates', async () => {
            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.editorMode.simple()).toBe(false);
            expect(fixture.nativeElement.querySelector('jhi-competency-selection')).toBeNull();
            expect(fixture.nativeElement.querySelector('jhi-grading-instructions-details').closest('[hidden]')).toBeNull();
            expect(comp.isImport()).toBe(true);
            expect(comp.isExamMode()).toBe(true);
            expect(comp.modelingExercise.course).toBeUndefined();
            expect(comp.modelingExercise.assessmentDueDate).toBeUndefined();
            expect(comp.modelingExercise.releaseDate).toBeUndefined();
            expect(comp.modelingExercise.dueDate).toBeUndefined();
        });
    });

    describe('ngOnInit in import mode: Exam to Exam', () => {
        const groupId = 1;

        beforeEach(async () => {
            const exerciseGroup = new ExerciseGroup();
            const modelingExercise = createModelingExercise(undefined, exerciseGroup);
            modelingExercise.id = 1;
            modelingExercise.releaseDate = dayjs();
            modelingExercise.dueDate = dayjs();
            modelingExercise.assessmentDueDate = dayjs();

            routeData$.next({ modelingExercise });
            routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment, { path: 'import' } as UrlSegment]);
            routeParams$.next({ groupId });
        });

        it('should set isImport and isExamMode and remove all dates', async () => {
            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.isImport()).toBe(true);
            expect(comp.isExamMode()).toBe(true);
            expect(comp.modelingExercise.assessmentDueDate).toBeUndefined();
            expect(comp.modelingExercise.releaseDate).toBeUndefined();
            expect(comp.modelingExercise.dueDate).toBeUndefined();
        });
    });

    it('applies the categories selected in Advanced to the modeled exercise', async () => {
        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        comp.editorMode.select(false);
        fixture.detectChanges();
        await fixture.whenStable();

        const newCategories = [new ExerciseCategory('Easy', undefined), new ExerciseCategory('Hard', undefined)];
        fixture.debugElement.query(By.directive(CategorySelectorComponent)).componentInstance.selectedCategories.emit(newCategories);
        expect(comp.modelingExercise.categories).toEqual(newCategories);
    });

    it('should navigate back from the exercise update form', async () => {
        fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();
        const navigateBackSpy = vi.spyOn(navigationUtilService, 'navigateBackFromExerciseUpdate');

        comp.previousState();

        expect(navigateBackSpy).toHaveBeenCalledWith(comp.modelingExercise);
    });

    describe('handleEnterKeyNavigation', () => {
        it('skips the fields in a closed fold and stops at them when it is open', async () => {
            routeData$.next({ modelingExercise: new ModelingExercise(UMLDiagramType.ClassDiagram, { id: 1 } as Course, undefined) });
            routeUrl$.next([{ path: 'new' } as UrlSegment]);
            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            await fixture.whenStable();
            comp.editorMode.select(false);
            comp.exerciseState.patch('competencyLinks', [{ competency: { id: 7 }, weight: 1 }]);
            await fixture.whenStable();
            const fold = (fixture.nativeElement.querySelector('jhi-competency-selection') as HTMLElement).closest('jhi-form-fold') as HTMLElement;
            const before = document.createElement('input');
            const inside = document.createElement('input');
            const after = document.createElement('input');
            fold.before(before);
            fold.querySelector('jhi-competency-selection')!.append(inside);
            fold.after(after);
            const pressEnterIn = (field: HTMLElement) => {
                field.focus();
                comp.handleEnterKeyNavigation(new Event('click'));
                return document.activeElement;
            };

            expect(pressEnterIn(before)).toBe(after);

            fold.querySelector('button')!.click();
            await fixture.whenStable();
            expect(pressEnterIn(before)).toBe(inside);
            expect(pressEnterIn(inside)).toBe(after);
        });

        beforeEach(async () => {
            vi.spyOn(console, 'error').mockImplementation(() => {});

            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        // The markdown editors contain such an input. It is transparent and has no size, so the focus would seem to be lost.
        it('skips a file input between two fields', () => {
            const [before, file, after] = ['text', 'file', 'text'].map((type) => {
                const field = document.createElement('input');
                field.type = type;
                return field;
            });
            document.body.append(fixture.nativeElement);
            fixture.nativeElement.querySelector('#field_problemStatement').append(before, file, after);
            before.focus();

            comp.handleEnterKeyNavigation(new Event('click'));

            expect(document.activeElement).toBe(after);
        });

        it('should prevent default and stop propagation', () => {
            const mockEvent = {
                preventDefault: vi.fn(),
                stopPropagation: vi.fn(),
            } as unknown as Event;

            comp.handleEnterKeyNavigation(mockEvent);

            expect(mockEvent.preventDefault).toHaveBeenCalledOnce();
            expect(mockEvent.stopPropagation).toHaveBeenCalledOnce();
        });

        it('should not navigate when focused on TEXTAREA', () => {
            const textarea = document.createElement('textarea');
            document.body.appendChild(textarea);
            textarea.focus();

            const mockEvent = {
                preventDefault: vi.fn(),
                stopPropagation: vi.fn(),
            } as unknown as Event;

            comp.handleEnterKeyNavigation(mockEvent);

            expect(mockEvent.preventDefault).toHaveBeenCalledOnce();
            document.body.removeChild(textarea);
        });

        it('should not navigate when focused on contentEditable element', () => {
            const editableDiv = document.createElement('div');
            editableDiv.contentEditable = 'true';
            document.body.appendChild(editableDiv);
            editableDiv.focus();

            const mockEvent = {
                preventDefault: vi.fn(),
                stopPropagation: vi.fn(),
            } as unknown as Event;

            comp.handleEnterKeyNavigation(mockEvent);

            expect(mockEvent.preventDefault).toHaveBeenCalledOnce();
            document.body.removeChild(editableDiv);
        });
    });

    describe('invalidReasons', () => {
        let course: Course;
        let titleChannelName: StubTitleChannelNameComponent;

        const filledInExercise = (title = 'Valid title') => {
            const exercise = new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined);
            exercise.title = title;
            exercise.channelName = 'valid-title';
            exercise.mode = ExerciseMode.INDIVIDUAL;
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            return exercise;
        };
        const reasonKeys = () => comp.invalidReasons().map((reason) => reason.translateKey);
        const sectionOf = (title: string) => comp.formSections().find((section) => section.title === formSectionKey(title));

        async function render(exercise: ModelingExercise, advanced = false) {
            routeData$.next({ modelingExercise: exercise });
            routeUrl$.next([{ path: 'new' }] as UrlSegment[]);
            fixture = TestBed.createComponent(ModelingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            if (advanced) {
                comp.editorMode.select(false);
            }
            fixture.detectChanges();
            await fixture.whenStable();
            titleChannelName = fixture.debugElement.query(By.directive(StubTitleChannelNameComponent)).componentInstance;
            comp.timelineStatus.set({ valid: true, empty: false, invalidItems: [] });
            // Read once, so that every later read has to be invalidated by the change under test rather than computed fresh.
            fixture.detectChanges();
            comp.invalidReasons();
            comp.formSections();
        }

        async function typeInto(selector: string, value: string) {
            const input: HTMLInputElement = fixture.debugElement.query(By.css(selector)).nativeElement;
            input.value = value;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            await fixture.whenStable();
        }

        /** Switches the score mode the way the picker does: it emits the new mode. */
        async function switchScoreMode(mode: IncludedInOverallScore): Promise<void> {
            fixture.debugElement.query(By.directive(IncludedInOverallScorePickerComponent)).componentInstance.includedInOverallScoreChange.emit(mode);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        beforeEach(() => {
            course = createCourse();
        });

        it('should report the mandatory fields of an untouched creation form', async () => {
            await render(new ModelingExercise(UMLDiagramType.ClassDiagram, course, undefined));

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.undefined');
            expect(reasonKeys()).toContain('artemisApp.exercise.form.points.undefined');
        });

        it('should report a title shorter than the minimum length', async () => {
            await render(filledInExercise('ab'));

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.minlength');
        });

        it('should forward the timeline reasons', async () => {
            await render(filledInExercise());
            comp.timelineStatus.set({
                valid: false,
                empty: true,
                invalidItems: [
                    {
                        labelStringKey: 'artemisApp.exercise.dueDate',
                        reasonKey: 'artemisApp.exercise.form.timeline.required',
                        dateName: 'Due Date',
                        elementId: 'datepicker-2',
                    },
                ],
            });

            expect(comp.invalidReasons()).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.timeline.required',
                    translateValues: { dateName: 'Due Date' },
                    field: { labelKey: 'artemisApp.exercise.dueDate', elementId: 'datepicker-2' },
                },
            ]);
        });

        it('should follow the title field when it reports a title as already used', async () => {
            await render(filledInExercise());
            expect(reasonKeys()).not.toContain('artemisApp.exercise.form.title.disallowedValue');

            titleChannelName.isTitleDisallowed.set(true);

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.disallowedValue');
            expect(sectionOf('general')?.valid).toBe(false);
        });

        it('should require a channel name only while the channel field is displayed', async () => {
            const exercise = filledInExercise();
            exercise.channelName = undefined;
            await render(exercise);
            expect(reasonKeys()).toContain('artemisApp.exercise.form.channelName.empty');

            titleChannelName.isChannelFieldDisplayed.set(false);

            expect(reasonKeys()).not.toContain('artemisApp.exercise.form.channelName.empty');
        });

        // The bug class a computed() can introduce: a reason that stays after the user fixed the field, or does not come back.
        it('should take decimal points and bonus points typed with a comma or a point', async () => {
            const exercise = filledInExercise();
            await render(exercise, true);

            await typeInto('#field_points', '2,5');
            await typeInto('#field_bonusPoints', '0.75');

            expect(exercise.maxPoints).toBe(2.5);
            expect(exercise.bonusPoints).toBe(0.75);
            expect(comp.invalidReasons()).toEqual([]);
        });

        it('should drop the points reason once points are typed and bring it back when they are cleared', async () => {
            const exercise = filledInExercise();
            exercise.maxPoints = undefined;
            await render(exercise);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(sectionOf('grading')?.valid).toBe(false);

            await typeInto('#field_points', '10');
            expect(comp.invalidReasons()).toEqual([]);
            expect(sectionOf('grading')?.valid).toBe(true);

            await typeInto('#field_points', '');
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(sectionOf('grading')?.valid).toBe(false);
        });

        it('should take the verdict on the bonus points with the field when the score mode changes', async () => {
            await render(filledInExercise(), true);
            await typeInto('#field_bonusPoints', '-1');
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.bonusPoints.customMin']);
            expect(sectionOf('grading')?.valid).toBe(false);

            // The field goes with the score mode, and so does what it said: the grading section used to stay invalid here.
            await switchScoreMode(IncludedInOverallScore.NOT_INCLUDED);
            expect(fixture.debugElement.query(By.css('#field_bonusPoints'))).toBeNull();
            expect(comp.invalidReasons()).toEqual([]);
            expect(sectionOf('grading')?.valid).toBe(true);

            // Back again, the value it still holds is out of range, which the grading section used to call valid.
            await switchScoreMode(IncludedInOverallScore.INCLUDED_COMPLETELY);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.bonusPoints.customMin']);
            expect(sectionOf('grading')?.valid).toBe(false);
        });

        it('should follow the team config component when it changes the mode and the team size', async () => {
            await render(filledInExercise(), true);
            const teamConfig = fixture.debugElement.query(By.directive(TeamConfigFormGroupComponent)).componentInstance as TeamConfigFormGroupComponent;
            const exercise = comp.modelingExercise;

            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = undefined;
            teamConfig.exerciseChange.emit(exercise);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.minTeamSize.required', 'artemisApp.exercise.form.maxTeamSize.required']);
            expect(sectionOf('participation')?.valid).toBe(false);

            exercise.mode = ExerciseMode.INDIVIDUAL;
            teamConfig.exerciseChange.emit(exercise);
            expect(comp.invalidReasons()).toEqual([]);
            expect(sectionOf('participation')?.valid).toBe(true);
        });

        it('should follow the title component when it writes a new title', async () => {
            await render(filledInExercise());
            const titleComponent: StubExerciseTitleChannelNameComponent = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance;

            comp.modelingExercise.title = 'ab';
            titleComponent.exerciseChange.emit(comp.modelingExercise);

            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.title.minlength']);
            expect(sectionOf('general')?.valid).toBe(false);
        });

        it('should report an example solution publication date before the due date, and stop once it is moved', async () => {
            await render(filledInExercise());
            const timeline: ExerciseTimelineComponent = fixture.debugElement.query(By.directive(ExerciseTimelineComponent)).componentInstance;
            const dueDate = dayjs().add(2, 'days');

            timeline.dueDate.set(dueDate);
            timeline.exampleSolutionPublicationDate.set(dueDate.subtract(1, 'day'));
            expect(reasonKeys()).toContain('artemisApp.exercise.exampleSolutionPublicationDateError');

            timeline.exampleSolutionPublicationDate.set(dueDate.add(1, 'day'));
            expect(reasonKeys()).not.toContain('artemisApp.exercise.exampleSolutionPublicationDateError');
        });

        it('should mark the problem and solution sections empty until they are written', async () => {
            await render(filledInExercise());
            expect(sectionOf('problem')?.empty).toBe(true);
            expect(sectionOf('solution')?.empty).toBe(true);

            const problemEditor = fixture.debugElement.query(By.directive(StubMarkdownEditorMonacoComponent));
            expect(problemEditor.componentInstance.statementPreviewRenderer()).toBe(TestBed.inject(ProblemStatementRenderService));
            problemEditor.triggerEventHandler('markdownChange', 'A problem');
            fixture.debugElement.query(By.directive(StubModelingMarkdownExplanationEditorComponent)).triggerEventHandler('markdownChange', 'An explanation');
            expect(sectionOf('problem')?.empty).toBe(false);
            // The explanation alone does not make a solution; the diagram is missing.
            expect(sectionOf('solution')?.empty).toBe(true);

            fixture.debugElement
                .query(By.directive(StubModelingEditorComponent))
                .triggerEventHandler('onModelChanged', { nodes: [{ id: 'class' }], edges: [], version: '4.0.0' } as unknown as UMLModel);
            expect(sectionOf('solution')?.empty).toBe(false);
        });

        it('should forget the drawn example solution when the diagram type changes', async () => {
            const exercise = filledInExercise();
            exercise.exampleSolutionExplanation = 'An explanation';
            await render(exercise);
            fixture.debugElement
                .query(By.directive(StubModelingEditorComponent))
                .triggerEventHandler('onModelChanged', { nodes: [{ id: 'class' }], edges: [], version: '4.0.0' } as unknown as UMLModel);
            expect(sectionOf('solution')?.empty).toBe(false);

            // The model is empty as far as the editor stub reports it, so the type changes without a confirmation.
            selectDiagramTypeOption(1);

            expect(comp.modelingExercise.diagramType).toBe(UMLDiagramType.ActivityDiagram);
            expect(sectionOf('solution')?.empty).toBe(true);
        });

        it('should edit the exercise in place, so that the child components keep the object they were given', async () => {
            const exercise = filledInExercise();
            await render(exercise);
            const titleComponent: StubExerciseTitleChannelNameComponent = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance;

            await typeInto('#field_points', '7');
            selectDiagramTypeOption(1);

            expect(comp.modelingExercise).toBe(exercise);
            expect(titleComponent.exercise()).toBe(exercise);
            expect(exercise.maxPoints).toBe(7);
            expect(exercise.diagramType).toBe(UMLDiagramType.ActivityDiagram);
        });
    });
});
