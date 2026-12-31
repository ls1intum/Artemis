import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { CourseExerciseGeneralSettingsComponent } from 'app/exercise/course-exercise-editor/course-exercise-general-settings.component';
/**
 * Vitest tests for TextExerciseUpdateComponent.
 *
 * vi.mock('monaco-editor') is required because MonacoTextEditorAdapter has static initializers
 * that run before the path alias mock can take effect. vi.mock hoists to file top.
 */
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

vi.mock('monaco-editor', () => ({
    editor: { create: () => ({}), createModel: () => ({}), defineTheme: () => {}, setTheme: () => {} },
    languages: { register: () => {}, setMonarchTokensProvider: () => {}, setLanguageConfiguration: () => {}, registerCompletionItemProvider: () => ({ dispose: () => {} }) },
    Range: class {
        constructor(
            public startLineNumber: number,
            public startColumn: number,
            public endLineNumber: number,
            public endColumn: number,
        ) {}
    },
    Position: class {
        constructor(
            public lineNumber: number,
            public column: number,
        ) {}
    },
    KeyCode: { Backspace: 1, Tab: 2, Enter: 3, Escape: 9, Delete: 10 },
    KeyMod: { CtrlCmd: 2048, Shift: 1024, Alt: 512, WinCtrl: 256 },
    MarkerSeverity: { Error: 8, Warning: 4, Info: 2, Hint: 1 },
    Uri: { parse: (s: string) => ({ toString: () => s }) },
}));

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
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Data, Params, UrlSegment, provideRouter } from '@angular/router';
import { BehaviorSubject, of, throwError } from 'rxjs';
import { provideTranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockInstance } from 'ng-mocks';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import dayjs from 'dayjs/esm';
import { Component, forwardRef, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { AccountService } from 'app/core/auth/account.service';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';

import { TextExerciseUpdateComponent } from 'app/text/manage/text-exercise/update/text-exercise-update.component';
import { TextExerciseService } from 'app/text/manage/text-exercise/service/text-exercise.service';
import { TextExercise } from 'app/text/shared/entities/text-exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { ExerciseMode, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';

import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseGroupTimelineLockStubComponent } from 'test/helpers/stubs/exercise/exercise-group-timeline-lock-stub.component';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { PresentationScoreComponent } from 'app/exercise/presentation-score/presentation-score.component';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { scrollToFormField } from 'app/shared-ui/form/form-section/form-section-scroll';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { FeatureOverlayComponent } from 'app/shared-ui/components/feature-overlay/feature-overlay.component';
import { ExerciseTimelineComponent } from 'app/exercise/exercise-timeline/exercise-timeline.component';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { ExerciseUpdatePlagiarismComponent } from 'app/plagiarism/manage/exercise-update-plagiarism/exercise-update-plagiarism.component';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';

// NOTE: Do NOT import MarkdownEditorMonacoComponent here - it transitively imports monaco-editor
// which causes static initializers to run before mocks are applied.

// Mock component to replace MarkdownEditorMonacoComponent without importing the real one
@Component({ selector: 'jhi-markdown-editor-monaco', template: '', standalone: true })
class MockMarkdownEditorMonacoComponent {
    readonly statementPreviewRenderer = input<ProblemStatementRenderService>();
    readonly framed = input(false);
    markdown = input<string>('');
    domainActions = input<unknown[]>([]);
    markdownChange = output<string>();
    flushPendingTextChange = vi.fn();
}

class MockTitleChannelNameComponent {
    isValid = signal(true);
    isChannelFieldDisplayed = signal(true);
    isTitleDisallowed = signal(false);
}

// Stub for ExerciseTitleChannelNameComponent - ng-mocks MockComponent doesn't handle viewChild properly.
// Provided under the real class, so that the host's viewChild(ExerciseTitleChannelNameComponent) finds it.
@Component({
    selector: 'jhi-exercise-title-channel-name',
    template: '',
    standalone: true,
    providers: [{ provide: ExerciseTitleChannelNameComponent, useExisting: forwardRef(() => StubExerciseTitleChannelNameComponent) }],
})
class StubExerciseTitleChannelNameComponent {
    exercise = input<TextExercise | undefined>();
    titlePattern = input<string>('');
    minTitleLength = input<number>(0);
    isExamMode = input<boolean>(false);
    simpleMode = input(false);
    isImport = input<boolean>(false);
    hideTitleLabel = input<boolean>(false);
    course = input<Course>();
    isEditFieldDisplayedRecord = input<Record<string, boolean>>();
    courseId = input<number>();
    onTitleChange = output<string>();
    onChannelNameChange = output<string>();
    exerciseChange = output<TextExercise>();
    // Use a method that returns a mock instance instead of viewChild
    private readonly _titleChannelNameComponent = new MockTitleChannelNameComponent();
    titleChannelNameComponent = () => this._titleChannelNameComponent;
}

// Stub for ExerciseUpdatePlagiarismComponent, provided under the real class for the host's viewChild
@Component({
    selector: 'jhi-exercise-update-plagiarism',
    template: '<input id="plagiarism-similarity-threshold" />',
    standalone: true,
    providers: [{ provide: ExerciseUpdatePlagiarismComponent, useExisting: forwardRef(() => StubExerciseUpdatePlagiarismComponent) }],
})
class StubExerciseUpdatePlagiarismComponent {
    // Required, and read by the label, as in the real component: a computed() that asks for the label before the input is bound fails.
    exercise = input.required<TextExercise>();
    exerciseChange = output<TextExercise>();
    isFormValid = signal(true);
    invalidControlNames = signal<string[]>([]);
    teamMode = input(false);
    getMinimumSizeLabel = () => (this.exercise() ? 'artemisApp.plagiarism.minimumSize' : '');
}

// Stub for TeamConfigFormGroupComponent
@Component({ selector: 'jhi-team-config-form-group', template: '', standalone: true })
class StubTeamConfigFormGroupComponent {
    exercise = input.required<TextExercise>();
    isImport = input<boolean>(false);
    exerciseChange = output<TextExercise>();

    /** Changes the team config the way the real component does: it writes onto the exercise, then emits it. */
    changeTeamConfig(mode: ExerciseMode, minTeamSize?: number) {
        const exercise = this.exercise();
        exercise.mode = mode;
        exercise.teamAssignmentConfig = undefined;
        if (mode === ExerciseMode.TEAM) {
            exercise.teamAssignmentConfig = new TeamAssignmentConfig();
            exercise.teamAssignmentConfig.minTeamSize = minTeamSize;
            exercise.teamAssignmentConfig.maxTeamSize = 5;
        }
        this.exerciseChange.emit(exercise);
    }
}

