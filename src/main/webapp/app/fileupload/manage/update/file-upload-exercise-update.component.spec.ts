import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { CourseExerciseGeneralSettingsComponent } from 'app/exercise/course-exercise-editor/course-exercise-general-settings.component';
/**
 * Vitest tests for FileUploadExerciseUpdateComponent.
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
    KeyCode: {
        Backspace: 1,
        Tab: 2,
        Enter: 3,
        Escape: 9,
        Delete: 10,
        KeyA: 31,
        KeyB: 32,
        KeyC: 33,
        KeyD: 34,
        KeyE: 35,
        KeyF: 36,
        KeyG: 37,
        KeyH: 38,
        KeyI: 39,
        KeyJ: 40,
        KeyK: 41,
        KeyL: 42,
        KeyM: 43,
        KeyN: 44,
        KeyO: 45,
        KeyP: 46,
        KeyQ: 47,
        KeyR: 48,
        KeyS: 49,
        KeyT: 50,
        KeyU: 51,
        KeyV: 52,
        KeyW: 53,
        KeyX: 54,
        KeyY: 55,
        KeyZ: 56,
    },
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
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { NgForm } from '@angular/forms';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Data, Params, UrlSegment, provideRouter } from '@angular/router';
import { BehaviorSubject, NEVER, Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { provideTranslateService } from '@ngx-translate/core';
import { MockComponent, MockDirective, MockInstance } from 'ng-mocks';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import dayjs from 'dayjs/esm';

import 'app/foundation/util/array.extension';

import { FormsModule } from '@angular/forms';
import { AccountService } from 'app/core/auth/account.service';
import { PointsInputComponent } from 'app/shared-ui/tum-aet-ui-integration/points-input/points-input.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

import { FileUploadExerciseUpdateComponent } from './file-upload-exercise-update.component';
import { FileUploadExerciseService } from '../services/file-upload-exercise.service';
import { FileUploadExercise } from 'app/fileupload/shared/entities/file-upload-exercise.model';
import { Course } from 'app/course/shared/entities/course.model';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { ExerciseMode, IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { EditType } from 'app/exercise/util/exercise.utils';

import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';

import { ExerciseGroupTimelineLockStubComponent } from 'test/helpers/stubs/exercise/exercise-group-timeline-lock-stub.component';
import { TeamConfigFormGroupComponent } from 'app/exercise/team-config-form-group/team-config-form-group.component';
import { IncludedInOverallScorePickerComponent } from 'app/exercise/included-in-overall-score-picker/included-in-overall-score-picker.component';
import { PresentationScoreComponent } from 'app/exercise/presentation-score/presentation-score.component';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { DocumentationButtonComponent } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { DifficultyPickerComponent } from 'app/exercise/difficulty-picker/difficulty-picker.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { ExerciseTimelineComponent } from 'app/exercise/exercise-timeline/exercise-timeline.component';
import { ExerciseTitleChannelNameComponent } from 'app/exercise/exercise-title-channel-name/exercise-title-channel-name.component';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';
// NOTE: Do NOT import MarkdownEditorMonacoComponent here - it transitively imports monaco-editor
// which causes static initializers to run before mocks are applied.
import { Component, forwardRef, input, output, signal, viewChild } from '@angular/core';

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

// Stub for TitleChannelNameComponent to satisfy viewChild.required
@Component({ selector: 'jhi-title-channel-name', template: '', standalone: true })
class StubTitleChannelNameComponent {
    isValid = signal(true);
    isChannelFieldDisplayed = signal(true);
    isTitleDisallowed = signal(false);
}

// Stub for ExerciseTitleChannelNameComponent - ng-mocks MockComponent doesn't handle viewChild.required properly.
// Provided under the real class, so that the host's viewChild(ExerciseTitleChannelNameComponent) finds it.
@Component({
    selector: 'jhi-exercise-title-channel-name',
    template: '<jhi-title-channel-name />',
    standalone: true,
    imports: [StubTitleChannelNameComponent],
    providers: [{ provide: ExerciseTitleChannelNameComponent, useExisting: forwardRef(() => StubExerciseTitleChannelNameComponent) }],
})
class StubExerciseTitleChannelNameComponent {
    exercise = input<FileUploadExercise | undefined>();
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
    exerciseChange = output<FileUploadExercise>();
    readonly titleChannelNameComponent = viewChild.required(StubTitleChannelNameComponent);
}

describe('FileUploadExerciseUpdateComponent', () => {
    let component: FileUploadExerciseUpdateComponent;
    let fixture: ComponentFixture<FileUploadExerciseUpdateComponent>;
    let fileUploadExerciseService: FileUploadExerciseService;
    let alertService: AlertService;
    let navigationService: ArtemisNavigationUtilService;
    let calendarService: CalendarService;
    const checkExerciseBeforeUpdate = vi.fn().mockResolvedValue(undefined);

    let routeData$: BehaviorSubject<Data>;
    let routeUrl$: BehaviorSubject<UrlSegment[]>;
    let routeParams$: BehaviorSubject<Params>;

    const createCourse = (id = 123): Course => {
        const course = new Course();
        course.id = id;
        return course;
    };

    const createExercise = (course?: Course, exerciseGroup?: ExerciseGroup): FileUploadExercise => {
        const exercise = new FileUploadExercise(course, exerciseGroup);
        exercise.id = undefined;
        exercise.title = 'Test Exercise';
        exercise.filePattern = 'pdf,png';
        exercise.channelName = 'test-channel';
        return exercise;
    };

    const createExistingExercise = (): FileUploadExercise => {
        const exercise = createExercise(createCourse());
        exercise.id = 456;
        return exercise;
    };

    beforeEach(async () => {
        routeData$ = new BehaviorSubject<Data>({ fileUploadExercise: createExercise(createCourse()) });
        routeUrl$ = new BehaviorSubject([{ path: 'new' }] as UrlSegment[]);
        routeParams$ = new BehaviorSubject<Params>({ courseId: 123 });

        await TestBed.configureTestingModule({
            imports: [FileUploadExerciseUpdateComponent],
            providers: [
                { provide: AccountService, useValue: { userIdentity: signal(undefined) } },
                provideHttpClient(),
                provideHttpClientTesting(),
                provideRouter([]),
                {
                    provide: ActivatedRoute,
                    useValue: {
                        data: routeData$.asObservable(),
                        url: routeUrl$.asObservable(),
                        params: routeParams$.asObservable(),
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
                        checkExerciseBeforeUpdate,
                    },
                },
                {
                    provide: ExerciseGroupService,
                    useValue: {
                        find: vi.fn().mockReturnValue(of(new HttpResponse({ body: new ExerciseGroup() }))),
                    },
                },
                {
                    provide: CalendarService,
                    useValue: {
                        reloadEvents: vi.fn(),
                    },
                },
                provideTranslateService(),
            ],
        })
            .overrideComponent(FileUploadExerciseUpdateComponent, {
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
                        CourseExerciseGeneralSettingsComponent,
                        TumAetUiButtonDirective,
                        PointsInputComponent,
                        MockDirective(TranslateDirective),
                        TumAetUiInputDirective,
                        TumAetUiMessageComponent,
                        ArtemisTranslatePipe,
                        StubExerciseTitleChannelNameComponent,
                        MockComponent(IncludedInOverallScorePickerComponent),
                        MockComponent(PresentationScoreComponent),
                        MockComponent(GradingInstructionsDetailsComponent),
                        MockComponent(DocumentationButtonComponent),
                        MockComponent(FormFooterComponent),
                        MockComponent(HelpIconComponent),
                        MockComponent(CompetencySelectionComponent),
                        MockMarkdownEditorMonacoComponent,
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

        fileUploadExerciseService = TestBed.inject(FileUploadExerciseService);
        alertService = TestBed.inject(AlertService);
        navigationService = TestBed.inject(ArtemisNavigationUtilService);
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
        const renderForm = async (path: string, exercise: FileUploadExercise) => {
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next(path.split('/').map((segment) => ({ path: segment }) as UrlSegment));
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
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
            expect(inTitleBar('h5#jhi-file-upload-exercise-heading-create')).not.toBeNull();
            expect(fixture.nativeElement.querySelectorAll('hr, h2')).toHaveLength(0);
            expect(headingIds()).toEqual(['general', 'problem', 'schedule', 'grading']);

            const [, advanced] = Array.from(titleBar.nativeElement.querySelectorAll('[data-testid="editor-mode-switch"] button')) as HTMLButtonElement[];
            advanced.click();
            await update();
            expect(component.editorMode.simple()).toBe(false);
            expect(headingIds()).toEqual(['general', 'problem', 'participation', 'solution', 'schedule', 'grading']);
        });

        it.each([
            ['edit', '#jhi-file-upload-exercise-heading-edit'],
            ['import', '#jhi-file-upload-exercise-heading-import'],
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
            exercise.filePattern = '';
            await renderForm('new', exercise);
            const fields = component.invalidReasons().map((reason) => reason.field?.labelKey);
            expect([...new Set(fields)]).toEqual([
                'artemisApp.lecture.title',
                'artemisApp.fileUploadExercise.allowedFileFormats',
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
    });

    describe('course editor modes', () => {
        it('blocks saving a publication date when the final pending edit clears the example solution', async () => {
            const exercise = createExistingExercise();
            exercise.maxPoints = 10;
            exercise.exampleSolution = 'Published solution';
            exercise.exampleSolutionPublicationDate = dayjs().add(1, 'day');
            routeData$.next({ fileUploadExercise: exercise });
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            const solution = fixture.debugElement.queryAll(By.directive(MockMarkdownEditorMonacoComponent))[1].componentInstance as MockMarkdownEditorMonacoComponent;
            solution.flushPendingTextChange.mockImplementationOnce(() => solution.markdownChange.emit(''));
            const update = vi.spyOn(fileUploadExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: exercise })));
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
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            const prepare = vi.spyOn(component.gradingInstructionsDetails()!, 'prepareForSave').mockReturnValue(false);
            const create = vi.spyOn(fileUploadExerciseService, 'create');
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
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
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
            expect(problemEditor.statementPreviewRenderer()).toBe(TestBed.inject(ProblemStatementRenderService));
            expect(solutionEditor.statementPreviewRenderer()).toBeUndefined();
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

        it('preserves custom extensions when changing presets and moving between Simple and Advanced', async () => {
            const exercise = createExistingExercise();
            exercise.filePattern = 'svg, P D F';
            routeData$.next({ fileUploadExercise: exercise });
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            const element: HTMLElement = fixture.nativeElement;
            const preset = (extension: string) => element.querySelector<HTMLButtonElement>(`[data-testid="file-format-preset-${extension}"]`)!;
            const input = () => element.querySelector<HTMLInputElement>('#field_filePattern')!;
            expect(component.editorMode.simple()).toBe(true);
            expect(preset('pdf').getAttribute('aria-pressed')).toBe('true');
            preset('zip').click();
            await fixture.whenStable();
            expect(input().value).toBe('svg, P D F, zip');
            preset('pdf').click();
            await fixture.whenStable();
            expect(exercise.filePattern).toBe('svg, zip');

            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(preset('pdf')).toBeNull();
            expect(input().value).toBe('svg, zip');
            input().value = 'odt, png';
            input().dispatchEvent(new Event('input'));
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(input().value).toBe('odt, png');
            expect(preset('png').getAttribute('aria-pressed')).toBe('true');
            const form = fixture.debugElement.query(By.directive(NgForm)).injector.get(NgForm);
            expect(form.controls.filePattern?.value).toBe('odt, png');
        });

        it('adds a preset to an imported exercise without an existing pattern', async () => {
            const exercise = createExistingExercise();
            exercise.filePattern = undefined;
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const pdf: HTMLButtonElement = fixture.nativeElement.querySelector('[data-testid="file-format-preset-pdf"]');
            expect(pdf.getAttribute('aria-pressed')).toBe('false');
            pdf.click();
            await fixture.whenStable();
            expect(pdf.getAttribute('aria-pressed')).toBe('true');
            expect(fixture.nativeElement.querySelector('#field_filePattern').value).toBe('pdf');
        });

        it('reports an invalid file format in the section where it can be corrected', async () => {
            const exercise = createExistingExercise();
            exercise.filePattern = '';
            exercise.maxPoints = 10;
            routeData$.next({ fileUploadExercise: exercise });
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            const valid = (name: string) => component.formSections().find((section) => section.title.endsWith('.' + name))?.valid;
            expect(valid('problem')).toBe(false);
            expect(valid('grading')).toBe(true);
            component.editorMode.select(false);
            fixture.detectChanges();
            expect(valid('problem')).toBe(false);
            expect(valid('grading')).toBe(true);
            const input = fixture.nativeElement.querySelector('#field_filePattern') as HTMLElement;
            expect(input.closest('jhi-form-section')?.querySelector('h3')?.id).toBe(formSectionKey('problem'));
        });
    });

    describe('initialization', () => {
        it('should load exercise from route data', async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.fileUploadExercise()).toBeDefined();
        });

        it('should render one timeline containing all exercise dates', async () => {
            const exercise = createExercise(createCourse());
            exercise.releaseDate = dayjs().add(1, 'hour');
            exercise.startDate = dayjs().add(2, 'hours');
            exercise.dueDate = dayjs().add(1, 'day');
            exercise.assessmentDueDate = dayjs().add(2, 'days');
            exercise.exampleSolutionPublicationDate = dayjs().add(3, 'days');
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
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
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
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

        it('should forward the timeline reasons and mark the schedule invalid', async () => {
            const exercise = createExercise(createCourse());
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            component.timelineStatus.set({
                valid: false,
                empty: false,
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
            expect(component.formSections().find((section) => section.title === formSectionKey('schedule'))?.valid).toBe(false);
        });

        it('should set isExamMode to true for exam exercises', async () => {
            routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment]);
            const exerciseGroup = new ExerciseGroup();
            const exercise = createExercise(undefined, exerciseGroup);
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isExamMode()).toBe(true);
        });

        it('should set isExamMode to false for course exercises', async () => {
            routeUrl$.next([{ path: 'new' } as UrlSegment]);
            const exercise = createExercise(createCourse());
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isExamMode()).toBe(false);
        });

        it('should set isImport to true for import route', async () => {
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            const exercise = createExercise(createCourse());
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isImport()).toBe(true);
        });

        it('should request course category suggestions once on the first visit to Advanced', async () => {
            const courseService = TestBed.inject(CourseManagementService);
            const categories = ['category1', 'category2'];
            vi.spyOn(courseService, 'findAllCategoriesOfCourse').mockReturnValue(of(new HttpResponse({ body: categories })));

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(courseService.findAllCategoriesOfCourse).not.toHaveBeenCalled();
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(courseService.findAllCategoriesOfCourse).toHaveBeenCalledExactlyOnceWith(123);
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            component.editorMode.select(!component.editorMode.simple());
            await fixture.whenStable();
            expect(courseService.findAllCategoriesOfCourse).toHaveBeenCalledOnce();
        });

        it('cancels the category request when leaving the editor', async () => {
            const categories = new Subject<HttpResponse<string[]>>();
            vi.spyOn(TestBed.inject(CourseManagementService), 'findAllCategoriesOfCourse').mockReturnValue(categories);
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            expect(categories.observed).toBe(true);

            fixture.destroy();
            expect(categories.observed).toBe(false);
        });

        it('waits for the resolved course when the route has no course ID', async () => {
            routeParams$.next({});
            routeData$.next({ fileUploadExercise: createExercise() });
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            const categories = TestBed.inject(CourseManagementService).findAllCategoriesOfCourse;
            expect(categories).not.toHaveBeenCalled();
            component.exerciseState.patch('course', createCourse(456));
            await fixture.whenStable();
            expect(categories).toHaveBeenCalledExactlyOnceWith(456);
        });

        it('should populate existingCategories signal with converted categories', async () => {
            const courseService = TestBed.inject(CourseManagementService);
            const exerciseService = TestBed.inject(ExerciseService);
            const rawCategories = ['category1', 'category2'];
            const convertedCategories = [new ExerciseCategory('category1', '#1abc9c'), new ExerciseCategory('category2', '#3498db')];

            vi.spyOn(courseService, 'findAllCategoriesOfCourse').mockReturnValue(of(new HttpResponse({ body: rawCategories })));
            vi.spyOn(exerciseService, 'convertExerciseCategoriesAsStringFromServer').mockReturnValue(convertedCategories);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(exerciseService.convertExerciseCategoriesAsStringFromServer).toHaveBeenCalledWith(rawCategories);
            expect(component.existingCategories()).toEqual(convertedCategories);
        });

        it('should not load existing categories for exam exercises', async () => {
            const courseService = TestBed.inject(CourseManagementService);
            vi.spyOn(courseService, 'findAllCategoriesOfCourse');

            routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment]);
            const exerciseGroup = new ExerciseGroup();
            const exercise = createExercise(undefined, exerciseGroup);
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(courseService.findAllCategoriesOfCourse).not.toHaveBeenCalled();
        });

        it('should load existing categories when editing an existing exercise', async () => {
            const courseService = TestBed.inject(CourseManagementService);
            const exerciseService = TestBed.inject(ExerciseService);
            const rawCategories = ['existing-cat1', 'existing-cat2'];
            const convertedCategories = [new ExerciseCategory('existing-cat1', '#1abc9c'), new ExerciseCategory('existing-cat2', '#3498db')];

            vi.spyOn(courseService, 'findAllCategoriesOfCourse').mockReturnValue(of(new HttpResponse({ body: rawCategories })));
            vi.spyOn(exerciseService, 'convertExerciseCategoriesAsStringFromServer').mockReturnValue(convertedCategories);

            const existingExercise = createExistingExercise();
            existingExercise.categories = [new ExerciseCategory('assigned-cat', '#e74c3c')];
            routeData$.next({ fileUploadExercise: existingExercise });
            routeUrl$.next([{ path: 'edit' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(courseService.findAllCategoriesOfCourse).toHaveBeenCalledWith(123);
            expect(component.existingCategories()).toEqual(convertedCategories);
        });

        it('should handle error when loading existing categories', async () => {
            const courseService = TestBed.inject(CourseManagementService);
            vi.spyOn(courseService, 'findAllCategoriesOfCourse').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 400 })));
            const alertSpy = vi.spyOn(alertService, 'error');

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(alertSpy).toHaveBeenCalledWith('error.http.400');
        });

        it('should set isSaving to false on init', async () => {
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isSaving()).toBe(false);
        });
    });

    describe('save - new exercise', () => {
        beforeEach(async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'new' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should call create service for new exercise', async () => {
            const createdExercise = Object.assign({}, component.fileUploadExercise(), { id: 789 });
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(of(new HttpResponse({ body: createdExercise })));

            await component.save();

            expect(fileUploadExerciseService.create).toHaveBeenCalled();
        });

        it('should refresh calendar after successful creation', async () => {
            const createdExercise = Object.assign({}, component.fileUploadExercise(), { id: 789 });
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(of(new HttpResponse({ body: createdExercise })));

            await component.save();

            expect(calendarService.reloadEvents).toHaveBeenCalled();
        });

        it('should navigate forward after successful creation', async () => {
            const createdExercise = Object.assign({}, component.fileUploadExercise(), { id: 789 });
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(of(new HttpResponse({ body: createdExercise })));

            await component.save();

            expect(navigationService.navigateForwardFromExerciseUpdateOrCreation).toHaveBeenCalled();
        });

        it('should set isSaving to false after save completes', async () => {
            const createdExercise = Object.assign({}, component.fileUploadExercise(), { id: 789 });
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(of(new HttpResponse({ body: createdExercise })));

            await component.save();

            expect(component.isSaving()).toBe(false);
        });
    });

    describe('save - existing exercise', () => {
        beforeEach(async () => {
            const exercise = createExistingExercise();
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'edit' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should call update service for existing exercise', async () => {
            const updatedExercise = component.fileUploadExercise();
            vi.spyOn(fileUploadExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: updatedExercise })));

            await component.save();

            expect(fileUploadExerciseService.update).toHaveBeenCalled();
        });

        it('should refresh calendar after successful update', async () => {
            const updatedExercise = component.fileUploadExercise();
            vi.spyOn(fileUploadExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: updatedExercise })));

            await component.save();

            expect(calendarService.reloadEvents).toHaveBeenCalled();
        });
    });

    describe('save - import', () => {
        beforeEach(async () => {
            const exercise = createExistingExercise();
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'import' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('silently cancels the import when the instructor dismisses the immediate release warning', async () => {
            vi.mocked(TestBed.inject(TumAetUiDialogService).hasOpenDialogs).mockReturnValue(true);
            checkExerciseBeforeUpdate.mockResolvedValueOnce({ componentInstance: { canceled: of(undefined), confirmed: NEVER, reEvaluated: NEVER } });
            const submit = vi.spyOn(fileUploadExerciseService, 'import');
            const alert = vi.spyOn(alertService, 'addAlert');

            await component.save();

            expect(checkExerciseBeforeUpdate).toHaveBeenCalledWith(component.fileUploadExercise(), undefined, false);
            expect(submit).not.toHaveBeenCalled();
            expect(alert).not.toHaveBeenCalled();
            expect(navigationService.navigateForwardFromExerciseUpdateOrCreation).not.toHaveBeenCalled();
            expect(calendarService.reloadEvents).not.toHaveBeenCalled();
            expect(component.isSaving()).toBe(false);
        });

        it('should call import service for import', async () => {
            const importedExercise = Object.assign({}, component.fileUploadExercise(), { id: 999 });
            vi.spyOn(fileUploadExerciseService, 'import').mockReturnValue(of(new HttpResponse({ body: importedExercise })));

            await component.save();

            expect(fileUploadExerciseService.import).toHaveBeenCalled();
        });
    });

    describe('save - error handling', () => {
        beforeEach(async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should show error alert on save failure', async () => {
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
            const alertSpy = vi.spyOn(alertService, 'addAlert');

            await component.save();

            expect(alertSpy).toHaveBeenCalled();
        });

        it('should set isSaving to false on error', async () => {
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            await component.save();

            expect(component.isSaving()).toBe(false);
        });

        it('should show error title from error response', async () => {
            const errorResponse = new HttpErrorResponse({
                error: { title: 'Error Title', message: 'Error Message', params: {} },
            });
            vi.spyOn(fileUploadExerciseService, 'create').mockReturnValue(throwError(() => errorResponse));
            const alertSpy = vi.spyOn(alertService, 'addErrorAlert');

            await component.save();

            expect(alertSpy).toHaveBeenCalledWith('Error Title', 'Error Message', {});
        });
    });

    describe('previousState', () => {
        beforeEach(async () => {
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should navigate back from exercise update', () => {
            component.previousState();

            expect(navigationService.navigateBackFromExerciseUpdate).toHaveBeenCalledWith(component.fileUploadExercise());
        });
    });

    describe('updateCategories', () => {
        beforeEach(async () => {
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
        });

        it('should update exercise categories', () => {
            const categories = [new ExerciseCategory('cat1', undefined), new ExerciseCategory('cat2', undefined)];

            component.editorMode.select(false);
            fixture.detectChanges();
            const picker = fixture.debugElement.query(By.css('jhi-category-selector')).componentInstance as CategorySelectorComponent;
            picker.selectedCategories.emit(categories);

            expect(component.fileUploadExercise().categories).toEqual(categories);
        });
    });

    describe('editType', () => {
        it('should return IMPORT when isImport is true', async () => {
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            const exercise = createExistingExercise();
            routeData$.next({ fileUploadExercise: exercise });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.editType()).toBe(EditType.IMPORT);
        });

        it('should return CREATE for new exercise', async () => {
            const exercise = createExercise(createCourse());
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'new' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.editType()).toBe(EditType.CREATE);
        });

        it('should return UPDATE for existing exercise', async () => {
            const exercise = createExistingExercise();
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'edit' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.editType()).toBe(EditType.UPDATE);
        });
    });

    describe('import mode handling', () => {
        it('should clear dates when importing course to course', async () => {
            const exercise = createExistingExercise();
            exercise.releaseDate = dayjs();
            exercise.startDate = dayjs();
            exercise.dueDate = dayjs();
            exercise.assessmentDueDate = dayjs();
            exercise.exampleSolutionPublicationDate = dayjs();
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            routeParams$.next({ courseId: 123 });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isImport()).toBe(true);
            expect(component.fileUploadExercise().releaseDate).toBeUndefined();
            expect(component.fileUploadExercise().startDate).toBeUndefined();
            expect(component.fileUploadExercise().dueDate).toBeUndefined();
            expect(component.fileUploadExercise().assessmentDueDate).toBeUndefined();
            expect(component.fileUploadExercise().exampleSolutionPublicationDate).toBeUndefined();
        });

        it('should reset the imported exercise once, not again for every edit made afterwards', async () => {
            const courseService = TestBed.inject(CourseManagementService);
            const exercise = createExistingExercise();
            exercise.dueDate = dayjs().add(3, 'days');
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'import' } as UrlSegment]);
            routeParams$.next({ courseId: 123 });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            expect(component.fileUploadExercise().dueDate).toBeUndefined();

            const dueDate = dayjs().add(1, 'day');
            fixture.debugElement.query(By.directive(ExerciseTimelineComponent)).componentInstance.dueDate.set(dueDate);
            component.exerciseState.patch('maxPoints', 5);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.fileUploadExercise().dueDate).toBe(dueDate);
            expect(courseService.findForManagement).not.toHaveBeenCalled();
        });

        it('imports into the exam group already resolved for the route', async () => {
            const target = new ExerciseGroup();
            target.id = 789;
            const exercise = createExercise(undefined, target);
            exercise.id = 456;
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment, { path: 'import' } as UrlSegment]);
            routeParams$.next({ courseId: 123, examId: 456, exerciseGroupId: 789 });

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            const submit = vi.spyOn(fileUploadExerciseService, 'import').mockReturnValue(of(new HttpResponse({ body: exercise })));
            await component.save();
            expect(submit).toHaveBeenCalledWith(expect.objectContaining({ course: undefined, exerciseGroup: target }));
            expect(TestBed.inject(ExerciseGroupService).find).not.toHaveBeenCalled();
        });
    });

    describe('exam mode settings', () => {
        it('should set individual mode for exam exercises', async () => {
            const exerciseGroup = new ExerciseGroup();
            const exercise = createExercise(undefined, exerciseGroup);
            exercise.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
            routeData$.next({ fileUploadExercise: exercise });
            routeUrl$.next([{ path: 'exercise-groups' } as UrlSegment]);

            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();

            expect(component.isExamMode()).toBe(true);
        });
    });

    describe('bonus points when the score no longer includes them', () => {
        const bonusInput = () => fixture.debugElement.query(By.css('#field_bonusPoints'));
        const formIsInvalid = () => fixture.debugElement.query(By.directive(NgForm)).injector.get(NgForm).form.invalid;
        const footerIsDisabled = () => fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance.isDisabled();
        const gradingSectionIsValid = () => component.formSections().find((section) => section.title === formSectionKey('grading'))?.valid;

        /** Switches the score mode the way the picker does: it emits the new mode. */
        async function switchScoreMode(mode: IncludedInOverallScore): Promise<void> {
            const picker = fixture.debugElement.query(By.directive(IncludedInOverallScorePickerComponent));
            picker.componentInstance.includedInOverallScoreChange.emit(mode);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        async function renderIncludedExercise(): Promise<void> {
            const exercise = new FileUploadExercise(createCourse(), undefined);
            exercise.id = 1;
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            // Everything else the form requires, so the only thing that can hold it invalid is the bonus field.
            exercise.title = 'Valid title';
            exercise.channelName = 'valid-title';
            exercise.filePattern = 'png,pdf';
            routeData$.next({ fileUploadExercise: exercise });
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
        }

        it('should take the out of range value with the field, rather than leaving the form invalid over it', async () => {
            await renderIncludedExercise();
            expect(bonusInput()).not.toBeNull();

            // Out of range by the input's own max, which is what keeps the form invalid.
            const input: HTMLInputElement = bonusInput().nativeElement;
            input.value = '99999';
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            await fixture.whenStable();
            expect(formIsInvalid()).toBe(true);

            // The score stops including bonus points, so the field goes - and its verdict has to go with it. Hidden
            // instead of removed, the control stayed registered and Save refused to submit over a value the reader
            // could no longer see, with nothing in its tooltip to say why.
            await switchScoreMode(IncludedInOverallScore.NOT_INCLUDED);

            expect(bonusInput()).toBeNull();
            expect(formIsInvalid()).toBe(false);
            expect(footerIsDisabled()).toBe(false);
        });

        it('should not call the grading section invalid just because the field is absent', async () => {
            await renderIncludedExercise();
            // Started from invalid on purpose: asserting "valid" against a baseline that is already valid passes
            // whether or not anything recomputed when the field went.
            const input: HTMLInputElement = bonusInput().nativeElement;
            input.value = '99999';
            input.dispatchEvent(new Event('input'));
            fixture.detectChanges();
            await fixture.whenStable();
            expect(gradingSectionIsValid()).toBe(false);

            await switchScoreMode(IncludedInOverallScore.NOT_INCLUDED);

            // Nothing is wrong: the field is gone because the score does not include bonus points, and Save agrees.
            expect(gradingSectionIsValid()).toBe(true);
            expect(footerIsDisabled()).toBe(false);
        });

        it('should keep following the field after it is rebuilt, not the one it first saw', async () => {
            await renderIncludedExercise();
            await switchScoreMode(IncludedInOverallScore.NOT_INCLUDED);

            // Back again: a brand new control, which the wiring done once at view init would never have heard from.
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

    describe('invalidReasons', () => {
        let course: Course;
        let titleChannelName: StubTitleChannelNameComponent;

        const filledInExercise = () => {
            const exercise = new FileUploadExercise(course, undefined);
            exercise.title = 'Valid title';
            exercise.channelName = 'valid-title';
            exercise.mode = ExerciseMode.INDIVIDUAL;
            exercise.includedInOverallScore = IncludedInOverallScore.INCLUDED_COMPLETELY;
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            exercise.filePattern = 'png,pdf';
            return exercise;
        };
        const reasonKeys = () => component.invalidReasons().map((reason) => reason.translateKey);
        const sectionOf = (title: string) => component.formSections().find((section) => section.title === formSectionKey(title));

        async function render(exercise: FileUploadExercise) {
            routeData$.next({ fileUploadExercise: exercise });
            fixture = TestBed.createComponent(FileUploadExerciseUpdateComponent);
            component = fixture.componentInstance;
            component.editorMode.select(false);
            fixture.detectChanges();
            await fixture.whenStable();
            titleChannelName = fixture.debugElement.query(By.directive(StubTitleChannelNameComponent)).componentInstance;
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
            await render(new FileUploadExercise(course, undefined));

            expect(reasonKeys()).toContain('artemisApp.exercise.form.title.undefined');
            expect(reasonKeys()).toContain('artemisApp.exercise.form.points.undefined');
            expect(reasonKeys()).toContain('artemisApp.fileUploadExercise.form.filePattern.undefined');
        });

        it('should report no reason for a completely filled in exercise', async () => {
            await render(filledInExercise());

            expect(component.invalidReasons()).toEqual([]);
        });

        it.each([
            { simple: true, labelKey: 'artemisApp.fileUploadExercise.allowedFileFormats' },
            { simple: false, labelKey: 'artemisApp.fileUploadExercise.filePattern' },
        ])('should name the file formats as they are labelled when simple is $simple', async ({ simple, labelKey }) => {
            const exercise = filledInExercise();
            exercise.filePattern = undefined;
            await render(exercise);
            component.editorMode.select(simple);
            fixture.detectChanges();

            const [reason] = component.invalidReasons();
            expect(reason.field).toEqual({ labelKey, elementId: 'field_filePattern' });
            expect(fixture.nativeElement.querySelector(`input#${reason.field!.elementId}`)).not.toBeNull();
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

            await typeInto('#field_points', '');
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.points.undefined']);
            expect(sectionOf('grading')?.valid).toBe(false);
        });

        it('should follow the file pattern as it is typed, in the reasons and in the problem section it is entered in', async () => {
            await render(filledInExercise());

            const form = fixture.debugElement.query(By.directive(NgForm)).injector.get(NgForm);
            for (const invalid of ['.pdf', 'png, pdf!', 'abcdef', 'png,,pdf', ',png', ',,']) {
                await typeInto('#field_filePattern', invalid);
                expect(reasonKeys()).toEqual(['artemisApp.fileUploadExercise.form.filePattern.invalid']);
                expect(form.controls.filePattern.invalid).toBe(true);
                expect(sectionOf('problem')?.valid).toBe(false);
            }

            await typeInto('#field_filePattern', '');
            expect(reasonKeys()).toEqual(['artemisApp.fileUploadExercise.form.filePattern.undefined']);

            for (const valid of ['c', 'PDF, 7z', ' p d f , docx, ,', 'abc12']) {
                await typeInto('#field_filePattern', valid);
                expect(component.invalidReasons()).toEqual([]);
                expect(form.controls.filePattern.valid).toBe(true);
                expect(sectionOf('problem')?.valid).toBe(true);
                expect(component.fileUploadExercise().filePattern).toBe(valid);
            }
        });

        it('should follow the team config component when it changes the mode and the team size', async () => {
            await render(filledInExercise());
            const teamConfig = fixture.debugElement.query(By.directive(TeamConfigFormGroupComponent)).componentInstance as TeamConfigFormGroupComponent;
            const exercise = component.fileUploadExercise();

            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = undefined;
            teamConfig.exerciseChange.emit(exercise);
            expect(reasonKeys()).toEqual(['artemisApp.exercise.form.minTeamSize.required', 'artemisApp.exercise.form.maxTeamSize.required']);
            expect(sectionOf('participation')?.valid).toBe(false);

            exercise.mode = ExerciseMode.INDIVIDUAL;
            teamConfig.exerciseChange.emit(exercise);
            expect(component.invalidReasons()).toEqual([]);
            expect(sectionOf('participation')?.valid).toBe(true);
        });

        it('should follow the title component when it writes a new title', async () => {
            await render(filledInExercise());
            const titleComponent: StubExerciseTitleChannelNameComponent = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance;

            component.fileUploadExercise().title = 'ab';
            titleComponent.exerciseChange.emit(component.fileUploadExercise());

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

        it('should edit the exercise in place, so that the child components keep the object they were given', async () => {
            const exercise = filledInExercise();
            await render(exercise);
            const titleComponent: StubExerciseTitleChannelNameComponent = fixture.debugElement.query(By.directive(StubExerciseTitleChannelNameComponent)).componentInstance;

            await typeInto('#field_points', '7');
            await typeInto('#field_filePattern', 'zip');

            expect(component.fileUploadExercise()).toBe(exercise);
            expect(titleComponent.exercise()).toBe(exercise);
            expect(exercise.maxPoints).toBe(7);
            expect(exercise.filePattern).toBe('zip');
        });
    });
});
