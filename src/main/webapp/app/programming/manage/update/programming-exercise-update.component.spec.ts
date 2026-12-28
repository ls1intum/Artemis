import { SubmissionPolicyUpdateComponent } from 'app/exercise/submission-policy/submission-policy-update.component';
import { NgModel } from '@angular/forms';
import { TitleBarTestComponent } from 'test/helpers/title-bar-test.component';
import { FileService } from 'app/foundation/service/file.service';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ExerciseUpdateWarningService } from 'app/exercise/exercise-update-warning/exercise-update-warning.service';
import { ExerciseUpdateWarningComponent } from 'app/exercise/exercise-update-warning/exercise-update-warning.component';
import { HyperionProblemStatementApi } from 'app/openapi/api/hyperion-problem-statement-api';
import { ChecklistActionResponse } from 'app/openapi/model/checklist-action-response';
import { ChecklistPanelComponent } from 'app/hyperion/problem-statement/checklist-panel/checklist-panel.component';
import { ProblemStatementGenerationResponse } from 'app/openapi/model/problem-statement-generation-response';
import { ProblemStatementRefinementResponse } from 'app/openapi/model/problem-statement-refinement-response';
import { HyperionExerciseGenerationApi } from 'app/openapi/api/hyperion-exercise-generation-api';
import { HyperionGenerationActivityFacade } from 'app/hyperion/exercise-generation/hyperion-generation-activity.facade';
import { TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { ProgrammingExerciseProblemComponent } from 'app/programming/manage/update/update-components/problem/programming-exercise-problem.component';
import { CreateVariantWithAiButtonComponent } from 'app/hyperion/variants/create-variant-with-ai-button.component';
import { NgForm } from '@angular/forms';
import { deepClone } from 'app/foundation/util/deep-clone.util';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse, HttpHeaders, HttpResponse, provideHttpClient } from '@angular/common/http';
import { ActivatedRoute, Data, Params, Router, UrlSegment, convertToParamMap } from '@angular/router';
import { ExerciseMode, ExerciseType, IncludedInOverallScore, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { BehaviorSubject, EMPTY, NEVER, Subject, of, throwError } from 'rxjs';
import dayjs from 'dayjs/esm';
import { RepositoryReopenService } from 'app/programming/shared/services/repository-reopen.service';
import { ProgrammingExerciseBuildTimeWindowComponent } from 'app/programming/manage/update/update-components/build-time-window/programming-exercise-build-time-window.component';
import { BuildTimeWindowError } from 'app/programming/shared/utils/build-time-window.utils';
import { LOCAL_STORAGE_KEY_IS_SIMPLE_MODE, ProgrammingExerciseUpdateComponent } from 'app/programming/manage/update/programming-exercise-update.component';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingExerciseBuildConfig } from 'app/programming/shared/entities/programming-exercise-build.config';
import { Course, CourseInformationSharingConfiguration } from 'app/course/shared/entities/course.model';
import { ExerciseGroup } from 'app/exam/shared/entities/exercise-group.model';
import { ExerciseGroupService } from 'app/exam/manage/exercise-groups/exercise-group.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { ProgrammingLanguageFeatureService } from 'app/programming/shared/services/programming-language-feature/programming-language-feature.service';
import { LockRepositoryPolicy, SubmissionPenaltyPolicy, SubmissionPolicyType } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { ProgrammingExerciseInformationComponent } from 'app/programming/manage/update/update-components/information/programming-exercise-information.component';
import { ProgrammingExerciseParticipationComponent } from 'app/programming/manage/update/update-components/participation/programming-exercise-participation.component';
import { ProgrammingExerciseGradingComponent } from 'app/programming/manage/update/update-components/grading/programming-exercise-grading.component';
import { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { GradingCriterion } from 'app/exercise/structured-grading-criterion/grading-criterion.model';
import * as Utils from 'app/exercise/course-exercises/course-utils';
import { AuxiliaryRepository } from 'app/programming/shared/entities/programming-exercise-auxiliary-repository-model';
import { ArtemisNavigationUtilService } from 'app/foundation/util/navigation.utils';
import { AlertService, AlertType } from 'app/foundation/service/alert.service';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_HYPERION, MODULE_FEATURE_HYPERION_EXERCISE_GENERATION, MODULE_FEATURE_METIS, MODULE_FEATURE_SANDBOX, MODULE_FEATURE_THEIA } from 'app/app.constants';
import { MetisService } from 'app/metis/shared/services/metis.service';
import { METIS_DEFAULT_CONFIG } from 'app/metis/shared/entities/metis.model';
import { AccountService } from 'app/core/auth/account.service';
import { FormFooterComponent } from 'app/shared-ui/form/form-footer/form-footer.component';
import {
    APP_NAME_PATTERN_FOR_SWIFT,
    MAX_PACKAGE_NAME_LENGTH,
    MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH,
    PACKAGE_NAME_PATTERN_FOR_DART,
    PACKAGE_NAME_PATTERN_FOR_GO,
    PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN,
    PROGRAMMING_EXERCISE_NAME_MAX_LENGTH,
} from 'app/foundation/constants/input.constants';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { MockResizeObserver } from 'test/helpers/mocks/service/mock-resize-observer';
import { MockProvider } from 'ng-mocks';
import { ProgrammingExerciseInstructionAnalysisService } from 'app/programming/manage/instructions-editor/analysis/programming-exercise-instruction-analysis.service';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MockRouter } from 'test/helpers/mocks/mock-router';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ExerciseUpdatePlagiarismComponent } from 'app/plagiarism/manage/exercise-update-plagiarism/exercise-update-plagiarism.component';
import { ProfileInfo, ProgrammingLanguageFeature } from 'app/core/layouts/profiles/profile-info.model';
import { ChangeDetectorRef, Signal, computed, signal } from '@angular/core';
import { GradingInstructionsDetailsComponent } from 'app/exercise/structured-grading-criterion/grading-instructions-details/grading-instructions-details.component';
import { EditorModeSwitchComponent } from 'app/shared-ui/form/editor-mode-switch/editor-mode-switch.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';
import { scrollToFormField } from 'app/shared-ui/form/form-section/form-section-scroll';
import { PROGRAMMING_FORM_SECTIONS } from 'app/programming/manage/update/programming-exercise-form-sections';
import { formSectionKey } from 'app/shared-ui/form/form-section/form-section-status';
import { InvalidTimelineItem } from 'app/shared-ui/timeline/timeline.component';
import { TeamAssignmentConfig } from 'app/exercise/shared/entities/team/team-assignment-config.model';
import { IS_DISPLAYED_IN_SIMPLE_MODE, ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { ProgrammingExerciseTimelineComponent } from 'app/programming/shared/programming-exercise-update-timeline/programming-exercise-timeline.component';
import { ExerciseGroupDateNoticeComponent } from 'app/exercise/exercise-group-date-notice/exercise-group-date-notice.component';
import { ExerciseGroupTimelineLockComponent } from 'app/course/manage/exercises/group-timeline-lock/exercise-group-timeline-lock.component';
import { FormSectionNavigationComponent } from 'app/shared-ui/form/form-section-navigation/form-section-navigation.component';
import { TheiaService } from 'app/programming/shared/services/theia.service';
import { CalendarService } from 'app/calendar/shared/service/calendar.service';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { ExerciseEditorSyncService } from 'app/exercise/synchronization/services/exercise-editor-sync.service';
import { ExerciseMetadataSyncService } from 'app/exercise/synchronization/services/exercise-metadata-sync.service';
import { CategorySelectorComponent } from 'app/exercise/category-selector/category-selector.component';
import { ProblemStatementSyncService } from 'app/exercise/synchronization/services/problem-statement-sync.service';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { SandboxConfigurationCardComponent } from 'app/sandbox/manage/sandbox-configuration-card/sandbox-configuration-card.component';

vi.mock('y-monaco', () => ({
    // Use a real `function` (not an arrow) so the production code can invoke it with `new`.
    MonacoBinding: vi.fn(function (this: any) {
        this.destroy = vi.fn();
    }),
}));

/**
 * Typed view onto the protected `viewChild` signals so the spec can override them
 * without a blanket `(component as any)` cast. The shape mirrors the component declaration.
 */
type ProgrammingExerciseUpdateInternals = ProgrammingExerciseUpdateComponent & {
    exerciseInfoComponent: Signal<ProgrammingExerciseInformationComponent | undefined>;
    exercisePlagiarismComponent: Signal<ExerciseUpdatePlagiarismComponent | undefined>;
};
const internals = (c: ProgrammingExerciseUpdateComponent): ProgrammingExerciseUpdateInternals => c as ProgrammingExerciseUpdateInternals;

/** The field that a reason must name: the label the user sees and the id of the input. */
const FIELD_OF_REASON: Record<string, [labelKey: string, elementId: string]> = {
    'artemisApp.exercise.form.title.': ['artemisApp.lecture.title', 'field_title'],
    'artemisApp.exercise.form.channelName.': ['artemisApp.lecture.channelName', 'field_channel_name'],
    'artemisApp.exercise.form.shortName.': ['artemisApp.exercise.shortName', 'field_shortName'],
    'artemisApp.exercise.form.packageName.': ['artemisApp.programmingExercise.packageName', 'field_packageName'],
    'artemisApp.exercise.form.points.': ['artemisApp.exercise.points', 'field_points'],
    'artemisApp.exercise.form.bonusPoints.': ['artemisApp.exercise.bonusPoints', 'field_bonusPoints'],
    'artemisApp.exercise.form.maxPenalty.': ['artemisApp.programmingExercise.maxStaticCodeAnalysisPenalty.title', 'field_maxPenalty'],
    'artemisApp.programmingExercise.allowOnlineEditor.': ['artemisApp.programmingExercise.allowOfflineIde.title', 'field_allowOfflineIde'],
    'artemisApp.programmingExercise.theiaImage.': ['artemisApp.programmingExercise.theiaImage.title', 'field_theiaImage'],
    'artemisApp.programmingExercise.auxiliaryRepository.': ['artemisApp.programmingExercise.auxiliaryRepository.repositoryName', 'auxiliary-repository-0-name'],
    'artemisApp.programmingExercise.checkoutPath.': ['artemisApp.programmingExercise.checkoutPath.assignment', 'field_assignmentRepositoryCheckoutPath'],
    'artemisApp.programmingExercise.timeout.': ['artemisApp.programmingExercise.timeout.title', 'field_timeout'],
    'artemisApp.programmingExercise.buildTimeWindow.endNotAfterStart': ['artemisApp.programmingExercise.buildTimeWindow.end', 'build-time-window-end'],
    'artemisApp.programmingExercise.problemStatement.': ['artemisApp.programmingExercise.problemStatement.title', 'field_problemStatement'],
    'artemisApp.programmingExercise.submissionPolicy.submissionLimitWarning.': ['artemisApp.programmingExercise.submissionPolicy.submissionLimitTitle', 'field_submissionLimit'],
    'artemisApp.programmingExercise.submissionPolicy.submissionPenalty.': [
        'artemisApp.programmingExercise.submissionPolicy.submissionPenalty.penaltyInputFieldTitle',
        'field_submissionLimitExceededPenalty',
    ],
};

const invalidDueDate: InvalidTimelineItem = {
    labelStringKey: 'artemisApp.exercise.dueDate',
    reasonKey: 'artemisApp.exercise.form.timeline.strictOrder',
    dateName: 'Due Date',
    elementId: 'datepicker-2',
};

const reasonWithField = (translateKey: string, translateValues: ValidationReason['translateValues'] = {}): ValidationReason => {
    const [, [labelKey, elementId]] = Object.entries(FIELD_OF_REASON).find(([prefix]) => translateKey.startsWith(prefix))!;
    return { translateKey, translateValues, field: { labelKey, elementId } };
};

describe('ProgrammingExerciseUpdateComponent', () => {
    const courseId = 1;
    const course = { id: courseId } as Course;
    const route = {
        snapshot: { paramMap: convertToParamMap({ courseId: '123' }) },
        url: of([{ path: 'programming-exercises' }] as UrlSegment[]),
        // ngOnInit pipes url through switchMap(() => params); a real ActivatedRoute always exposes a params
        // stream, so provide an empty one here. Tests that need concrete params override route.params.
        params: of({}),
    } as ActivatedRoute;
    let comp: ProgrammingExerciseUpdateComponent;
    let fixture: ComponentFixture<ProgrammingExerciseUpdateComponent>;
    let programmingExerciseService: ProgrammingExerciseService;
    let courseService: CourseManagementService;
    let exerciseGroupService: ExerciseGroupService;
    let programmingExerciseFeatureService: ProgrammingLanguageFeatureService;
    let alertService: AlertService;
    let profileService: ProfileService;
    let localStorageService: LocalStorageService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [FaIconComponent, CategorySelectorComponent],
            providers: [
                { provide: ActivatedRoute, useValue: route },
                { provide: Router, useClass: MockRouter },
                { provide: ProgrammingExerciseInstructionAnalysisService, useClass: ProgrammingExerciseInstructionAnalysisService },
                { provide: TranslateService, useClass: MockTranslateService },
                SessionStorageService,
                { provide: ProfileService, useClass: MockProfileService },
                { provide: WebsocketService, useClass: MockWebsocketService },
                provideHttpClient(),
                provideHttpClientTesting(),
                MockProvider(CalendarService),
                MockProvider(ExerciseEditorSyncService),
                MockProvider(ExerciseMetadataSyncService),
                {
                    provide: ProblemStatementSyncService,
                    useValue: {
                        init: vi.fn().mockReturnValue({ doc: {}, text: { toString: () => '' }, awareness: {} }),
                        reset: vi.fn(),
                        isAwaitingInitialSync: vi.fn(() => false),
                        acknowledgeCanonicalSave: vi.fn(),
                        stateReplaced$: of(),
                        initialSyncFinalized$: of({ contentChangedDuringFinalize: false, contentDivergedFromFallback: false, finalContent: '' }),
                    },
                },
                // The Metis section reads the configuration of the exercise it edits; an enabled one, so its validity counts.
                {
                    provide: MetisService,
                    useValue: {
                        config: vi.fn((exerciseId: number) => of({ ...METIS_DEFAULT_CONFIG, exerciseId, enabled: true })),
                        groupWindows: vi.fn(() => of([])),
                        tutorialGroups: vi.fn(() => of([])),
                        saveConfig: vi.fn((config) => of(config)),
                        saveGroupWindows: vi.fn((_exerciseId: number, windows) => of(windows)),
                    },
                },
            ],
        })
            .overrideComponent(ProgrammingExerciseUpdateComponent, {
                set: {
                    providers: [
                        TumAetUiConfirmationService,
                        {
                            provide: HyperionGenerationActivityFacade,
                            useValue: {
                                connect: vi.fn(),
                                retryStatus: vi.fn(),
                                generationCompleted: new Subject(),
                                generationReverted: new Subject(),
                                exerciseContentsInvalidated: new Subject(),
                                running: signal(false),
                                statusLoading: signal(false),
                                statusLoadFailed: signal(false),
                            },
                        },
                    ],
                },
            })
            .compileComponents();
        fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        programmingExerciseService = TestBed.inject(ProgrammingExerciseService);
        courseService = TestBed.inject(CourseManagementService);
        exerciseGroupService = TestBed.inject(ExerciseGroupService);
        programmingExerciseFeatureService = TestBed.inject(ProgrammingLanguageFeatureService);
        alertService = TestBed.inject(AlertService);
        profileService = TestBed.inject(ProfileService);
        localStorageService = TestBed.inject(LocalStorageService);

        const programmingLanguageFeature = {
            programmingLanguage: ProgrammingLanguage.JAVA,
            sequentialTestRuns: true,
            staticCodeAnalysis: true,
            plagiarismCheckSupported: true,
            packageNameRequired: true,
            checkoutSolutionRepositoryAllowed: false,
            projectTypes: [ProjectType.PLAIN_MAVEN, ProjectType.MAVEN_MAVEN],
            auxiliaryRepositoriesSupported: true,
        } as ProgrammingLanguageFeature;

        const newProfileInfo = new ProfileInfo();
        newProfileInfo.activeProfiles = [];
        newProfileInfo.activeModuleFeatures = [];
        newProfileInfo.programmingLanguageFeatures = [programmingLanguageFeature];
        newProfileInfo.packageNamePrefix = 'edu.example';
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(newProfileInfo);

        comp.preferredSimpleMode.set(false);

        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
        route.data = of({ programmingExercise });
        vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(programmingLanguageFeature);
        // Assign the mock class directly: under Vitest, wrapping it in vi.fn().mockImplementation(() => new ...)
        // is not usable as a constructor (`new ResizeObserver()` throws "is not a constructor").
        global.ResizeObserver = MockResizeObserver as unknown as typeof ResizeObserver;
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    describe('form layout', () => {
        const auxiliaryRepositoryReason = 'artemisApp.programmingExercise.auxiliaryRepository.invalidConfigurationPreventsSwitchingEditMode';
        let titleBar: ComponentFixture<TitleBarTestComponent>;

        // The shell is rendered before the page in it, so the title bar must also cope with a page that is not initialized yet.
        const renderForm = async (path: string, exercise = new ProgrammingExercise(undefined, undefined)) => {
            exercise.programmingLanguage = ProgrammingLanguage.JAVA;
            route.data = of({ programmingExercise: exercise });
            route.url = of([{ path } as UrlSegment]);
            route.params = of({ courseId });
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            titleBar = TestBed.createComponent(TitleBarTestComponent);
            titleBar.detectChanges();
            await update();
        };
        const update = async () => {
            await fixture.whenStable();
            await titleBar.whenStable();
        };
        const inTitleBar = (selector: string) => titleBar.nativeElement.querySelector(selector) as HTMLElement | null;
        const modeSwitch = () => titleBar.debugElement.query(By.directive(EditorModeSwitchComponent))?.componentInstance as EditorModeSwitchComponent | undefined;
        const savedExercise = () => Object.assign(new ProgrammingExercise(undefined, undefined), { id: 42, isAtLeastEditor: true });

        it('puts the title and the mode switch into the title bar', async () => {
            await renderForm('new');
            expect(inTitleBar('#jhi-programming-exercise-heading-create')).not.toBeNull();
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).not.toBeNull();
            expect(inTitleBar('jhi-create-variant-with-ai-button')).toBeNull();
            expect(fixture.nativeElement.querySelectorAll('hr')).toHaveLength(0);
        });

        it('offers no mode switch when importing', async () => {
            await renderForm('import');
            expect(inTitleBar('#jhi-programming-exercise-heading-import')).not.toBeNull();
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).toBeNull();
            expect(inTitleBar('jhi-create-variant-with-ai-button')).toBeNull();
        });

        it('offers the variant only while editing', async () => {
            await renderForm('edit', savedExercise());
            expect(inTitleBar('#jhi-programming-exercise-heading-edit')).not.toBeNull();
            expect(inTitleBar('[data-testid="editor-mode-switch"]')).not.toBeNull();
            expect(inTitleBar('jhi-create-variant-with-ai-button')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('jhi-create-variant-with-ai-button')).toBeNull();
        });

        // The hosts only hold dialogs, which open in an overlay. With a box they would be items of the grid and add a gap above the first section.
        it('gives the hosts of the dialogs no box, and still opens the dialog of the exercise group', async () => {
            const exercise = savedExercise();
            exercise.exerciseVariantGroup = { id: 7, title: 'Group' };
            await renderForm('edit', exercise);
            const lock = fixture.debugElement.query(By.directive(ExerciseGroupTimelineLockComponent));
            expect(lock.nativeElement.childElementCount).toBe(1);
            expect(lock.nativeElement.classList).toContain('hidden');
            expect(fixture.nativeElement.querySelector('tumaet-ui-confirm-dialog').classList).toContain('hidden');

            (lock.componentInstance as ExerciseGroupTimelineLockComponent).openModal();
            await update();
            expect(document.querySelector('.cdk-overlay-container #group-edit-title')).not.toBeNull();
        });

        it('changes the mode with the switch', async () => {
            await renderForm('new');
            const [simple] = Array.from(titleBar.nativeElement.querySelectorAll('[data-testid="editor-mode-switch"] button')) as HTMLButtonElement[];
            expect(comp.isSimpleMode()).toBe(false);
            simple.click();
            await update();
            expect(comp.isSimpleMode()).toBe(true);
            expect(simple.getAttribute('aria-pressed')).toBe('true');
        });

        it('says why the mode cannot be changed while an auxiliary repository is invalid', async () => {
            await renderForm('new');
            expect(modeSwitch()!.disabledReason()).toBeUndefined();
            comp.auxiliaryRepositoriesValid.set(false);
            await update();
            expect(modeSwitch()!.disabledReason()).toBe(auxiliaryRepositoryReason);
        });

        it('unlocks the mode switch as soon as a missing or duplicate name of an auxiliary repository is corrected', async () => {
            await renderForm('new');
            const addRepository = async () => {
                (fixture.nativeElement.querySelector('jhi-add-auxiliary-repository-button button') as HTMLButtonElement).click();
                await update();
            };
            const enterName = async (index: number, value: string) => {
                const name = fixture.nativeElement.querySelector(`#auxiliary-repository-${index}-name`) as HTMLInputElement;
                name.value = value;
                name.dispatchEvent(new Event('input'));
                await update();
                name.dispatchEvent(new Event('blur'));
                await update();
            };
            await addRepository();
            expect(modeSwitch()!.disabledReason()).toBe(auxiliaryRepositoryReason);
            await enterName(0, 'same');
            expect(modeSwitch()!.disabledReason()).toBeUndefined();
            await addRepository();
            await enterName(1, 'same');
            expect(modeSwitch()!.disabledReason()).toBe(auxiliaryRepositoryReason);

            await enterName(1, 'other');
            expect(comp.invalidReasons().map((reason) => reason.translateKey)).not.toContain('artemisApp.programmingExercise.auxiliaryRepository.error');
            expect(modeSwitch()!.disabledReason()).toBeUndefined();
        });

        it('tracks submission policy control edits without another render', async () => {
            await renderForm('new');
            const policy = fixture.debugElement.query(By.directive(SubmissionPolicyUpdateComponent)).componentInstance as SubmissionPolicyUpdateComponent;
            const missingLimit = () => comp.invalidReasons().some((reason) => reason.translateKey.endsWith('submissionLimitWarning.required'));
            expect(missingLimit()).toBe(false);
            policy.onSubmissionPolicyTypeChanged(SubmissionPolicyType.LOCK_REPOSITORY);
            expect(missingLimit()).toBe(true);
            policy.submissionLimitControl.setValue(3);
            expect(missingLimit()).toBe(false);
            policy.submissionLimitControl.setValue(null);
            expect(missingLimit()).toBe(true);
        });

        it('shares validation across renders until the exercise changes', async () => {
            await renderForm('new');
            const navigation = fixture.debugElement.query(By.directive(FormSectionNavigationComponent)).componentInstance as FormSectionNavigationComponent;
            const footer = fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent;
            comp.exerciseState.patch('maxPoints', 10);
            fixture.changeDetectorRef.detectChanges();
            expect(footer.invalidReasons().map((reason) => reason.translateKey)).not.toContain('artemisApp.exercise.form.points.undefined');

            const problems = vi.spyOn(comp, 'getProblems');
            fixture.changeDetectorRef.detectChanges();
            expect(problems).not.toHaveBeenCalled();
            comp.exerciseState.patch('maxPoints', undefined);
            fixture.changeDetectorRef.detectChanges();
            expect(problems).toHaveBeenCalledTimes(1);
            expect(footer.sections()).toBe(navigation.sections());
            expect(navigation.sections().find((section) => section.title === formSectionKey('grading'))?.valid).toBe(false);
            expect(footer.invalidReasons().map((reason) => reason.translateKey)).toContain('artemisApp.exercise.form.points.undefined');
        });

        it.each([true, false])('renders a panel with a heading for every section of the navigation (simple mode: %s)', async (simple) => {
            comp.preferredSimpleMode.set(simple);
            await renderForm('new');
            const navigation = fixture.debugElement.query(By.directive(FormSectionNavigationComponent)).componentInstance as FormSectionNavigationComponent;
            const titles = navigation.sections().map((section) => section.title);
            expect(titles).toEqual(
                (simple ? ['general', 'problem', 'language', 'schedule', 'grading'] : PROGRAMMING_FORM_SECTIONS.filter((section) => section !== 'comprehension')).map(
                    formSectionKey,
                ),
            );
            const panels = fixture.debugElement
                .queryAll(By.directive(FormSectionComponent))
                .filter((panel) => !panel.nativeElement.hidden)
                .map((panel) => (panel.componentInstance as FormSectionComponent).titleKey());
            expect(panels).toEqual(titles);
            expect(navigation.sections()).toBe(comp.formSections());
            expect((fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent).sections()).toBe(comp.formSections());
        });
    });

    it('shows the build time window without the build plan warning when editing an active exercise', () => {
        const exercise = new ProgrammingExercise(course, undefined);
        exercise.id = 42;
        exercise.programmingLanguage = ProgrammingLanguage.JAVA;
        exercise.releaseDate = dayjs().subtract(1, 'day');
        exercise.dueDate = dayjs().add(1, 'day');
        route.data = of({ programmingExercise: exercise });
        route.url = of([{ path: 'edit' } as UrlSegment]);
        route.params = of({ courseId, exerciseId: exercise.id });
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="build-time-window"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="active-exercise-build-warning"]')).toBeNull();
    });

    it('captures the settings document before saving and acknowledges only its successful response', () => {
        comp.programmingExercise = Object.assign(new ProgrammingExercise(course, undefined), { id: 42 });
        const response = new Subject<HttpResponse<ProgrammingExercise>>();
        const acknowledge = vi.fn();
        const capture = vi.fn(() => acknowledge);
        const problem = { editableInstructions: () => ({ createCanonicalSaveAcknowledgement: capture }) };
        comp.exerciseProblemComponent = (() => problem) as unknown as typeof comp.exerciseProblemComponent;
        vi.spyOn(comp as any, 'onSaveSuccess').mockImplementation(() => {});
        comp['subscribeToSaveResponse'](response);
        expect(capture).toHaveBeenCalledOnce();
        expect(acknowledge).not.toHaveBeenCalled();
        comp.exerciseProblemComponent = (() => undefined) as unknown as typeof comp.exerciseProblemComponent;
        response.next(new HttpResponse({ body: { id: 42, problemStatement: 'saved by settings' } as ProgrammingExercise }));
        expect(acknowledge).toHaveBeenCalledExactlyOnceWith('saved by settings');
    });

    describe('problem statement editor of a new exercise', () => {
        const editorSelector = 'jhi-programming-exercise-editable-instructions';

        // Never calls detectChanges: the editor must appear because the response schedules a render, as it does in the browser.
        it.each(['template', 'course'])('should show the editor when the %s response arrives last', async (last) => {
            const template = new Subject<string>();
            const course = new Subject<HttpResponse<Course>>();
            vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(template);
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(course);
            route.params = of({ courseId: 1 });
            route.url = of([{ path: 'new' } as UrlSegment]);
            const creationFixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
            await creationFixture.whenStable();
            expect(creationFixture.nativeElement.querySelector(editorSelector)).toBeNull();

            const respondWithTemplate = () => template.next('# Template');
            const respondWithCourse = () => course.next(new HttpResponse({ body: { id: 1 } as Course }));
            for (const respond of last === 'template' ? [respondWithCourse, respondWithTemplate] : [respondWithTemplate, respondWithCourse]) {
                respond();
                await creationFixture.whenStable();
            }

            expect(creationFixture.nativeElement.querySelector(editorSelector)).not.toBeNull();
            expect(creationFixture.componentInstance.programmingExercise.problemStatement).toBe('# Template');
            expect(creationFixture.nativeElement.querySelector('#field_problemStatement .md-frame-status').textContent.trim()).toBe(
                `${'# Template'.length}/${MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH}`,
            );
        });

        it('should ignore the template of a language that is no longer selected', async () => {
            const javaTemplate = new Subject<string>();
            const pythonTemplate = new Subject<string>();
            vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockImplementation((language) => (language === ProgrammingLanguage.PYTHON ? pythonTemplate : javaTemplate));
            route.params = of({ courseId: 1 });
            route.url = of([{ path: 'new' } as UrlSegment]);
            const creationFixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
            await creationFixture.whenStable();

            creationFixture.componentInstance.onProgrammingLanguageChange(ProgrammingLanguage.PYTHON);
            javaTemplate.next('# Java');
            await creationFixture.whenStable();
            expect(creationFixture.nativeElement.querySelector(editorSelector)).toBeNull();

            pythonTemplate.next('# Python template');
            await creationFixture.whenStable();
            expect(creationFixture.componentInstance.programmingExercise.problemStatement).toBe('# Python template');
            expect(creationFixture.nativeElement.querySelector('#field_problemStatement .md-frame-status').textContent.trim()).toBe(
                `${'# Python template'.length}/${MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH}`,
            );
        });

        describe('when the course arrives after the template', () => {
            const templateOf = (language: ProgrammingLanguage) => `# ${language} template`;
            const createPage = async (inExam: boolean) => {
                const courseResponse = new Subject<HttpResponse<Course>>();
                const groupResponse = new Subject<ExerciseGroup>();
                const getTemplateFile = vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockImplementation((language) => of(templateOf(language)));
                vi.spyOn(courseService, 'findForManagement').mockReturnValue(courseResponse);
                vi.spyOn(exerciseGroupService, 'find').mockReturnValue(groupResponse);
                vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation(getProgrammingLanguageFeature);
                fixture.destroy();
                route.params = of(inExam ? { courseId: 1, examId: 7, exerciseGroupId: 8 } : { courseId: 1 });
                route.url = of([{ path: 'new' } as UrlSegment]);
                fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
                comp = fixture.componentInstance;
                comp.preferredSimpleMode.set(false);
                await fixture.whenStable();
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.JAVA));
                const respond = async (defaultProgrammingLanguage?: ProgrammingLanguage) => {
                    const answer = { id: 1, defaultProgrammingLanguage } as Course;
                    if (inExam) {
                        groupResponse.next({ id: 8, exam: { id: 7, course: answer } } as ExerciseGroup);
                    } else {
                        courseResponse.next(new HttpResponse({ body: answer }));
                    }
                    await fixture.whenStable();
                };
                return { respond, getTemplateFile };
            };

            it.each([false, true])('starts with the default language of the course (exam: %s)', async (inExam) => {
                const { respond } = await createPage(inExam);
                await respond(ProgrammingLanguage.PYTHON);
                expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.PYTHON);
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.PYTHON));
            });

            it.each([
                { language: ProgrammingLanguage.SWIFT, pattern: APP_NAME_PATTERN_FOR_SWIFT },
                { language: ProgrammingLanguage.GO, pattern: PACKAGE_NAME_PATTERN_FOR_GO },
                { language: ProgrammingLanguage.DART, pattern: PACKAGE_NAME_PATTERN_FOR_DART },
            ])('checks the package name with the pattern of the default language $language', async ({ language, pattern }) => {
                const { respond } = await createPage(false);
                expect(comp.getProgrammingExerciseCreationConfig().packageNamePattern).toBe(PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN);
                await respond(language);
                expect(comp.selectedProgrammingLanguage).toBe(language);
                expect(comp.getProgrammingExerciseCreationConfig().packageNamePattern).toBe(pattern);
            });

            it('keeps the pattern of the selected language when the default language is not taken over', async () => {
                const { respond } = await createPage(false);
                comp.onProgrammingLanguageChange(ProgrammingLanguage.SWIFT);
                await respond(ProgrammingLanguage.GO);
                expect(comp.getProgrammingExerciseCreationConfig().packageNamePattern).toBe(APP_NAME_PATTERN_FOR_SWIFT);
            });

            it.each([false, true])('keeps a statement that was typed in the meantime (exam: %s)', async (inExam) => {
                const { respond } = await createPage(inExam);
                comp.exerciseProblemComponent()!.editableInstructions()!.markdownEditorMonaco()!.monacoEditor()!.setText('Own text');
                await respond(ProgrammingLanguage.PYTHON);
                expect(comp.programmingExercise.problemStatement).toBe('Own text');
                expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.JAVA);
            });

            it('keeps a language that was chosen in the meantime', async () => {
                const { respond } = await createPage(false);
                comp.onProgrammingLanguageChange(ProgrammingLanguage.HASKELL);
                await respond(ProgrammingLanguage.PYTHON);
                expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.HASKELL);
            });

            it('keeps a project type that was chosen in the meantime', async () => {
                const { respond } = await createPage(false);
                comp.onProjectTypeChange(ProjectType.PLAIN_MAVEN);
                await respond(ProgrammingLanguage.PYTHON);
                expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.JAVA);
                expect(comp.selectedProjectType).toBe(ProjectType.PLAIN_MAVEN);
            });

            it.each([
                ['the default language is already selected', ProgrammingLanguage.JAVA],
                ['the course has no default language', undefined],
            ])('shows the course to the sections and keeps the template when %s', async (_case, language) => {
                const { respond, getTemplateFile } = await createPage(false);
                const grading = () => fixture.nativeElement.querySelector('jhi-programming-exercise-grading').textContent;
                expect(grading()).not.toContain('includedInOverallScoreCourseLabel');
                await respond(language);
                expect(getTemplateFile).toHaveBeenCalledOnce();
                expect(grading()).toContain('includedInOverallScoreCourseLabel');
            });
        });

        it('should show an empty editor when the template cannot be loaded', async () => {
            const template = new Subject<string>();
            vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(template);
            route.params = of({ courseId: 1 });
            route.url = of([{ path: 'new' } as UrlSegment]);
            const creationFixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
            await creationFixture.whenStable();

            template.error(new Error('not found'));
            await creationFixture.whenStable();

            expect(creationFixture.nativeElement.querySelector(editorSelector)).not.toBeNull();
        });
    });

    describe('allowEnter', () => {
        it('should keep Enter from submitting the form in a text input only', () => {
            const dispatchedOn = (element: HTMLElement) => {
                const event = new KeyboardEvent('keydown', { key: 'Enter' });
                Object.defineProperty(event, 'target', { value: element });
                return event;
            };
            expect(comp.allowEnter(dispatchedOn(document.createElement('input')))).toBe(false);
            expect(comp.allowEnter(dispatchedOn(document.createElement('textarea')))).toBe(true);
            expect(comp.allowEnter(dispatchedOn(document.createElement('button')))).toBe(true);
            expect(comp.allowEnter(dispatchedOn(document.createElement('a')))).toBe(true);
        });
    });

    describe('generation content revalidation', () => {
        function protectedSettings() {
            comp.programmingExercise = Object.assign(new ProgrammingExercise(new Course(), undefined), {
                id: 42,
                title: 'Saved exercise',
                programmingLanguage: ProgrammingLanguage.JAVA,
                projectType: ProjectType.PLAIN_GRADLE,
                isAtLeastEditor: true,
                problemStatement: 'Original statement',
                assessmentType: AssessmentType.AUTOMATIC,
            });
            comp.backupExercise = deepClone(comp.programmingExercise);
            comp.isSaving.set(false);
            comp.isEdit = true;
            vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(true);
            vi.spyOn(TestBed.inject(HyperionExerciseGenerationApi), 'getGenerationCapabilities').mockReturnValue(
                of({ supported: true, canGenerate: true, canAdapt: true, canCreateVariant: true }),
            );
            comp['setupMetadataSync']();
            return fixture.debugElement.injector.get(HyperionGenerationActivityFacade);
        }

        function savedExercise(statement: string) {
            const exercise = deepClone(comp.backupExercise);
            exercise.problemStatement = statement;
            return new HttpResponse({ body: exercise });
        }

        it('publishes synchronized metadata through the settings signal', () => {
            const initialize = vi.spyOn(TestBed.inject(ExerciseMetadataSyncService), 'initialize');
            protectedSettings();
            const syncContext = initialize.mock.calls[0][0];
            const visibleTitle = computed(() => comp.programmingExercise.title);
            expect(visibleTitle()).toBe('Saved exercise');
            const categories = [new ExerciseCategory('Shared category', '#ffffff')];
            const gradingCriteria = [{ id: 1, title: 'Shared criterion', structuredGradingInstructions: [] }];
            comp.programmingExercise.categories = categories;
            comp.programmingExercise.gradingCriteria = gradingCriteria;
            const incoming = { ...comp.programmingExercise, title: 'Incoming exercise' };

            syncContext.setCurrentExercise!(incoming);

            expect(comp.programmingExercise).not.toBe(incoming);
            expect(comp.programmingExercise).toEqual(incoming);
            expect(comp.programmingExercise).toBeInstanceOf(ProgrammingExercise);
            expect(comp.programmingExercise.categories).not.toBe(categories);
            expect(comp.programmingExercise.categories).toEqual(categories);
            expect(comp.programmingExercise.categories?.[0]).toBe(categories[0]);
            expect(comp.getProgrammingExerciseCreationConfig().exerciseCategories).toBe(comp.programmingExercise.categories);
            expect(comp.programmingExercise.gradingCriteria).toBe(gradingCriteria);
            expect(syncContext.getCurrentExercise()).toBe(comp.programmingExercise);
            expect(visibleTitle()).toBe('Incoming exercise');
        });

        it('refreshes synchronized category chips through the separate settings binding', async () => {
            const initialize = vi.spyOn(TestBed.inject(ExerciseMetadataSyncService), 'initialize');
            protectedSettings();
            const localCategories = [new ExerciseCategory('Local category', '#ffffff')];
            comp.updateCategories(localCategories);
            const categoryFixture = TestBed.createComponent(CategorySelectorComponent);
            categoryFixture.componentRef.setInput('categories', comp.getProgrammingExerciseCreationConfig().exerciseCategories);
            categoryFixture.detectChanges();
            await categoryFixture.whenStable();
            expect(categoryFixture.nativeElement.querySelector('button.category-name').textContent).toBe('Local category');

            // Align the owner after async fixture initialization, then simulate the metadata handler's in-place update.
            comp.updateCategories(localCategories);
            localCategories.splice(0, 1, new ExerciseCategory('Incoming category', '#691b0b'));
            expect(comp.programmingExercise.categories).toBe(localCategories);
            initialize.mock.calls[0][0].setCurrentExercise!(comp.programmingExercise);
            categoryFixture.componentRef.setInput('categories', comp.getProgrammingExerciseCreationConfig().exerciseCategories);
            categoryFixture.detectChanges();
            await categoryFixture.whenStable();

            expect(comp.programmingExercise.categories?.map((category) => category.category)).toEqual(['Incoming category']);
            expect(comp.getProgrammingExerciseCreationConfig().exerciseCategories?.map((category) => category.category)).toEqual(['Incoming category']);
            expect(categoryFixture.componentInstance.selectedCategoryItems().map((category) => category.category)).toEqual(['Incoming category']);
            expect(categoryFixture.nativeElement.querySelector('button.category-name').textContent).toBe('Incoming category');
            expect(categoryFixture.nativeElement.textContent).not.toContain('Local category');
        });

        it('revalidates before a category save even when the generation event was missed', () => {
            protectedSettings();
            comp.programmingExercise.categories = [new ExerciseCategory('Local category', '#ffffff')];
            vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(savedExercise('Generated statement')));
            const update = vi.spyOn(programmingExerciseService, 'update');
            const reload = vi.spyOn(comp as any, 'reloadSettings').mockImplementation(() => {});

            comp.saveExercise();

            expect(update).not.toHaveBeenCalled();
            expect(comp.programmingExercise.problemStatement).toBe('Original statement');
            expect(comp.programmingExercise.categories[0].category).toBe('Local category');
            expect(comp.generationRefreshRequired()).toBe(true);
            expect(reload).not.toHaveBeenCalled();
        });

        it.each(['generation', 'undo', 'invalidated'])('preserves dirty settings after remote %s until explicit reload confirmation', (change) => {
            const activity = protectedSettings();
            comp.programmingExercise.title = 'Unsaved title';
            const find = vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(savedExercise('Changed remotely')));
            const reload = vi.spyOn(comp as any, 'reloadSettings').mockImplementation(() => {});
            const confirmation = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
            if (change === 'generation') activity.generationCompleted.next({ jobId: 'remote', liveExerciseChanged: true });
            else if (change === 'undo') activity.generationReverted.next('2026-10-17');
            else activity.exerciseContentsInvalidated.next('remote');

            expect(find).toHaveBeenCalledWith(42, true);
            expect(comp.programmingExercise.title).toBe('Unsaved title');
            expect(comp.generationSaveBlocked()).toBe(true);
            expect(reload).not.toHaveBeenCalled();
            comp['reloadSavedSettings']();
            expect(reload).not.toHaveBeenCalled();
            confirmation.mock.calls[0][0].accept?.();
            expect(reload).toHaveBeenCalledOnce();
        });

        it('keeps the persisted generation scope after a local language change', () => {
            const activity = protectedSettings();
            comp.programmingExercise.programmingLanguage = ProgrammingLanguage.PYTHON;
            comp['setupMetadataSync']();
            vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(savedExercise('Generated statement')));
            activity.generationCompleted.next({ jobId: 'remote', liveExerciseChanged: true });
            expect(comp['generationExerciseId']()).toBe(42);
            expect(comp.generationSaveBlocked()).toBe(true);
            expect(comp.programmingExercise.programmingLanguage).toBe(ProgrammingLanguage.PYTHON);
        });

        it('does not reload repeatedly for unchanged historical terminal state', () => {
            const activity = protectedSettings();
            vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(savedExercise('Original statement')));
            const reload = vi.spyOn(comp as any, 'reloadSettings').mockImplementation(() => {});
            activity.generationCompleted.next({ jobId: 'historical', liveExerciseChanged: true });
            expect(comp.generationSaveBlocked()).toBe(false);
            expect(reload).not.toHaveBeenCalled();
        });

        it('revalidates changed metadata even if the remote statement did not change', () => {
            const activity = protectedSettings();
            const fresh = savedExercise('Original statement');
            fresh.body!.maxPoints = 30;
            vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(fresh));
            const reload = vi.spyOn(comp as any, 'reloadSettings').mockImplementation(() => {});
            activity.generationCompleted.next({ jobId: 'remote', liveExerciseChanged: true });
            expect(reload).toHaveBeenCalledOnce();
        });

        it('fails closed on a failed canonical read and ignores an old reload confirmation after another change', () => {
            const activity = protectedSettings();
            vi.spyOn(programmingExerciseService, 'find').mockReturnValue(throwError(() => new Error('offline')));
            const update = vi.spyOn(programmingExerciseService, 'update');
            const reload = vi.spyOn(comp as any, 'reloadSettings').mockImplementation(() => {});
            const confirmation = vi.spyOn(fixture.debugElement.injector.get(TumAetUiConfirmationService), 'confirm');
            comp.saveExercise();
            comp['reloadSavedSettings']();
            activity.exerciseContentsInvalidated.next('newer');
            confirmation.mock.calls[0][0].accept?.();
            comp.saveExercise();
            expect(update).not.toHaveBeenCalled();
            expect(reload).not.toHaveBeenCalled();
            expect(comp.generationSaveBlocked()).toBe(true);
        });

        it('checks both delayed update-modal callbacks while the generation is active', async () => {
            const activity = protectedSettings();
            comp.exerciseProblemComponent = (() => ({
                editableInstructions: () => ({ markdownEditorMonaco: () => undefined }),
            })) as unknown as typeof comp.exerciseProblemComponent;
            const confirmed = new Subject<void>();
            const reEvaluated = new Subject<void>();
            vi.spyOn(comp['modalService'], 'hasOpenDialogs').mockReturnValue(true);
            vi.spyOn(comp['popupService'], 'checkExerciseBeforeUpdate').mockResolvedValue({
                componentInstance: { confirmed, reEvaluated, deleteFeedback: signal(false) },
            } as Awaited<ReturnType<(typeof comp)['popupService']['checkExerciseBeforeUpdate']>>);
            const find = vi.spyOn(programmingExerciseService, 'find');
            const update = vi.spyOn(programmingExerciseService, 'update');
            const reevaluate = vi.spyOn(programmingExerciseService, 'reevaluateAndUpdate');
            comp.save();
            await Promise.resolve();
            activity.running.set(true);
            confirmed.next();
            reEvaluated.next();
            expect(find).not.toHaveBeenCalled();
            expect(update).not.toHaveBeenCalled();
            expect(reevaluate).not.toHaveBeenCalled();
        });

        it.each(['stale', 'failed'])('keeps dirty statement text editable while %s status blocks saving', async (state) => {
            const activity = protectedSettings();
            route.data = of({ programmingExercise: comp.programmingExercise });
            route.url = of([{ path: 'edit' } as UrlSegment]);
            route.params = of({ courseId, exerciseId: 42 });
            vi.spyOn(courseService, 'find').mockReturnValue(of(new HttpResponse({ body: comp.programmingExercise.course! })));
            const find = vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(savedExercise('Original statement')));
            const update = vi.spyOn(programmingExerciseService, 'update').mockReturnValue(EMPTY);
            fixture.detectChanges();
            await fixture.whenStable();
            fixture.detectChanges();
            const problem = fixture.debugElement.query(By.directive(ProgrammingExerciseProblemComponent)).componentInstance as ProgrammingExerciseProblemComponent;
            const instructions = problem.editableInstructions()!;
            vi.spyOn(instructions, 'getCurrentContent').mockImplementation(() => comp.programmingExercise.problemStatement);
            instructions.updateProblemStatement('Copied draft');
            if (state === 'failed') activity.statusLoadFailed.set(true);
            else comp.generationRefreshRequired.set(true);
            fixture.detectChanges();
            const editor = fixture.debugElement.query(By.css('jhi-markdown-editor-monaco'));
            expect(editor.nativeElement.hasAttribute('inert')).toBe(false);
            expect(instructions.isGeneratingOrRefining()).toBe(false);
            instructions.updateProblemStatement('Draft remains editable');
            expect(comp.programmingExercise.problemStatement).toBe('Draft remains editable');
            comp.saveExercise();
            expect(find).not.toHaveBeenCalled();
            expect(update).not.toHaveBeenCalled();
            if (state === 'failed') {
                const retry = fixture.debugElement.query(By.css('[data-testid="hyperion-settings-retry-status"]'));
                expect(retry).toBeTruthy();
                expect(fixture.debugElement.query(By.css('[jhiTranslate="artemisApp.hyperion.generation.run.statusUnavailable"]'))).toBeTruthy();
                retry.nativeElement.click();
                expect(activity.retryStatus).toHaveBeenCalledOnce();
                activity.statusLoadFailed.set(false);
                fixture.detectChanges();
                comp.saveExercise();
                expect(update).toHaveBeenCalledOnce();
                expect(update.mock.calls[0][0].problemStatement).toBe('Draft remains editable');
            }
        });

        it.each([
            ['the own save', 2, true],
            ['a later change of somebody else', 3, false],
        ])('after an incomplete re-evaluation, the next attempt meets %s', async (_, storedCredits, isSent) => {
            protectedSettings();
            const withCredits = (credits: number) => [{ id: 1, title: 'Quality', structuredGradingInstructions: [{ id: 7, credits, usageCount: 0 }] }] as GradingCriterion[];
            const stored = (credits: number) => {
                const response = savedExercise('Original statement');
                response.body!.gradingCriteria = withCredits(credits);
                return of(response);
            };
            comp.backupExercise.gradingCriteria = withCredits(1);
            comp.programmingExercise.gradingCriteria = withCredits(2);
            comp.exerciseProblemComponent = (() => undefined) as unknown as typeof comp.exerciseProblemComponent;
            const reEvaluated = new Subject<void>();
            vi.spyOn(comp['modalService'], 'hasOpenDialogs').mockReturnValue(true);
            const popupService = comp['popupService'];
            vi.spyOn(popupService, 'open').mockReturnValue({
                componentInstance: { confirmed: new Subject<void>(), reEvaluated, deleteFeedback: signal(false) },
            } as unknown as ReturnType<typeof popupService.open>);
            const incomplete = new HttpErrorResponse({ status: 500, error: { errorKey: 'reEvaluationIncomplete' } });
            const reevaluate = vi.spyOn(programmingExerciseService, 'reevaluateAndUpdate').mockReturnValue(throwError(() => incomplete));
            // the check before the first save, the settings that this save stored, and the check before the second save
            vi.spyOn(programmingExerciseService, 'find').mockReturnValueOnce(stored(1)).mockReturnValueOnce(stored(2)).mockReturnValueOnce(stored(storedCredits));

            const onSaveError = vi.spyOn(comp as any, 'onSaveError');

            comp.save();
            await Promise.resolve();
            reEvaluated.next();
            expect(reevaluate).toHaveBeenCalledOnce();
            expect(onSaveError).toHaveBeenCalledExactlyOnceWith(incomplete);
            expect(comp.isSaving()).toBe(false);

            popupService.creditChanged = false;
            comp.save();
            await Promise.resolve();
            expect(popupService.creditChanged).toBe(true);
            reEvaluated.next();

            expect(reevaluate).toHaveBeenCalledTimes(isSent ? 2 : 1);
            expect(comp.generationRefreshRequired()).toBe(!isSent);
        });

        it('blocks save while generation status is active or unknown', () => {
            const activity = protectedSettings();
            const find = vi.spyOn(programmingExerciseService, 'find');
            for (const state of [activity.running, activity.statusLoading, activity.statusLoadFailed]) {
                state.set(true);
                comp.saveExercise();
                expect(comp.generationSaveBlocked()).toBe(true);
                state.set(false);
            }
            expect(find).not.toHaveBeenCalled();
        });
    });

    describe('sandbox card', () => {
        let accountService: AccountService;

        beforeEach(() => {
            accountService = TestBed.inject(AccountService);
            comp.programmingExercise = new ProgrammingExercise(course, undefined);
            comp.programmingExercise.id = 42;
            comp.isEdit = true;
            comp.isImportFromExistingExercise = false;
            comp.isImportFromFile = false;
            comp['externalImport'].set(undefined);
        });

        it('is available when an editor or instructor edits an existing exercise and the sandbox module is enabled', () => {
            const moduleFeature = vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_SANDBOX);
            const editor = vi.spyOn(accountService, 'isAtLeastEditorForExercise').mockReturnValue(true);

            comp['updateSandboxCardAvailability']();

            expect(editor).toHaveBeenCalledWith(comp.programmingExercise);

            expect(moduleFeature).toHaveBeenCalledWith(MODULE_FEATURE_SANDBOX);
            expect(comp.sandboxCardAvailable()).toBe(true);
        });

        const sandboxCard = (): SandboxConfigurationCardComponent =>
            fixture.debugElement.query(By.directive(SandboxConfigurationCardComponent)).componentInstance as SandboxConfigurationCardComponent;

        it('only hides the card in the simple mode, so a change that is still running settles in the card the advanced mode shows again', () => {
            fixture.detectChanges();
            comp.programmingExercise = new ProgrammingExercise(course, undefined);
            comp.sandboxCardAvailable.set(true);
            comp.preferredSimpleMode.set(false);
            fixture.detectChanges();
            const card = fixture.debugElement.query(By.css('jhi-sandbox-configuration-card'))?.nativeElement as HTMLElement;
            const container = fixture.debugElement.query(By.css('[data-testid="sandbox-card-container"]')).nativeElement as HTMLElement;
            expect(card).toBeDefined();
            expect(container.hidden).toBe(false);

            comp.preferredSimpleMode.set(true);
            fixture.detectChanges();

            expect(container.hidden).toBe(true);
            expect(fixture.debugElement.query(By.css('jhi-sandbox-configuration-card')).nativeElement).toBe(card);
            expect(sandboxCard().visible()).toBe(false);

            comp.preferredSimpleMode.set(false);
            fixture.detectChanges();

            expect(container.hidden).toBe(false);
            expect(fixture.debugElement.query(By.css('jhi-sandbox-configuration-card')).nativeElement).toBe(card);
            // The card reloads its configuration when it is shown again, because the tests repository may have changed meanwhile.
            expect(sandboxCard().visible()).toBe(true);
        });

        it('asks before the page is left while the security policies have unsaved changes', () => {
            fixture.detectChanges();
            comp.sandboxCardAvailable.set(true);
            comp.preferredSimpleMode.set(false);
            fixture.detectChanges();
            expect(comp.canDeactivate()).toBe(true);

            const unsaved = vi.spyOn(sandboxCard(), 'hasUnsavedPolicyChanges').mockReturnValue(true);
            expect(comp.canDeactivate()).toBe(false);
            expect(comp.canDeactivateWarning).toBe('artemisApp.sandbox.editor.leaveWarning');
            // Reloading or closing the browser tab asks as well.
            const unload = new Event('beforeunload', { cancelable: true });
            window.dispatchEvent(unload);
            expect(unload.defaultPrevented).toBe(true);

            unsaved.mockReturnValue(false);
            const leave = new Event('beforeunload', { cancelable: true });
            window.dispatchEvent(leave);
            expect(leave.defaultPrevented).toBe(false);
        });

        it('is not available without the sandbox module, for a tutor or student, or while creating or importing an exercise', () => {
            const moduleFeature = vi.spyOn(profileService, 'isModuleFeatureActive').mockReturnValue(false);
            const editor = vi.spyOn(accountService, 'isAtLeastEditorForExercise').mockReturnValue(true);
            comp['updateSandboxCardAvailability']();
            expect(comp.sandboxCardAvailable()).toBe(false);

            moduleFeature.mockReturnValue(true);
            editor.mockReturnValue(false);
            comp['updateSandboxCardAvailability']();
            expect(comp.sandboxCardAvailable()).toBe(false);

            editor.mockReturnValue(true);
            comp.isImportFromExistingExercise = true;
            comp['updateSandboxCardAvailability']();
            expect(comp.sandboxCardAvailable()).toBe(false);

            comp.isImportFromExistingExercise = false;
            comp['externalImport'].set({ exercise: comp.programmingExercise, save: vi.fn() });
            comp['updateSandboxCardAvailability']();
            expect(comp.sandboxCardAvailable()).toBe(false);

            comp['externalImport'].set(undefined);
            comp.programmingExercise.id = undefined;
            comp['updateSandboxCardAvailability']();
            expect(comp.sandboxCardAvailable()).toBe(false);
        });
    });

    describe('initializeEditMode', () => {
        function recreateComponent() {
            fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
            comp = fixture.componentInstance;
        }

        it('should set isSimpleMode to true if localStorage has value "true"', () => {
            localStorageService.store<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE, true);
            recreateComponent();

            expect(comp.isSimpleMode()).toBeTruthy();
            expect(localStorageService.retrieve<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE)).toBe(true);
        });

        it('should set isSimpleMode to false if localStorage has value "false"', () => {
            localStorageService.store<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE, false);
            recreateComponent();

            expect(comp.isSimpleMode()).toBe(false);
            expect(localStorageService.retrieve<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE)).toBe(false);
        });

        it('should set isSimpleMode to true if not present in local storage', () => {
            localStorageService.remove(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE);
            recreateComponent();

            expect(comp.isSimpleMode()).toBe(true);
        });
    });

    it('selectMode should change isSimpleMode and update local storage', () => {
        localStorageService.store<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE, true);
        fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
        comp = fixture.componentInstance;
        fixture.detectChanges();
        expect(comp.isSimpleMode()).toBeTruthy();

        comp.selectMode(false);

        expect(comp.isSimpleMode()).toBeFalsy();
        expect(localStorageService.retrieve<boolean>(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE)).toBe(false);
        // selecting the current mode again keeps it and stores nothing
        const store = vi.spyOn(localStorageService, 'store');
        comp.selectMode(false);
        expect(comp.isSimpleMode()).toBeFalsy();
        expect(store).not.toHaveBeenCalled();
    });

    describe('TUM update warning decisions', () => {
        let warning: ExerciseUpdateWarningComponent;

        beforeEach(() => {
            comp.programmingExercise = new ProgrammingExercise(course, undefined);
            comp.backupExercise = new ProgrammingExercise(course, undefined);
            comp.isSaving.set(false);
            warning = TestBed.createComponent(ExerciseUpdateWarningComponent).componentInstance;
            const ref = new TumAetUiDialogRef<void, ExerciseUpdateWarningComponent>(vi.fn(), vi.fn());
            ref.componentInstance = warning;
            vi.spyOn(TestBed.inject(ExerciseUpdateWarningService), 'checkExerciseBeforeUpdate').mockResolvedValue(ref);
            vi.spyOn(TestBed.inject(TumAetUiDialogService), 'hasOpenDialogs').mockReturnValue(true);
        });

        it('waits for the warning confirmation before saving', async () => {
            const saveSpy = vi.spyOn(comp, 'saveExercise').mockImplementation(() => {});
            comp.save();
            await Promise.resolve();
            expect(saveSpy).not.toHaveBeenCalled();
            warning.confirmed.next();
            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it.each([false, true])('passes the delete-feedback boolean %s when reevaluating', async (deleteFeedback) => {
            warning.deleteFeedback.set(deleteFeedback);
            const saveSpy = vi.spyOn(comp, 'saveExercise').mockImplementation(() => {});
            const updateSpy = vi.spyOn(programmingExerciseService, 'reevaluateAndUpdate').mockReturnValue(new Subject<HttpResponse<ProgrammingExercise>>());
            comp.save();
            await Promise.resolve();
            expect(saveSpy).not.toHaveBeenCalled();
            expect(updateSpy).not.toHaveBeenCalled();
            warning.reEvaluated.next();
            expect(updateSpy).toHaveBeenCalledExactlyOnceWith(comp.programmingExercise, { deleteFeedback });
            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('keeps the generation save guard when a warning is reevaluated', async () => {
            const updateSpy = vi.spyOn(programmingExerciseService, 'reevaluateAndUpdate');
            comp.save();
            await Promise.resolve();
            comp.generationRefreshPending.set(true);
            warning.reEvaluated.next();
            expect(updateSpy).not.toHaveBeenCalled();
        });
    });

    describe('statement saved with the form', () => {
        const typed = '# Statement that was just typed';
        const saveExternally = vi.fn(() => EMPTY);
        const openForm = async (path: string, generation: boolean) => {
            const exercise = Object.assign(new ProgrammingExercise(course, undefined), {
                id: path === 'edit' ? 42 : undefined,
                title: 'Exercise',
                programmingLanguage: ProgrammingLanguage.JAVA,
                projectType: ProjectType.PLAIN_GRADLE,
                isAtLeastEditor: true,
                releaseDate: dayjs().add(1, 'day'),
                problemStatement: '# Original statement',
            });
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => generation && feature === MODULE_FEATURE_HYPERION_EXERCISE_GENERATION);
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('# Template'));
            vi.spyOn(programmingExerciseService, 'find').mockImplementation(() => of(new HttpResponse({ body: deepClone(comp.backupExercise) })));
            const routeData = new BehaviorSubject<Data>(
                path === 'import-from-sharing' ? { externalImport: { exercise, save: saveExternally } } : { programmingExercise: exercise },
            );
            route.data = routeData;
            route.url = of([{ path } as UrlSegment]);
            route.params = of({ courseId });
            window.history.pushState({ programmingExerciseForImportFromFile: exercise }, '');
            await fixture.whenStable();
            comp.programmingExercise.releaseDate = exercise.releaseDate;
            return routeData;
        };
        const type = (text: string) => comp.exerciseProblemComponent()!.editableInstructions()!.markdownEditorMonaco()!.monacoEditor()!.setText(text);

        // The editor reports a change with a delay, so a click right after typing must not send the statement from before.
        it.each([
            { path: 'edit', generation: false },
            { path: 'edit', generation: true },
            { path: 'new', generation: false },
            { path: 'new', generation: true },
            { path: 'import-from-file', generation: false },
            { path: 'import-from-sharing', generation: false },
        ])('sends what was just typed ($path, exercise generation: $generation)', async ({ path, generation }) => {
            const saveMethods = [
                vi.spyOn(programmingExerciseService, 'update').mockReturnValue(EMPTY),
                vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(EMPTY),
                vi.spyOn(programmingExerciseService, 'importFromFile').mockReturnValue(EMPTY),
                saveExternally,
            ];
            await openForm(path, generation);
            expect(comp['generationExerciseId']()).toBe(generation && path === 'edit' ? 42 : undefined);
            type(typed);
            comp.save();
            const saved = saveMethods.flatMap((method) => method.mock.calls as unknown as [ProgrammingExercise][]);
            expect(saved.map(([exercise]) => exercise.problemStatement)).toEqual([typed]);
        });

        // The server keeps the stored statement if an update has none, so the form stores an emptied statement with a request of its own.
        describe('when it was emptied', () => {
            const setup = async (generation = false) => {
                const routeData = await openForm('edit', generation);
                vi.spyOn(TestBed.inject(ProblemStatementSyncService), 'isAwaitingInitialSync').mockReturnValue(false);
                const updated = new Subject<HttpResponse<ProgrammingExercise>>();
                const emptied = new Subject<HttpResponse<ProgrammingExercise>>();
                return {
                    routeData,
                    updated,
                    emptied,
                    update: vi.spyOn(programmingExerciseService, 'update').mockReturnValue(updated),
                    empty: vi.spyOn(programmingExerciseService, 'updateProblemStatement').mockReturnValue(emptied),
                    leave: vi.spyOn(TestBed.inject(ArtemisNavigationUtilService), 'navigateForwardFromExerciseUpdateOrCreation').mockImplementation(() => {}),
                    storedResponse: () => new HttpResponse({ body: Object.assign(deepClone(comp.programmingExercise), { problemStatement: '# Original statement' }) }),
                    emptiedResponse: () => new HttpResponse({ body: Object.assign(deepClone(comp.programmingExercise), { problemStatement: undefined }) }),
                };
            };

            it.each([
                { text: '', generation: false },
                { text: '', generation: true },
                { text: ' \n\t ', generation: false },
            ])('empties the stored statement and leaves the form afterwards ($generation, "$text")', async ({ text, generation }) => {
                const { updated, emptied, update, empty, leave, storedResponse, emptiedResponse } = await setup(generation);
                type(text);
                comp.save();
                expect(update).toHaveBeenCalledOnce();
                expect(empty).not.toHaveBeenCalled();

                updated.next(storedResponse());
                updated.complete();
                expect(empty).toHaveBeenCalledExactlyOnceWith(42, undefined);
                expect(leave).not.toHaveBeenCalled();
                expect(comp.isSaving()).toBe(true);

                emptied.next(emptiedResponse());
                expect(leave).toHaveBeenCalledOnce();
                expect(comp.isSaving()).toBe(false);
            });

            it.each([true, false])('only clears the original exercise when the edit route is reused (clear succeeds: %s)', async (success) => {
                const { routeData, updated, emptied, empty, leave, storedResponse } = await setup();
                type('');
                comp.save();
                const stored = storedResponse();
                const other = Object.assign(deepClone(stored.body!), { id: 43, problemStatement: '# Other exercise' });
                routeData.next({ programmingExercise: other });

                updated.next(stored);
                expect(empty).toHaveBeenCalledExactlyOnceWith(42, undefined);
                if (success) {
                    emptied.next(stored);
                } else {
                    vi.spyOn(programmingExerciseService, 'find').mockReturnValue(of(stored));
                    emptied.error(new HttpErrorResponse({ status: 500 }));
                }

                expect(leave).not.toHaveBeenCalled();
                expect(comp.isSaving()).toBe(false);
                expect(comp.backupExercise.id).toBe(43);
                expect(comp.programmingExercise.problemStatement).toBe('# Other exercise');
            });

            it('empties the stored statement after a re-evaluation as well', async () => {
                const { updated, empty, storedResponse } = await setup();
                const reEvaluated = new Subject<void>();
                vi.spyOn(comp['modalService'], 'hasOpenDialogs').mockReturnValue(true);
                vi.spyOn(comp['popupService'], 'checkExerciseBeforeUpdate').mockResolvedValue({
                    componentInstance: { confirmed: new Subject<void>(), reEvaluated, deleteFeedback: signal(false) },
                } as unknown as Awaited<ReturnType<(typeof comp)['popupService']['checkExerciseBeforeUpdate']>>);
                vi.spyOn(programmingExerciseService, 'reevaluateAndUpdate').mockReturnValue(updated);
                type('');
                comp.save();
                await Promise.resolve();
                reEvaluated.next();
                updated.next(storedResponse());
                expect(empty).toHaveBeenCalledExactlyOnceWith(42, undefined);
            });

            it.each([{ reload: true }, { reload: false }])(
                'stays in the form and can save again if the statement could not be emptied (reload works: $reload)',
                async ({ reload }) => {
                    const { updated, emptied, update, empty, leave, storedResponse, emptiedResponse } = await setup(reload);
                    const error = vi.spyOn(TestBed.inject(AlertService), 'error');
                    comp.programmingExercise.maxPoints = 30;
                    comp.programmingExercise.auxiliaryRepositories = [Object.assign(new AuxiliaryRepository(), { name: 'helpers', checkoutDirectory: 'helpers' })];
                    comp.notificationText = 'New points';
                    type('');
                    comp.save();
                    const stored = storedResponse();
                    stored.body!.auxiliaryRepositories![0].id = 7;
                    vi.spyOn(programmingExerciseService, 'find').mockImplementation(() =>
                        reload ? of(new HttpResponse({ body: deepClone(stored.body!) })) : throwError(() => new Error('offline')),
                    );
                    updated.next(stored);
                    updated.complete();
                    emptied.error(new HttpErrorResponse({ status: 500 }));

                    expect(leave).not.toHaveBeenCalled();
                    expect(comp.isSaving()).toBe(false);
                    expect(error).toHaveBeenCalledExactlyOnceWith('artemisApp.programmingExercise.problemStatementCouldNotBeUpdated');
                    // The settings are stored: they are the new baseline, the new repository is not created again and the students are not notified again.
                    expect(comp.backupExercise.maxPoints).toBe(30);
                    expect(comp.programmingExercise.auxiliaryRepositories[0].id).toBe(7);
                    expect(comp.notificationText).toBeUndefined();
                    expect(comp.programmingExercise.problemStatement).toBe('');

                    update.mockReturnValue(of(stored));
                    empty.mockReturnValue(of(emptiedResponse()));
                    comp.save();
                    expect(update).toHaveBeenCalledTimes(2);
                    expect(empty).toHaveBeenCalledTimes(2);
                    expect(leave).toHaveBeenCalledOnce();
                    expect(comp.generationSaveBlocked()).toBe(false);
                },
            );

            it('keeps the stored statement if the editor is empty because it is not synchronized yet', async () => {
                const { updated, update, empty, leave, storedResponse } = await setup();
                vi.spyOn(TestBed.inject(ProblemStatementSyncService), 'isAwaitingInitialSync').mockReturnValue(true);
                type('');
                comp.save();
                expect(update.mock.calls[0][0].problemStatement).toBe('# Original statement');
                updated.next(storedResponse());
                expect(empty).not.toHaveBeenCalled();
                expect(leave).toHaveBeenCalledOnce();
            });

            it.each([undefined, '', ' '])('sends one request if no statement was stored (%s)', async (stored) => {
                const { updated, empty, leave, storedResponse } = await setup();
                comp.programmingExercise.problemStatement = stored;
                comp.backupExercise.problemStatement = stored;
                comp.save();
                updated.next(storedResponse());
                expect(empty).not.toHaveBeenCalled();
                expect(leave).toHaveBeenCalledOnce();
            });
        });
    });

    describe('save', () => {
        it('should call update service on save and refresh calendar events for existing entity', () => {
            // GIVEN
            const entity = new ProgrammingExercise(new Course(), undefined);
            entity.id = 123;
            entity.releaseDate = dayjs(); // We will get a warning if we do not set a release date
            vi.spyOn(programmingExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: entity })));
            const calendarService = TestBed.inject(CalendarService);
            const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;
            // WHEN
            comp.save();

            // THEN
            expect(programmingExerciseService.update).toHaveBeenCalledWith(entity, {});
            expect(comp.isSaving()).toBe(false);
            expect(refreshSpy).toHaveBeenCalledOnce();
        });

        describe('with a changed due date', () => {
            let entity: ProgrammingExercise;

            beforeEach(() => {
                entity = new ProgrammingExercise(new Course(), undefined);
                entity.id = 123;
                entity.releaseDate = dayjs(); // We will get a warning if we do not set a release date
                entity.dueDate = dayjs().add(10, 'days');
                comp.programmingExercise = entity;
                comp.backupExercise = { dueDate: dayjs().add(1, 'day') } as ProgrammingExercise;
                comp.programmingExercise.course = course;
            });

            it('should save the exercise once archived repositories are restored', () => {
                const prepareStub = vi.spyOn(TestBed.inject(RepositoryReopenService), 'prepareExerciseDueDate').mockReturnValue(of(true));
                vi.spyOn(programmingExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: entity })));

                comp.save();

                expect(prepareStub).toHaveBeenCalledWith(123, entity.dueDate, expect.anything());
                expect(programmingExerciseService.update).toHaveBeenCalledOnce();
            });

            it('waits for the restore before updating the settings and clearing an emptied statement', () => {
                const prepared = new Subject<boolean>();
                vi.spyOn(TestBed.inject(RepositoryReopenService), 'prepareExerciseDueDate').mockReturnValue(prepared);
                comp.backupExercise.problemStatement = 'Stored statement';
                entity.problemStatement = '';
                const update = vi.spyOn(programmingExerciseService, 'update').mockReturnValue(of(new HttpResponse({ body: entity })));
                const clear = vi.spyOn(programmingExerciseService, 'updateProblemStatement').mockReturnValue(of(new HttpResponse({ body: entity })));

                comp.save();

                expect(update).not.toHaveBeenCalled();
                expect(clear).not.toHaveBeenCalled();
                prepared.next(true);
                expect(update).toHaveBeenCalledOnce();
                expect(clear).toHaveBeenCalledWith(123, undefined);
            });

            it('should not save the exercise when the generation blocks saving while the restore prompt is open', () => {
                const prepared = new Subject<boolean>();
                vi.spyOn(TestBed.inject(RepositoryReopenService), 'prepareExerciseDueDate').mockReturnValue(prepared);
                const updateStub = vi.spyOn(programmingExerciseService, 'update');

                comp.save();
                comp.generationRefreshPending.set(true);
                prepared.next(true);

                expect(updateStub).not.toHaveBeenCalled();
                expect(comp.isSaving()).toBe(false);
            });

            it('should not save the exercise when the instructor declined to restore archived repositories', () => {
                vi.spyOn(TestBed.inject(RepositoryReopenService), 'prepareExerciseDueDate').mockReturnValue(of(false));
                const updateStub = vi.spyOn(programmingExerciseService, 'update');

                comp.save();

                expect(updateStub).not.toHaveBeenCalled();
                expect(comp.isSaving()).toBe(false);
            });
        });

        it('should call create service on save and refresh calendar events for new entity', () => {
            // GIVEN
            const entity = new ProgrammingExercise(undefined, undefined);
            entity.releaseDate = dayjs(); // We will get a warning if we do not set a release date
            vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(
                of(
                    new HttpResponse({
                        body: {
                            ...entity,
                            id: 2,
                        },
                    }),
                ),
            );
            const calendarService = TestBed.inject(CalendarService);
            const refreshSpy = vi.spyOn(calendarService, 'reloadEvents');
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;
            // WHEN
            comp.save();

            // THEN
            expect(programmingExerciseService.automaticSetup).toHaveBeenCalledWith(entity);
            expect(comp.isSaving()).toBe(false);
            expect(refreshSpy).toHaveBeenCalledOnce();
        });

        it('creates normal repositories when whole-exercise generation is off', () => {
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_HYPERION);
            const entity = new ProgrammingExercise(course, undefined);
            entity.programmingLanguage = ProgrammingLanguage.JAVA;
            entity.projectType = ProjectType.PLAIN_MAVEN;
            entity.releaseDate = dayjs().add(1, 'day');
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            const created = Object.assign(new ProgrammingExercise(course, undefined), entity, { id: 42, templateParticipation: { id: 420 } });
            const setup = vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(of(new HttpResponse({ body: created })));
            comp.save();
            expect(setup).toHaveBeenCalledExactlyOnceWith(entity);
        });

        it('should trim the exercise title before saving', () => {
            // GIVEN
            const entity = new ProgrammingExercise(undefined, undefined);
            entity.releaseDate = dayjs(); // We will get a warning if we do not set a release date
            entity.title = 'My Exercise   ';
            vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(
                of(
                    new HttpResponse({
                        body: {
                            ...entity,
                            id: 1,
                        },
                    }),
                ),
            );
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;

            // WHEN
            comp.save();

            // THEN
            expect(programmingExerciseService.automaticSetup).toHaveBeenCalledWith(entity);
            expect(entity.title).toBe('My Exercise');
        });

        it('should send the assessmentType on saving', () => {
            const entity = new ProgrammingExercise(new Course(), undefined);
            entity.id = 1;
            entity.assessmentType = AssessmentType.SEMI_AUTOMATIC;
            entity.releaseDate = dayjs().add(1, 'day');
            vi.spyOn(programmingExerciseService, 'update').mockReturnValue(
                of(
                    new HttpResponse({
                        body: entity,
                    }),
                ),
            );

            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;

            comp.save();

            expect(programmingExerciseService.update).toHaveBeenCalledWith(entity, {});
            expect(comp.programmingExercise.assessmentType).toBe(AssessmentType.SEMI_AUTOMATIC);
        });

        it('should not show an unsupported branch-pattern save error a second time when the global handler shows it', () => {
            const entity = new ProgrammingExercise(undefined, undefined);
            entity.id = 1;
            vi.spyOn(programmingExerciseService, 'update').mockReturnValue(
                throwError(
                    () =>
                        new HttpErrorResponse({
                            status: 400,
                            headers: new HttpHeaders({ 'X-artemisApp-error': 'error.branchRegexNotSupported' }),
                            error: { errorKey: 'branchRegexNotSupported', message: 'error.branchRegexNotSupported', title: 'English server fallback' },
                        }),
                ),
            );
            vi.spyOn(alertService, 'showsHttpErrorAlert').mockReturnValue(true);
            const alertSpy = vi.spyOn(alertService, 'addAlert');
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;

            comp.save();

            expect(comp.isSaving()).toBe(false);
            expect(alertSpy).not.toHaveBeenCalled();
        });

        it('should translate an unsupported branch-pattern save error that the global handler does not show', () => {
            const entity = new ProgrammingExercise(undefined, undefined);
            entity.id = 1;
            vi.spyOn(programmingExerciseService, 'update').mockReturnValue(
                throwError(
                    () =>
                        new HttpErrorResponse({
                            status: 400,
                            headers: new HttpHeaders({ 'X-artemisApp-error': 'error.branchRegexNotSupported' }),
                            error: { errorKey: 'branchRegexNotSupported', message: 'error.branchRegexNotSupported', title: 'English server fallback' },
                        }),
                ),
            );
            vi.spyOn(alertService, 'showsHttpErrorAlert').mockReturnValue(false);
            const alertSpy = vi.spyOn(alertService, 'addAlert');
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;

            comp.save();

            expect(comp.isSaving()).toBe(false);
            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'artemisApp.programmingExercise.buildConfig.branchRegexNotSupported',
                disableTranslation: false,
            });
        });

        it('should fail on error', () => {
            // GIVEN
            const entity = new ProgrammingExercise(undefined, undefined);
            entity.id = 1;
            vi.spyOn(programmingExerciseService, 'update').mockReturnValue(
                throwError(
                    () =>
                        new HttpResponse({
                            headers: new HttpHeaders({ 'X-artemisApp-alert': 'error-message' }),
                        }),
                ),
            );
            const alertSpy = vi.spyOn(alertService, 'addAlert');
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;
            // WHEN
            comp.save();

            // THEN
            expect(comp.isSaving()).toBe(false);
            expect(alertSpy).toHaveBeenCalledWith({
                type: AlertType.DANGER,
                message: 'error-message',
                disableTranslation: true,
            });
        });

        describe('should set project type in invalid default value is selected', () => {
            beforeEach(() => {
                vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('# Template'));
                const programmingExercise = new ProgrammingExercise(undefined, undefined);
                programmingExercise.releaseDate = dayjs(); // We will get a warning if we do not set a release date
                programmingExercise.projectType = ProjectType.PLAIN_GRADLE;
                programmingExercise.course = course;

                comp.programmingExercise = programmingExercise;
                comp.backupExercise = {} as ProgrammingExercise;
                route.url = of([{ path: 'new' }] as UrlSegment[]);
                fixture.detectChanges();
            });

            it('should set valid project type in simple mode if default project type (gradle) is not supported', () => {
                comp.preferredSimpleMode.set(true);
                comp.projectTypes = [ProjectType.PLAIN_MAVEN];
                fixture.changeDetectorRef.detectChanges();

                comp.save();

                fixture.changeDetectorRef.detectChanges();
                expect(comp.programmingExercise.projectType).toBe(ProjectType.PLAIN_MAVEN);
            });

            it('should keep gradle if gradle is supported', () => {
                comp.preferredSimpleMode.set(true);
                comp.projectTypes = [ProjectType.PLAIN_MAVEN, ProjectType.PLAIN_GRADLE];
                fixture.changeDetectorRef.detectChanges();

                comp.save();

                fixture.changeDetectorRef.detectChanges();
                expect(comp.programmingExercise.projectType).toBe(ProjectType.PLAIN_GRADLE);
            });

            it('should keep gradle not in creation modal', () => {
                comp.preferredSimpleMode.set(true);
                comp.isCreate = false;
                comp.projectTypes = [ProjectType.PLAIN_MAVEN];
                fixture.changeDetectorRef.detectChanges();

                comp.save();

                fixture.changeDetectorRef.detectChanges();
                expect(comp.programmingExercise.projectType).toBe(ProjectType.PLAIN_GRADLE);
            });
        });
    });

    describe('exam mode', () => {
        const examId = 1;
        const exerciseGroupId = 1;
        const exerciseGroup = new ExerciseGroup();
        exerciseGroup.id = exerciseGroupId;
        const expectedExamProgrammingExercise = new ProgrammingExercise(undefined, undefined);
        expectedExamProgrammingExercise.exerciseGroup = exerciseGroup;

        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId, examId, exerciseGroupId });
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
        });

        it('should be in exam mode after onInit', () => {
            // GIVEN
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(exerciseGroup));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            // WHEN
            comp.ngOnInit();

            // THEN
            expect(exerciseGroupService.find).toHaveBeenCalledWith(courseId, examId, exerciseGroupId);
            expect(comp.isSaving()).toBe(false);
            expect(comp.programmingExercise).toStrictEqual(expectedExamProgrammingExercise);
            expect(comp.isExamMode()).toBe(true);
        });
    });

    describe('course mode', () => {
        const expectedProgrammingExercise = new ProgrammingExercise(undefined, undefined);
        expectedProgrammingExercise.course = course;

        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
        });

        it('should not be in exam mode after onInit', () => {
            // GIVEN
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            // WHEN
            comp.ngOnInit();

            // THEN
            expect(courseService.findForManagement).toHaveBeenCalledWith(courseId);
            expect(comp.isSaving()).toBe(false);
            expect(comp.programmingExercise).toStrictEqual(expectedProgrammingExercise);
            expect(comp.isExamMode()).toBe(false);
        });
    });

    describe('default programming language', () => {
        it.each([true, false])('should set default programming language', (isExamExercise: boolean) => {
            // SETUP
            const route = TestBed.inject(ActivatedRoute);
            route.url = of([{ path: 'new' } as UrlSegment]);
            if (isExamExercise) {
                const examId = 1;
                const exerciseGroupId = 1;
                const exerciseGroup = new ExerciseGroup();
                exerciseGroup.id = exerciseGroupId;
                exerciseGroup.exam = { id: examId, course };
                route.params = of({ courseId, examId, exerciseGroupId });
                route.data = of({ programmingExercise: new ProgrammingExercise(undefined, exerciseGroup) });
                vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(exerciseGroup));
            } else {
                route.params = of({ courseId });
                route.data = of({ programmingExercise: new ProgrammingExercise(course, undefined) });
            }
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            // GIVEN
            const testProgrammingLanguage = ProgrammingLanguage.SWIFT;
            expect(new ProgrammingExercise(undefined, undefined).programmingLanguage).not.toBe(testProgrammingLanguage);
            course.defaultProgrammingLanguage = testProgrammingLanguage;
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(testProgrammingLanguage));

            // WHEN
            comp.ngOnInit();

            // THEN
            expect(comp.programmingExercise.programmingLanguage).toBe(testProgrammingLanguage);
        });
    });

    describe('generated package name', () => {
        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.params = of({ courseId });
            const exercise = new ProgrammingExercise(undefined, undefined);
            exercise.shortName = 'sorting';
            route.data = of({ programmingExercise: exercise });
            course.shortName = 'itp';
            course.defaultProgrammingLanguage = ProgrammingLanguage.JAVA;
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            comp.preferredSimpleMode.set(true);

            comp.ngOnInit();
        });

        it('should include the course short name once the course is loaded', () => {
            expect(comp.programmingExercise.packageName).toBe('edu.example.itp.sorting');
        });

        it('should follow the title that is entered in the form', async () => {
            fixture.detectChanges();
            const information = fixture.debugElement.query(By.directive(ProgrammingExerciseInformationComponent)).componentInstance as ProgrammingExerciseInformationComponent;

            information.updateShortName('Bubble Sort');
            fixture.detectChanges();
            await fixture.whenStable();
            expect(comp.programmingExercise.packageName).toBe(`edu.example.itp.${comp.programmingExercise.shortName!.toLowerCase()}`);
            expect(comp.programmingExercise.shortName).toMatch(/^bubble/i);

            information.updateShortName('Merge Sort');
            fixture.detectChanges();
            await fixture.whenStable();
            expect(comp.programmingExercise.shortName).toMatch(/^merge/i);
            expect(comp.programmingExercise.packageName).toBe(`edu.example.itp.${comp.programmingExercise.shortName!.toLowerCase()}`);
        });

        it('should follow a new short name', () => {
            comp.programmingExercise.shortName = 'BubbleSort';
            comp['onInformationChange'](comp.programmingExercise);

            expect(comp.programmingExercise.packageName).toBe('edu.example.itp.bubblesort');
        });

        it('should follow a short name that is typed in the advanced mode', async () => {
            comp.selectMode(false);
            fixture.detectChanges();
            await fixture.whenStable();

            const shortNameInput: HTMLInputElement = fixture.nativeElement.querySelector('#field_shortName');
            shortNameInput.value = 'BubbleSort';
            shortNameInput.dispatchEvent(new Event('input'));

            expect(comp.programmingExercise.packageName).toBe('edu.example.itp.bubblesort');
        });

        it('should keep a package name the instructor typed', () => {
            comp.getProgrammingExerciseCreationConfig().onPackageNameEdited();
            comp.programmingExercise.packageName = 'com.example.sorting';
            comp.programmingExercise.shortName = 'BubbleSort';
            comp['onInformationChange'](comp.programmingExercise);

            expect(comp.programmingExercise.packageName).toBe('com.example.sorting');
        });
    });

    describe('programming language change and features', () => {
        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(programmingExerciseFeatureService, 'supportsProgrammingLanguage').mockReturnValue(true);

            const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
            getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));
        });

        it('should reset sca settings if new programming language does not support sca', () => {
            comp.ngOnInit();
            fixture.detectChanges();

            // Activate sca
            comp.programmingExercise.staticCodeAnalysisEnabled = true;

            comp.programmingExercise.maxStaticCodeAnalysisPenalty = 50;

            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(true);
            expect(comp.programmingExercise.maxStaticCodeAnalysisPenalty).toBe(50);

            // Switch to another programming language not supporting sca
            comp.onProgrammingLanguageChange(ProgrammingLanguage.HASKELL);
            fixture.changeDetectorRef.detectChanges();

            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(false);
            expect(comp.programmingExercise.maxStaticCodeAnalysisPenalty).toBeUndefined();
            expect(comp.programmingExercise.programmingLanguage).toBe(ProgrammingLanguage.HASKELL);
        });

        it('should keep the options of the exercise when the selected language is chosen again', () => {
            comp.ngOnInit();
            fixture.detectChanges();
            comp.onProgrammingLanguageChange(ProgrammingLanguage.HASKELL);
            fixture.changeDetectorRef.detectChanges();
            // The instructor turns the solution checkout off, which the language switch had turned on.
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.checkoutSolutionRepository = false));
            const loadTemplate = vi.spyOn(comp as unknown as { loadProgrammingLanguageTemplate: (language: ProgrammingLanguage) => void }, 'loadProgrammingLanguageTemplate');
            const confirm = vi.spyOn(window, 'confirm');

            expect(comp.onProgrammingLanguageChange(ProgrammingLanguage.HASKELL)).toBe(ProgrammingLanguage.HASKELL);

            expect(comp.programmingExercise.buildConfig!.checkoutSolutionRepository).toBe(false);
            expect(loadTemplate).not.toHaveBeenCalled();
            expect(confirm).not.toHaveBeenCalled();
        });

        it('should activate SCA for Swift', () => {
            // WHEN
            fixture.detectChanges();
            comp.onProgrammingLanguageChange(ProgrammingLanguage.SWIFT);

            // THEN
            expect(courseService.findForManagement).toHaveBeenCalledWith(courseId);
            expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.SWIFT);
            expect(comp.staticCodeAnalysisAllowed).toBe(true);
            expect(comp.packageNamePattern).toBe(APP_NAME_PATTERN_FOR_SWIFT);
        });

        it('should activate SCA for C', () => {
            // WHEN
            fixture.detectChanges();
            comp.onProgrammingLanguageChange(ProgrammingLanguage.C);
            comp.onProjectTypeChange(ProjectType.GCC);

            // THEN
            expect(courseService.findForManagement).toHaveBeenCalledWith(courseId);
            expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.C);
            expect(comp.selectedProjectType).toBe(ProjectType.GCC);
            expect(comp.staticCodeAnalysisAllowed).toBe(true);
        });

        it('should activate SCA for Java', () => {
            // WHEN
            fixture.detectChanges();
            comp.onProgrammingLanguageChange(ProgrammingLanguage.JAVA);

            // THEN
            expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.JAVA);
            expect(comp.staticCodeAnalysisAllowed).toBe(true);
            expect(comp.packageNamePattern).toBe(PACKAGE_NAME_PATTERN_FOR_JAVA_KOTLIN);
        });

        it('should deactivate SCA for C (FACT)', () => {
            // WHEN
            fixture.detectChanges();
            comp.onProgrammingLanguageChange(ProgrammingLanguage.C);
            comp.onProjectTypeChange(ProjectType.FACT);

            // THEN
            expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.C);
            expect(comp.selectedProjectType).toBe(ProjectType.FACT);
            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(false);
            expect(comp.programmingExercise.maxStaticCodeAnalysisPenalty).toBeUndefined();
        });

        it('should clear custom build definition on programming language change', () => {
            // WHEN
            fixture.detectChanges();
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.buildPlanConfiguration = 'some custom build definition'));
            comp.onProgrammingLanguageChange(ProgrammingLanguage.C);
            comp.onProjectTypeChange(ProjectType.FACT);

            // THEN
            expect(comp.programmingExercise.buildConfig?.buildPlanConfiguration).toBeUndefined();
        });
    });

    describe('form footer', () => {
        let titleBar: ComponentFixture<TitleBarTestComponent>;
        const variantButton = () => titleBar.debugElement.query(By.directive(CreateVariantWithAiButtonComponent));
        /** The page refreshes the bindings of its actions in the title bar, which then have to be rendered there. */
        const updatePage = () => {
            fixture.detectChanges();
            titleBar.detectChanges();
        };
        const footer = () => fixture.debugElement.query(By.directive(FormFooterComponent));
        const saveButton = () => footer().nativeElement.querySelector('#save-entity') as HTMLButtonElement;

        beforeEach(() => {
            vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('# Template'));
            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
            // the shared course keeps the default language that an earlier test chose, the package name pattern below belongs to Java
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(
                of(new HttpResponse({ body: { ...course, defaultProgrammingLanguage: ProgrammingLanguage.JAVA } as Course })),
            );
            vi.spyOn(programmingExerciseFeatureService, 'supportsProgrammingLanguage').mockReturnValue(true);
            comp.ngOnInit();
            fixture.detectChanges();
        });

        it('hands the footer the function that reads the invalid reasons again', () => {
            const footerComponent = footer().componentInstance as FormFooterComponent;

            expect(footerComponent.revalidate()).toBe(comp.invalidReasons);
            expect(footerComponent.invalidReasons()).toEqual(comp.invalidReasons());
        });

        it('offers a saved-source variant entry and blocks unsaved settings', () => {
            comp.exerciseState.patch('id', 123);
            comp.backupExercise = deepClone(comp.programmingExercise);
            fixture.detectChanges();
            titleBar = TestBed.createComponent(TitleBarTestComponent);
            updatePage();
            const action = variantButton();
            expect(action).not.toBeNull();
            expect(action.componentInstance.exercise()).toBe(comp.programmingExercise);
            expect(action.componentInstance.disabledReason()).toBeUndefined();
            expect(action.componentInstance.collapsibleLabel()).toBe(true);

            const form = fixture.debugElement.query(By.directive(NgForm)).injector.get(NgForm);
            form.form.markAsDirty();
            updatePage();
            expect(action.componentInstance.disabledReason()).toBe('artemisApp.hyperion.generation.blocker.saveBeforeVariant');
            form.form.markAsPristine();
            const savedStatement = comp.programmingExercise.problemStatement;
            comp.exerciseState.patch('problemStatement', 'Edited statement');
            updatePage();
            expect(action.componentInstance.disabledReason()).toBe('artemisApp.hyperion.generation.blocker.saveBeforeVariant');
            comp.exerciseState.patch('problemStatement', savedStatement);
            comp.isSaving.set(true);
            updatePage();
            expect(action.componentInstance.disabledReason()).toBe('artemisApp.hyperion.generation.blocker.saveBeforeVariant');
        });

        it('keeps a route-loaded saved source available after hydration and blocks a real nested title edit', async () => {
            fixture.destroy();
            const saved = new ProgrammingExercise(new Course(), undefined);
            saved.id = 123;
            saved.title = 'Saved title';
            saved.assessmentType = AssessmentType.AUTOMATIC;
            saved.course!.id = courseId;
            saved.programmingLanguage = ProgrammingLanguage.JAVA;
            saved.projectType = ProjectType.PLAIN_GRADLE;
            saved.buildConfig = { checkoutSolutionRepository: false, sequentialTestRuns: false, allowBranching: false, branchRegex: '.*' };
            saved.staticCodeAnalysisEnabled = false;
            route.data = of({ programmingExercise: saved });
            route.url = of([{ path: 'edit' } as UrlSegment]);
            route.params = of({ courseId, exerciseId: saved.id });
            const hydratedCourse = Object.assign(new Course(), { id: courseId, title: 'Hydrated course', description: 'Loaded separately' });
            const loadCourse = vi
                .spyOn(courseService, 'findForManagement')
                .mockReturnValue(of(new HttpResponse({ body: hydratedCourse })))
                .mockClear();
            fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            fixture.detectChanges();
            await fixture.whenStable();
            titleBar = TestBed.createComponent(TitleBarTestComponent);
            updatePage();
            const action = variantButton().componentInstance;
            expect(loadCourse).toHaveBeenCalledExactlyOnceWith(courseId);
            expect(comp.programmingExercise.course?.title).toBe('Hydrated course');
            expect(comp.backupExercise.course?.title).toBeUndefined();
            expect(comp.programmingExercise.categories).toEqual([]);
            expect(comp.backupExercise.categories).toBeUndefined();
            expect(comp.variantSourceHasUnsavedChanges()).toBe(false);
            expect(action.disabledReason()).toBeUndefined();
            const title = fixture.nativeElement.querySelector('#field_title') as HTMLInputElement;
            title.value = 'Unsaved title';
            title.dispatchEvent(new Event('input'));
            await fixture.whenStable();
            updatePage();
            expect(comp.programmingExercise.title).toBe('Unsaved title');
            expect(comp.variantSourceHasUnsavedChanges()).toBe(true);
            expect(action.disabledReason()).toBe('artemisApp.hyperion.generation.blocker.saveBeforeVariant');
        });

        it.each(['statement', 'points', 'date', 'buildConfig', 'gradingCriteria'])('still blocks an unsaved %s change', (field) => {
            comp.backupExercise = deepClone(comp.programmingExercise);
            switch (field) {
                case 'statement':
                    comp.programmingExercise.problemStatement = 'Unsaved problem statement';
                    break;
                case 'points':
                    comp.programmingExercise.maxPoints = 20;
                    break;
                case 'date':
                    comp.programmingExercise.releaseDate = dayjs('2030-01-01');
                    break;
                case 'buildConfig':
                    comp.exerciseState.update((exercise) => (exercise.buildConfig!.timeoutSeconds = 300));
                    break;
                case 'gradingCriteria':
                    comp.programmingExercise.gradingCriteria = [{ title: 'Unsaved grading criterion', structuredGradingInstructions: [] }];
                    break;
                default:
                    throw new Error('Unknown test field');
            }
            expect(comp.variantSourceHasUnsavedChanges()).toBe(true);
        });

        it('does not offer a settings variant entry for an unsaved source or import', () => {
            titleBar = TestBed.createComponent(TitleBarTestComponent);
            updatePage();
            expect(variantButton()).toBeNull();
            comp.programmingExercise.id = 123;
            comp.isImportFromExistingExercise = true;
            updatePage();
            expect(variantButton()).toBeNull();
        });

        it('does not ask for the short name after the simple mode derived it from a title that was entered at once', async () => {
            comp.preferredSimpleMode.set(true);
            await fixture.whenStable();
            const title = fixture.nativeElement.querySelector('#field_title') as HTMLInputElement;
            title.value = 'Sorting Lists';
            title.dispatchEvent(new Event('input'));
            await fixture.whenStable();

            expect(comp.programmingExercise.shortName).toBe('SortingLists');
            const reasons = (footer().componentInstance as FormFooterComponent).invalidReasons().map((reason) => reason.translateKey);
            // The package name follows from the short name, so it is not missing either
            expect(reasons).toEqual(['artemisApp.exercise.form.points.undefined']);
        });

        // what a user has to fill in to get a valid exercise, written into the exercise the page edits
        const fillInRequiredFields = () => {
            comp.programmingExercise.title = 'Valid title';
            comp.programmingExercise.shortName = 'validshort';
            comp.programmingExercise.packageName = 'de.tum.in';
            comp.programmingExercise.maxPoints = 10;
            comp.exerciseState.set(comp.programmingExercise);
        };

        it('shows the reasons of the exercise that is still incomplete and blocks the click', () => {
            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => undefined);
            const footerComponent = footer().componentInstance as FormFooterComponent;
            expect(footerComponent.invalidReasons().map((reason) => reason.translateKey)).toEqual([
                'artemisApp.exercise.form.title.undefined',
                'artemisApp.exercise.form.shortName.undefined',
                'artemisApp.exercise.form.packageName.undefined',
                'artemisApp.exercise.form.points.undefined',
            ]);
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');

            saveButton().click();

            expect(saveSpy).not.toHaveBeenCalled();
        });

        it('lets a click save when the reasons on display are outdated but the exercise is valid', () => {
            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => undefined);
            // the footer still shows the reasons of the last change detection, the exercise was completed after it
            fillInRequiredFields();
            expect((footer().componentInstance as FormFooterComponent).invalidReasons()).toHaveLength(4);
            expect(saveButton().getAttribute('aria-disabled')).toBe('true');
            expect(comp.invalidReasons()).toEqual([]);

            saveButton().click();

            expect(saveSpy).toHaveBeenCalledOnce();
        });

        it('keeps blocking a click on save while a field is still missing after the other fields were completed', () => {
            const saveSpy = vi.spyOn(comp, 'save').mockImplementation(() => undefined);
            fillInRequiredFields();
            comp.exerciseState.patch('shortName', undefined);

            saveButton().click();

            expect(saveSpy).not.toHaveBeenCalled();
        });
    });

    describe('build time window', () => {
        const windowStart = dayjs('2026-10-01T10:00:00Z');
        const windowEnd = dayjs('2026-10-01T12:00:00Z');
        const windowComponent = () => fixture.debugElement.query(By.directive(ProgrammingExerciseBuildTimeWindowComponent));
        const reasonKeys = () => comp.invalidReasons().map((reason) => reason.translateKey);

        beforeEach(() => {
            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
            vi.spyOn(courseService, 'find').mockReturnValue(of(new HttpResponse({ body: { ...course, defaultProgrammingLanguage: ProgrammingLanguage.JAVA } as Course })));
            vi.spyOn(programmingExerciseFeatureService, 'supportsProgrammingLanguage').mockReturnValue(true);
            comp.ngOnInit();
            fixture.detectChanges();
            // a new exercise gets default dates, which the tests below set explicitly
            comp.exerciseState.patch('releaseDate', undefined);
            comp.exerciseState.patch('startDate', undefined);
            comp.exerciseState.patch('dueDate', undefined);
        });

        it('is displayed in the advanced mode, but not in the simple mode', () => {
            comp.preferredSimpleMode.set(true);
            fixture.detectChanges();
            expect(windowComponent()).toBeNull();

            comp.preferredSimpleMode.set(false);
            fixture.detectChanges();
            expect(windowComponent()).not.toBeNull();
        });

        it('is not displayed in the simple mode for a valid window', () => {
            comp.preferredSimpleMode.set(true);
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart, end: windowEnd } }));
            comp.exerciseState.patch('dueDate', windowEnd.add(1, 'hour'));
            fixture.detectChanges();

            expect(windowComponent()).toBeNull();
        });

        it('is displayed in the simple mode for a window that a date change invalidated, so that it can be fixed', () => {
            comp.preferredSimpleMode.set(true);
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart, end: windowEnd } }));
            comp.exerciseState.patch('dueDate', windowEnd.subtract(1, 'hour'));
            fixture.detectChanges();

            expect(windowComponent()).not.toBeNull();
        });

        it('stays displayed in the simple mode after the last date of an invalidated window was cleared, so that it can be replaced', () => {
            comp.preferredSimpleMode.set(true);
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart } }));
            comp.exerciseState.patch('dueDate', windowStart.subtract(1, 'hour'));
            fixture.detectChanges();
            expect(windowComponent()).not.toBeNull();

            // the change comes from an event of the picker, which marks the form as changed
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = undefined));
            fixture.componentRef.changeDetectorRef.markForCheck();
            fixture.detectChanges();

            expect(windowComponent()).not.toBeNull();
        });

        it('is not displayed for exam exercises', () => {
            comp.preferredSimpleMode.set(false);
            comp.isExamMode.set(true);
            fixture.detectChanges();

            expect(windowComponent()).toBeNull();
        });

        it('passes the problem with the window, which depends on the dates edited elsewhere, to the component', () => {
            comp.preferredSimpleMode.set(false);
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart, end: windowEnd } }));
            comp.exerciseState.patch('dueDate', windowEnd.subtract(1, 'hour'));
            fixture.detectChanges();

            expect((windowComponent().componentInstance as ProgrammingExerciseBuildTimeWindowComponent).error()).toBe(BuildTimeWindowError.OUTSIDE_EXERCISE_DATES);

            comp.exerciseState.patch('dueDate', windowEnd);
            // the user edits the date in another section, whose event marks the form dirty
            fixture.debugElement.injector.get(ChangeDetectorRef).markForCheck();
            fixture.detectChanges();

            expect((windowComponent().componentInstance as ProgrammingExerciseBuildTimeWindowComponent).error()).toBeUndefined();
        });

        it('adds no reason without a window or with a valid window', () => {
            expect(reasonKeys().filter((key) => key.includes('buildTimeWindow'))).toEqual([]);

            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart, end: windowEnd } }));
            comp.exerciseState.patch('dueDate', windowEnd);

            expect(reasonKeys().filter((key) => key.includes('buildTimeWindow'))).toEqual([]);
        });

        it('adds a reason when the end is not after the start', () => {
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowEnd, end: windowStart } }));

            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.buildTimeWindow.endNotAfterStart'));
        });

        describe('outside the exercise dates', () => {
            const outsideReason = (bound: 'start' | 'end'): ValidationReason => ({
                translateKey: 'artemisApp.programmingExercise.buildTimeWindow.outsideExerciseDates',
                translateValues: {},
                field: { labelKey: `artemisApp.programmingExercise.buildTimeWindow.${bound}`, elementId: `build-time-window-${bound}` },
            });
            const windowReasons = () => comp.invalidReasons().filter((reason) => reason.translateKey.includes('buildTimeWindow'));
            const tooEarly = windowStart.subtract(1, 'day');
            const tooLate = windowEnd.add(1, 'day');

            beforeEach(() => {
                comp.exerciseState.patch('releaseDate', windowStart);
                comp.exerciseState.patch('dueDate', windowEnd);
            });

            it.each([
                ['the start when only the start is outside', { start: tooEarly, end: windowEnd }, 'start'],
                ['the end when only the end is outside', { start: windowStart, end: tooLate }, 'end'],
                ['the end when only an end is set', { end: tooLate }, 'end'],
            ] as const)('names %s', (_case, buildTimeWindow, bound) => {
                comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow }));
                expect(windowReasons()).toEqual([outsideReason(bound)]);
            });

            it('names the end after the start is corrected when both are outside', () => {
                comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: tooEarly, end: tooLate } }));
                expect(windowReasons()).toEqual([outsideReason('start')]);
                comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowStart, end: tooLate } }));
                expect(windowReasons()).toEqual([outsideReason('end')]);
            });
        });

        it('adds a reason when a picker holds text that is not a date', () => {
            comp.preferredSimpleMode.set(false);
            fixture.detectChanges();
            // the fields are closed until the instructor asks for a window
            (windowComponent().nativeElement.querySelector('[data-testid="build-time-window-add"]') as HTMLButtonElement).click();
            fixture.detectChanges();
            const startField = windowComponent().nativeElement.querySelector('#build-time-window-start') as HTMLInputElement;

            startField.value = '01.10.';
            startField.dispatchEvent(new Event('input'));
            startField.dispatchEvent(new Event('blur'));
            fixture.detectChanges();

            expect(reasonKeys()).toContain('artemisApp.programmingExercise.buildTimeWindow.invalidInput');
        });

        it('does not validate the window of an exam exercise', () => {
            comp.isExamMode.set(true);
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: windowEnd, end: windowStart } }));

            expect(reasonKeys().filter((key) => key.includes('buildTimeWindow'))).toEqual([]);
        });
    });

    describe('import with static code analysis', () => {
        let route: ActivatedRoute;

        beforeEach(() => {
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'import' } as UrlSegment]);
        });

        it('checks short names in the target course when importing from another course', () => {
            const sourceCourse = new Course();
            sourceCourse.id = courseId + 1;
            const programmingExercise = getProgrammingExerciseForImport();
            programmingExercise.course = sourceCourse;
            route.data = of({ programmingExercise });
            const existingDetailsSpy = vi
                .spyOn(TestBed.inject(ExerciseService), 'getExistingExerciseDetailsInCourse')
                .mockReturnValue(of({ exerciseTitles: new Set<string>(), shortNames: new Set<string>() }));

            comp.ngOnInit();
            fixture.detectChanges();

            expect(comp.courseId()).toBe(courseId);
            expect(existingDetailsSpy).toHaveBeenCalledWith(courseId, ExerciseType.PROGRAMMING);
            expect(existingDetailsSpy).not.toHaveBeenCalledWith(sourceCourse.id, ExerciseType.PROGRAMMING);
        });

        it.each([false, true])('refreshes the grading field when the destination loads asynchronously (exam: %s)', async (examDestination) => {
            const destination = { ...course, accuracyOfScores: 5 } as Course;
            const loadedCourse = new Subject<HttpResponse<Course>>();
            const loadedGroup = new Subject<ExerciseGroup>();
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(loadedCourse);
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(loadedGroup);
            route = TestBed.inject(ActivatedRoute);
            route.params = of(examDestination ? { courseId, examId: 7, exerciseGroupId: 8 } : { courseId });
            route.data = of({ programmingExercise: new ProgrammingExercise({ ...course, accuracyOfScores: 1 } as Course, undefined) });

            fixture.detectChanges();
            await fixture.whenStable();
            const grading = comp.exerciseGradingComponent()!;
            expect(grading.scoreAccuracy()).toBe(1);
            const points = fixture.nativeElement.querySelector('#field_points') as HTMLInputElement;
            points.value = '8.123';
            points.dispatchEvent(new Event('input'));
            await fixture.whenStable();
            const precisionMessage = () => fixture.nativeElement.querySelector('[data-testid="points-field"] tumaet-ui-message');
            expect(fixture.debugElement.query(By.css('jhi-points-input[name=points]')).injector.get(NgModel).hasError('scorePrecision')).toBe(true);
            expect(precisionMessage()).not.toBeNull();

            if (examDestination) {
                loadedGroup.next({ id: 8, exam: { id: 7, course: destination } } as ExerciseGroup);
            } else {
                loadedCourse.next(new HttpResponse({ body: destination }));
            }
            await fixture.whenStable();
            expect(grading.scoreAccuracy()).toBe(5);
            expect(fixture.debugElement.query(By.css('jhi-points-input[name=points]')).injector.get(NgModel).valid).toBe(true);
            expect(precisionMessage()).toBeNull();
        });

        it('should correctly import into an exam exercise', () => {
            const examId = 1;
            const exerciseGroupId = 1;
            const exerciseGroup = new ExerciseGroup();
            exerciseGroup.id = exerciseGroupId;
            exerciseGroup.exam = { id: examId, course };
            const programmingExercise = new ProgrammingExercise(undefined, exerciseGroup);
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(exerciseGroup));
            route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId, examId, exerciseGroupId });
            route.data = of({ programmingExercise });

            comp.ngOnInit();
            expect(comp.programmingExercise.exerciseGroup).toEqual(exerciseGroup);
            expect(comp.programmingExercise.course).toBeUndefined();
            expect(comp.isImportFromExistingExercise).toBe(true);
            expect(comp.isExamMode()).toBe(true);
            expect(comp.courseId()).toBe(courseId);
            expect(comp.importOptions.setTestCaseVisibilityToAfterDueDate).toBe(true);
        });

        async function openExamImport(path: string, source: ProgrammingExercise) {
            const group = { id: 8, exam: { id: 7, course } } as ExerciseGroup;
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(group));
            route.url = of([{ path } as UrlSegment]);
            if (path === 'import-from-file') history.replaceState({ programmingExerciseForImportFromFile: source }, '');
            route.params = of({ courseId, examId: 7, exerciseGroupId: 8 });
            route.data = of({ programmingExercise: source });
            fixture.detectChanges();
            await fixture.whenStable();
        }

        it.each(['import', 'import-from-file'])('requires an exam-supported IDE when a Theia-only exercise comes from %s', async (path) => {
            const source = getProgrammingExerciseForImport();
            source.allowOnlineIde = true;
            source.allowOfflineIde = false;
            source.allowOnlineEditor = false;
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_THEIA);
            await openExamImport(path, source);

            expect(comp.programmingExercise.allowOnlineIde).toBe(false);
            expect(comp.validIdeSelection()).toBeFalsy();
            expect(fixture.nativeElement.querySelector('#field_allowOnlineIde')).toBeNull();
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.allowOnlineEditor.alertNoTheia'));

            comp.programmingExercise.allowOnlineEditor = true;
            expect(comp.validIdeSelection()).toBe(true);
        });

        it.each([
            ['import', IncludedInOverallScore.NOT_INCLUDED, IncludedInOverallScore.INCLUDED_COMPLETELY],
            ['import-from-file', IncludedInOverallScore.NOT_INCLUDED, IncludedInOverallScore.INCLUDED_COMPLETELY],
            ['import-from-file', IncludedInOverallScore.INCLUDED_AS_BONUS, IncludedInOverallScore.INCLUDED_AS_BONUS],
        ] as const)('offers only exam scoring choices for %s with %s', async (path, sourceScore, expectedScore) => {
            const source = getProgrammingExerciseForImport();
            source.includedInOverallScore = sourceScore;
            await openExamImport(path, source);

            expect(comp.programmingExercise.includedInOverallScore).toBe(expectedScore);
            expect(fixture.nativeElement.querySelectorAll('jhi-included-in-overall-score-picker [data-testid="picker-option"]')).toHaveLength(2);
        });

        it.each([
            ['import', true],
            ['import-from-file', false],
        ] as const)('offers the test-case visibility override for exam %s: %s', async (path, expected) => {
            await openExamImport(path, getProgrammingExerciseForImport());
            expect(!!fixture.nativeElement.querySelector('#setTestCaseVisibilityToAfterDueDate-checkbox')).toBe(expected);
        });

        it.each(['import', 'import-from-file'])('omits course team sizes from an exam %s and validates the available IDEs', async (path) => {
            const source = getProgrammingExerciseForImport();
            source.mode = ExerciseMode.TEAM;
            source.teamAssignmentConfig = { minTeamSize: 2, maxTeamSize: 5 };
            await openExamImport(path, source);
            expect(fixture.nativeElement.querySelector('[data-testid="team-mode-options"]')).toBeNull();
            expect(comp.programmingExercise.mode).toBe(ExerciseMode.INDIVIDUAL);
            expect(comp.programmingExercise.teamAssignmentConfig).toBeUndefined();
            const participationSection = () => comp.formSections().find((section) => section.title === formSectionKey('participation'));
            expect(participationSection()?.valid).toBe(true);

            comp.programmingExercise.allowOfflineIde = false;
            comp.programmingExercise.allowOnlineEditor = false;
            comp.exerciseState.patch('allowOnlineIde', false);
            expect(participationSection()?.valid).toBe(false);
        });

        it('should reset dates, id and project key', () => {
            const programmingExercise = getProgrammingExerciseForImport();

            route.data = of({ programmingExercise });
            const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
            getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));
            comp.ngOnInit();
            fixture.changeDetectorRef.detectChanges();
            expect(comp.isImportFromFile).toBe(false);
            expect(comp.isImportFromExistingExercise).toBe(true);
            expect(comp.importOptions.setTestCaseVisibilityToAfterDueDate).toBe(false);

            verifyImport(programmingExercise);
        });

        it.each([
            [true, 80, ProjectType.PLAIN_MAVEN],
            [false, undefined, ProjectType.PLAIN_GRADLE],
        ])(
            'should activate recreate build plans and update template when sca changes',
            (scaActivatedOriginal: boolean, maxPenalty: number | undefined, projectType: ProjectType) => {
                const newMaxPenalty = 50;
                const programmingExercise = new ProgrammingExercise(undefined, undefined);
                programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
                programmingExercise.projectType = projectType;
                programmingExercise.staticCodeAnalysisEnabled = scaActivatedOriginal;
                programmingExercise.maxStaticCodeAnalysisPenalty = maxPenalty;
                route.data = of({ programmingExercise });
                // The exercise is replaced once the course arrives, which is after ngOnInit().
                vi.spyOn(courseService, 'findForManagement').mockReturnValue(NEVER);
                comp.ngOnInit();
                fixture.detectChanges();

                expect(comp.isImportFromExistingExercise).toBe(true);
                expect(comp.originalStaticCodeAnalysisEnabled).toBe(scaActivatedOriginal);
                expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(scaActivatedOriginal);
                expect(comp.programmingExercise.maxStaticCodeAnalysisPenalty).toBe(maxPenalty);
                expect(comp.programmingExercise).toBe(programmingExercise);
                expect(courseService.findForManagement).toHaveBeenCalledWith(courseId);

                comp.programmingExercise.staticCodeAnalysisEnabled = !scaActivatedOriginal;
                comp.onStaticCodeAnalysisChanged();
                fixture.changeDetectorRef.detectChanges();

                if (!scaActivatedOriginal) {
                    comp.programmingExercise.maxStaticCodeAnalysisPenalty = newMaxPenalty;
                }

                // Recreating the build plans should be automatically selected
                expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(!scaActivatedOriginal);
                expect(comp.programmingExercise.maxStaticCodeAnalysisPenalty).toBe(scaActivatedOriginal ? undefined : newMaxPenalty);
                expect(comp.importOptions.recreateBuildPlans).toBe(true);

                comp.importOptions.recreateBuildPlans = !comp.importOptions.recreateBuildPlans;
                // called the way the template calls it: as a method of the creation config
                const config = comp.getProgrammingExerciseCreationConfig();
                expect(() => config.recreateBuildPlanChange()).not.toThrow();

                // SCA should revert to the state of the original exercise, maxPenalty will revert to undefined
                expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(comp.originalStaticCodeAnalysisEnabled);
                expect(comp.programmingExercise.maxStaticCodeAnalysisPenalty).toBeUndefined();
            },
        );

        it.each([
            { target: 'course', params: { courseId: 1 }, label: 'includedInOverallScoreCourseLabel' },
            { target: 'exam', params: { courseId: 1, examId: 7, exerciseGroupId: 8 }, label: 'includedInOverallScoreExamLabel' },
        ])('shows the sections the $target that arrives after the form', async ({ target, params, label }) => {
            const courseResponse = new Subject<HttpResponse<Course>>();
            const groupResponse = new Subject<ExerciseGroup>();
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(courseResponse);
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(groupResponse);
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation(getProgrammingLanguageFeature);
            route.params = of(params);
            const source = getProgrammingExerciseForImport();
            source.id = 42;
            route.data = of({ programmingExercise: source });
            await fixture.whenStable();
            const grading = fixture.debugElement.query(By.directive(ProgrammingExerciseGradingComponent));
            const statement = comp.programmingExercise.problemStatement;
            comp.programmingExercise.title = 'Typed before the response';

            courseResponse.next(new HttpResponse({ body: { id: 1, defaultProgrammingLanguage: ProgrammingLanguage.PYTHON } as Course }));
            groupResponse.next({ id: 8, exam: { id: 7, course: { id: 1 } } } as ExerciseGroup);
            await fixture.whenStable();

            expect(grading.nativeElement.textContent).toContain(label);
            expect(grading.componentInstance.programmingExercise()).toBe(comp.programmingExercise);
            expect(comp.programmingExercise.course?.id).toBe(target === 'course' ? 1 : undefined);
            expect(comp.programmingExercise.exerciseGroup?.id).toBe(target === 'exam' ? 8 : undefined);
            expect(comp.programmingExercise.title).toBe('Typed before the response');
            // the imported exercise keeps its own language and statement
            expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.JAVA);
            expect(comp.programmingExercise.problemStatement).toBe(statement);
        });

        it('should load exercise categories on import', () => {
            const programmingExercise = getProgrammingExerciseForImport();
            route.data = of({ programmingExercise });
            const loadExerciseCategoriesSpy = vi.spyOn(Utils, 'loadCourseExerciseCategories');

            comp.ngOnInit();

            expect(loadExerciseCategoriesSpy).toHaveBeenCalledOnce();
        });

        // Ensures that exerciseCategories are synchronized in course-mode imports
        it('should sync exerciseCategories from programmingExercise during import', () => {
            // GIVEN
            const categories = [new ExerciseCategory(undefined, undefined)];
            const programmingExercise = getProgrammingExerciseForImport();
            (programmingExercise as any).categories = categories;
            route.data = of({ programmingExercise });

            const findSpy = vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            // WHEN
            comp.ngOnInit();

            // THEN
            expect(findSpy).toHaveBeenCalledWith(course.id);
            expect(comp.isExamMode()).toBe(false);
            expect(comp.exerciseCategories).toEqual(categories);
            expect(comp.exerciseCategories).toBe(comp.programmingExercise.categories);
            expect(comp.importOptions.setTestCaseVisibilityToAfterDueDate).toBe(false);
        });

        it('should sync exerciseCategories when the course arrives after the form', () => {
            const programmingExercise = getProgrammingExerciseForImport();
            programmingExercise.categories = [new ExerciseCategory('practice', '#237941')];
            route.data = of({ programmingExercise });
            const courseResponse = new Subject<HttpResponse<Course>>();
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(courseResponse);
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            comp.ngOnInit();
            courseResponse.next(new HttpResponse({ body: course }));

            expect(comp.programmingExercise.course).toEqual(course);
            expect(comp.exerciseCategories).toHaveLength(1);
            expect(comp.exerciseCategories).toBe(comp.programmingExercise.categories);
        });

        // Ensures that exerciseCategories remain empty in exam-mode imports.
        it('should NOT sync exerciseCategories from programmingExercise when importing into an exam', () => {
            // GIVEN
            const examId = 1;
            const exerciseGroupId = 42;
            const exerciseGroup = new ExerciseGroup();
            exerciseGroup.id = exerciseGroupId;
            exerciseGroup.exam = { id: examId, course };

            const categories = [new ExerciseCategory(undefined, undefined)];
            const programmingExercise = getProgrammingExerciseForImport();
            (programmingExercise as any).categories = categories;

            route.params = of({ courseId, examId, exerciseGroupId });
            route.data = of({ programmingExercise });
            route.url = of([{ path: 'import' } as UrlSegment]);

            // mock exerciseGroupService
            const findSpy = vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(exerciseGroup));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            // WHEN
            comp.ngOnInit();

            // THEN
            expect(findSpy).toHaveBeenCalledWith(courseId, examId, exerciseGroupId);
            expect(comp.isExamMode()).toBe(true);
            expect(comp.importOptions.setTestCaseVisibilityToAfterDueDate).toBe(true);

            expect(comp.exerciseCategories).toEqual([]);
        });
    });

    describe('import from file', () => {
        let route: ActivatedRoute;

        beforeEach(() => {
            route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });

            route.url = of([{ path: 'import-from-file' } as UrlSegment]);
        });

        it('should reset dates, id, project key and store zipFile', () => {
            const programmingExercise = getProgrammingExerciseForImport();

            route.data = of({ programmingExercise });
            const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
            getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));
            comp.ngOnInit();
            fixture.changeDetectorRef.detectChanges();
            expect(comp.isImportFromFile).toBe(true);
            expect(comp.isImportFromExistingExercise).toBe(false);

            verifyImport(programmingExercise);
        });

        it.each([
            { target: 'course', params: { courseId: 1 }, label: 'includedInOverallScoreCourseLabel' },
            { target: 'exam', params: { courseId: 1, examId: 7, exerciseGroupId: 8 }, label: 'includedInOverallScoreExamLabel' },
        ])('shows the sections the $target that arrives after the form', async ({ params, label }) => {
            const courseResponse = new Subject<HttpResponse<Course>>();
            const groupResponse = new Subject<ExerciseGroup>();
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(courseResponse);
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(groupResponse);
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation(getProgrammingLanguageFeature);
            route.params = of(params);
            route.data = of({ programmingExercise: getProgrammingExerciseForImport() });
            await fixture.whenStable();
            const grading = fixture.debugElement.query(By.directive(ProgrammingExerciseGradingComponent));
            const statement = comp.programmingExercise.problemStatement;

            courseResponse.next(new HttpResponse({ body: { id: 1, defaultProgrammingLanguage: ProgrammingLanguage.PYTHON } as Course }));
            groupResponse.next({ id: 8, exam: { id: 7, course: { id: 1 } } } as ExerciseGroup);
            await fixture.whenStable();

            expect(grading.nativeElement.textContent).toContain(label);
            expect(grading.componentInstance.programmingExercise()).toBe(comp.programmingExercise);
            expect(comp.programmingExercise.zipFileForImport).toBeInstanceOf(File);
            // the exercise in the file has its own language and statement
            expect(comp.selectedProgrammingLanguage).toBe(ProgrammingLanguage.JAVA);
            expect(comp.programmingExercise.problemStatement).toBe(statement);
        });

        it.each([true, false])('keeps the checkout of the solution of the file (%s)', (checkoutSolutionRepository) => {
            const programmingExercise = getProgrammingExerciseForImport();
            programmingExercise.programmingLanguage = ProgrammingLanguage.HASKELL;
            programmingExercise.projectType = undefined;
            programmingExercise.buildConfig!.checkoutSolutionRepository = checkoutSolutionRepository;
            history.replaceState({ programmingExerciseForImportFromFile: programmingExercise }, '');
            route.data = of({ programmingExercise });
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation(getProgrammingLanguageFeature);
            comp.ngOnInit();
            expect(comp.programmingExercise.programmingLanguage).toBe(ProgrammingLanguage.HASKELL);
            expect(comp.programmingExercise.buildConfig!.checkoutSolutionRepository).toBe(checkoutSolutionRepository);
        });

        it('should call import-from-file from service on import for entity from file', () => {
            // GIVEN
            const entity = new ProgrammingExercise(undefined, undefined);
            entity.zipFileForImport = new File([''], 'test.zip');
            comp.isImportFromFile = true;
            entity.releaseDate = dayjs(); // We will get a warning if we do not set a release date
            vi.spyOn(programmingExerciseService, 'importFromFile').mockReturnValue(
                of(
                    new HttpResponse({
                        body: {
                            ...entity,
                            id: 2,
                        },
                    }),
                ),
            );
            comp.programmingExercise = entity;
            comp.backupExercise = {} as ProgrammingExercise;
            comp.programmingExercise.course = course;
            comp.courseId.set(course.id!);
            // WHEN
            comp.save();

            // THEN
            expect(programmingExerciseService.importFromFile).toHaveBeenCalledWith(entity, 1);
            expect(comp.isSaving()).toBe(false);
        });

        const importFromFileWith = (customize: (exercise: ProgrammingExercise) => void) => {
            const programmingExercise = getProgrammingExerciseForImport();
            customize(programmingExercise);
            history.pushState({ programmingExerciseForImportFromFile: programmingExercise }, '');
            route.data = of({ programmingExercise });
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation((language: ProgrammingLanguage) =>
                getProgrammingLanguageFeature(language),
            );
            comp.ngOnInit();
        };

        it('should keep the imported sequential test runs setting', () => {
            importFromFileWith((exercise) => (exercise.buildConfig!.sequentialTestRuns = true));
            expect(comp.programmingExercise.buildConfig?.sequentialTestRuns).toBe(true);
        });

        it('should keep the imported static code analysis setting', () => {
            importFromFileWith((exercise) => (exercise.staticCodeAnalysisEnabled = true));
            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(true);
        });

        it.each([ProjectType.MAVEN_MAVEN, ProjectType.GRADLE_GRADLE, ProjectType.PLAIN_MAVEN, ProjectType.PLAIN_GRADLE])(
            'should keep the imported project type %s',
            (projectType) => {
                importFromFileWith((exercise) => (exercise.projectType = projectType));
                expect(comp.programmingExercise.projectType).toBe(projectType);
            },
        );
    });

    describe('external import', () => {
        function openImport(exercise: ProgrammingExercise, save = vi.fn()) {
            route.data = of({ externalImport: { exercise, save } });
            route.params = of({ courseId: String(courseId) });
            route.url = of([]);
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation(getProgrammingLanguageFeature);
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: { ...course, defaultProgrammingLanguage: ProgrammingLanguage.PYTHON } })));
            comp.ngOnInit();
        }

        it('shows all import settings from Sharing while preserving the Simple preference for the next exercise', () => {
            localStorageService.store(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE, true);
            fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
            comp = fixture.componentInstance;
            expect(comp.isSimpleMode()).toBe(true);
            openImport(getProgrammingExerciseForImport());
            expect(comp.isSimpleMode()).toBe(false);
            expect(comp.isEditFieldDisplayedRecord().linkedCompetencies).toBe(true);
            expect(comp.isEditFieldDisplayedRecord().shortName).toBe(true);
            expect(localStorageService.retrieve(LOCAL_STORAGE_KEY_IS_SIMPLE_MODE)).toBe(true);
        });

        it('preserves course IDE and score choices while locking the package from Sharing', async () => {
            const source = getProgrammingExerciseForImport();
            source.allowOnlineIde = true;
            source.allowOfflineIde = false;
            source.allowOnlineEditor = false;
            source.includedInOverallScore = IncludedInOverallScore.NOT_INCLUDED;
            source.packageName = 'org.example';
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_THEIA);
            openImport(source);
            fixture.detectChanges();
            await fixture.whenStable();

            expect(comp.programmingExercise.allowOnlineIde).toBe(true);
            expect(comp.validIdeSelection()).toBe(true);
            expect(comp.programmingExercise.includedInOverallScore).toBe(IncludedInOverallScore.NOT_INCLUDED);
            expect(fixture.nativeElement.querySelectorAll('jhi-included-in-overall-score-picker [data-testid="picker-option"]')).toHaveLength(3);
            const packageName: HTMLInputElement = fixture.nativeElement.querySelector('#field_packageName');
            expect(packageName.value).toBe('org.example');
            expect(packageName.disabled).toBe(true);
        });

        it('prepares the supplied exercise for import and keeps its language and build options', () => {
            const exercise = getProgrammingExerciseForImport();
            exercise.buildConfig!.sequentialTestRuns = true;
            exercise.staticCodeAnalysisEnabled = true;
            openImport(exercise);
            expect(comp.isExternalImport).toBe(true);
            expect(comp.isImportFromFile).toBe(false);
            verifyImport(exercise);
            expect(comp.programmingExercise.buildConfig?.sequentialTestRuns).toBe(true);
            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(true);
        });

        it.each([ProjectType.MAVEN_MAVEN, ProjectType.GRADLE_GRADLE, ProjectType.PLAIN_MAVEN, ProjectType.PLAIN_GRADLE])('keeps the imported project type %s', (projectType) => {
            const exercise = getProgrammingExerciseForImport();
            exercise.projectType = projectType;
            openImport(exercise);
            expect(comp.programmingExercise.projectType).toBe(projectType);
        });

        it.each([true, false])('keeps the imported checkout of the solution (%s)', (checkoutSolutionRepository) => {
            const exercise = getProgrammingExerciseForImport();
            exercise.programmingLanguage = ProgrammingLanguage.HASKELL;
            exercise.projectType = undefined;
            exercise.buildConfig!.checkoutSolutionRepository = checkoutSolutionRepository;
            openImport(exercise);
            expect(comp.programmingExercise.buildConfig!.checkoutSolutionRepository).toBe(checkoutSolutionRepository);
        });

        it('submits the edited exercise to the import route', () => {
            const exercise = getProgrammingExerciseForImport();
            const save = vi.fn().mockReturnValue(of(new HttpResponse({ body: exercise })));
            openImport(exercise, save);
            comp.exerciseState.patch('title', 'Edited title');
            comp.exerciseState.patch('releaseDate', dayjs());
            comp.save();
            expect(save).toHaveBeenCalledExactlyOnceWith(comp.programmingExercise, courseId);
        });
    });

    describe('input error validation', () => {
        beforeEach(() => {
            // GIVEN
            const entity = new ProgrammingExercise(new Course(), undefined);
            entity.id = 123;
            comp.programmingExercise = entity;
            comp.exerciseState.patch('course', course);
        });

        it('find validation errors for undefined input values', () => {
            // invalid input
            comp.exerciseState.patch('title', undefined);
            comp.exerciseState.patch('shortName', undefined);
            comp.exerciseState.patch('maxPoints', undefined);
            comp.exerciseState.patch('bonusPoints', undefined);
            comp.exerciseState.patch('packageName', undefined);

            const reasons = comp.invalidReasons();
            expect(reasons).toHaveLength(5);
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.title.undefined'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.shortName.undefined'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.points.undefined'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.bonusPoints.undefined'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('find validation errors for empty input strings', () => {
            // invalid input
            comp.exerciseState.patch('title', '');
            comp.exerciseState.patch('shortName', '');
            comp.exerciseState.patch('packageName', '');

            const reasons = comp.invalidReasons();
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.title.undefined'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.shortName.undefined'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        const bonusPointReasonKeys = () =>
            comp
                .invalidReasons()
                .map((reason) => reason.translateKey)
                .filter((key) => key.startsWith('artemisApp.exercise.form.bonusPoints.'));

        // the bonus points input is hidden for these exercises and the value is reset on save, so a missing or stale value cannot be fixed by the user
        it.each([
            { name: 'not included', includedInOverallScore: IncludedInOverallScore.NOT_INCLUDED },
            { name: 'included as bonus', includedInOverallScore: IncludedInOverallScore.INCLUDED_AS_BONUS },
            { name: 'not configured yet', includedInOverallScore: undefined },
        ])('does not validate the bonus points of an exercise that is $name in the course score', ({ includedInOverallScore }) => {
            comp.exerciseState.patch('includedInOverallScore', includedInOverallScore);
            // other reasons are still reported
            comp.exerciseState.patch('title', undefined);

            for (const staleBonusPoints of [undefined, -1, 10_000, 'abc' as unknown as number]) {
                comp.exerciseState.patch('bonusPoints', staleBonusPoints);

                expect(bonusPointReasonKeys()).toEqual([]);
                expect(comp.invalidReasons().map((reason) => reason.translateKey)).toContain('artemisApp.exercise.form.title.undefined');
            }
        });

        it.each([
            { name: 'missing', bonusPoints: undefined, expectedKey: 'artemisApp.exercise.form.bonusPoints.undefined' },
            { name: 'not a number', bonusPoints: 'abc' as unknown as number, expectedKey: 'artemisApp.exercise.form.bonusPoints.undefined' },
            { name: 'negative', bonusPoints: -1, expectedKey: 'artemisApp.exercise.form.bonusPoints.customMin' },
            { name: 'above the maximum', bonusPoints: 10_000, expectedKey: 'artemisApp.exercise.form.bonusPoints.customMax' },
        ])('validates the bonus points of an exercise that is included completely in the course score when they are $name', ({ bonusPoints, expectedKey }) => {
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.INCLUDED_COMPLETELY);
            comp.exerciseState.patch('bonusPoints', bonusPoints);

            expect(bonusPointReasonKeys()).toEqual([expectedKey]);
        });

        it('validates imported maximum and bonus points against the destination exam course', () => {
            comp.exerciseState.patch('course', undefined);
            comp.exerciseState.patch('exerciseGroup', { exam: { course: { accuracyOfScores: 2 } } } as ExerciseGroup);
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.INCLUDED_COMPLETELY);
            comp.exerciseState.patch('maxPoints', 10.125);
            comp.exerciseState.patch('bonusPoints', 0.125);
            comp.backupExercise = deepClone(comp.programmingExercise);
            comp.isEdit = false;

            const precisionReasons = () => comp.invalidReasons().filter((reason) => reason.translateKey.endsWith('.precision'));
            expect(precisionReasons()).toEqual([
                reasonWithField('artemisApp.exercise.form.points.precision', { accuracy: 2 }),
                reasonWithField('artemisApp.exercise.form.bonusPoints.precision', { accuracy: 2 }),
            ]);

            comp.isEdit = true;
            expect(precisionReasons()).toEqual([]);
            comp.exerciseState.patch('bonusPoints', 0.126);
            expect(precisionReasons()).toEqual([reasonWithField('artemisApp.exercise.form.bonusPoints.precision', { accuracy: 2 })]);
            comp.exerciseState.patch('bonusPoints', 0.13);
            expect(precisionReasons()).toEqual([]);
        });

        it.each([0, 5, 9999])('accepts the bonus points %s of an exercise that is included completely in the course score', (bonusPoints) => {
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.INCLUDED_COMPLETELY);
            comp.exerciseState.patch('bonusPoints', bonusPoints);

            expect(bonusPointReasonKeys()).toEqual([]);
        });

        it('asks for the bonus points again as soon as the exercise is switched back to being included completely', () => {
            comp.exerciseState.patch('bonusPoints', undefined);
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
            expect(bonusPointReasonKeys()).toEqual([]);

            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.INCLUDED_COMPLETELY);

            expect(bonusPointReasonKeys()).toEqual(['artemisApp.exercise.form.bonusPoints.undefined']);
        });

        describe('revalidate', () => {
            it('reads the invalid reasons of the current state of the exercise on every call', () => {
                comp.exerciseState.patch('title', undefined);
                const reasonsWithoutTitle = comp.invalidReasons();
                expect(reasonsWithoutTitle).toEqual(comp.invalidReasons());
                expect(reasonsWithoutTitle.map((reason) => reason.translateKey)).toContain('artemisApp.exercise.form.title.undefined');

                comp.exerciseState.patch('title', 'Valid title');
                const reasonsWithTitle = comp.invalidReasons();

                expect(reasonsWithTitle).toEqual(comp.invalidReasons());
                expect(reasonsWithTitle.map((reason) => reason.translateKey)).not.toContain('artemisApp.exercise.form.title.undefined');
                expect(reasonsWithTitle.length).toBe(reasonsWithoutTitle.length - 1);
            });
        });

        describe('reasons that the footer reads again on a click', () => {
            const reasonKeys = () => comp.invalidReasons().map((reason) => reason.translateKey);

            it('reports a title and a short name that the server already knows as taken', () => {
                comp.exerciseState.patch('title', 'Taken title');
                comp.exerciseState.patch('shortName', 'taken');
                internals(comp).exerciseInfoComponent = signal({
                    exerciseTitleChannelComponent: () => ({
                        titleChannelNameComponent: () => ({ isTitleDisallowed: signal(true) }),
                    }),
                    shortNameField: () => ({}),
                    isShortNameDisallowed: signal(true),
                } as unknown as ProgrammingExerciseInformationComponent).asReadonly();

                expect(reasonKeys().filter((key) => key === 'artemisApp.exercise.form.title.disallowedValue')).toHaveLength(2);
            });

            it('does not report a title or short name that nothing disallows', () => {
                comp.exerciseState.patch('title', 'Free title');
                comp.exerciseState.patch('shortName', 'free');
                internals(comp).exerciseInfoComponent = signal({
                    exerciseTitleChannelComponent: () => ({ titleChannelNameComponent: () => ({ isTitleDisallowed: signal(false) }) }),
                    shortNameField: () => ({}),
                    isShortNameDisallowed: signal(false),
                } as unknown as ProgrammingExerciseInformationComponent).asReadonly();

                expect(reasonKeys()).not.toContain('artemisApp.exercise.form.title.disallowedValue');
            });

            it.each([
                { name: 'a negative value', maxPoints: -1, expected: ['artemisApp.exercise.form.points.customMin'] },
                { name: 'a value above the maximum', maxPoints: 10_000, expected: ['artemisApp.exercise.form.points.customMax'] },
                { name: 'no value', maxPoints: undefined, expected: ['artemisApp.exercise.form.points.undefined'] },
                { name: 'zero', maxPoints: 0, expected: ['artemisApp.exercise.form.points.customMin'] },
                { name: 'a positive value', maxPoints: 5, expected: [] },
            ])('validates $name as the points of an exercise that is not included in the course score', ({ maxPoints, expected }) => {
                comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
                comp.exerciseState.patch('maxPoints', maxPoints);

                expect(reasonKeys().filter((key) => key.startsWith('artemisApp.exercise.form.points.'))).toEqual(expected);
            });

            it.each([
                { language: ProgrammingLanguage.GO, projectType: undefined, packageName: 'Not Valid!', expected: 'artemisApp.exercise.form.packageName.pattern.GO' },
                { language: ProgrammingLanguage.DART, projectType: undefined, packageName: 'Not Valid!', expected: 'artemisApp.exercise.form.packageName.pattern.DART' },
                { language: ProgrammingLanguage.KOTLIN, projectType: undefined, packageName: 'de/', expected: 'artemisApp.exercise.form.packageName.pattern.KOTLIN' },
                // Ares 2 cannot supervise a package that contains or lies inside a namespace it reserves
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_GRADLE, packageName: 'de', expected: 'artemisApp.exercise.form.packageName.pattern.JAVA' },
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_MAVEN, packageName: 'de.tum', expected: 'artemisApp.exercise.form.packageName.pattern.JAVA' },
                {
                    language: ProgrammingLanguage.JAVA,
                    projectType: ProjectType.PLAIN_MAVEN,
                    packageName: 'java.util',
                    expected: 'artemisApp.exercise.form.packageName.pattern.JAVA',
                },
                { language: ProgrammingLanguage.KOTLIN, projectType: undefined, packageName: 'org', expected: 'artemisApp.exercise.form.packageName.pattern.KOTLIN' },
                // Kotlin keywords that Java allows break the package declaration of the Kotlin templates
                { language: ProgrammingLanguage.KOTLIN, projectType: undefined, packageName: 'de.tum.in.when', expected: 'artemisApp.exercise.form.packageName.pattern.KOTLIN' },
                // The build guards of the test templates reject the packages of Ares and of the libraries that come with it
                {
                    language: ProgrammingLanguage.JAVA,
                    projectType: ProjectType.PLAIN_MAVEN,
                    packageName: 'de.tum.cit.ase.ares.other',
                    expected: 'artemisApp.exercise.form.packageName.pattern.JAVA',
                },
                {
                    language: ProgrammingLanguage.JAVA,
                    projectType: ProjectType.PLAIN_GRADLE,
                    packageName: 'org.apache.commons',
                    expected: 'artemisApp.exercise.form.packageName.pattern.JAVA',
                },
                {
                    language: ProgrammingLanguage.KOTLIN,
                    projectType: undefined,
                    packageName: 'kotlin.collections',
                    expected: 'artemisApp.exercise.form.packageName.pattern.KOTLIN',
                },
                {
                    language: ProgrammingLanguage.JAVA,
                    projectType: ProjectType.MAVEN_BLACKBOX,
                    packageName: 'de/',
                    expected: 'artemisApp.exercise.form.packageName.pattern.JAVA_BLACKBOX',
                },
            ])('reports a package name that does not fit $language $projectType', ({ language, projectType, packageName, expected }) => {
                comp.exerciseState.patch('programmingLanguage', language);
                comp.exerciseState.patch('projectType', projectType);
                comp.exerciseState.patch('packageName', packageName);

                expect(reasonKeys().filter((key) => key.startsWith('artemisApp.exercise.form.packageName.'))).toEqual([expected]);
            });

            it.each([
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.MAVEN_BLACKBOX, packageName: 'org' },
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.MAVEN_BLACKBOX, packageName: 'sorting' },
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_MAVEN, packageName: 'de.tum.in' },
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_MAVEN, packageName: 'org.example' },
                { language: ProgrammingLanguage.KOTLIN, projectType: undefined, packageName: 'net.kotlin' },
                { language: ProgrammingLanguage.KOTLIN, projectType: undefined, packageName: 'de.example.whenever' },
                { language: ProgrammingLanguage.JAVA, projectType: ProjectType.PLAIN_GRADLE, packageName: 'de.tum.in.when' },
            ])('accepts the package name $packageName for $language $projectType', ({ language, projectType, packageName }) => {
                // The tests of a black-box exercise are not run with Ares, so it may use a name that Ares reserves for other project types
                comp.exerciseState.patch('programmingLanguage', language);
                comp.exerciseState.patch('projectType', projectType);
                comp.exerciseState.patch('packageName', packageName);

                expect(reasonKeys().filter((key) => key.startsWith('artemisApp.exercise.form.packageName.'))).toEqual([]);
            });

            it('does not let the package name of a saved exercise block saving other changes', () => {
                // The package name is read-only for a saved exercise, so a name that the rules refuse today must not block the save of the due date
                comp.isEdit = true;
                comp.exerciseState.patch('id', 42);
                comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.JAVA);
                comp.exerciseState.patch('projectType', ProjectType.PLAIN_MAVEN);
                comp.exerciseState.patch('packageName', 'org');

                expect(reasonKeys().filter((key) => key.startsWith('artemisApp.exercise.form.packageName.'))).toEqual([]);
            });

            it('checks the package name of an exercise that is imported from an existing one', () => {
                comp.isEdit = true;
                comp.isImportFromExistingExercise = true;
                comp.exerciseState.patch('id', undefined);
                comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.JAVA);
                comp.exerciseState.patch('projectType', ProjectType.PLAIN_MAVEN);
                comp.exerciseState.patch('packageName', 'org');

                expect(reasonKeys().filter((key) => key.startsWith('artemisApp.exercise.form.packageName.'))).toEqual(['artemisApp.exercise.form.packageName.pattern.JAVA']);
            });

            it('reports a package name that is too long before it checks the pattern', () => {
                comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.JAVA);
                comp.exerciseState.patch('packageName', 'a'.repeat(MAX_PACKAGE_NAME_LENGTH + 1));

                expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.maxlength', { max: MAX_PACKAGE_NAME_LENGTH }));
                expect(reasonKeys().filter((key) => key.startsWith('artemisApp.exercise.form.packageName.'))).toEqual(['artemisApp.exercise.form.packageName.maxlength']);
            });
        });

        it.each([
            ['Task 1', false],
            ['Übung 1', false],
            ['Task 1?', true],
            ['Task: 1', true],
        ])('validates the whole title %s against the pattern', (title, invalid) => {
            comp.exerciseState.patch('title', title);

            const titlePatternReason = reasonWithField('artemisApp.exercise.form.title.pattern');
            if (invalid) {
                expect(comp.invalidReasons()).toContainEqual(titlePatternReason);
            } else {
                expect(comp.invalidReasons()).not.toContainEqual(titlePatternReason);
            }
        });

        it('find validation errors for input values not matching the pattern', () => {
            comp.exerciseState.patch('title', '%§"$"§');
            comp.exerciseState.patch('shortName', '123');
            comp.exerciseState.patch('maxPoints', 0);
            comp.exerciseState.patch('bonusPoints', -1);
            comp.exerciseState.patch('staticCodeAnalysisEnabled', true);
            comp.exerciseState.patch('maxStaticCodeAnalysisPenalty', -1);

            const reasons = comp.invalidReasons();
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.title.pattern'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.shortName.pattern'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.points.customMin'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.bonusPoints.customMin'));
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.maxPenalty.pattern'));
        });

        it('find validation errors for package name not matching the pattern', () => {
            comp.exerciseState.patch('packageName', 'de.tum.in');
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.SWIFT);
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.pattern.SWIFT'));

            comp.exerciseState.patch('packageName', 'de/');
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.JAVA);
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.pattern.JAVA'));

            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.KOTLIN);
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.pattern.KOTLIN'));
        });

        it('validateExerciseChannelName', () => {
            comp.exerciseState.patch('channelName', '');
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.channelName.empty'));
        });

        it('validateExerciseShortName', () => {
            comp.exerciseState.patch('shortName', 'ab');
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.shortName.minlength'));
        });

        it('enables saving in the form footer when there are no invalid reasons', () => {
            const footer = TestBed.createComponent(FormFooterComponent);
            footer.componentRef.setInput('isCreation', true);
            footer.componentRef.setInput('invalidReasons', []);
            footer.detectChanges();

            const saveButton = footer.nativeElement.querySelector('#save-entity') as HTMLButtonElement;
            expect(saveButton.getAttribute('aria-disabled')).toBe('false');
            expect(saveButton.getAttribute('aria-describedby')).toBeNull();
        });

        it('validateExercisePoints', () => {
            comp.exerciseState.patch('maxPoints', 10_000);
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.points.customMax'));
        });

        it('should name the invalid date alongside a field reason instead of the generic grading reason', () => {
            comp.exerciseState.patch('maxPoints', undefined);
            comp.exerciseState.patch('bonusPoints', 0);
            comp.timelineStatus.set({ valid: false, empty: false, invalidItems: [invalidDueDate] });

            const reasons = comp.invalidReasons();
            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.points.undefined'));
            expect(reasons).toContainEqual({
                translateKey: invalidDueDate.reasonKey,
                translateValues: { dateName: 'Due Date' },
                field: { labelKey: 'artemisApp.exercise.dueDate', elementId: 'datepicker-2' },
            });
        });

        it('should require points when exercise is not included in the course score', () => {
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
            comp.exerciseState.patch('maxPoints', undefined);

            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.points.undefined'));
        });

        it('should reject zero points when exercise is not included in the course score', () => {
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
            comp.exerciseState.patch('maxPoints', 0);

            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.points.customMin'));
        });

        it('should reject negative points when exercise is not included in the course score', () => {
            comp.exerciseState.patch('includedInOverallScore', IncludedInOverallScore.NOT_INCLUDED);
            comp.exerciseState.patch('maxPoints', -1);

            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.points.customMin'));
        });

        it('validateExerciseBonusPoints', () => {
            comp.exerciseState.patch('maxPoints', 10_000);
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.exercise.form.points.customMax'));
        });

        it('Check that no package name related validation error occurs for language C', () => {
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.C);
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('Check that no package name related validation error occurs for language Empty', () => {
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.EMPTY);
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('Check that no package name related validation error occurs for language Python', () => {
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.PYTHON);
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('Check that no package name related validation error occurs for language Assembler', () => {
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.ASSEMBLER);
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('Check that no package name related validation error occurs for language OCAML', () => {
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.OCAML);
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('Check that no package name related validation error occurs for language VHDL', () => {
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.VHDL);
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
        });

        it('find validation errors for invalid auxiliary repositories', () => {
            comp.auxiliaryRepositoriesValid.set(false);
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.auxiliaryRepository.error'));
        });

        it.each([
            [
                'find validation errors for invalid ide selection',
                {
                    activeModuleFeatures: [MODULE_FEATURE_THEIA],
                },
                reasonWithField('artemisApp.programmingExercise.allowOnlineEditor.alert'),
            ],
            [
                'find validation errors for invalid ide selection without theia module feature',
                {
                    activeModuleFeatures: [],
                },
                reasonWithField('artemisApp.programmingExercise.allowOnlineEditor.alertNoTheia'),
            ],
        ])('%s', (description: string, profileInfo: Partial<ProfileInfo>, expectedException: ValidationReason) => {
            const newProfileInfo = new ProfileInfo();
            newProfileInfo.activeProfiles = profileInfo.activeProfiles ?? [];
            newProfileInfo.activeModuleFeatures = profileInfo.activeModuleFeatures ?? [];
            vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(newProfileInfo);
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature: string) => {
                return newProfileInfo.activeModuleFeatures?.includes(feature) ?? false;
            });

            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'new' } as UrlSegment]);
            route.data = of({ programmingExercise: comp.programmingExercise });

            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

            comp.programmingExercise.allowOnlineEditor = false;
            comp.programmingExercise.allowOfflineIde = false;
            comp.programmingExercise.allowOnlineIde = false;

            fixture.changeDetectorRef.detectChanges();

            expect(comp.invalidReasons()).toContainEqual(expectedException);
        });

        it('find validation errors for invalid online IDE image', () => {
            comp.programmingExercise.allowOnlineIde = true;
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.theiaImage = undefined));
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.theiaImage.alert'));
        });

        it('should update AuxiliaryRepository checkout directory', () => {
            const auxiliaryRepository = new AuxiliaryRepository();
            auxiliaryRepository.checkoutDirectory = 'aux';
            auxiliaryRepository.name = 'aux';
            auxiliaryRepository.repositoryUri = 'auxurl';
            comp.programmingExercise.auxiliaryRepositories = [auxiliaryRepository];
            const returned = comp.updateCheckoutDirectory(auxiliaryRepository)('new-value');
            expect(auxiliaryRepository.checkoutDirectory).toBe('new-value');
            expect(returned).toBe('new-value');
        });

        it('should update AuxiliaryRepository name', () => {
            const auxiliaryRepository = new AuxiliaryRepository();
            auxiliaryRepository.checkoutDirectory = 'aux';
            auxiliaryRepository.name = 'aux';
            auxiliaryRepository.repositoryUri = 'auxurl';
            comp.programmingExercise.auxiliaryRepositories = [auxiliaryRepository];
            const returned = comp.updateRepositoryName(auxiliaryRepository)('new-value');
            expect(auxiliaryRepository.name).toBe('new-value');
            expect(returned).toBe('new-value');
        });

        it.each([undefined, null])('should accept valid exercise details with submissionPolicy %s', (submissionPolicy) => {
            Object.assign(comp.programmingExercise, { submissionPolicy });
            comp.programmingExercise.title = 'New title';
            comp.programmingExercise.shortName = 'home2';
            comp.programmingExercise.maxPoints = 10;
            comp.programmingExercise.bonusPoints = 0;
            comp.programmingExercise.staticCodeAnalysisEnabled = true;
            comp.programmingExercise.maxStaticCodeAnalysisPenalty = 60;
            comp.programmingExercise.allowOfflineIde = true;
            comp.programmingExercise.allowOnlineEditor = false;
            comp.programmingExercise.allowOnlineIde = false;
            comp.programmingExercise.packageName = 'de.tum.in';
            comp.programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;

            expect(comp.invalidReasons()).toEqual([]);
        });

        it('should find validation errors for invalid submission limit value', () => {
            comp.programmingExercise.submissionPolicy = new LockRepositoryPolicy();
            comp.programmingExercise.submissionPolicy.submissionLimit = undefined;
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.submissionPolicy.submissionLimitWarning.required'));

            const patternViolatingValues = [0, 501, 30.3];
            for (const value of patternViolatingValues) {
                comp.exerciseState.update((exercise) => (exercise.submissionPolicy!.submissionLimit = value));
                expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.submissionPolicy.submissionLimitWarning.pattern'));
            }
        });

        it('should find validation errors invalid submission exceeding penalty', () => {
            comp.programmingExercise.submissionPolicy = new SubmissionPenaltyPolicy();

            comp.programmingExercise.submissionPolicy.exceedingPenalty = undefined;
            expect(comp.invalidReasons()).toContainEqual(
                reasonWithField('artemisApp.programmingExercise.submissionPolicy.submissionPenalty.penaltyInputFieldValidationWarning.required'),
            );

            comp.exerciseState.update((exercise) => (exercise.submissionPolicy!.exceedingPenalty = 0));
            expect(comp.invalidReasons()).toContainEqual(
                reasonWithField('artemisApp.programmingExercise.submissionPolicy.submissionPenalty.penaltyInputFieldValidationWarning.pattern'),
            );
        });

        it('should find no package name related validation error for languages that do not need a package name', () => {
            for (const programmingLanguage of [ProgrammingLanguage.C, ProgrammingLanguage.EMPTY, ProgrammingLanguage.PYTHON]) {
                comp.programmingExercise.programmingLanguage = programmingLanguage;
                expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.exercise.form.packageName.undefined'));
            }
        });

        it('should find invalid timeout', () => {
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.timeoutSeconds = -1));
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.timeout.alert'));

            comp.exerciseState.update((exercise) => (exercise.buildConfig!.timeoutSeconds = 100));
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.programmingExercise.timeout.alert'));
        });

        it('should find invalid checkoutpaths', () => {
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.assignmentCheckoutPath = 'assignment'));
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.testCheckoutPath = 'assignment'));
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.solutionCheckoutPath = 'solution'));

            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.checkoutPath.invalid'));

            comp.exerciseState.update((exercise) => (exercise.buildConfig!.testCheckoutPath = 'test'));
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.programmingExercise.checkoutPath.invalid'));

            comp.exerciseState.update((exercise) => (exercise.buildConfig!.assignmentCheckoutPath = 'assignment/'));
            expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.checkoutPath.invalid'));

            comp.exerciseState.update((exercise) => (exercise.buildConfig!.assignmentCheckoutPath = 'assignment'));
            expect(comp.invalidReasons()).not.toContainEqual(reasonWithField('artemisApp.programmingExercise.checkoutPath.invalid'));
        });

        it('should add validation error when title exceeds max length', () => {
            comp.programmingExercise.title = 'a'.repeat(PROGRAMMING_EXERCISE_NAME_MAX_LENGTH + 1);

            const reasons = comp.invalidReasons();

            expect(reasons).toContainEqual(reasonWithField('artemisApp.exercise.form.title.maxlength', { max: PROGRAMMING_EXERCISE_NAME_MAX_LENGTH }));
        });

        it('should not add validation error when title is within max length', () => {
            comp.programmingExercise.title = 'a'.repeat(PROGRAMMING_EXERCISE_NAME_MAX_LENGTH);

            const reasons = comp.invalidReasons();

            expect(reasons).not.toContainEqual(reasonWithField('artemisApp.exercise.form.title.maxlength', { max: PROGRAMMING_EXERCISE_NAME_MAX_LENGTH }));
        });

        it('should add validation error when problem statement exceeds max length', () => {
            comp.programmingExercise.problemStatement = 'a'.repeat(MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH + 1);

            const reasons = comp.invalidReasons();

            expect(reasons).toContainEqual(reasonWithField('artemisApp.programmingExercise.problemStatement.tooLong', { max: MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH }));
        });

        it('should not add validation error when problem statement is within max length', () => {
            comp.programmingExercise.problemStatement = 'a'.repeat(MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH);

            const reasons = comp.invalidReasons();

            expect(reasons).not.toContainEqual(
                reasonWithField('artemisApp.programmingExercise.problemStatement.tooLong', { max: MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH }),
            );
        });
    });

    describe('disable features based on selected language and project type', () => {
        beforeEach(() => {
            const entity = new ProgrammingExercise(new Course(), undefined);
            entity.id = 123;
            entity.channelName = 'notificationText';
            comp.programmingExercise = entity;
            comp.programmingExercise.course = course;
            comp.programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;

            const route = TestBed.inject(ActivatedRoute);
            route.params = of({ courseId });
            route.url = of([{ path: 'edit' } as UrlSegment]);
            route.data = of({ programmingExercise: comp.programmingExercise });
        });

        describe('should initialize isEdit variable based on url', () => {
            it('should be false if edit is in url', () => {
                vi.spyOn(comp, 'selectedProgrammingLanguage', 'set').mockImplementation(() => {});

                fixture.detectChanges();

                expect(comp.isEdit).toBe(true);
            });

            it('should be true if edit is in url', () => {
                vi.spyOn(comp, 'selectedProgrammingLanguage', 'set').mockImplementation(() => {});
                const route = TestBed.inject(ActivatedRoute);
                route.params = of({ courseId });
                route.url = of([{ path: 'notEdit' } as UrlSegment]);
                route.data = of({ programmingExercise: comp.programmingExercise });

                fixture.detectChanges();

                expect(comp.isEdit).toBe(false);
            });
        });

        it('should disable checkboxes for certain options of existing exercise', () => {
            const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
            getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

            fixture.detectChanges();

            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(false);
        });

        it('should disable options for java dejagnu project type and re-enable them after changing back to maven or gradle', () => {
            const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
            getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));
            comp.selectedProjectType = ProjectType.MAVEN_BLACKBOX;
            expect(comp.sequentialTestRunsAllowed).toBe(false);

            comp.selectedProjectType = ProjectType.MAVEN_MAVEN;
            expect(comp.sequentialTestRunsAllowed).toBe(true);

            comp.selectedProjectType = ProjectType.MAVEN_BLACKBOX;
            expect(comp.sequentialTestRunsAllowed).toBe(false);

            comp.selectedProjectType = ProjectType.GRADLE_GRADLE;
            expect(comp.sequentialTestRunsAllowed).toBe(true);
        });
    });

    it('should return the exercise creation config', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });

        const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
        getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

        fixture.detectChanges();

        const problemStepInputs = comp.getProgrammingExerciseCreationConfig();
        expect(problemStepInputs).not.toBeNull();
    });

    // The getter runs on every change-detection pass, so every value it hands out has to keep its identity between
    // passes. A fallback such as `?? []` allocates a new array each time, which re-seeds the category selector's local
    // working copy, re-dirties this component and loops. A production build has no dev-mode guard to break that loop,
    // so the creation page stopped responding altogether until this was fixed.
    it('hands out the same identities on repeated calls, so change detection cannot loop', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });

        const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
        getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

        fixture.detectChanges();

        const first = comp.getProgrammingExerciseCreationConfig();
        // Read out before the second call: the config object is cached, so comparing its fields afterwards would
        // compare each field with itself and pass even if the second call had replaced them.
        const firstExerciseCategories = first.exerciseCategories;
        const firstModePickerOptions = first.modePickerOptions;
        const firstRerenderSubject = first.rerenderSubject;
        const second = comp.getProgrammingExerciseCreationConfig();

        // the config object itself is cached deliberately
        expect(second).toBe(first);
        // and so are the values a child could track by identity, even on a creation page with no categories yet
        expect(second.exerciseCategories).toBe(firstExerciseCategories);
        expect(second.exerciseCategories).toBeDefined();
        expect(second.modePickerOptions).toBe(firstModePickerOptions);
        expect(second.rerenderSubject).toBe(firstRerenderSubject);
    });

    it('should run the callbacks of the creation config on this component', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
        vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));
        fixture.detectChanges();
        const first = new AuxiliaryRepository();
        first.name = 'assets';
        first.checkoutDirectory = 'assets';
        const second = new AuxiliaryRepository();
        second.name = 'other';
        second.checkoutDirectory = 'other';
        comp.programmingExercise.auxiliaryRepositories = [first, second];

        // the child components call these as methods of the config, as in config.updateRepositoryName(repository)
        const config = comp.getProgrammingExerciseCreationConfig();
        expect(config.updateRepositoryName(second)('assets')).toBe('assets');

        expect(second.name).toBe('assets');
        expect(comp.auxiliaryRepositoryDuplicateNames).toBe(true);

        expect(config.updateCheckoutDirectory(second)('assets')).toBe('assets');
        expect(comp.auxiliaryRepositoryDuplicateDirectories).toBe(true);

        second.name = 'other';
        second.checkoutDirectory = 'other';
        config.refreshAuxiliaryRepositoryChecks();
        expect(comp.auxiliaryRepositoryDuplicateNames).toBe(false);
        expect(comp.auxiliaryRepositoryDuplicateDirectories).toBe(false);
    });

    it('stores with dependencies when changed', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });

        const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
        getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

        fixture.detectChanges();

        expect(comp.withDependencies).toBe(false);
        comp.onWithDependenciesChanged(true);
        expect(comp.withDependencies).toBe(true);
    });

    it.each([
        { statement: 'plain template', loads: true },
        { statement: 'plain template, edited', loads: false },
    ])('loads the template of the project type with dependencies only into an untouched statement ($statement)', ({ statement, loads }) => {
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
        vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));
        const getTemplate = vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('plain template'));
        fixture.detectChanges();
        comp.selectedProjectType = ProjectType.PLAIN_GRADLE;
        comp.programmingExercise.problemStatement = statement;
        getTemplate.mockClear();
        getTemplate.mockReturnValue(of('template with dependencies'));

        comp.onWithDependenciesChanged(true);

        expect(comp.programmingExercise.projectType).toBe(ProjectType.GRADLE_GRADLE);
        expect(comp.programmingExercise.problemStatement).toBe(loads ? 'template with dependencies' : statement);
        expect(getTemplate).toHaveBeenCalledTimes(loads ? 1 : 0);
    });

    it('stores updated categories', () => {
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });

        const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
        getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

        fixture.detectChanges();

        const categories = [new ExerciseCategory(undefined, undefined)];
        // Starts as an empty array rather than undefined, on purpose: the creation config getter must hand out a stable
        // array identity on every change-detection pass, which an undefined field cannot do.
        expect(comp.exerciseCategories).toEqual([]);
        comp.updateCategories(categories);
        expect(comp.exerciseCategories).toBe(categories);
    });

    it('keeps exerciseCategories and programmingExercise.categories in sync when initially empty', () => {
        const route = TestBed.inject(ActivatedRoute);
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.id = 42;
        programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
        programmingExercise.categories = undefined;

        route.params = of({ courseId });
        route.url = of([{ path: 'edit' } as UrlSegment]);
        route.data = of({ programmingExercise });

        vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(Utils, 'loadCourseExerciseCategories').mockReturnValue(of([]));
        vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockReturnValue(getProgrammingLanguageFeature(ProgrammingLanguage.JAVA));

        comp.ngOnInit();

        expect(comp.exerciseCategories).toEqual([]);
        expect(comp.programmingExercise.categories).toBe(comp.exerciseCategories);
    });

    it('should mark the problem section as invalid when problem statement exceeds max length', () => {
        comp.programmingExercise = new ProgrammingExercise(undefined, undefined);
        comp.programmingExercise.problemStatement = 'a'.repeat(MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH + 1);

        const problemSection = comp.formSections().find((section) => section.title === formSectionKey('problem'));

        expect(problemSection?.valid).toBe(false);
    });

    describe('problems and sections', () => {
        // an own course, because other tests change the shared one
        const formCourse = {
            id: courseId,
            courseInformationSharingConfiguration: CourseInformationSharingConfiguration.COMMUNICATION_ONLY,
            complaintsEnabled: true,
        } as Course;
        const setUp = async (
            path: 'new' | 'edit' | 'import',
            exercise: ProgrammingExercise,
            simple = false,
            params: Params = { courseId },
            feature = getProgrammingLanguageFeature,
        ) => {
            comp.preferredSimpleMode.set(simple);
            route.data = of({ programmingExercise: exercise });
            route.url = of([{ path } as UrlSegment]);
            route.params = of(params);
            vi.spyOn(courseService, 'findForManagement').mockReturnValue(of(new HttpResponse({ body: formCourse })));
            vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation(feature);
            fixture.detectChanges();
            // The form controls take their first values after the first rendering, which schedules another one.
            await fixture.whenStable();
            await fixture.whenStable();
        };
        const setUpExam = async (path: 'new' | 'edit' | 'import', exercise: ProgrammingExercise) => {
            const exerciseGroup = { id: 8, exam: { id: 7, course: formCourse } } as ExerciseGroup;
            vi.spyOn(exerciseGroupService, 'find').mockReturnValue(of(exerciseGroup));
            await setUp(path, exercise, false, { courseId, examId: 7, exerciseGroupId: 8 });
        };
        const validExercise = (language = ProgrammingLanguage.JAVA) => {
            const exercise = new ProgrammingExercise(formCourse, undefined);
            exercise.programmingLanguage = language;
            exercise.projectType = language === ProgrammingLanguage.JAVA ? ProjectType.PLAIN_MAVEN : undefined;
            exercise.title = 'Valid title';
            exercise.shortName = 'validshort';
            exercise.channelName = 'valid-title';
            exercise.packageName = language === ProgrammingLanguage.JAVA ? 'de.tum.in' : undefined;
            exercise.maxPoints = 10;
            exercise.bonusPoints = 0;
            return exercise;
        };
        const invalidSections = () =>
            comp
                .formSections()
                .filter((section) => !section.valid)
                .map((section) => section.title);
        const update = async () => {
            fixture.componentRef.changeDetectorRef.markForCheck();
            await fixture.whenStable();
        };

        const section = (key: string) => fixture.nativeElement.querySelector(`[id="${formSectionKey(key)}"]`)?.closest('jhi-form-section') as HTMLElement | null;
        const sectionTitles = async ({ language, simple }: { language: ProgrammingLanguage; simple: boolean }) => {
            await setUp('new', validExercise(language), simple);
            return comp.formSections().map(({ title }) => title);
        };

        describe('a change of the language or the project type of a new exercise', () => {
            const templateOf = (language: ProgrammingLanguage, projectType?: ProjectType) => `# ${language} ${projectType ?? ''} template`;
            const javaTemplate = templateOf(ProgrammingLanguage.JAVA, ProjectType.PLAIN_MAVEN);
            const languageSelect = () => fixture.nativeElement.querySelector('#field_programmingLanguage') as HTMLButtonElement;
            const projectTypeButtons = () => Array.from(fixture.nativeElement.querySelectorAll('#field_projectType button')) as HTMLButtonElement[];
            const chosenProjectType = () =>
                projectTypeButtons()
                    .filter((button) => button.getAttribute('aria-pressed') === 'true')
                    .map((button) => button.textContent!.trim().split('.').pop());
            const problem = () => comp.exerciseProblemComponent()!;
            const editor = () => problem().editableInstructions()!.markdownEditorMonaco()!.monacoEditor()!;
            const saveButton = () => fixture.nativeElement.querySelector('#save-entity') as HTMLButtonElement;
            const byTestId = (testId: string) => fixture.nativeElement.querySelector(`[data-testid="${testId}"]`) as HTMLButtonElement | null;
            const lockedReason = () => fixture.nativeElement.querySelector('[jhiTranslate="artemisApp.programmingExercise.languageLockedByAi"]');
            const settle = async () => {
                await fixture.whenStable();
                await fixture.whenStable();
            };
            const click = async (button: HTMLElement) => {
                button.click();
                await settle();
            };
            const chooseLanguage = async (language: ProgrammingLanguage) => {
                await click(languageSelect());
                const option = Array.from(document.querySelectorAll<HTMLElement>('[role="option"]')).find((candidate) =>
                    candidate.textContent!.includes('artemisApp.ProgrammingLanguage.' + language),
                );
                await click(option!);
            };
            const chooseGradle = () => click(projectTypeButtons().find((button) => button.textContent!.includes(ProjectType.PLAIN_GRADLE))!);
            const type = async (statement: string) => {
                problem().editableInstructions()!.instructionChange.emit(statement);
                await settle();
            };
            const askAi = async (prompt: string) => {
                await click(byTestId('problem-ai-toggle')!);
                problem().userPrompt.set(prompt);
                await settle();
                await click(byTestId('problem-ai-submit')!);
            };
            let getTemplateFile: ReturnType<typeof vi.spyOn>;
            let confirm: ReturnType<typeof vi.spyOn>;

            beforeEach(async () => {
                vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_HYPERION);
                vi.spyOn(programmingExerciseFeatureService, 'supportsProgrammingLanguage').mockImplementation((language) =>
                    [ProgrammingLanguage.JAVA, ProgrammingLanguage.PYTHON].includes(language),
                );
                getTemplateFile = vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockImplementation((language, projectType) => of(templateOf(language, projectType)));
                confirm = vi.spyOn(window, 'confirm').mockReturnValue(false);
                // The sections read the active modules when they are created, which is together with the page.
                fixture.destroy();
                fixture = TestBed.createComponent(ProgrammingExerciseUpdateComponent);
                comp = fixture.componentInstance;
                await setUp('new', validExercise(), false, { courseId }, (language) =>
                    language === ProgrammingLanguage.JAVA
                        ? Object.assign(getProgrammingLanguageFeature(language), { projectTypes: [ProjectType.PLAIN_MAVEN, ProjectType.PLAIN_GRADLE] })
                        : getProgrammingLanguageFeature(language),
                );
            });

            it('loads the template once when the exercise is created', () => {
                expect(comp.programmingExercise.problemStatement).toBe(javaTemplate);
                expect(getTemplateFile).toHaveBeenCalledOnce();
            });

            it('follows without a question while the statement is the template', async () => {
                await chooseGradle();
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE));
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.PYTHON));
                expect(confirm).not.toHaveBeenCalled();
            });

            it('follows without a question when an edit was undone or the statement is empty', async () => {
                await type('Own text');
                await type(javaTemplate + '\n');
                await chooseGradle();
                await type('');
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.PYTHON));
                expect(confirm).not.toHaveBeenCalled();
            });

            it('keeps a just-pasted statement and the language when the question is refused', async () => {
                editor().setText('Own text');
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledExactlyOnceWith('artemisApp.programmingExercise.unsavedChangesLanguageChange');
                expect(comp.programmingExercise.problemStatement).toBe('Own text');
                expect(comp.programmingExercise.programmingLanguage).toBe(ProgrammingLanguage.JAVA);
                expect(languageSelect().textContent).toContain('artemisApp.ProgrammingLanguage.JAVA');
                expect(getTemplateFile).toHaveBeenCalledOnce();

                // A second attempt asks again, and accepting it replaces the statement.
                confirm.mockReturnValue(true);
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledTimes(2);
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.PYTHON));
                expect(languageSelect().textContent).toContain('artemisApp.ProgrammingLanguage.PYTHON');
            });

            it('keeps a just-pasted statement and the project type when the question is refused', async () => {
                editor().setText('Own text');
                await chooseGradle();
                expect(confirm).toHaveBeenCalledExactlyOnceWith('artemisApp.programmingExercise.unsavedChangesProjectTypeChange');
                expect(comp.programmingExercise.problemStatement).toBe('Own text');
                expect(comp.programmingExercise.projectType).toBe(ProjectType.PLAIN_MAVEN);
                expect(chosenProjectType()).toEqual([ProjectType.PLAIN_MAVEN]);

                confirm.mockReturnValue(true);
                await chooseGradle();
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.JAVA, ProjectType.PLAIN_GRADLE));
                expect(chosenProjectType()).toEqual([ProjectType.PLAIN_GRADLE]);
            });

            it.each([true, false])('waits for the new language template before creating the exercise (load succeeds: %s)', async (success) => {
                comp.programmingExercise.releaseDate = dayjs().add(1, 'day');
                await type('Java statement');
                confirm.mockReturnValue(true);
                const template = new Subject<string>();
                getTemplateFile.mockReturnValue(template);
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                const http = TestBed.inject(HttpTestingController);
                const setupUrl = 'api/programming/programming-exercises/setup';
                expect(saveButton().getAttribute('aria-disabled')).toBe('true');
                saveButton().click();
                comp.save();
                http.expectNone(({ url }) => url === setupUrl);

                if (success) {
                    template.next('Python statement');
                } else {
                    template.error(new Error('Missing template'));
                }
                await settle();
                expect(saveButton().getAttribute('aria-disabled')).toBe('false');
                saveButton().click();
                expect(http.expectOne(({ url }) => url === setupUrl).request.body).toMatchObject({
                    programmingLanguage: ProgrammingLanguage.PYTHON,
                    problemStatement: success ? 'Python statement' : '',
                });
            });

            it('checks the length of a just-pasted statement before creating the exercise', () => {
                comp.programmingExercise.releaseDate = dayjs().add(1, 'day');
                const create = vi.spyOn(programmingExerciseService, 'automaticSetup').mockReturnValue(EMPTY);
                const limit = MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH;
                editor().setText('123456789\n'.repeat(limit / 10) + 'x');
                saveButton().click();
                expect(comp.invalidReasons()).toContainEqual(reasonWithField('artemisApp.programmingExercise.problemStatement.tooLong', { max: limit }));
                expect(create).not.toHaveBeenCalled();
                expect(comp.isSaving()).toBe(false);
            });

            it('asks before a statement is lost that was typed because the template could not be loaded', async () => {
                getTemplateFile.mockReturnValue(throwError(() => new Error('not found')));
                await chooseGradle();
                expect(comp.programmingExercise.problemStatement).toBe('');
                await type('Own text');
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledOnce();
                expect(comp.programmingExercise.problemStatement).toBe('Own text');
            });

            it('is locked while a draft is written, and asks before the draft is lost', async () => {
                const response = new Subject<ProblemStatementGenerationResponse>();
                vi.spyOn(TestBed.inject(HyperionProblemStatementApi), 'generateProblemStatement').mockReturnValue(response as never);
                expect(lockedReason()).toBeNull();
                await askAi('A linked list');
                expect(languageSelect().disabled).toBe(true);
                expect(projectTypeButtons().every((button) => button.disabled)).toBe(true);
                expect(lockedReason()).not.toBeNull();

                comp.programmingExercise.shortName = 'later';
                response.next({ draftProblemStatement: 'A draft' });
                response.complete();
                await settle();
                expect(comp.programmingExercise.shortName).toBe('later');
                expect(languageSelect().disabled).toBe(false);
                expect(projectTypeButtons().some((button) => button.disabled)).toBe(false);
                expect(lockedReason()).toBeNull();

                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledOnce();
                expect(comp.programmingExercise.problemStatement).toBe('A draft');
            });

            it('is possible again after the request was cancelled', async () => {
                vi.spyOn(TestBed.inject(HyperionProblemStatementApi), 'generateProblemStatement').mockReturnValue(new Subject() as never);
                await askAi('A linked list');
                await click(fixture.nativeElement.querySelector('#cancel-generation'));
                expect(languageSelect().disabled).toBe(false);
                expect(lockedReason()).toBeNull();
            });

            it('is locked during a refinement, and closes the suggestion only when the user agrees to lose it', async () => {
                const response = new Subject<ProblemStatementRefinementResponse>();
                vi.spyOn(TestBed.inject(HyperionProblemStatementApi), 'refineProblemStatementGlobally').mockReturnValue(response as never);
                await type('Own text');
                await askAi('Shorter');
                expect(languageSelect().disabled).toBe(true);
                response.next({ refinedProblemStatement: 'Text' });
                response.complete();
                await settle();
                expect(problem().showDiff()).toBe(true);

                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledOnce();
                expect(problem().showDiff()).toBe(true);

                // The page renders without the editor until the response arrives, as with a real request.
                const template = new Subject<string>();
                getTemplateFile.mockReturnValue(template);
                confirm.mockReturnValue(true);
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                template.next(templateOf(ProgrammingLanguage.PYTHON));
                await settle();
                expect(problem().showDiff()).toBe(false);
                expect(byTestId('done-reviewing')).toBeNull();
                expect(comp.programmingExercise.problemStatement).toBe(templateOf(ProgrammingLanguage.PYTHON));
            });

            it('is locked while a fix from the checklist is written, and asks before its suggestion is lost', async () => {
                const response = new Subject<ChecklistActionResponse>();
                vi.spyOn(TestBed.inject(HyperionProblemStatementApi), 'applyChecklistAction').mockReturnValue(response as never);
                const checklist = fixture.debugElement.query(By.directive(ChecklistPanelComponent)).componentInstance as ChecklistPanelComponent;
                checklist.fixQualityIssue({ category: 'CLARITY', severity: 'HIGH', description: 'Unclear' }, 0);
                await settle();
                expect(languageSelect().disabled).toBe(true);
                expect(projectTypeButtons().every((button) => button.disabled)).toBe(true);
                expect(lockedReason()).not.toBeNull();

                response.next({ applied: true, updatedProblemStatement: 'Fixed statement' });
                response.complete();
                await settle();
                expect(languageSelect().disabled).toBe(false);
                expect(lockedReason()).toBeNull();
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledOnce();
                expect(comp.programmingExercise.programmingLanguage).toBe(ProgrammingLanguage.JAVA);
            });

            it('asks only once when the user changes the choice again before the template arrives', async () => {
                problem().showDiff.set(true);
                await type('Own text');
                confirm.mockReturnValue(true);
                getTemplateFile.mockReturnValue(new Subject<string>());
                await chooseLanguage(ProgrammingLanguage.PYTHON);
                expect(confirm).toHaveBeenCalledOnce();
                await chooseLanguage(ProgrammingLanguage.JAVA);
                await chooseGradle();
                expect(confirm).toHaveBeenCalledOnce();
                expect(comp.programmingExercise.projectType).toBe(ProjectType.PLAIN_GRADLE);
            });

            it('asks while a suggestion for the untouched template is open', async () => {
                problem().showDiff.set(true);
                await settle();
                await chooseGradle();
                expect(confirm).toHaveBeenCalledOnce();
                expect(problem().showDiff()).toBe(true);
            });
        });

        it('has no Build section in the simple mode for Java', async () => {
            expect(await sectionTitles({ language: ProgrammingLanguage.JAVA, simple: true })).not.toContain(formSectionKey('build'));
            expect(section('build')!.hidden).toBe(true);
        });

        it('has a Build section in the simple mode for Haskell', async () => {
            expect(await sectionTitles({ language: ProgrammingLanguage.HASKELL, simple: true })).toContain(formSectionKey('build'));
            expect(section('build')!.hidden).toBe(false);
            expect(fixture.nativeElement.querySelector('#field_checkoutSolutionRepository')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="repositories-fold"]')).toBeNull();
        });

        it('has a Build section only for the options in the advanced mode of an exam exercise', async () => {
            await setUp('new', validExercise());
            comp.isExamMode.set(true);
            await update();
            expect(comp.formSections().map(({ title }) => title)).toContain(formSectionKey('build'));
            expect(fixture.nativeElement.querySelector('[data-testid="build-time-window"]')).toBeNull();
            expect(fixture.nativeElement.querySelector('#field_staticCodeAnalysisEnabled')).not.toBeNull();
        });

        it('keeps a running sandbox change mounted in the simple mode', async () => {
            const exercise = validExercise();
            exercise.id = 42;
            await setUp('edit', exercise);
            comp.sandboxCardAvailable.set(true);
            await fixture.whenStable();
            const card = fixture.nativeElement.querySelector('jhi-sandbox-configuration-card');
            expect(card).not.toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="sandbox-card-container"]').hidden).toBe(false);
            comp.selectMode(true);
            await fixture.whenStable();
            expect(fixture.nativeElement.querySelector('[data-testid="sandbox-card-container"]').hidden).toBe(true);
            expect(section('build')!.hidden).toBe(true);
            expect(fixture.nativeElement.querySelector('jhi-sandbox-configuration-card')).toBe(card);
        });

        // The language section changes the exercise and its config in place, which the inputs of the Build section do not signal.
        it('shows the build options of the language that is chosen in another section', async () => {
            await setUp('new', validExercise());
            const buildConfig = comp.programmingExercise.buildConfig!;
            buildConfig.assignmentCheckoutPath = 'custom';
            const analysis = () => fixture.nativeElement.querySelector('#field_staticCodeAnalysisEnabled') as HTMLInputElement | null;
            analysis()!.click();
            await update();
            expect(comp.programmingExercise.staticCodeAnalysisEnabled).toBe(true);
            comp.getProgrammingExerciseCreationConfig().onProjectTypeChange(ProjectType.PLAIN_GRADLE);
            await update();
            expect(analysis()!.checked).toBe(false);
            comp.getProgrammingExerciseCreationConfig().onProgrammingLanguageChange(ProgrammingLanguage.HASKELL);
            await update();
            expect(analysis()).toBeNull();
            expect(fixture.nativeElement.querySelector('#field_checkoutSolutionRepository').checked).toBe(true);
            expect(comp.programmingExercise.buildConfig!.assignmentCheckoutPath).toBeUndefined();
        });

        const openWithTheia = async (images: () => Record<string, string>) => {
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_THEIA);
            vi.spyOn(TestBed.inject(TheiaService), 'getTheiaImages').mockImplementation(() => of(images()));
            await setUp('new', validExercise());
            fixture.nativeElement.querySelector('#field_allowOnlineIde').click();
            await update();
        };
        const changeLanguage = async (language: ProgrammingLanguage) => {
            comp.getProgrammingExerciseCreationConfig().onProgrammingLanguageChange(language);
            await update();
        };

        it('loads the image of the new language while the section is hidden', async () => {
            let images: Record<string, string> = { 'Java 17': 'java-17' };
            await openWithTheia(() => images);
            expect(comp.programmingExercise.buildConfig!.theiaImage).toBe('java-17');
            comp.selectMode(true);
            await update();
            expect(section('participation')!.hidden).toBe(true);
            images = { 'Python 3': 'python-3' };
            await changeLanguage(ProgrammingLanguage.PYTHON);
            expect(comp.programmingExercise.buildConfig!.theiaImage).toBe('python-3');
        });

        const participationInNavigation = () => comp.formSections().find(({ title }) => title === formSectionKey('participation'));

        it('shows the online IDE in the simple mode when the new language has no image', async () => {
            let images: Record<string, string> = { 'Java 17': 'java-17' };
            await openWithTheia(() => images);
            comp.selectMode(true);
            await update();
            expect(participationInNavigation()).toBeUndefined();
            images = {};
            await changeLanguage(ProgrammingLanguage.HASKELL);
            expect(participationInNavigation()?.valid).toBe(false);
            expect(section('participation')!.hidden).toBe(false);
            expect(fixture.nativeElement.querySelector('jhi-programming-exercise-theia').hidden).toBe(false);

            fixture.nativeElement.querySelector('#field_allowOnlineIde').click();
            await update();
            expect(comp.invalidReasons()).toEqual([]);
            expect(participationInNavigation()?.valid).toBe(true);
            expect(section('participation')!.hidden).toBe(false);
            comp.selectMode(false);
            comp.selectMode(true);
            await update();
            expect(participationInNavigation()).toBeUndefined();
            expect(section('participation')!.hidden).toBe(true);
        });

        it.each([true, false])('shows the online IDE of an existing exercise in the simple mode when its images cannot be loaded (Theia available: %s)', async (available) => {
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => available && feature === MODULE_FEATURE_THEIA);
            const images = new Subject<Record<string, string>>();
            vi.spyOn(TestBed.inject(TheiaService), 'getTheiaImages').mockReturnValue(images);
            const exercise = Object.assign(validExercise(), { id: 42, allowOnlineIde: true });
            exercise.buildConfig!.theiaImage = 'java-17';
            await setUp('edit', exercise, true);
            expect(participationInNavigation()).toBeUndefined();
            images.error(new Error('not available'));
            await fixture.whenStable();
            expect(participationInNavigation()?.valid).toBe(false);
            expect(section('participation')!.hidden).toBe(false);
            const checkbox = fixture.nativeElement.querySelector('#field_allowOnlineIde') as HTMLInputElement;
            checkbox.click();
            await update();
            expect(comp.invalidReasons()).toEqual([]);
            // The click can be undone, and the section that stays has something to show.
            expect(section('participation')!.hidden).toBe(false);
            expect(section('participation')!.querySelector('#field_allowOnlineIde')).toBe(checkbox);
            checkbox.click();
            await update();
            expect(comp.programmingExercise.allowOnlineIde).toBe(true);
        });

        it('does not show the online IDE in the simple mode while the images of the new language are loading', async () => {
            await openWithTheia(() => ({ 'Java 17': 'java-17' }));
            comp.selectMode(true);
            const images = new Subject<Record<string, string>>();
            vi.spyOn(TestBed.inject(TheiaService), 'getTheiaImages').mockReturnValue(images);
            await changeLanguage(ProgrammingLanguage.PYTHON);
            expect(comp.validOnlineIdeSelection()).toBe(false);
            expect(section('participation')!.hidden).toBe(true);
            images.next({ 'Python 3': 'python-3' });
            images.complete();
            await fixture.whenStable();
            expect(comp.invalidReasons()).toEqual([]);
            expect(section('participation')!.hidden).toBe(true);
        });

        it('does not keep the image of the previous language while the online IDE is switched off', async () => {
            await openWithTheia(() => ({ 'Java 17': 'java-17' }));
            fixture.nativeElement.querySelector('#field_allowOnlineIde').click();
            await changeLanguage(ProgrammingLanguage.PYTHON);
            expect(comp.programmingExercise.buildConfig!.theiaImage).toBeUndefined();
        });

        it('follows an image that arrives after the online IDE was allowed', async () => {
            const images = new Subject<Record<string, string>>();
            vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature) => feature === MODULE_FEATURE_THEIA);
            vi.spyOn(TestBed.inject(TheiaService), 'getTheiaImages').mockReturnValue(images);
            await setUp('new', validExercise());
            const footer = fixture.debugElement.query(By.directive(FormFooterComponent)).componentInstance as FormFooterComponent;
            fixture.nativeElement.querySelector('#field_allowOnlineIde').click();
            await fixture.whenStable();
            expect(footer.invalidReasons()).toEqual([reasonWithField('artemisApp.programmingExercise.theiaImage.alert')]);
            images.next({ 'Java 17': 'java-17' });
            images.complete();
            await fixture.whenStable();
            expect(footer.invalidReasons()).toEqual([]);
        });

        it('shows the section in the simple mode when no way to work is allowed', async () => {
            const exercise = Object.assign(validExercise(), { id: 42, allowOfflineIde: false, allowOnlineEditor: false, allowOnlineIde: false });
            await setUp('edit', exercise, true);
            expect(comp.isSimpleMode()).toBe(true);
            expect(comp.formSections().map(({ title }) => title)).toContain(formSectionKey('participation'));
            expect(section('participation')!.hidden).toBe(false);
        });

        it('keeps the short name in the General section and the repositories in the Build section', async () => {
            await setUp('new', validExercise());
            expect(section('general')!.querySelector('#field_shortName')).not.toBeNull();
            expect(section('general')!.querySelector('jhi-programming-exercise-repository-and-build-plan-details')).toBeNull();
            expect(section('build')!.querySelector('[data-testid="repositories-fold"] jhi-programming-exercise-repository-and-build-plan-details')).not.toBeNull();
        });

        it('shows the repositories in the simple mode while a checkout path blocks saving', async () => {
            await setUp('new', validExercise());
            comp.exerciseState.update((exercise) => (exercise.buildConfig!.assignmentCheckoutPath = '/invalid/'));
            comp.selectMode(true);
            await update();
            expect(comp.formSections().map(({ title }) => title)).toContain(formSectionKey('build'));
            expect(fixture.nativeElement.querySelector('[data-testid="repositories-fold"] [aria-expanded]').getAttribute('aria-expanded')).toBe('true');
        });

        it('marks exactly the sections that block saving', async () => {
            await setUp('new', validExercise());
            expect(comp.problems()).toEqual([]);
            comp.exerciseState.patch('maxPoints', undefined);
            comp.exerciseState.patch('packageName', '');
            expect(invalidSections()).toEqual([formSectionKey('language'), formSectionKey('grading')]);
        });

        it('does not mark a section when an imported Python exercise can be saved', async () => {
            await setUp('import', validExercise(ProgrammingLanguage.PYTHON));
            expect(comp.invalidReasons()).toEqual([]);
            expect(comp.formSections()).toHaveLength(7);
            expect(comp.formSections().every((section) => section.valid)).toBe(true);
        });

        it('orders the sections as agreed', async () => {
            await setUp('new', validExercise());
            const headings = Array.from(fixture.nativeElement.querySelectorAll('jhi-form-section h3')) as HTMLElement[];
            // The comprehension check needs an existing exercise.
            const expected = PROGRAMMING_FORM_SECTIONS.filter((section) => section !== 'comprehension').map(formSectionKey);
            expect(comp.formSections().map(({ title }) => title)).toEqual(expected);
            expect(headings.map(({ id }) => id)).toEqual(expected);
        });

        it('keeps a running draft and an open suggestion when the mode changes', async () => {
            await setUp('new', validExercise());
            const problem = comp.exerciseProblemComponent()!;
            problem.userPrompt.set('A linked list');
            problem.isGeneratingOrRefining.set(true);
            problem.showDiff.set(true);
            for (const simple of [true, false]) {
                comp.selectMode(simple);
                await update();
                expect(comp.exerciseProblemComponent()).toBe(problem);
                expect(problem.userPrompt()).toBe('A linked list');
                expect(problem.isGeneratingOrRefining()).toBe(true);
                expect(problem.showDiff()).toBe(true);
            }
        });

        const makeEverySettingInvalid = () => {
            const exercise = comp.programmingExercise;
            exercise.title = undefined;
            exercise.channelName = '';
            exercise.shortName = undefined;
            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = { minTeamSize: 0, maxTeamSize: 100 } as TeamAssignmentConfig;
            exercise.allowOfflineIde = false;
            exercise.allowOnlineEditor = false;
            exercise.allowOnlineIde = true;
            exercise.packageName = undefined;
            exercise.buildConfig!.assignmentCheckoutPath = 'same';
            exercise.buildConfig!.testCheckoutPath = 'same';
            const repository = exercise.auxiliaryRepositories?.[0] ?? new AuxiliaryRepository();
            repository.name = 'valid';
            repository.checkoutDirectory = '/invalid/';
            exercise.auxiliaryRepositories = [repository];
            comp.auxiliaryRepositoriesValid.set(false);
            exercise.buildConfig!.advancedSettings = { buildTimeWindow: { start: dayjs('2026-10-02'), end: dayjs('2026-10-01') } };
            exercise.buildConfig!.timeoutSeconds = -1;
            exercise.problemStatement = 'a'.repeat(MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH + 1);
            exercise.maxPoints = undefined;
            exercise.bonusPoints = undefined;
            exercise.staticCodeAnalysisEnabled = true;
            exercise.maxStaticCodeAnalysisPenalty = -1;
            exercise.submissionPolicy = { type: SubmissionPolicyType.SUBMISSION_PENALTY, submissionLimit: 0, exceedingPenalty: 0 } as SubmissionPenaltyPolicy;
            comp.timelineStatus.set({ valid: false, empty: false, invalidItems: [invalidDueDate] });
            // Team exercises have no plagiarism inputs. Only set an invalid threshold when those controls are rendered.
            const plagiarism = comp.exercisePlagiarismComponent()!;
            if (!plagiarism.teamMode()) {
                plagiarism.form.controls.continuousPlagiarismControlEnabled.setValue(true);
                plagiarism.form.controls.similarityThreshold.setValue(-1);
            }
        };

        it('lists the problems in the order of the page, each with its section, setting and field', async () => {
            await setUp('new', validExercise());
            makeEverySettingInvalid();
            expect(comp.problems().map(({ section, setting, reason }) => [section, setting, reason.field?.labelKey, reason.field?.elementId])).toEqual([
                ['general', ProgrammingExerciseInputField.TITLE, 'artemisApp.lecture.title', 'field_title'],
                ['general', ProgrammingExerciseInputField.SHORT_NAME, 'artemisApp.exercise.shortName', 'field_shortName'],
                ['general', ProgrammingExerciseInputField.CHANNEL_NAME, 'artemisApp.lecture.channelName', 'field_channel_name'],
                ['problem', ProgrammingExerciseInputField.PROBLEM_STATEMENT, 'artemisApp.programmingExercise.problemStatement.title', 'field_problemStatement'],
                ['language', ProgrammingExerciseInputField.PACKAGE_NAME, 'artemisApp.programmingExercise.packageName', 'field_packageName'],
                [
                    'build',
                    ProgrammingExerciseInputField.EDIT_REPOSITORIES_CHECKOUT_PATH,
                    'artemisApp.programmingExercise.checkoutPath.assignment',
                    'field_assignmentRepositoryCheckoutPath',
                ],
                [
                    'build',
                    ProgrammingExerciseInputField.ADD_AUXILIARY_REPOSITORY,
                    'artemisApp.programmingExercise.auxiliaryRepository.checkoutDirectory',
                    'auxiliary-repository-0-directory',
                ],
                ['build', ProgrammingExerciseInputField.BUILD_TIME_WINDOW, 'artemisApp.programmingExercise.buildTimeWindow.end', 'build-time-window-end'],
                ['build', ProgrammingExerciseInputField.TIMEOUT, 'artemisApp.programmingExercise.timeout.title', 'field_timeout'],
                ['participation', ProgrammingExerciseInputField.PARTICIPATION_MODE, 'artemisApp.exercise.teamAssignmentConfig.teamSize', 'field_minTeamSize'],
                ['participation', ProgrammingExerciseInputField.PARTICIPATION_MODE, 'artemisApp.exercise.teamAssignmentConfig.teamSize', 'field_maxTeamSize'],
                ['participation', ProgrammingExerciseInputField.ALLOW_OFFLINE_IDE, 'artemisApp.programmingExercise.allowOfflineIde.title', 'field_allowOfflineIde'],
                ['participation', ProgrammingExerciseInputField.ALLOW_ONLINE_IDE, 'artemisApp.programmingExercise.theiaImage.title', 'field_theiaImage'],
                ['schedule', ProgrammingExerciseInputField.TIMELINE, 'artemisApp.exercise.dueDate', 'datepicker-2'],
                ['grading', ProgrammingExerciseInputField.POINTS, 'artemisApp.exercise.points', 'field_points'],
                ['grading', ProgrammingExerciseInputField.BONUS_POINTS, 'artemisApp.exercise.bonusPoints', 'field_bonusPoints'],
                [
                    'grading',
                    ProgrammingExerciseInputField.MAX_STATIC_CODE_ANALYSIS_PENALTY,
                    'artemisApp.programmingExercise.maxStaticCodeAnalysisPenalty.title',
                    'field_maxPenalty',
                ],
                ['grading', ProgrammingExerciseInputField.SUBMISSION_POLICY, 'artemisApp.programmingExercise.submissionPolicy.submissionLimitTitle', 'field_submissionLimit'],
                [
                    'grading',
                    ProgrammingExerciseInputField.SUBMISSION_POLICY,
                    'artemisApp.programmingExercise.submissionPolicy.submissionPenalty.penaltyInputFieldTitle',
                    'field_submissionLimitExceededPenalty',
                ],
                ['grading', ProgrammingExerciseInputField.PLAGIARISM_CONTROL, 'artemisApp.plagiarism.similarityThreshold', 'plagiarism-similarity-threshold'],
            ]);
            expect(comp.invalidReasons()).toEqual(comp.problems().map((problem) => problem.reason));
            expect(comp.formSections().every((section) => !section.valid)).toBe(true);
        });

        it('lists the problems of a section in the order of its fields', async () => {
            await setUp('new', validExercise());
            makeEverySettingInvalid();
            const ids = comp
                .invalidReasons()
                .map((reason) => fixture.nativeElement.querySelector(`#${reason.field!.elementId}`) as HTMLElement | null)
                .filter((element) => !!element);
            expect(ids.length).toBeGreaterThan(5);
            const inDocumentOrder = ids.slice().sort((first, second) => (first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1));
            expect(ids.map((element) => element.id)).toEqual(inDocumentOrder.map((element) => element.id));
        });

        it('names the field of every problem except the grading fallback', async () => {
            await setUp('new', validExercise());
            makeEverySettingInvalid();
            expect(
                comp
                    .problems()
                    .filter((problem) => !problem.reason.field)
                    .map((problem) => problem.reason.translateKey),
            ).toEqual([]);
        });

        it('names inputs that are in the page and can take the focus', async () => {
            const exercise = validExercise();
            exercise.mode = ExerciseMode.TEAM;
            exercise.teamAssignmentConfig = { minTeamSize: 1, maxTeamSize: 5 } as TeamAssignmentConfig;
            exercise.submissionPolicy = { type: SubmissionPolicyType.SUBMISSION_PENALTY, submissionLimit: 5, exceedingPenalty: 1 } as SubmissionPenaltyPolicy;
            const repository = new AuxiliaryRepository();
            repository.name = 'valid';
            exercise.auxiliaryRepositories = [repository];
            await setUp('new', exercise);
            comp.exerciseState.patch('staticCodeAnalysisEnabled', true);
            await update();
            makeEverySettingInvalid();
            // Only a click in the section itself changes the online IDE in place.
            fixture.debugElement.query(By.directive(ProgrammingExerciseParticipationComponent)).injector.get(ChangeDetectorRef).markForCheck();
            document.body.appendChild(fixture.nativeElement);
            await update();
            // jsdom does not scroll
            fixture.nativeElement.querySelector('.page-scroll-layout__content').scrollTo = vi.fn();
            const notInThePage: string[] = [];
            for (const { field } of comp.invalidReasons()) {
                if (scrollToFormField(field!.elementId)) {
                    await vi.waitFor(() => expect(document.activeElement?.id).toBe(field!.elementId));
                } else {
                    notInThePage.push(field!.elementId);
                }
            }
            // The checkout paths are only edited after a click and the timeout on another page. There the footer leads to the section.
            expect(notInThePage).toEqual(['field_assignmentRepositoryCheckoutPath', 'field_timeout']);
        });

        it('names the app name of a Swift app and the picker with text that is not a date', async () => {
            await setUp('new', validExercise());
            comp.exerciseState.patch('programmingLanguage', ProgrammingLanguage.SWIFT);
            comp.exerciseState.patch('projectType', ProjectType.XCODE);
            comp.exerciseState.patch('packageName', '');
            comp.buildTimeWindowComponent()!.isEndTextValid.set(false);
            expect(comp.invalidReasons().map((reason) => reason.field)).toEqual([
                { labelKey: 'artemisApp.programmingExercise.appName', elementId: 'field_appName' },
                { labelKey: 'artemisApp.programmingExercise.buildTimeWindow.end', elementId: 'build-time-window-end' },
            ]);
        });

        it('names the first auxiliary repository that has to be corrected', async () => {
            await setUp('new', validExercise());
            const repositories = ['first', 'second', 'second'].map((name) => {
                const repository = new AuxiliaryRepository();
                repository.name = name;
                return repository;
            });
            comp.exerciseState.patch('auxiliaryRepositories', repositories);
            comp.auxiliaryRepositoriesValid.set(false);
            const field = () => comp.problems()[0].reason.field;
            expect(field()).toEqual({ labelKey: 'artemisApp.programmingExercise.auxiliaryRepository.repositoryName', elementId: 'auxiliary-repository-1-name' });
            repositories[1].name = 'third';
            repositories[0].checkoutDirectory = repositories[2].checkoutDirectory = 'data';
            comp.refreshAuxiliaryRepositoryChecks();
            expect(field()).toEqual({ labelKey: 'artemisApp.programmingExercise.auxiliaryRepository.checkoutDirectory', elementId: 'auxiliary-repository-0-directory' });
        });

        it('returns the same arrays while nothing changed', async () => {
            await setUp('new', validExercise());
            comp.exerciseState.patch('title', undefined);
            const sections = comp.formSections();
            const reasons = comp.invalidReasons();
            expect(comp.formSections()).toBe(sections);
            expect(comp.invalidReasons()).toBe(reasons);
            comp.exerciseState.patch('title', 'Valid title');
            expect(comp.formSections()).not.toBe(sections);
            expect(comp.invalidReasons()).toEqual([]);
        });

        it.each(['new', 'edit'] as const)('shows only the settings of the simple mode while nothing is wrong (%s)', async (path) => {
            await setUp(path, Object.assign(validExercise(), { id: path === 'edit' ? 42 : undefined }), true);
            expect(comp.problems()).toEqual([]);
            expect(comp.isEditFieldDisplayedRecord()).toEqual(IS_DISPLAYED_IN_SIMPLE_MODE);
        });

        it('hides the maximum penalty in the simple mode without blocking the form', async () => {
            await setUp('edit', Object.assign(validExercise(), { id: 42, staticCodeAnalysisEnabled: true, maxStaticCodeAnalysisPenalty: 20 }), true);
            expect(fixture.nativeElement.querySelector('#field_maxPenalty')).toBeNull();
            expect(comp.problems()).toEqual([]);
            expect(comp.isEditFieldDisplayedRecord().submissionPolicy).toBe(false);
            comp.selectMode(false);
            await update();
            expect(fixture.nativeElement.querySelector('#field_maxPenalty')).not.toBeNull();
            comp.selectMode(true);
            await update();
            expect(fixture.nativeElement.querySelector('#field_maxPenalty')).toBeNull();
            expect(comp.problems()).toEqual([]);
        });

        it('shows an invalid maximum penalty in the simple mode', async () => {
            await setUp('edit', Object.assign(validExercise(), { id: 42, staticCodeAnalysisEnabled: true, maxStaticCodeAnalysisPenalty: -1 }), true);
            const maxPenalty = fixture.nativeElement.querySelector('#field_maxPenalty') as HTMLInputElement;
            expect(maxPenalty).not.toBeNull();
            maxPenalty.value = '20';
            maxPenalty.dispatchEvent(new Event('input'));
            await update();
            expect(comp.problems()).toEqual([]);
            expect(fixture.nativeElement.querySelector('#field_maxPenalty')).toBe(maxPenalty);
        });

        it('keeps an invalid setting visible after switching to the simple mode', async () => {
            await setUp('new', validExercise());
            comp.exerciseState.patch('submissionPolicy', { type: SubmissionPolicyType.LOCK_REPOSITORY, submissionLimit: 0 } as LockRepositoryPolicy);
            comp.selectMode(true);
            expect(comp.isEditFieldDisplayedRecord().submissionPolicy).toBe(true);
            comp.selectMode(false);
            comp.exerciseState.update((exercise) => (exercise.submissionPolicy!.submissionLimit = 5));
            comp.selectMode(true);
            expect(comp.isEditFieldDisplayedRecord().submissionPolicy).toBe(false);
        });

        it('shows the Participation section in the simple mode while its IDE selection is invalid', async () => {
            await setUp('new', validExercise());
            comp.exerciseState.patch('allowOfflineIde', false);
            comp.selectMode(true);
            await update();
            expect(comp.formSections().map((section) => section.title)).toEqual(['general', 'problem', 'language', 'participation', 'schedule', 'grading'].map(formSectionKey));
            expect(fixture.nativeElement.querySelector('#field_allowOfflineIde')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('#field_allowBranching')).toBeNull();
            expect(fixture.nativeElement.querySelectorAll('jhi-programming-exercise-difficulty')).toHaveLength(1);
        });

        it('shows a hidden setting that blocks saving when the exercise is opened in the simple mode', async () => {
            const exercise = validExercise();
            exercise.id = 42;
            exercise.submissionPolicy = { type: SubmissionPolicyType.LOCK_REPOSITORY, submissionLimit: 0 } as LockRepositoryPolicy;
            await setUp('edit', exercise, true);
            expect(comp.isEditFieldDisplayedRecord().submissionPolicy).toBe(true);
            expect(comp.isEditFieldDisplayedRecord().allowBranching).toBe(false);
        });

        it('does not show the short name of a new exercise in the simple mode, because it follows the title', async () => {
            await setUp('new', new ProgrammingExercise(formCourse, undefined), true);
            expect(comp.problems().map((problem) => problem.setting)).not.toContain(ProgrammingExerciseInputField.SHORT_NAME);
            expect(comp.isEditFieldDisplayedRecord().shortName).toBe(false);
            comp.selectMode(false);
            comp.selectMode(true);
            expect(comp.isEditFieldDisplayedRecord().shortName).toBe(false);
        });

        it('shows the short name of a new exercise in the simple mode when the title does not yield one', async () => {
            const exercise = validExercise();
            exercise.title = '日本語の課題';
            exercise.shortName = undefined;
            await setUp('new', exercise, true);
            const shortName = () => fixture.nativeElement.querySelector('#field_shortName') as HTMLInputElement | null;
            expect(comp.invalidReasons().map((reason) => reason.field?.elementId)).toEqual(['field_shortName']);
            expect(shortName()).not.toBeNull();
            shortName()!.value = 'abcd';
            shortName()!.dispatchEvent(new Event('input'));
            await update();
            expect(comp.invalidReasons()).toEqual([]);
            expect(shortName()!.value).toBe('abcd');
        });

        it.each([true, false])('removes custom checkout paths when the checkout of the solution is toggled (simple: %s)', async (simple) => {
            await setUp('new', validExercise(ProgrammingLanguage.HASKELL), simple);
            const buildConfig = comp.programmingExercise.buildConfig!;
            buildConfig.assignmentCheckoutPath = 'custom';
            buildConfig.testCheckoutPath = 'tests';
            buildConfig.solutionCheckoutPath = 'solution';
            fixture.nativeElement.querySelector('#field_checkoutSolutionRepository').click();
            await update();
            expect(comp.programmingExercise.buildConfig).toMatchObject({ assignmentCheckoutPath: undefined, testCheckoutPath: undefined, solutionCheckoutPath: undefined });
        });

        it('reports an invalid team size', async () => {
            await setUp('new', validExercise());
            comp.exerciseState.patch('mode', ExerciseMode.TEAM);
            comp.exerciseState.patch('teamAssignmentConfig', { minTeamSize: 5, maxTeamSize: 2 } as TeamAssignmentConfig);
            expect(comp.problems().map((problem) => problem.section)).toContain('participation');
        });

        const timeline = () => fixture.debugElement.query(By.directive(ProgrammingExerciseTimelineComponent));

        it('marks the schedule section while the timeline reports an invalid or empty date', async () => {
            await setUp('new', validExercise());
            const statusOf = (key: string) => comp.formSections().find(({ title }) => title === formSectionKey(key));
            timeline().componentInstance.timelineStatus.emit({ valid: true, empty: true, invalidItems: [] });
            expect(statusOf('schedule')).toEqual({ title: formSectionKey('schedule'), valid: true, empty: true });
            timeline().componentInstance.timelineStatus.emit({ valid: false, empty: false, invalidItems: [invalidDueDate] });
            expect(statusOf('schedule')).toEqual({ title: formSectionKey('schedule'), valid: false, empty: false });
            expect(statusOf('grading')).toEqual({ title: formSectionKey('grading'), valid: true, empty: undefined });
        });

        const respondToArchivePreview = () => {
            const preview = TestBed.inject(HttpTestingController).expectOne({ method: 'POST', url: 'api/programming/programming-exercises/42/repository-archive/reopen' });
            expect(preview.request.body.dryRun).toBe(true);
            preview.flush({ repositories: 0 });
        };

        describe('hidden date for running the tests again', () => {
            const dueDate = dayjs().add(1, 'week');
            const runTestsDate = dueDate.add(1, 'day');
            const newerDate = dueDate.add(3, 'days');
            let receive: (changes: Partial<ProgrammingExercise>) => Promise<void>;

            beforeEach(async () => {
                const initialize = vi.spyOn(TestBed.inject(ExerciseMetadataSyncService), 'initialize');
                const exercise = Object.assign(validExercise(), { id: 42, dueDate, buildAndTestStudentSubmissionsAfterDueDate: runTestsDate });
                await setUp('edit', exercise, true);
                receive = async (changes) => {
                    initialize.mock.calls[0][0].setCurrentExercise!({ ...comp.programmingExercise, ...changes } as ProgrammingExercise);
                    await fixture.whenStable();
                };
                await changeDueDate(undefined);
            });

            const changeDueDate = async (date?: dayjs.Dayjs) => {
                timeline().componentInstance.dueDate.set(date);
                await update();
            };

            it('returns with the next due date', async () => {
                expect(comp.problems()).toEqual([]);
                await changeDueDate(dueDate);
                expect(comp.programmingExercise.buildAndTestStudentSubmissionsAfterDueDate).toEqual(runTestsDate);
            });

            it('does not replace a newer date of another editor', async () => {
                await receive({ dueDate, buildAndTestStudentSubmissionsAfterDueDate: newerDate });
                expect(comp.programmingExercise.buildAndTestStudentSubmissionsAfterDueDate).toEqual(newerDate);
                await changeDueDate(undefined);
                await changeDueDate(dueDate);
                expect(comp.programmingExercise.buildAndTestStudentSubmissionsAfterDueDate).toEqual(newerDate);
            });

            it('does not return after another editor removed it', async () => {
                await receive({ buildAndTestStudentSubmissionsAfterDueDate: undefined });
                await changeDueDate(dueDate);
                expect(comp.programmingExercise.buildAndTestStudentSubmissionsAfterDueDate).toBeUndefined();
                expect(comp.problems()).toEqual([]);
            });

            it('is not saved without a due date and is still there when saving fails', async () => {
                comp.save();
                respondToArchivePreview();
                const request = TestBed.inject(HttpTestingController).expectOne({ method: 'PUT', url: 'api/programming/programming-exercises' });
                expect(request.request.body.dueDate).toBeUndefined();
                expect(request.request.body.buildAndTestStudentSubmissionsAfterDueDate).toBeUndefined();
                request.flush('failed', { status: 500, statusText: 'Server error' });
                await changeDueDate(dueDate);
                expect(comp.programmingExercise.buildAndTestStudentSubmissionsAfterDueDate).toEqual(runTestsDate);
            });
        });

        describe('settings that are sent on save', () => {
            const resourceUrl = 'api/programming/programming-exercises';
            const javaTypes = [ProjectType.PLAIN_GRADLE, ProjectType.GRADLE_GRADLE, ProjectType.PLAIN_MAVEN, ProjectType.MAVEN_MAVEN];
            const allJavaTypes = (language: ProgrammingLanguage) =>
                language === ProgrammingLanguage.JAVA
                    ? Object.assign(getProgrammingLanguageFeature(language), { projectTypes: javaTypes })
                    : getProgrammingLanguageFeature(language);
            const open = async (path: 'new' | 'edit' | 'import', exercise: ProgrammingExercise, simple = false) => {
                vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('# Template'));
                await setUp(path, exercise, simple, { courseId }, allJavaTypes);
                // An import starts without dates. Without a release date a dialog asks before the exercise is saved.
                comp.exerciseState.patch('releaseDate', dayjs());
                await update();
            };
            const savedExercise = (values: Partial<ProgrammingExercise>, language = ProgrammingLanguage.JAVA) => Object.assign(validExercise(language), { id: 42 }, values);
            const newExercise = (values: Partial<ProgrammingExercise> = {}, language = ProgrammingLanguage.JAVA) => Object.assign(validExercise(language), values);
            const sent = (expectArchivePreview = false) => {
                comp.save();
                if (expectArchivePreview) respondToArchivePreview();
                const request = TestBed.inject(HttpTestingController).expectOne(({ url }) =>
                    [resourceUrl, `${resourceUrl}/setup`, `${resourceUrl}/import?sourceExerciseId=42`].includes(url),
                );
                return request.request.body;
            };
            const switchModes = async () => {
                const simple = comp.isSimpleMode();
                comp.selectMode(!simple);
                await update();
                comp.selectMode(simple);
                await update();
            };
            const withCheckout = (checkoutSolutionRepository: boolean) => {
                const buildConfig = new ProgrammingExerciseBuildConfig();
                buildConfig.checkoutSolutionRepository = checkoutSolutionRepository;
                return { buildConfig };
            };

            it.each([
                ['edit', true, false],
                ['edit', false, false],
                ['edit', false, true],
                ['import', false, false],
                ['import', false, true],
            ] as const)('keeps the saved checkout of the solution (%s, simple: %s, checkout: %s)', async (path, simple, checkout) => {
                await open(path, savedExercise(withCheckout(checkout), ProgrammingLanguage.HASKELL), simple);
                await switchModes();
                expect(sent().buildConfig.checkoutSolutionRepository).toBe(checkout);
            });

            it.each([true, false])('checks out the solution of a new Haskell exercise by default (simple: %s)', async (simple) => {
                await open('new', newExercise({}, ProgrammingLanguage.HASKELL), simple);
                await switchModes();
                expect(sent().buildConfig.checkoutSolutionRepository).toBe(true);
            });

            it('checks out the solution when Haskell is chosen', async () => {
                await open('new', newExercise());
                expect(comp.programmingExercise.buildConfig!.checkoutSolutionRepository).toBe(false);
                comp.getProgrammingExerciseCreationConfig().onProgrammingLanguageChange(ProgrammingLanguage.HASKELL);
                await update();
                expect(sent().buildConfig.checkoutSolutionRepository).toBe(true);
            });

            const dependency = () => fixture.nativeElement.querySelector('#field_with_dependencies') as HTMLInputElement;
            const toggleDependency = async () => {
                dependency().click();
                await update();
            };
            const chosenType = () => fixture.nativeElement.querySelector('#field_projectType button[aria-pressed="true"]')?.textContent?.trim();

            it.each([
                [ProjectType.PLAIN_GRADLE, ProjectType.GRADLE_GRADLE],
                [ProjectType.PLAIN_MAVEN, ProjectType.MAVEN_MAVEN],
            ])('changes the project type %s with the example dependency at once', async (plain, withDependency) => {
                await open('new', newExercise({ projectType: plain }));
                comp.exerciseState.patch('staticCodeAnalysisEnabled', true);
                comp.exerciseState.patch('maxStaticCodeAnalysisPenalty', 20);
                comp.exerciseState.update((exercise) => (exercise.buildConfig!.sequentialTestRuns = true));
                const chosen = chosenType();
                expect(chosen).toContain(plain);

                await toggleDependency();
                expect(comp.programmingExercise.projectType).toBe(withDependency);
                expect(chosenType()).toBe(chosen);
                await toggleDependency();
                expect(comp.programmingExercise.projectType).toBe(plain);
                expect(chosenType()).toBe(chosen);

                await toggleDependency();
                expect(sent()).toMatchObject({
                    projectType: withDependency,
                    staticCodeAnalysisEnabled: true,
                    maxStaticCodeAnalysisPenalty: 20,
                    buildConfig: { sequentialTestRuns: true },
                });
            });

            it.each([
                [ProjectType.PLAIN_GRADLE, ProjectType.GRADLE_GRADLE],
                [ProjectType.PLAIN_MAVEN, ProjectType.MAVEN_MAVEN],
            ])('keeps the example dependency of %s when the exercise is saved in the simple mode', async (plain, withDependency) => {
                await open('new', newExercise({ projectType: plain }));
                await toggleDependency();
                comp.selectMode(true);
                await update();
                expect(comp.isSimpleMode()).toBe(true);
                expect(sent().projectType).toBe(withDependency);
            });

            describe('assessment due date', () => {
                const dueDate = dayjs().add(1, 'week');
                const assessmentDueDate = dueDate.add(1, 'week');
                const dates = { dueDate, assessmentDueDate, assessmentType: AssessmentType.SEMI_AUTOMATIC };
                const exerciseFor = (path: 'new' | 'edit' | 'import') => (path === 'new' ? newExercise(dates) : savedExercise(dates));
                const changeDueDate = async (date?: dayjs.Dayjs) => {
                    timeline().componentInstance.dueDate.set(date);
                    await update();
                };
                const openWithDates = async (path: 'new' | 'edit' | 'import', simple: boolean) => {
                    await open(path, exerciseFor(path), simple);
                    // An import starts without dates.
                    if (path === 'import') {
                        await changeDueDate(dueDate);
                        timeline().componentInstance.assessmentType.set(AssessmentType.SEMI_AUTOMATIC);
                        timeline().componentInstance.assessmentDueDate.set(assessmentDueDate);
                        await update();
                    }
                };
                const cases = [
                    ['new', true],
                    ['new', false],
                    ['edit', true],
                    ['edit', false],
                    ['import', false],
                ] as const;

                it.each(cases)('returns with the next due date (%s, simple: %s)', async (path, simple) => {
                    await openWithDates(path, simple);
                    await changeDueDate(undefined);
                    await switchModes();
                    await changeDueDate(dueDate.add(1, 'day'));
                    expect(sent(path === 'edit').assessmentDueDate).toEqual(assessmentDueDate.toJSON());
                });

                it.each(cases)('is not saved without a due date and stays in the form (%s, simple: %s)', async (path, simple) => {
                    await openWithDates(path, simple);
                    await changeDueDate(undefined);
                    await switchModes();
                    expect(comp.problems()).toEqual([]);
                    const body = sent(path === 'edit');
                    expect(body.dueDate).toBeUndefined();
                    expect(body.assessmentDueDate).toBeUndefined();
                    expect(comp.programmingExercise.assessmentDueDate).toEqual(assessmentDueDate);
                });

                it.each(cases)('is removed with the manual assessment (%s, simple: %s)', async (path, simple) => {
                    await openWithDates(path, simple);
                    fixture.nativeElement.querySelector('#manualAssessmentEnabled').click();
                    await update();
                    fixture.nativeElement.querySelector('#manualAssessmentEnabled').click();
                    await update();
                    expect(sent()).toMatchObject({ assessmentType: AssessmentType.SEMI_AUTOMATIC, assessmentDueDate: undefined });
                });
            });
        });

        describe('a title that is too short', () => {
            const open = (path: 'new' | 'edit', title: string, simple: boolean) => {
                const exercise = Object.assign(validExercise(), { title, releaseDate: dayjs() }, path === 'edit' ? { id: 42 } : { shortName: undefined });
                return setUp(path, exercise, simple);
            };
            const reasons = () => comp.invalidReasons().map(({ translateKey, translateValues, field }) => [translateKey, translateValues, field?.elementId]);
            const tooShort = ['artemisApp.exercise.form.title.minlength', { min: 3 }, 'field_title'];

            it.each([
                ['new', 'A'],
                ['new', 'AB'],
                ['edit', 'AB'],
            ] as const)('is the only reason in the simple mode (%s, %s)', async (path, title) => {
                await open(path, title, true);
                expect(reasons()).toEqual([tooShort]);
                expect(fixture.nativeElement.querySelector('#field_shortName')).toBeNull();
            });

            it('is the only reason in the simple mode while it is empty', async () => {
                await open('new', '', true);
                expect(reasons()).toEqual([['artemisApp.exercise.form.title.undefined', {}, 'field_title']]);
                comp.selectMode(false);
                await update();
                expect(reasons().map(([, , elementId]) => elementId)).toEqual(['field_title', 'field_shortName']);
            });

            it('is reported next to the short name that the advanced mode shows', async () => {
                await open('new', 'AB', false);
                expect(reasons()).toEqual([tooShort, ['artemisApp.exercise.form.shortName.undefined', {}, 'field_shortName']]);
                comp.exerciseState.patch('title', 'ABC');
                await update();
                expect(reasons()).toEqual([['artemisApp.exercise.form.shortName.undefined', {}, 'field_shortName']]);
            });
        });

        it('starts a new exam exercise with automatic assessment', async () => {
            await setUpExam('new', validExercise());
            expect(comp.programmingExercise.assessmentType).toBe(AssessmentType.AUTOMATIC);
            expect(section('schedule')).toBeUndefined();
            expect(comp.formSections().map(({ title }) => title)).not.toContain(formSectionKey('schedule'));
            expect(section('grading')!.querySelector('#manualAssessmentEnabled')).not.toBeNull();
            expect(fixture.nativeElement.querySelector('[data-testid="plagiarism-fold"]')).toBeNull();
        });

        it('offers the test case visibility and the complaints for an import into an exam', async () => {
            await setUpExam('import', Object.assign(validExercise(), { id: 42, assessmentType: AssessmentType.AUTOMATIC }));
            expect(comp.isExamMode()).toBe(true);
            const complaints = section('grading')!.querySelector<HTMLInputElement>('#allowComplaintsForAutomaticAssessment')!;
            expect(complaints.disabled).toBe(false);
            complaints.click();
            const visibility = section('grading')!.querySelector<HTMLInputElement>('#setTestCaseVisibilityToAfterDueDate-checkbox')!;
            expect(visibility.checked).toBe(true);
            visibility.click();
            await update();
            expect(comp.programmingExercise.allowComplaintsForAutomaticAssessments).toBe(true);
            // Making the tests visible can leak feedback, so it waits for the confirmation.
            expect(visibility.checked).toBe(true);
            expect(comp.importOptions.setTestCaseVisibilityToAfterDueDate).toBe(true);
        });

        it('lists the problem of an exam date between the penalty and the submission policy', async () => {
            await setUpExam('new', validExercise());
            const exercise = comp.programmingExercise;
            exercise.maxPoints = undefined;
            comp.exerciseState.patch('submissionPolicy', { type: SubmissionPolicyType.LOCK_REPOSITORY, submissionLimit: 0 } as LockRepositoryPolicy);
            comp.timelineStatus.set({ valid: false, empty: true, invalidItems: [invalidDueDate] });
            expect(comp.problems().map(({ section, setting }) => [section, setting])).toEqual([
                ['grading', ProgrammingExerciseInputField.POINTS],
                ['grading', ProgrammingExerciseInputField.TIMELINE],
                ['grading', ProgrammingExerciseInputField.SUBMISSION_POLICY],
            ]);
            expect(comp.formSections().at(-1)).toEqual({ title: formSectionKey('grading'), valid: false, empty: true });
        });

        it('has the dates and the manual assessment in the schedule and no option of it in the grading', async () => {
            await setUp('new', validExercise());
            expect(section('schedule')!.querySelector('jhi-timeline')).not.toBeNull();
            expect(section('schedule')!.querySelector('#manualAssessmentEnabled')).not.toBeNull();
            expect(section('schedule')!.querySelector('#releaseTestsWithExampleSolution')).not.toBeNull();
            expect(section('grading')!.querySelector('jhi-programming-exercise-timeline')).toBeNull();
            expect(section('grading')!.querySelector('#field_showTestNamesToStudents')).not.toBeNull();
        });

        it('shows the notice of an exercise group above the dates', async () => {
            const exercise = validExercise();
            exercise.id = 42;
            exercise.exerciseVariantGroup = { id: 7, title: 'Group' };
            await setUp('edit', exercise);
            const notice = fixture.debugElement.query(By.directive(ExerciseGroupDateNoticeComponent));
            expect(section('schedule')!.contains(notice.nativeElement)).toBe(true);
            expect(notice.nativeElement.compareDocumentPosition(timeline().nativeElement) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
            const lock = fixture.debugElement.query(By.directive(ExerciseGroupTimelineLockComponent)).componentInstance as ExerciseGroupTimelineLockComponent;
            const openModal = vi.spyOn(lock, 'openModal').mockImplementation(() => {});
            notice.nativeElement.querySelector('button').click();
            expect(openModal).toHaveBeenCalledOnce();
        });

        // The Build and the Schedule section change the exercise in place, which the exercise input of the Grading section does not signal.
        it('shows the maximum penalty as soon as static code analysis is switched on in the Build section', async () => {
            await setUp('new', validExercise());
            const maxPenalty = () => section('grading')!.querySelector('#field_maxPenalty');
            expect(maxPenalty()).toBeNull();
            fixture.nativeElement.querySelector('#field_staticCodeAnalysisEnabled').click();
            await fixture.whenStable();
            expect(maxPenalty()).not.toBeNull();
        });

        it('follows the manual assessment of the schedule in the grading', async () => {
            const exercise = validExercise();
            exercise.dueDate = dayjs().add(1, 'week');
            exercise.allowComplaintsForAutomaticAssessments = true;
            await setUp('new', exercise);
            const complaints = () => section('grading')!.querySelector('#allowComplaintsForAutomaticAssessment') as HTMLInputElement;
            expect(complaints().checked).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="assessment-instructions-fold"]')).toBeNull();
            section('schedule')!.querySelector<HTMLInputElement>('#manualAssessmentEnabled')!.click();
            await fixture.whenStable();
            expect(comp.programmingExercise.allowComplaintsForAutomaticAssessments).toBe(false);
            expect(complaints().disabled).toBe(true);
            expect(fixture.nativeElement.querySelector('[data-testid="assessment-instructions-fold"]')).not.toBeNull();
        });

        it('turns off continuous checks when switching a programming exercise to team mode in place', async () => {
            await setUp('new', validExercise());
            const plagiarism = comp.exercisePlagiarismComponent()!;
            plagiarism.form.controls.continuousPlagiarismControlEnabled.setValue(true);
            plagiarism.form.controls.similarityThreshold.setValue(-1);
            await update();
            expect(plagiarism.invalidControlNames()).toContain('similarityThreshold');

            comp.programmingExercise.mode = ExerciseMode.TEAM;
            await update();

            expect(comp.programmingExercise.plagiarismDetectionConfig?.continuousPlagiarismControlEnabled).toBe(false);
            expect(plagiarism.invalidControlNames()).toEqual([]);
            expect(fixture.nativeElement.querySelector('[data-testid="plagiarism-control-team-hint"]')).toBeTruthy();
        });

        it('opens the fold of the plagiarism control for a jump to its invalid setting', async () => {
            await setUp('new', validExercise());
            const toggles = () => Array.from(fixture.nativeElement.querySelectorAll('[data-testid="plagiarism-fold"] [aria-expanded]')) as HTMLElement[];
            expect(toggles().map((toggle) => toggle.getAttribute('aria-expanded'))).toEqual(['false']);
            document.body.appendChild(fixture.nativeElement);
            fixture.nativeElement.querySelector('.page-scroll-layout__content').scrollTo = vi.fn();
            expect(scrollToFormField('plagiarism-similarity-threshold')).toBe(true);
            await fixture.whenStable();
            expect(toggles().map((toggle) => toggle.getAttribute('aria-expanded'))).toEqual(['true']);
        });

        it('leads to the assessment instructions each time they cannot be saved, and marks them until they are corrected', async () => {
            vi.spyOn(TestBed.inject(FileService), 'getTemplateFile').mockReturnValue(of('# Template'));
            const accepted = signal(true);
            vi.spyOn(GradingInstructionsDetailsComponent.prototype, 'isTextAccepted').mockImplementation(accepted);
            vi.spyOn(GradingInstructionsDetailsComponent.prototype, 'prepareForSave').mockImplementation(accepted);
            const focusText = vi.spyOn(GradingInstructionsDetailsComponent.prototype, 'focusText').mockReturnValue();
            const saveExercise = vi.spyOn(comp, 'saveExercise').mockReturnValue();
            const exercise = validExercise();
            // An exercise without a release date asks for a confirmation before it is saved.
            exercise.releaseDate = dayjs().add(1, 'day');
            exercise.dueDate = dayjs().add(1, 'week');
            exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
            await setUp('new', exercise);
            document.body.appendChild(fixture.nativeElement);
            const content = fixture.nativeElement.querySelector('.page-scroll-layout__content') as HTMLElement;
            content.scrollTo = vi.fn();
            const trigger = () => fixture.nativeElement.querySelector('[data-testid="assessment-instructions-fold"] [aria-expanded]') as HTMLElement;
            const save = () => (fixture.nativeElement.querySelector('#save-entity') as HTMLElement).click();
            expect(trigger().getAttribute('aria-expanded')).toBe('false');
            expect(invalidSections()).toEqual([]);

            accepted.set(false);
            // The user may close the fold without a correction. The next attempt must lead there again, so the button has to stay usable.
            for (const attempt of [1, 2]) {
                save();
                await update();
                await vi.waitFor(() => expect(focusText).toHaveBeenCalledTimes(attempt));
                expect(content.scrollTo).toHaveBeenCalledTimes(attempt);
                expect(trigger().getAttribute('aria-expanded')).toBe('true');
                expect(trigger().querySelector('.form-fold-summary')!.classList).toContain('text-state-danger');
                expect(invalidSections()).toEqual([formSectionKey('grading')]);
                expect(comp.invalidReasons()).toEqual([]);
                trigger().click();
                await update();
                expect(trigger().getAttribute('aria-expanded')).toBe('false');
            }
            expect(saveExercise).not.toHaveBeenCalled();

            accepted.set(true);
            await update();
            expect(trigger().querySelector('.form-fold-summary')!.classList).not.toContain('text-state-danger');
            expect(invalidSections()).toEqual([]);
            save();
            expect(saveExercise).toHaveBeenCalledOnce();
        });

        it('marks the section as soon as a field turns invalid', async () => {
            await setUp('new', validExercise());
            const navigation = fixture.debugElement.query(By.directive(FormSectionNavigationComponent)).componentInstance as FormSectionNavigationComponent;
            expect(navigation.sections().every((section) => section.valid)).toBe(true);
            const packageName = fixture.nativeElement.querySelector('#field_packageName') as HTMLInputElement;
            packageName.value = 'not valid';
            packageName.dispatchEvent(new Event('input'));
            await fixture.whenStable();
            expect(
                navigation
                    .sections()
                    .filter((section) => !section.valid)
                    .map((section) => section.title),
            ).toEqual([formSectionKey('language')]);
        });
    });

    it('should add a valid Metis section when editing a course exercise while the Metis module is active', () => {
        vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature: string) => feature === MODULE_FEATURE_METIS);
        vi.spyOn(courseService, 'find').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(Utils, 'loadCourseExerciseCategories').mockReturnValue(of([]));
        const programmingExercise = new ProgrammingExercise(undefined, undefined);
        programmingExercise.id = 42;
        programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId, exerciseId: 42 });
        route.url = of([{ path: 'edit' } as UrlSegment]);
        route.data = of({ programmingExercise });

        const getFeaturesStub = vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature');
        getFeaturesStub.mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

        // Renders the real section on a stubbed MetisService, which reports the configuration of exercise 42 as enabled.
        fixture.detectChanges();

        expect(comp.isEdit).toBe(true);
        expect(comp.metisEnabled()).toBe(true);
        expect(comp.isMetisSectionDisplayed()).toBe(true);
        expect(fixture.nativeElement.querySelector('jhi-metis-exercise-settings')).not.toBeNull();
        expect(TestBed.inject(MetisService).config).toHaveBeenCalledWith(42);
        const metisSection = comp.formSections().find((section) => section.title === formSectionKey('comprehension'));
        expect(metisSection?.valid).toBe(true);
        expect(metisSection?.empty).toBe(false);
        expect(comp.invalidReasons().map((reason) => reason.translateKey)).not.toContain('artemisApp.metis.settings.invalid');

        // Breaking the section through its own API (the shortest limit above the longest) must reach the section list and the footer.
        const metisComponent = comp['metisComponent']()!;
        metisComponent['updateConfig']({ minSecondsPerQuestion: 400 });
        fixture.detectChanges();

        expect(comp.formSections().find((section) => section.title === formSectionKey('comprehension'))?.valid).toBe(false);
        expect(comp.invalidReasons()).toContainEqual({
            translateKey: 'artemisApp.metis.settings.invalid',
            translateValues: {},
            field: { labelKey: 'artemisApp.metis.settings.timer.min', elementId: 'metis-min-seconds' },
        });
    });

    it('should leave the Metis section out while creating an exercise', () => {
        vi.spyOn(profileService, 'isModuleFeatureActive').mockImplementation((feature: string) => feature === MODULE_FEATURE_METIS);
        vi.spyOn(courseService, 'find').mockReturnValue(of(new HttpResponse({ body: course })));
        vi.spyOn(Utils, 'loadCourseExerciseCategories').mockReturnValue(of([]));
        const route = TestBed.inject(ActivatedRoute);
        route.params = of({ courseId });
        route.url = of([{ path: 'new' } as UrlSegment]);
        route.data = of({ programmingExercise: new ProgrammingExercise(undefined, undefined) });
        vi.spyOn(programmingExerciseFeatureService, 'getProgrammingLanguageFeature').mockImplementation((language: ProgrammingLanguage) => getProgrammingLanguageFeature(language));

        fixture.detectChanges();

        expect(comp.metisEnabled()).toBe(true);
        expect(comp.isCreate).toBe(true);
        expect(comp.isMetisSectionDisplayed()).toBe(false);
        expect(fixture.nativeElement.querySelector('jhi-metis-exercise-settings')).toBeNull();
        expect(comp.formSections().some((section) => section.title === formSectionKey('comprehension'))).toBe(false);
        expect(TestBed.inject(MetisService).config).not.toHaveBeenCalled();
    });

    it.each([
        ['creating or importing an individual exercise', false, ExerciseMode.INDIVIDUAL, false],
        ['editing an individual exercise', true, ExerciseMode.INDIVIDUAL, true],
        ['editing an exercise without a mode', true, undefined, true],
        ['editing a team exercise', true, ExerciseMode.TEAM, false],
    ])('should decide on the Metis section when %s', (_, isEdit, mode, expected) => {
        comp.metisEnabled.set(true);
        comp.isExamMode.set(false);
        comp.programmingExercise = new ProgrammingExercise(course, undefined);
        comp.programmingExercise.mode = mode;
        comp.isEdit = isEdit;

        expect(comp.isMetisSectionDisplayed()).toBe(expected);
    });

    it('should leave the Metis section out of the form while the Metis module is inactive', () => {
        comp.programmingExercise = new ProgrammingExercise(course, undefined);
        comp.isExamMode.set(false);

        expect(comp.isMetisSectionDisplayed()).toBe(false);
        expect(comp.formSections().some((section) => section.title === formSectionKey('comprehension'))).toBe(false);
    });

    function verifyImport(importedProgrammingExercise: ProgrammingExercise) {
        expect(comp.programmingExercise.projectKey).toBeUndefined();
        expect(comp.programmingExercise.id).toBeUndefined();
        expect(comp.programmingExercise.dueDate).toBeUndefined();
        expect(comp.programmingExercise.releaseDate).toBeUndefined();
        expect(comp.programmingExercise.startDate).toBeUndefined();
        expect(comp.programmingExercise.assessmentDueDate).toBeUndefined();
        expect(comp.programmingExercise.exampleSolutionPublicationDate).toBeUndefined();
        expect(comp.programmingExercise.zipFileForImport?.name).toBe('test.zip');
        expect(comp.programmingExercise.allowComplaintsForAutomaticAssessments).toBe(false);
        expect(comp.programmingExercise.allowOfflineIde).toBe(true);
        expect(comp.programmingExercise.allowOnlineEditor).toBe(true);
        expect(comp.programmingExercise.programmingLanguage).toBe(ProgrammingLanguage.JAVA);
        expect(comp.programmingExercise.projectType).toBe(ProjectType.PLAIN_MAVEN);
        // complaints for automatic assessments should be set to false because we reset all dates and hence they can only be false
        expect(comp.programmingExercise.allowComplaintsForAutomaticAssessments).toBe(false);
        // name and short name should also be imported
        expect(comp.programmingExercise.title).toEqual(importedProgrammingExercise.title);
        expect(comp.programmingExercise.shortName).toEqual(importedProgrammingExercise.shortName);
    }
});