describe('TextExercise Management Update Component', () => {
    let component: TextExerciseUpdateComponent;
    let fixture: ComponentFixture<TextExerciseUpdateComponent>;
    let textExerciseService: TextExerciseService;
    let calendarService: CalendarService;

    let routeData$: BehaviorSubject<Data>;
    let routeUrl$: BehaviorSubject<UrlSegment[]>;
    let routeParams$: BehaviorSubject<Params>;

    const createCourse = (id = 1): Course => {
        const course = new Course();
        course.id = id;
        return course;
    };

    const createExercise = (course?: Course, exerciseGroup?: ExerciseGroup): TextExercise => {
        const exercise = new TextExercise(course, exerciseGroup);
        exercise.id = undefined;
        exercise.title = 'Test Text Exercise';
        exercise.channelName = 'test-channel';
        return exercise;
    };

    const createExistingExercise = (): TextExercise => {
        const exercise = createExercise(createCourse());
        exercise.id = 123;
        return exercise;
    };

    beforeEach(async () => {
        routeData$ = new BehaviorSubject<Data>({ textExercise: createExercise(createCourse()) });
        routeUrl$ = new BehaviorSubject([{ path: 'new' }] as UrlSegment[]);
        routeParams$ = new BehaviorSubject<Params>({ courseId: 1 });

        await TestBed.configureTestingModule({
            imports: [TextExerciseUpdateComponent],
            providers: [
                { provide: AccountService, useValue: { userIdentity: signal(undefined), hasAnyAuthorityDirect: () => true } },
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                {
                    provide: ActivatedRoute,
                    useValue: {
                        data: routeData$.asObservable(),
                        url: routeUrl$.asObservable(),
                        params: routeParams$.asObservable(),
                        snapshot: { paramMap: { get: () => null } },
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
                    },
                },
                {
                    provide: ExerciseGroupService,
                    useValue: {
                        find: vi.fn().mockReturnValue(of(new ExerciseGroup())),
                    },
                },
                {
                    provide: CalendarService,
                    useValue: {
                        reloadEvents: vi.fn(),
                    },
                },
                { provide: ProfileService, useClass: MockProfileService },
                provideTranslateService(),
            ],
        })
            .overrideComponent(TextExerciseUpdateComponent, {
                set: {
                    imports: [
                        FormsModule,
                        CourseTitleBarTitleDirective,
                        CourseTitleBarActionsDirective,
                        EditorModeSwitchComponent,
                        FormFoldComponent,
                        FormSectionComponent,
                        FormSectionNavigationComponent,
                        StubTeamConfigFormGroupComponent,
                        CourseExerciseGeneralSettingsComponent,
                        PointsInputComponent,
                        TumAetUiMessageComponent,
                        MockDirective(TranslateDirective),
                        FaIconComponent,
                        ArtemisTranslatePipe,
                        StubExerciseTitleChannelNameComponent,
                        MockComponent(IncludedInOverallScorePickerComponent),
                        PresentationScoreComponent,
                        MockComponent(GradingInstructionsDetailsComponent),
                        MockComponent(DocumentationButtonComponent),
                        MockComponent(FormFooterComponent),
                        MockComponent(CompetencySelectionComponent),
                        MockMarkdownEditorMonacoComponent,
                        StubExerciseUpdatePlagiarismComponent,
                        MockComponent(FeatureOverlayComponent),
                        ExerciseGroupTimelineLockStubComponent,
                        ExerciseTimelineComponent,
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

        textExerciseService = TestBed.inject(TextExerciseService);
        calendarService = TestBed.inject(CalendarService);
    });

    afterEach(() => {
        vi.clearAllMocks();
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

        const sections = () => component.formSections().map((section) => section.title.split('.').at(-1));

        // The shell is rendered before the page in it, so the title bar must also cope with a page that is not initialized yet.
        const renderForm = async (path: string, exercise: TextExercise) => {
            routeData$.next({ textExercise: exercise });
            routeUrl$.next(path.split('/').map((segment) => ({ path: segment }) as UrlSegment));
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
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
            const exercise = createExercise(createCourse());
            exercise.difficulty = DifficultyLevel.HARD;
            exercise.startDate = dayjs();
            await renderForm('new', exercise);
            expect(fixture.nativeElement.querySelector('[data-testid="difficulty-picker"]')).toBeNull();
            expect(fixture.nativeElement.querySelectorAll('[data-testid="form-section-link"]').length).toBeGreaterThan(0);
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).not.toBeNull();
        });

        it('puts the title and the mode switch into the title bar, and every section into a panel', async () => {
            await renderForm('new', createExercise(createCourse()));
            expect(inTitleBar('h5#jhi-text-exercise-heading-create')).not.toBeNull();
            expect(fixture.nativeElement.querySelectorAll('hr, h2')).toHaveLength(0);
            expect(headingIds()).toEqual(['general', 'problem', 'schedule', 'grading']);

            const [, advanced] = Array.from(titleBar.nativeElement.querySelectorAll('[data-testid="editor-mode-switch"] button')) as HTMLButtonElement[];
            advanced.click();
            await update();
            expect(component.editorMode.simple()).toBe(false);
            expect(headingIds()).toEqual(['general', 'problem', 'participation', 'solution', 'schedule', 'grading']);
        });

        it.each([
            ['edit', '[data-testid="jhi-text-exercise-heading-edit"]'],
            ['import', '#jhi-text-exercise-heading-import'],
        ])('shows the title and the mode switch for %s', async (path, heading) => {
            await renderForm(path, createExistingExercise());
            expect(inTitleBar(heading)).not.toBeNull();
            expect(titleBar.nativeElement.querySelectorAll('h5')).toHaveLength(1);
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).not.toBeNull();
        });

        it('offers no mode switch in an exam', async () => {
            await renderForm('exercise-groups', createExercise(undefined, new ExerciseGroup()));
            expect(inTitleBar('h5')).not.toBeNull();
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).toBeNull();
        });

        it('has no participation and no schedule in exams', async () => {
            await renderForm('exercise-groups', createExercise(undefined, new ExerciseGroup()));
            expect(sections()).toEqual(['general', 'problem', 'solution', 'grading']);
            expect(fixture.nativeElement.querySelector('jhi-team-config-form-group, jhi-exercise-timeline')).toBeNull();
        });

        it('shows participation in the simple mode while the team size is invalid', async () => {
            const exercise = createExercise(createCourse());
            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = new TeamAssignmentConfig();
            exercise.teamAssignmentConfig.minTeamSize = 5;
            exercise.teamAssignmentConfig.maxTeamSize = 2;
            await renderForm('new', exercise);
            expect(component.editorMode.simple()).toBe(true);
            expect(sections()).toContain('participation');
            expect(headingIds()).toEqual(sections());
            expect(component.formSections().find((section) => section.title === formSectionKey('participation'))?.valid).toBe(false);
        });

        // The navigation finds a section by its heading, so a link without a heading would lead nowhere.
        it.each([
            { path: 'new', exam: false },
            { path: 'edit', exam: false },
            { path: 'import', exam: false },
            { path: 'exercise-groups', exam: true },
            { path: 'exercise-groups/import', exam: true },
        ])('links every heading of the page in its order for $path', async ({ path, exam }) => {
            const exercise = exam ? createExercise(undefined, new ExerciseGroup()) : createExercise(createCourse());
            exercise.id = path === 'new' || path === 'exercise-groups' ? undefined : 42;
            await renderForm(path, exercise);
            for (const simple of [true, false]) {
                component.editorMode.select(simple);
                await update();
                const texts = (selector: string) => Array.from(fixture.nativeElement.querySelectorAll(selector) as NodeListOf<HTMLElement>).map((element) => element.textContent);
                expect(headingIds()).toEqual(sections());
                expect(texts('.form-section-link-title')).toEqual(texts('jhi-form-section:not([hidden]) h3'));
            }
        });

        it('names the first field to correct in the order of the page', async () => {
            const exercise = createExercise(createCourse());
            exercise.title = '';
            exercise.mode = ExerciseMode.TEAM;
            exercise.maxPoints = undefined;
            exercise.dueDate = dayjs();
            exercise.releaseDate = exercise.dueDate.add(1, 'day');
            await renderForm('new', exercise);
            const fields = component.invalidReasons().map((reason) => reason.field?.labelKey);
            expect([...new Set(fields)]).toEqual([
                'artemisApp.lecture.title',
                'artemisApp.exercise.teamAssignmentConfig.teamSize',
                'artemisApp.exercise.dueDate',
                'artemisApp.exercise.points',
            ]);
        });

        it('groups rarely used settings in folds that are closed at first', async () => {
            const exercise = createExercise(createCourse());
            exercise.competencyLinks = [{ competency: { id: 7 }, weight: 1 }];
            exercise.gradingCriteria = [{ title: 'Structure', structuredGradingInstructions: [] }];
            await renderForm('new', exercise);
            component.editorMode.select(false);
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

        it('sums up the presentation setting while its fold is closed', async () => {
            const exercise = createExercise(createCourse());
            exercise.course!.presentationScore = 2;
            await renderForm('new', exercise);
            component.editorMode.select(false);
            await update();
            const fold = (fixture.nativeElement.querySelector('jhi-presentation-score-checkbox') as HTMLElement).closest('jhi-form-fold') as HTMLElement;
            const summary = () => fold.querySelector('.form-fold-summary')!.textContent;
            expect(fold.hidden).toBe(false);
            expect(summary()).toContain('artemisApp.exercise.form.folds.off');

            (fold.querySelector('#field_presentationScoreEnabled') as HTMLInputElement).click();
            await update();
            expect(component.textExercise.presentationScoreEnabled).toBe(true);
            expect(summary()).toContain('artemisApp.exercise.form.folds.on');
        });

        it('leads to the assessment instructions each time they cannot be saved, and marks them until they are corrected', async () => {
            const accepted = signal(true);
            MockInstance(GradingInstructionsDetailsComponent, 'isTextAccepted', () => accepted());
            await renderForm('new', createExercise(createCourse()));
            component.editorMode.select(false);
            await update();
            const trigger = () => fixture.nativeElement.querySelector('jhi-grading-instructions-details').closest('jhi-form-fold').querySelector('button') as HTMLElement;
            expect(trigger().getAttribute('aria-expanded')).toBe('false');
            const instructions = component.gradingInstructionsDetails()!;
            vi.spyOn(instructions, 'prepareForSave').mockImplementation(accepted);
            const focusText = vi.spyOn(instructions, 'focusText');
            const content = fixture.nativeElement.querySelector('.page-scroll-layout__content') as HTMLElement;
            content.scrollTo = vi.fn();
            const grading = () => component.formSections().find((section) => section.title === formSectionKey('grading'))?.valid;
            component.exerciseState.patch('maxPoints', 10);
            expect(grading()).toBe(true);

            accepted.set(false);
            // The user may close the fold without a correction. The next attempt must lead there again.
            for (const attempt of [1, 2]) {
                component.save();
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
            await renderForm('new', createExercise(createCourse()));
            for (const host of fixture.nativeElement.querySelectorAll('jhi-exercise-group-timeline-lock') as NodeListOf<HTMLElement>) {
                expect(host.classList).toContain('hidden');
            }
            const footer = fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent;
            expect(footer.sections()).toEqual(component.formSections());
        });

        it('tells the plagiarism settings whether the exercise is worked on in teams', async () => {
            const exercise = createExistingExercise();
            exercise.plagiarismDetectionConfig = { continuousPlagiarismControlEnabled: true };
            routeData$.next({ textExercise: exercise });
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const plagiarism = fixture.debugElement.query(By.directive(StubExerciseUpdatePlagiarismComponent)).componentInstance as StubExerciseUpdatePlagiarismComponent;
            expect(plagiarism.teamMode()).toBe(false);

            component.textExercise.mode = ExerciseMode.TEAM;
            fixture.changeDetectorRef.markForCheck();
            fixture.detectChanges();

            expect(plagiarism.teamMode()).toBe(true);
        });

        it('puts the plagiarism settings into a closed fold of the grading section, between the instructions and the presentation', async () => {
            const exercise = createExercise(createCourse());
            exercise.plagiarismDetectionConfig = { continuousPlagiarismControlEnabled: true };
            await renderForm('new', exercise);
            component.isPlagiarismEnabled.set(true);
            component.editorMode.select(false);
            await update();
            const section = fixture.nativeElement.querySelector(`[id="${formSectionKey('grading')}"]`)!.closest('jhi-form-section') as HTMLElement;
            const contents = ['jhi-grading-instructions-details', 'jhi-exercise-update-plagiarism', 'jhi-presentation-score-checkbox'];
            const folds = Array.from(section.querySelectorAll('jhi-form-fold')) as HTMLElement[];
            expect(folds.map((fold) => contents.findIndex((content) => fold.querySelector(content)))).toEqual([0, 1, 2]);
            const plagiarism = folds[1];
            expect(plagiarism.hidden).toBe(false);
            expect(plagiarism.querySelector('button')!.getAttribute('aria-expanded')).toBe('false');
            expect(plagiarism.querySelector('.form-fold-title')!.textContent).toContain('artemisApp.plagiarism.plagiarismControl');
            const summary = () => plagiarism.querySelector('.form-fold-summary')!.textContent;
            expect(summary()).toContain('artemisApp.exercise.form.folds.on');
            // Continuous plagiarism control skips team exercises.
            component.textExercise.mode = ExerciseMode.TEAM;
            fixture.changeDetectorRef.markForCheck();
            await update();
            expect(summary()).toContain('artemisApp.exercise.form.folds.off');
            component.textExercise.mode = ExerciseMode.INDIVIDUAL;
            fixture.changeDetectorRef.markForCheck();
            await update();
            expect(summary()).toContain('artemisApp.exercise.form.folds.on');
            // Without the module the settings have no effect.
            component.isPlagiarismEnabled.set(false);
            await update();
            expect(summary()).toContain('artemisApp.exercise.form.folds.off');
            expect(fixture.nativeElement.querySelector('.page-scroll-layout__content > .form-page-panel')).toBeNull();
        });

        it('opens the fold of the plagiarism settings for an invalid value, and again for a jump of the footer', async () => {
            const exercise = createExercise(createCourse());
            exercise.maxPoints = 10;
            exercise.plagiarismDetectionConfig = { continuousPlagiarismControlEnabled: true };
            await renderForm('new', exercise);
            const plagiarism = fixture.debugElement.query(By.directive(StubExerciseUpdatePlagiarismComponent));
            const fold = (plagiarism.nativeElement as HTMLElement).closest('jhi-form-fold') as HTMLElement;
            const grading = () => component.formSections().find((section) => section.title === formSectionKey('grading'))?.valid;
            // The simple mode hides the settings until one of them blocks saving.
            expect(fold.hidden).toBe(true);
            expect(grading()).toBe(true);

            (plagiarism.componentInstance as StubExerciseUpdatePlagiarismComponent).invalidControlNames.set(['similarityThreshold']);
            (plagiarism.componentInstance as StubExerciseUpdatePlagiarismComponent).isFormValid.set(false);
            await update();
            const trigger = fold.querySelector('button')!;
            expect(fold.hidden).toBe(false);
            expect(trigger.getAttribute('aria-expanded')).toBe('true');
            expect(fold.querySelector('.form-fold-summary')!.classList).toContain('text-state-danger');
            expect(grading()).toBe(false);

            trigger.click();
            await update();
            expect(trigger.getAttribute('aria-expanded')).toBe('false');
            fixture.nativeElement.querySelector('.page-scroll-layout__content').scrollTo = vi.fn();
            // The footer leads to the field of the first reason.
            expect(scrollToFormField(component.invalidReasons()[0].field!.elementId)).toBe(true);
            await update();
            expect(trigger.getAttribute('aria-expanded')).toBe('true');
            await vi.waitFor(() => expect(document.activeElement?.id).toBe('plagiarism-similarity-threshold'));
        });
    });

    describe('course editor modes', () => {
        it('blocks saving a publication date when the final pending edit clears the example solution', async () => {
            const exercise = createExistingExercise();
            exercise.maxPoints = 10;
            exercise.exampleSolution = 'Published solution';
            exercise.exampleSolutionPublicationDate = dayjs().add(1, 'day');
            routeData$.next({ textExercise: exercise });
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            const solution = fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent))[1].componentInstance as MockMarkdownEditorMonacoComponent;
            solution.flushPendingTextChange.mockImplementationOnce(() => solution.markdownChange.emit(''));
            const update = vi.spyOn(textExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: exercise })));
            const footer = fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent;
            expect(footer.isDisabled()).toBe(false);
            expect(footer.invalidReasons()).toEqual([]);
            footer.save.emit();
            await fixture.whenStable();

            expect(exercise.exampleSolution).toBe('');
            expect(update).not.toHaveBeenCalled();
            expect(footer.isDisabled()).toBe(true);
            expect(component.isSaving()).toBe(false);
        });

        it('keeps an invalid rubric accessible and blocks saving its last accepted value', async () => {
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            const prepare = vi.spyOn(component.gradingInstructionsDetails()!, 'prepareForSave').mockReturnValue(false);
            const create = vi.spyOn(textExerciseService, 'create');
            component.editorMode.select(!component.editorMode.simple());
            expect(component.editorMode.simple()).toBe(false);
            await component.save();
            expect(create).not.toHaveBeenCalled();

            prepare.mockReturnValue(true);
            component.editorMode.select(!component.editorMode.simple());
            expect(component.editorMode.simple()).toBe(true);
            prepare.mockReturnValue(false);
            await component.save();
            await fixture.whenStable();
            expect(component.editorMode.simple()).toBe(false);
            expect(create).not.toHaveBeenCalled();
            expect(fixture.nativeElement.querySelector('jhi-grading-instructions-details').closest('[hidden]')).toBeNull();
        });

        it('defers advanced editors and data-backed controls until first use and retains their instances on later switches', async () => {
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const element: HTMLElement = fixture.nativeElement;
            const selectors = [
                'jhi-category-selector',
                'jhi-competency-selection',
                'jhi-presentation-score-checkbox',
                'jhi-team-config-form-group',
                'jhi-grading-instructions-details',
                'jhi-exercise-update-plagiarism',
            ];
            const editors = () => fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent)).map((el) => el.componentInstance);
            const problemEditor = editors()[0];
            expect(editors()).toEqual([problemEditor]);
            for (const selector of selectors) {
                expect(element.querySelector(selector)).toBeNull();
            }
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            const advancedControls = selectors.map((selector) => element.querySelector<HTMLElement>(selector)!);
            expect(advancedControls.every(Boolean)).toBe(true);
            const solutionEditor = editors()[1];
            expect(solutionEditor).toBeDefined();
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            for (const [index, selector] of selectors.entries()) {
                expect(element.querySelector(selector)).toBe(advancedControls[index]);
                expect(advancedControls[index].closest('[hidden]')).not.toBeNull();
            }
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(editors()).toEqual([problemEditor, solutionEditor]);
            expect(selectors.map((selector) => element.querySelector(selector))).toEqual(advancedControls);
        });

        it('keeps unsaved rubric and markdown changes across switches between the modes', async () => {
            const exercise = createExistingExercise();
            exercise.categories = [new ExerciseCategory('Theory', undefined)];
            exercise.bonusPoints = 2;
            exercise.gradingInstructions = 'Award one point for the proof.';
            routeData$.next({ textExercise: exercise });
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const element: HTMLElement = fixture.nativeElement;
            const sections = () => component.formSections().map((section) => section.title.split('.').at(-1));

            expect(sections()).toEqual(['general', 'problem', 'schedule', 'grading']);
            expect(element.querySelector('jhi-grading-instructions-details')).toBeNull();

            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(sections()).toEqual(['general', 'problem', 'participation', 'solution', 'schedule', 'grading']);
            const rubric = element.querySelector('jhi-grading-instructions-details')!;
            const editors = fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent));
            const solution = editors[1].componentInstance as MockMarkdownEditorMonacoComponent;
            solution.flushPendingTextChange.mockImplementationOnce(() => solution.markdownChange.emit('New solution'));
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(rubric.closest('[hidden]')).not.toBeNull();
            expect(exercise.exampleSolution).toBe('New solution');
            expect(exercise.gradingInstructions).toBe('Award one point for the proof.');
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(element.querySelector('jhi-grading-instructions-details')).toBe(rubric);
        });

        it('validates existing plagiarism settings when the rest of the advanced form has never opened', async () => {
            const exercise = createExistingExercise();
            exercise.maxPoints = 10;
            exercise.plagiarismDetectionConfig = { continuousPlagiarismControlEnabled: true, similarityThreshold: 125 };
            routeData$.next({ textExercise: exercise });
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const plagiarism = fixture.debugElement.query(By.directive(StubExerciseUpdatePlagiarismComponent)).componentInstance as StubExerciseUpdatePlagiarismComponent;
            plagiarism.invalidControlNames.set(['similarityThreshold']);
            plagiarism.isFormValid.set(false);
            fixture.detectChanges();
            const panel = fixture.nativeElement.querySelector('jhi-exercise-update-plagiarism') as HTMLElement;
            expect(panel.closest('[hidden]')).toBeNull();
            expect(component.invalidReasons().map((reason) => reason.translateKey)).toContain('artemisApp.exercise.form.continuousPlagiarismControl.similarityThreshold.pattern');
            expect(fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent))).toHaveLength(1);
            expect(fixture.debugElement.query(By.directive(PresentationScoreComponent))).toBeNull();
        });

        it('exposes blocking hidden values and keeps the field open while correcting it', async () => {
            const exercise = createExistingExercise();
            exercise.exampleSolutionPublicationDate = dayjs().add(1, 'day');
            exercise.bonusPoints = -1;
            routeData$.next({ textExercise: exercise });
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const element: HTMLElement = fixture.nativeElement;
            const solution = element.querySelector('#exampleSolution')!;
            const bonus = element.querySelector('#field_bonusPoints')!;
            expect(solution.closest('[hidden]')).toBeNull();
            expect(bonus.closest('[hidden]')).toBeNull();
            component.exerciseState.patch('exampleSolution', 'First line');
            component.exerciseState.patch('bonusPoints', 0);
            fixture.detectChanges();
            expect(solution.closest('[hidden]')).toBeNull();
            expect(bonus.closest('[hidden]')).toBeNull();
            expect(component.formSections().find((section) => section.title.endsWith('.solution'))?.valid).toBe(true);
        });

        it('keeps the mode selector out of exam workflows', async () => {
            routeUrl$.next([{ path: 'exercise-groups' }] as UrlSegment[]);
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            expect(component.editorMode.simple()).toBe(false);
            expect(fixture.nativeElement.querySelector('jhi-grading-instructions-details')).toBeTruthy();
        });
    });

    describe('save', () => {
        describe('existing exercise', () => {
            it('should call update service and refresh calendar events on save for existing entity', async () => {
                const exercise = createExistingExercise();
                routeData$.next({ textExercise: exercise });
                routeUrl$.next([{ path: 'exercise-groups' }] as UrlSegment[]);

                fixture = TestBed.createComponent(TextExerciseUpdateComponent);
                component = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();

                vi.spyOn(textExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: exercise })));
                const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');

                component.save();
                await fixture.whenStable();

                expect(textExerciseService.update).toHaveBeenCalledWith(exercise, {});
                expect(component.isSaving()).toBe(false);
                expect(refreshSpy).toHaveBeenCalledOnce();
            });

            it('should flush grading instructions before setting isSaving', async () => {
                const exercise = createExistingExercise();
                routeData$.next({ textExercise: exercise });
                routeUrl$.next([{ path: 'exercise-groups' }] as UrlSegment[]);

                fixture = TestBed.createComponent(TextExerciseUpdateComponent);
                component = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();

                let savingDuringFlush = false;
                const prepareForSave = vi.spyOn(component.gradingInstructionsDetails()!, 'prepareForSave').mockImplementation(() => {
                    savingDuringFlush = component.isSaving();
                    return true;
                });
                vi.spyOn(textExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: exercise })));

                component.save();
                await fixture.whenStable();

                expect(prepareForSave).toHaveBeenCalledOnce();
                expect(savingDuringFlush).toBe(false);
            });

            it('should abort the save when the grading instructions could not be parsed', async () => {
                const exercise = createExistingExercise();
                routeData$.next({ textExercise: exercise });
                routeUrl$.next([{ path: 'exercise-groups' }] as UrlSegment[]);

                fixture = TestBed.createComponent(TextExerciseUpdateComponent);
                component = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();

                vi.spyOn(component.gradingInstructionsDetails()!, 'prepareForSave').mockReturnValue(false);
                const update = vi.spyOn(textExerciseService, 'update');

                component.save();
                await fixture.whenStable();

                // The exercise still holds the previous grading criteria, so sending it would persist
                // criteria the user no longer sees and discard the text they typed.
                expect(update).not.toHaveBeenCalled();
                expect(component.isSaving()).toBe(false);
            });

            it('should error during save', async () => {
                const exercise = createExistingExercise();
                routeData$.next({ textExercise: exercise });
                routeUrl$.next([{ path: 'exercise-groups' }] as UrlSegment[]);

                fixture = TestBed.createComponent(TextExerciseUpdateComponent);
                component = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();

                const onErrorSpy = vi.spyOn(component as any, 'onSaveError');
                vi.spyOn(textExerciseService, 'update').mockReturnValue(throwError(() => new HttpErrorResponse({ error: { title: 'some-error' } })));

                component.save();
                await fixture.whenStable();

                expect(onErrorSpy).toHaveBeenCalledOnce();
            });
        });

        describe('new exercise', () => {
            it('should call create service and refresh calendar events on save for new entity', async () => {
                const exercise = createExercise(createCourse());
                routeData$.next({ textExercise: exercise });
                routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

                fixture = TestBed.createComponent(TextExerciseUpdateComponent);
                component = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();

                vi.spyOn(textExerciseService, 'create').mockReturnValue(of(new HttpResponse({ body: exercise })));
                const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');

                component.save();
                await fixture.whenStable();

                expect(textExerciseService.create).toHaveBeenCalledWith(exercise);
                expect(component.isSaving()).toBe(false);
                expect(refreshSpy).toHaveBeenCalledOnce();
            });
        });

        describe('imported exercise', () => {
            it('should call import service on save for new entity', async () => {
                const exercise = createExercise(createCourse());
                routeData$.next({ textExercise: exercise });
                routeUrl$.next([{ path: 'import' }] as UrlSegment[]);

                fixture = TestBed.createComponent(TextExerciseUpdateComponent);
                component = fixture.componentInstance;
                fixture.detectChanges();
                await fixture.whenStable();

                vi.spyOn(textExerciseService, 'import').mockReturnValue(of(new HttpResponse({ body: exercise })));

                component.save();
                await fixture.whenStable();

                expect(textExerciseService.import).toHaveBeenCalledWith(exercise);
                expect(component.isSaving()).toBe(false);
            });
        });
    });

    describe('exam exercise', () => {
        it('should be in exam mode', async () => {
            const exerciseGroup = new ExerciseGroup();
            const exercise = createExercise(undefined, exerciseGroup);
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'exercise-groups' }] as UrlSegment[]);

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isExamMode()).toBe(true);
            expect(component.textExercise).toEqual(exercise);
        });
    });

    describe('ngOnInit for course exercise', () => {
        it('should not be in exam mode', async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isExamMode()).toBe(false);
            expect(component.textExercise).toEqual(exercise);
        });

        it('should initialize component for course exercise', async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            // Verify component is properly initialized
            expect(component.textExercise).toBeDefined();
            expect(component.backupExercise).toBeDefined();
            expect(component.isSaving()).toBe(false);
        });

        it('should render one timeline containing all exercise dates', async () => {
            const exercise = createExercise(createCourse());
            exercise.releaseDate = dayjs().add(1, 'hour');
            exercise.startDate = dayjs().add(2, 'hours');
            exercise.dueDate = dayjs().add(1, 'day');
            exercise.assessmentDueDate = dayjs().add(2, 'days');
            exercise.exampleSolutionPublicationDate = dayjs().add(3, 'days');
            routeData$.next({ textExercise: exercise });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            const timelines = fixture.debugElement.queryAll(By.directive(ExerciseTimelineComponent));
            const timeline = timelines[0].componentInstance as ExerciseTimelineComponent;

            expect(timelines).toHaveLength(1);
            expect(timeline.releaseDate()).toBe(exercise.releaseDate);
            expect(timeline.startDate()).toBe(exercise.startDate);
            expect(timeline.dueDate()).toBe(exercise.dueDate);
            expect(timeline.assessmentDueDate()).toBe(exercise.assessmentDueDate);
            expect(timeline.exampleSolutionPublicationDate()).toBe(exercise.exampleSolutionPublicationDate);
            expect(timeline.exampleSolutionPublicationDateErrorStringKey()).toBe('artemisApp.exercise.exampleSolutionPublicationDateRequiresExampleSolution');

            const solution = fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent))[1].componentInstance as MockMarkdownEditorMonacoComponent;
            solution.markdownChange.emit('Example solution');
            fixture.detectChanges();
            expect(timeline.exampleSolutionPublicationDateErrorStringKey()).toBeUndefined();
        });

        it('should render the group date notice above the timeline', async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ textExercise: exercise });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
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
    });

    describe('ngOnInit in import mode: Course to Course', () => {
        it('should set isImport and remove all dates', async () => {
            const exercise = createExercise(createCourse());
            exercise.id = 1;
            exercise.releaseDate = dayjs();
            exercise.startDate = dayjs();
            exercise.dueDate = dayjs();
            exercise.assessmentDueDate = dayjs();
            exercise.exampleSolutionPublicationDate = dayjs();
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'import' }] as UrlSegment[]);
            routeParams$.next({ courseId: 1 });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isImport()).toBe(true);
            expect(component.isExamMode()).toBe(false);
            expect(component.textExercise.assessmentDueDate).toBeUndefined();
            expect(component.textExercise.releaseDate).toBeUndefined();
            expect(component.textExercise.startDate).toBeUndefined();
            expect(component.textExercise.dueDate).toBeUndefined();
            expect(component.textExercise.exampleSolutionPublicationDate).toBeUndefined();

            const timeline = fixture.debugElement.query(By.directive(ExerciseTimelineComponent)).componentInstance as ExerciseTimelineComponent;
            const exampleSolutionPublicationDateItem = timeline.timelineItems().find((item) => item.labelStringKey === 'artemisApp.exercise.exampleSolutionPublicationDate');
            const otherTimelineItems = timeline.timelineItems().filter((item) => item.labelStringKey !== 'artemisApp.exercise.exampleSolutionPublicationDate');

            expect(exampleSolutionPublicationDateItem?.disabled).toBe(true);
            expect(otherTimelineItems.every((item) => !item.disabled)).toBe(true);
        });

        it('loads category suggestions for the target course when Advanced is first opened during import', async () => {
            const categoryRequest = TestBed.inject(CourseManagementService).findAllCategoriesOfCourse;

            const exercise = createExercise(createCourse());
            exercise.id = 1;
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'import' }] as UrlSegment[]);
            routeParams$.next({ courseId: 12 });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(categoryRequest).not.toHaveBeenCalled();
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(categoryRequest).toHaveBeenCalledExactlyOnceWith(12);
        });
    });

    describe('ngOnInit in import mode: Exam to Course', () => {
        it('should set isImport and remove all dates', async () => {
            const exercise = new TextExercise(undefined, undefined);
            exercise.exerciseGroup = new ExerciseGroup();
            exercise.exerciseGroup.exam = new Exam();
            exercise.exerciseGroup.exam.course = createCourse();
            exercise.id = 1;
            exercise.releaseDate = dayjs();
            exercise.startDate = dayjs();
            exercise.dueDate = dayjs();
            exercise.assessmentDueDate = dayjs();
            exercise.channelName = 'testChannel';
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'import' }] as UrlSegment[]);
            routeParams$.next({ courseId: 1 });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isImport()).toBe(true);
            expect(component.isExamMode()).toBe(false);
            expect(component.textExercise.assessmentDueDate).toBeUndefined();
            expect(component.textExercise.releaseDate).toBeUndefined();
            expect(component.textExercise.startDate).toBeUndefined();
            expect(component.textExercise.dueDate).toBeUndefined();
        });
    });

    describe('ngOnInit in import mode: Course to Exam', () => {
        it('should set isImport and isExamMode and remove all dates', async () => {
            const target = new ExerciseGroup();
            target.id = 7;
            const exercise = createExercise(undefined, target);
            exercise.id = 1;
            exercise.releaseDate = dayjs();
            exercise.startDate = dayjs();
            exercise.dueDate = dayjs();
            exercise.assessmentDueDate = dayjs();
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'exercise-groups' }, { path: 'import' }] as UrlSegment[]);
            routeParams$.next({ courseId: 1, examId: 2, exerciseGroupId: 7 });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isImport()).toBe(true);
            expect(component.isExamMode()).toBe(true);
            expect(component.textExercise.course).toBeUndefined();
            expect(component.textExercise.exerciseGroup).toBe(target);
            expect(component.textExercise.assessmentDueDate).toBeUndefined();
            expect(component.textExercise.releaseDate).toBeUndefined();
            expect(component.textExercise.startDate).toBeUndefined();
            expect(component.textExercise.dueDate).toBeUndefined();
        });
    });

    describe('ngOnInit in import mode: Exam to Exam', () => {
        it('should set isImport and isExamMode and remove all dates', async () => {
            const exercise = new TextExercise(undefined, undefined);
            exercise.exerciseGroup = new ExerciseGroup();
            exercise.id = 1;
            exercise.releaseDate = dayjs();
            exercise.startDate = dayjs();
            exercise.dueDate = dayjs();
            exercise.assessmentDueDate = dayjs();
            exercise.channelName = 'testChannel';
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'exercise-groups' }, { path: 'import' }] as UrlSegment[]);
            routeParams$.next({ groupId: 1 });

            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isImport()).toBe(true);
            expect(component.isExamMode()).toBe(true);
            expect(component.textExercise.assessmentDueDate).toBeUndefined();
            expect(component.textExercise.releaseDate).toBeUndefined();
            expect(component.textExercise.startDate).toBeUndefined();
            expect(component.textExercise.dueDate).toBeUndefined();
        });
    });

    it('should updateCategories properly by making category available for selection again when removing it', async () => {
        const exercise = createExercise(createCourse());
        routeData$.next({ textExercise: exercise });
        routeUrl$.next([{ path: 'new' }] as UrlSegment[]);

        fixture = TestBed.createComponent(TextExerciseUpdateComponent);
        component = fixture.componentInstance;
        fixture.detectChanges();
        await fixture.whenStable();

        const newCategories = [new ExerciseCategory('Easy', undefined), new ExerciseCategory('Hard', undefined)];

        component.editorMode.select(false);
        fixture.detectChanges();
        const picker = fixture.debugElement.query(By.css('jhi-category-selector')).componentInstance as CategorySelectorComponent;
        picker.selectedCategories.emit(newCategories);

        expect(component.textExercise.categories).toEqual(newCategories);
    });

    describe('invalidReasons', () => {
        let course: Course;
        let titleChannelNameMock: MockTitleChannelNameComponent;

        const filledInExercise = () => {
            const exercise = new TextExercise(course, undefined);
            exercise.title = 'Valid title';
            exercise.channelName = 'valid-title';
            exercise.mode = ExerciseMode.INDIVIDUAL;
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            return exercise;
        };
        const reasonKeys = () => component.invalidReasons().map((reason) => reason.translateKey);
        const sectionOf = (title: string) => component.formSections().find((section) => section.title === formSectionKey(title));

        async function render(exercise: TextExercise) {
            routeData$.next({ textExercise: exercise });
            routeUrl$.next([{ path: 'new' }] as UrlSegment[]);
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            titleChannelNameMock = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance.titleChannelNameComponent();
            component.timelineStatus.set({ valid: true, empty: false, invalidItems: [] });
            // Read once, so that every later read has to be invalidated by the change under test rather than computed fresh.
            fixture.detectChanges();
            component.invalidReasons();
            component.formSections();
        }

        async function typeInto(selector: string, value: string) {
            const input: HTMLInputElement = fixture.debugElement.query(By.css(selector)).nativeElement;
            input.value = value;
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            await fixture.whenStable();
        }

        beforeEach(() => {
            course = createCourse();
        });

        it('should report the mandatory fields of an untouched creation form', async () => {
            await render(new TextExercise(course, undefined));

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.undefined');
            expect(reasonKeys()).toContain('artemisApp.exercise.form.points.undefined');
        });

        it('should report no reason for a completely filled in exercise', async () => {
            await render(filledInExercise());

            expect(component.invalidReasons()).toEqual([]);
        });

        it('should forward the timeline reasons', async () => {
            await render(filledInExercise());
            component.timelineStatus.set({
                valid: false,
                empty: true,
                invalidItems: [
                    {
                        labelStringKey: 'artemisApp.exercise.dueDate',
                        reasonKey: 'artemisApp.exercise.form.timeline.order',
                        dateName: 'Due Date',
                        elementId: 'datepicker-2',
                    },
                ],
            });

            expect(component.invalidReasons()).toEqual([
                {
                    translateKey: 'artemisApp.exercise.form.timeline.order',
                    translateValues: { dateName: 'Due Date' },
                    field: { labelKey: 'artemisApp.exercise.dueDate', elementId: 'datepicker-2' },
                },
            ]);
        });

        it('should name the points and the bonus points by the inputs that are in the page', async () => {
            const exercise = filledInExercise();
            exercise.maxPoints = 0;
            exercise.bonusPoints = -1;
            await render(exercise);

            const elementIds = component.invalidReasons().map((reason) => reason.field!.elementId);
            expect(elementIds).toEqual(['field_points', 'field_bonusPoints']);
            elementIds.forEach((id) => expect(fixture.nativeElement.querySelector(`input#${id}`)).not.toBeNull());
        });

        it('should report a title shorter than the minimum length', async () => {
            const exercise = filledInExercise();
            exercise.title = 'ab';
            await render(exercise);

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.minlength');
        });

        it('should follow the title field when it reports a title as already used', async () => {
            await render(filledInExercise());
            expect(reasonKeys()).not.toContain('artemisApp.exercise.form.title.disallowedValue');

            titleChannelNameMock.isTitleDisallowed.set(true);

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.disallowedValue');
        });

        it('should require a channel name only while the channel field is displayed', async () => {
            const exercise = filledInExercise();
            exercise.channelName = undefined;
            await render(exercise);
            expect(reasonKeys()).toContain('artemisApp.exercise.form.channelName.empty');

            titleChannelNameMock.isChannelFieldDisplayed.set(false);

            expect(reasonKeys()).not.toContain('artemisApp.exercise.form.channelName.empty');
        });

        // The bug class a computed() can introduce: a reason that stays after the user fixed the field, or does not come back.
        it('should take decimal points and bonus points typed with a comma or a point', async () => {
            const exercise = filledInExercise();
            await render(exercise);

            await typeInto('#field_points', '2,5');
            await typeInto('#field_bonusPoints', '0.75');

            expect(exercise.maxPoints).toBe(2.5);
            expect(exercise.bonusPoints).toBe(0.75);
            expect(component.invalidReasons()).toEqual([]);
        });

        it('should drop the points reason once points are typed and bring it back when they are cleared', async () => {
            const exercise = filledInExercise();
            exercise.maxPoints = undefined;
            await render(exercise);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(sectionOf('grading')?.valid).toBe(false);

            await typeInto('#field_points', '10');
            expect(component.invalidReasons()).toEqual([]);
            expect(sectionOf('grading')?.valid).toBe(true);
            expect(component.textExercise.maxPoints).toBe(10);

            await typeInto('#field_points', '');
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(sectionOf('grading')?.valid).toBe(false);
        });

        it('should follow the bonus points as they are typed', async () => {
            await render(filledInExercise());

            await typeInto('#field_bonusPoints', '-1');
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.bonusPoints.customMin']);

            await typeInto('#field_bonusPoints', '3');
            expect(component.invalidReasons()).toEqual([]);
        });

        it('should follow the team config component when it changes the mode and the team size', async () => {
            await render(filledInExercise());
            const teamConfig: StubTeamConfigFormGroupComponent = fixture.debugElement.query(By.directive(StubTeamConfigFormGroupComponent)).componentInstance;

            teamConfig.changeTeamConfig(ExerciseMode.TEAM, undefined);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.minTeamSize.required']);
            expect(sectionOf('participation')?.valid).toBe(false);

            teamConfig.changeTeamConfig(ExerciseMode.TEAM, 2);
            expect(component.invalidReasons()).toEqual([]);
            expect(sectionOf('participation')?.valid).toBe(true);
        });

        it('should follow the title component when it writes a new title', async () => {
            await render(filledInExercise());
            const titleComponent: StubExerciseTitleChannelNameComponent = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance;

            component.textExercise.title = 'ab';
            titleComponent.exerciseChange.emit(component.textExercise);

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

        it('should name the plagiarism control that is invalid, also when another one takes its place', async () => {
            await render(filledInExercise());
            const plagiarism: StubExerciseUpdatePlagiarismComponent = fixture.debugElement.query(By.directive(StubExerciseUpdatePlagiarismComponent)).componentInstance;

            plagiarism.isFormValid.set(false);
            plagiarism.invalidControlNames.set(['similarityThreshold']);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.continuousPlagiarismControl.similarityThreshold.pattern']);

            plagiarism.invalidControlNames.set(['minimumScore']);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.continuousPlagiarismControl.minimumScore.customMin']);
            expect(sectionOf('grading')?.valid).toBe(false);
        });

        it('should mark the problem and solution sections empty until they are written', async () => {
            await render(filledInExercise());
            expect(sectionOf('problem')?.empty).toBe(true);

            const editors = fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent));
            expect(editors[0].componentInstance.statementPreviewRenderer()).toBe(TestBed.inject(ProblemStatementRenderService));
            expect(editors[1].componentInstance.statementPreviewRenderer()).toBeUndefined();
            editors[0].triggerEventHandler('markdownChange', 'A problem');
            editors[1].triggerEventHandler('markdownChange', 'A solution');

            expect(sectionOf('problem')?.empty).toBe(false);
            expect(sectionOf('solution')?.empty).toBe(false);
            expect(component.textExercise.problemStatement).toBe('A problem');
        });
        it('should trim the title through the state when saving, so that the reasons follow a failed save', async () => {
            const exercise = filledInExercise();
            exercise.title = 'ab ';
            await render(exercise);
            expect(component.invalidReasons()).toEqual([]);
            vi.spyOn(TestBed.inject(TextExerciseService), 'create').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));

            component.save();

            expect(exercise.title).toBe('ab');
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.title.minlength']);
        });

        it('should edit the exercise in place, so that the child components keep the object they were given', async () => {
            const exercise = filledInExercise();
            await render(exercise);
            const titleComponent: StubExerciseTitleChannelNameComponent = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance;
            const teamConfig: StubTeamConfigFormGroupComponent = fixture.debugElement.query(By.directive(StubTeamConfigFormGroupComponent)).componentInstance;

            await typeInto('#field_points', '7');
            await typeInto('#field_bonusPoints', '2');

            expect(component.textExercise).toBe(exercise);
            expect(titleComponent.exercise()).toBe(exercise);
            expect(teamConfig.exercise()).toBe(exercise);
            expect(exercise.maxPoints).toBe(7);
            expect(exercise.bonusPoints).toBe(2);
        });
    });

    describe('bonus points as the score mode changes', () => {
        const bonusInput = () => fixture.debugElement.query(By.css('#field_bonusPoints'));
        const gradingSectionIsValid = () => component.formSections().find((section) => section.title === formSectionKey('grading'))?.valid;

        /** Switches the score mode the way the picker does: it emits the new mode. */
        async function switchScoreMode(mode: IncludedInOverallScore): Promise<void> {
            const picker = fixture.debugElement.query(By.directive(IncludedInOverallScorePickerComponent));
            picker.componentInstance.includedInOverallScoreChange.emit(mode);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        beforeEach(async () => {
            const exercise = createExercise(createCourse());
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            routeData$.next({ textExercise: exercise });
            fixture = TestBed.createComponent(TextExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            // Exam mode short-circuits the plagiarism and timeline half of the grading verdict, leaving the points
            // and the bonus points - which is the part these tests are about.
            component.isExamMode.set(true);
            fixture.detectChanges();
        });

        it('should not call the grading section invalid just because the field is absent', async () => {
            // Started from invalid on purpose. Asserting "valid" against a baseline that is already valid passes
            // whether or not anything recomputed, which is exactly how this test first proved nothing.
            const input: HTMLInputElement = bonusInput().nativeElement;
            input.value = '99999';
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            await fixture.whenStable();
            expect(gradingSectionIsValid()).toBe(false);

            await switchScoreMode(IncludedInOverallScore.NOT_INCLUDED);

            expect(bonusInput()).toBeNull();
            expect(gradingSectionIsValid()).toBe(true);
        });

        it('should keep following the field after it is rebuilt, not the one it first saw', async () => {
            await switchScoreMode(IncludedInOverallScore.NOT_INCLUDED);
            await switchScoreMode(IncludedInOverallScore.INCLUDED_COMPLETELY);
            expect(bonusInput()).not.toBeNull();
            expect(gradingSectionIsValid()).toBe(true);

            const input: HTMLInputElement = bonusInput().nativeElement;
            input.value = '99999';
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            await fixture.whenStable();

            expect(gradingSectionIsValid()).toBe(false);
        });
    });
});