const getProgrammingExerciseForImport = () => {
    const programmingExercise = new ProgrammingExercise(undefined, undefined);
    programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
    programmingExercise.projectType = ProjectType.PLAIN_MAVEN;
    programmingExercise.dueDate = dayjs();
    programmingExercise.releaseDate = dayjs();
    programmingExercise.startDate = dayjs();
    programmingExercise.projectKey = 'projectKey';

    programmingExercise.assessmentDueDate = dayjs();
    programmingExercise.exampleSolutionPublicationDate = dayjs();
    programmingExercise.programmingLanguage = ProgrammingLanguage.JAVA;
    programmingExercise.zipFileForImport = new File([''], 'test.zip');
    programmingExercise.allowOfflineIde = true;
    programmingExercise.allowOnlineEditor = true;
    programmingExercise.allowComplaintsForAutomaticAssessments = true;

    history.pushState({ programmingExerciseForImportFromFile: programmingExercise }, '');

    programmingExercise.shortName = 'shortName';
    programmingExercise.title = 'title';

    return programmingExercise;
};

const getProgrammingLanguageFeature = (programmingLanguage: ProgrammingLanguage) => {
    switch (programmingLanguage) {
        case ProgrammingLanguage.SWIFT:
            return {
                programmingLanguage: ProgrammingLanguage.SWIFT,
                sequentialTestRuns: false,
                staticCodeAnalysis: true,
                plagiarismCheckSupported: false,
                packageNameRequired: true,
                checkoutSolutionRepositoryAllowed: false,
                projectTypes: [ProjectType.PLAIN, ProjectType.XCODE],
                auxiliaryRepositoriesSupported: true,
            } as ProgrammingLanguageFeature;
        case ProgrammingLanguage.JAVA:
            return {
                programmingLanguage: ProgrammingLanguage.JAVA,
                sequentialTestRuns: true,
                staticCodeAnalysis: true,
                plagiarismCheckSupported: true,
                packageNameRequired: true,
                checkoutSolutionRepositoryAllowed: false,
                projectTypes: [ProjectType.PLAIN_MAVEN, ProjectType.MAVEN_MAVEN],
                auxiliaryRepositoriesSupported: true,
            } as ProgrammingLanguageFeature;
        case ProgrammingLanguage.PYTHON:
            return {
                programmingLanguage: ProgrammingLanguage.PYTHON,
                sequentialTestRuns: false,
                staticCodeAnalysis: false,
                plagiarismCheckSupported: true,
                packageNameRequired: false,
                checkoutSolutionRepositoryAllowed: true,
                auxiliaryRepositoriesSupported: true,
            } as ProgrammingLanguageFeature;
        case ProgrammingLanguage.HASKELL:
            return {
                programmingLanguage: ProgrammingLanguage.HASKELL,
                sequentialTestRuns: false,
                staticCodeAnalysis: false,
                plagiarismCheckSupported: false,
                packageNameRequired: false,
                checkoutSolutionRepositoryAllowed: true,
                auxiliaryRepositoriesSupported: true,
            } as ProgrammingLanguageFeature;
        case ProgrammingLanguage.C:
            return {
                programmingLanguage: ProgrammingLanguage.C,
                sequentialTestRuns: false,
                staticCodeAnalysis: true,
                plagiarismCheckSupported: true,
                packageNameRequired: false,
                checkoutSolutionRepositoryAllowed: true,
                projectTypes: [ProjectType.FACT, ProjectType.GCC],
                auxiliaryRepositoriesSupported: true,
            } as ProgrammingLanguageFeature;
        case ProgrammingLanguage.GO:
        case ProgrammingLanguage.DART:
            return {
                programmingLanguage,
                sequentialTestRuns: false,
                staticCodeAnalysis: true,
                plagiarismCheckSupported: true,
                packageNameRequired: true,
                checkoutSolutionRepositoryAllowed: true,
                projectTypes: [],
                auxiliaryRepositoriesSupported: true,
            } as ProgrammingLanguageFeature;
        default:
            throw new Error();
    }
};
