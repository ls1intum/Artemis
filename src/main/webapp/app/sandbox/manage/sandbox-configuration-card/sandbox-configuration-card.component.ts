import { NgTemplateOutlet } from '@angular/common';
import { AccountService } from 'app/core/auth/account.service';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, TemplateRef, computed, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiConfirmDialogComponent, TumAetUiConfirmationService } from '@tumaet/ui-angular/confirm-dialog';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { faRotateRight } from '@fortawesome/free-solid-svg-icons/faRotateRight';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { Observable, merge } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';

import { translationNotFoundMessage } from 'app/core/config/translation.config';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { SandboxApi } from 'app/openapi/api/sandbox-api';
import { SandboxConfiguration, SandboxConfigurationStatusEnum } from 'app/openapi/model/sandbox-configuration';
import { SandboxFrameworkVersions } from 'app/openapi/model/sandbox-framework-versions';
import { SandboxVersionCompatibility } from 'app/openapi/model/sandbox-version-compatibility';
import { ProgrammingExercise, ProgrammingLanguage, ProjectType } from 'app/programming/shared/entities/programming-exercise.model';
import { SandboxPolicyEditorComponent } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.component';
import {
    SandboxCardState,
    SandboxCardStatus,
    SandboxVersionOption,
    TRANSIENT_SANDBOX_STATUSES,
    UNREPAIRABLE_POLICY_FILE_PROBLEMS,
    VERSION_INDEPENDENT_POLICY_FILE_PROBLEMS,
    sandboxProblemMessages,
    toCardState,
} from 'app/sandbox/shared/entities/sandbox-card-state.model';

const ACTIVATE_CONFIRMATION_KEY = 'sandboxActivateConfirmation';
const DEACTIVATE_CONFIRMATION_KEY = 'sandboxDeactivateConfirmation';
const UPGRADE_CONFIRMATION_KEY = 'sandboxUpgradeConfirmation';

/**
 * The sandbox card of an existing Java programming exercise, shown in the advanced mode of its edit form.
 *
 * - The exercise-tests repository is the source of truth. The card reads its configuration, and every change (activate, deactivate, another Ares version,
 *   adding missing test classes) is committed by the server right away, independently of saving the form.
 * - A single {@link SandboxCardStatus} drives every visual (tint, pill, toggle, sync line, warning), so the card never shows two contradictory states.
 * - Creating an exercise uses the template's setup and an import keeps the setup of its source, so the card is not part of those forms.
 */
@Component({
    selector: 'jhi-sandbox-configuration-card',
    templateUrl: './sandbox-configuration-card.component.html',
    styleUrl: './sandbox-configuration-card.component.css',
    providers: [TumAetUiConfirmationService],
    imports: [
        FormsModule,
        NgTemplateOutlet,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiToggleSwitchComponent,
        TumAetUiSelectComponent,
        TumAetUiMessageComponent,
        TumAetUiTooltipDirective,
        TumAetUiButtonDirective,
        TumAetUiConfirmDialogComponent,
        FaIconComponent,
        SandboxPolicyEditorComponent,
    ],
})
export class SandboxConfigurationCardComponent {
    private readonly sandboxApi = inject(SandboxApi);
    private readonly accountService = inject(AccountService);
    private readonly translateService = inject(TranslateService);
    private readonly confirmationService = inject(TumAetUiConfirmationService);

    /** Changes when the language or its translations change, so the version labels, which are translated in code, follow the language of the navbar. */
    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));

    protected readonly SandboxCardStatus = SandboxCardStatus;
    protected readonly ACTIVATE_CONFIRMATION_KEY = ACTIVATE_CONFIRMATION_KEY;
    protected readonly DEACTIVATE_CONFIRMATION_KEY = DEACTIVATE_CONFIRMATION_KEY;
    protected readonly UPGRADE_CONFIRMATION_KEY = UPGRADE_CONFIRMATION_KEY;
    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly faRotateRight = faRotateRight;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleInfo = faCircleInfo;

    /** The exercise whose tests repository the card shows and changes; it must have been saved. */
    readonly programmingExercise = input.required<ProgrammingExercise>();

    /**
     * Whether the edit form shows the card. The simple mode hides the card instead of removing it, so a change that is still running settles in it. The
     * tests repository can change while the card is hidden, so it loads the configuration again when it is shown again, as a new card would.
     */
    readonly visible = input(true);

    /** Only Java templates integrate Ares, and the black-box template runs its tests without it, so the card is shown for the other Java exercises only. */
    readonly isAvailable = computed(() => {
        const exercise = this.programmingExercise();
        return exercise.id !== undefined && exercise.programmingLanguage === ProgrammingLanguage.JAVA && exercise.projectType !== ProjectType.MAVEN_BLACKBOX;
    });

    /** The versions the server offers, or undefined while they load (or if loading failed). */
    readonly versions = signal<SandboxFrameworkVersions | undefined>(undefined);
    /** True when loading the versions failed, so the card offers to load them again instead of leaving the select without options. */
    readonly versionsLoadFailed = signal(false);
    /** The Ares versions an instructor can pin, newest first. */
    readonly selectableVersions = computed(() => this.versions()?.selectableVersions ?? []);
    /** The newest selectable version, labeled "(latest)". */
    readonly latestVersion = computed(() => this.selectableVersions()[0]);
    /**
     * The version an activation pins if the exercise pins none it can activate with: the version the template of its project type starts with, or the
     * newest one it can activate with, because the server refuses to pin an unsupported version or one that does not accept the policy files.
     */
    private readonly defaultVersion = computed(() => {
        const templateVersions = this.versions()?.templateVersions ?? {};
        const projectType = this.programmingExercise().projectType;
        const templateVersion = (projectType ? templateVersions[projectType] : undefined) ?? Object.values(templateVersions)[0];
        return templateVersion && this.canActivateWith(templateVersion) ? templateVersion : this.selectableVersions().find((version) => this.canActivateWith(version));
    });

    /** Whether each selectable version accepts the policy files of the exercise, by version; empty if the server checked no policy file. */
    private readonly versionCompatibilities = computed(
        () =>
            new Map<string, SandboxVersionCompatibility>(
                (this.state().versionCompatibilities ?? []).map((compatibility) => [compatibility.version ?? '', compatibility] as [string, SandboxVersionCompatibility]),
            ),
    );

    /** The selectable versions that do not accept the policy files, with what they do not accept. The server refuses to pin them. */
    readonly incompatibleVersions = computed(() =>
        [...this.versionCompatibilities().values()]
            .filter((compatibility) => compatibility.verdict === 'INCOMPATIBLE')
            .map((compatibility) => ({ version: compatibility.version ?? '', details: (compatibility.incompatibilities ?? []).join('; ') })),
    );

    /**
     * Dropdown options: the selectable versions, plus the version the exercise currently pins if it is no longer selectable. While the versions are unknown,
     * only the pinned version is shown, without calling it unsupported.
     */
    readonly frameworkVersions = computed<SandboxVersionOption[]>(() => {
        this.translationChanges();
        const current = this.state().frameworkVersion;
        if (this.versions() === undefined) {
            return current ? [{ version: current, label: current }] : [];
        }
        const selectable = this.selectableVersions();
        const options: SandboxVersionOption[] = selectable.map((version) => {
            const suffixes: string[] = [];
            if (version === this.latestVersion()) {
                suffixes.push(this.translateService.instant('artemisApp.sandbox.latestSuffix'));
            }
            const verdict = this.versionCompatibilities().get(version)?.verdict;
            if (verdict === 'INCOMPATIBLE') {
                suffixes.push(this.translateService.instant('artemisApp.sandbox.incompatibleSuffix'));
            } else if (verdict === 'UNVERIFIED') {
                suffixes.push(this.translateService.instant('artemisApp.sandbox.unverifiedSuffix'));
            }
            return { version, label: [version, ...suffixes].join(' '), incompatible: verdict === 'INCOMPATIBLE' };
        });
        if (current && !selectable.includes(current)) {
            options.push({ version: current, label: `${current} ${this.translateService.instant('artemisApp.sandbox.noLongerSupportedSuffix')}` });
        }
        return options;
    });

    /** The one source of truth of the card: the state of the tests repository plus the transient client states. Every value below derives from it. */
    readonly state = signal<SandboxCardState>({ status: SandboxCardStatus.CONFIGURED });
    readonly status = computed(() => this.state().status);

    /** Whether the last settled state was active, so an ERROR (which can follow an activation or a deactivation) shows the toggle in the right position. */
    private readonly lastSettledActive = signal(true);
    /** Whether the tests repository was active when the card last read it, so a failed change of an active sandbox still shows what it needs. */
    protected readonly repositoryActive = this.lastSettledActive.asReadonly();
    /** True while the activation confirmation is open, so the toggle shows the requested position until the instructor decides. */
    private readonly activationPending = signal(false);
    /** True while the deactivation confirmation is open, so the toggle shows the requested position until the instructor decides. */
    private readonly deactivationPending = signal(false);
    /** What activating switches on, shown below the confirmation text. */
    private readonly activationDetails = viewChild('activationDetails', { read: TemplateRef });
    /** What deactivating switches off, shown below the confirmation text. */
    private readonly deactivationDetails = viewChild('deactivationDetails', { read: TemplateRef });
    /** What to check before the exercise moves to a newer Ares version, shown below the confirmation text. */
    private readonly upgradeDetails = viewChild('upgradeDetails', { read: TemplateRef });
    /** True while the confirmation of a move to a newer Ares version is open. */
    private readonly upgradePending = signal(false);
    /** True when loading the configuration failed, so the card shows a load error and Retry instead of a misleading INACTIVE state. */
    readonly loadFailed = signal(false);
    /** True while the configuration loads. Keeps the controls disabled until it settles, so an early toggle cannot be overwritten by a late load. */
    readonly loading = signal(false);
    /** True after a change failed until it or another one runs, so Retry can re-run it, also when the card fell back to MISCONFIGURED. */
    readonly hasFailedOperation = signal(false);
    /** True after an activation failed, e.g. because the pinned version does not accept the restored policy, so another version can be activated instead. */
    private readonly failedActivation = signal(false);
    /** The version picked in the select while the activation confirmation for it is open, so the select shows it until the instructor decides. */
    private readonly pendingVersion = signal<string | undefined>(undefined);
    /** The version the select shows: the one awaiting confirmation, otherwise the one the card state pins. */
    readonly selectedVersion = computed(() => this.pendingVersion() ?? this.state().frameworkVersion);
    /** What to check before the exercise moves to the version awaiting confirmation, or else to the version an activation pins. */
    protected readonly pendingUpgradeNotes = computed(() => this.upgradeNotesFor(this.pendingVersion() ?? this.activationVersion()));

    readonly isActive = computed(() => this.status() === SandboxCardStatus.CONFIGURED);
    /** The configuration the card last settled on, which the policy editor below it follows; undefined until it is loaded. */
    readonly configuration = signal<SandboxConfiguration | undefined>(undefined);
    /** True while the policy editor saves the policies, which change the tests repository as well, so the card changes nothing meanwhile. */
    readonly policySaving = signal(false);
    /**
     * Loading, a change in flight or a save of the policy editor: the spinner shows and the controls are locked, so nothing acts on a state that is not
     * loaded or settled yet.
     */
    readonly isBusy = computed(() => this.loading() || TRANSIENT_SANDBOX_STATUSES.has(this.status()) || this.policySaving());
    /**
     * The last configured configuration while the sandbox is no longer configured, e.g. after someone deactivated it, but the policy editor still has unsaved
     * changes: the editor stays, locked, with the policies it was editing, until the instructor discards them.
     */
    private readonly keptDraftConfiguration = signal<SandboxConfiguration | undefined>(undefined);
    /** Whether the policy editor stays only to keep its unsaved changes, see {@link keptDraftConfiguration}. */
    readonly keepsPolicyDraft = computed(() => this.keptDraftConfiguration() !== undefined);
    /** The configuration the policy editor follows: the one the card settled on, or the last configured one while it keeps a draft. */
    readonly editorConfiguration = computed(() => this.keptDraftConfiguration() ?? this.configuration());
    /**
     * The policy editor is shown while the configuration the card last settled on is configured. It stays during a change or a load of the card, which only
     * lock it, so its unsaved changes survive them; its own saves lock the card, see {@link policySaving}. It also stays while it keeps a draft.
     */
    /** Whether the user may save policies, which editors and instructors of the course may, like they may change the rest of the card. */
    readonly mayEditPolicies = computed(() => this.accountService.isAtLeastEditorForExercise(this.programmingExercise()));
    readonly showPolicyEditor = computed(() => this.mayEditPolicies() && (this.configuration()?.status === SandboxConfigurationStatusEnum.Configured || this.keepsPolicyDraft()));
    private readonly policyEditor = viewChild(SandboxPolicyEditorComponent);
    /** Whether the policy editor has unsaved changes. They are saved apart from the exercise, so the exercise page asks before it is left. */
    readonly hasUnsavedPolicyChanges = computed(() => (this.policyEditor()?.totalChanges() ?? 0) > 0);
    readonly isUnsupported = computed(() => this.status() === SandboxCardStatus.UNSUPPORTED);
    readonly isMisconfigured = computed(() => this.status() === SandboxCardStatus.MISCONFIGURED);
    /** The on/off switch is replaced by the reasons (UNSUPPORTED) or by Repair and Deactivate (MISCONFIGURED). */
    readonly showToggle = computed(() => !this.isUnsupported() && !this.isMisconfigured());
    readonly showVersionSelect = computed(() => !this.isUnsupported());
    /**
     * The version select is locked while a change is in flight, while the versions are unknown, in ERROR (Retry re-runs the failed change with its own
     * version, so a version picked now would not be what happens), while the sandbox is inactive (only an active sandbox pins a version), and while a
     * policy file has a problem that no version resolves, because picking a version activates with it, which the server rejects for the same file. It is
     * also locked while the policy editor has unsaved changes: they are based on the policies of the pinned version, so after a change of the version the
     * server would refuse to save them. After a failed activation, it stays open: picking a version activates with that version instead, and pins it only if
     * the activation succeeds.
     */
    readonly isVersionSelectDisabled = computed(
        () =>
            this.isBusy() ||
            this.versions() === undefined ||
            (this.status() === SandboxCardStatus.ERROR && !this.failedActivation()) ||
            this.status() === SandboxCardStatus.INACTIVE ||
            this.frameworkVersions().length === 0 ||
            this.hasVersionIndependentProblem() ||
            this.hasUnsavedPolicyChanges(),
    );
    /**
     * The version an activation or Repair pins. The pinned version is kept while it accepts the policy files and, once the versions are known, is
     * selectable; while they are unknown, the server validates the rest. Otherwise the default version is used. Undefined if no version can be activated.
     */
    readonly activationVersion = computed(() => {
        const current = this.state().frameworkVersion;
        if (current && (this.versions() === undefined ? !this.isIncompatibleVersion(current) : this.canActivateWith(current))) {
            return current;
        }
        return this.defaultVersion();
    });
    /** The switch is locked while busy, and while it is off and no version can be activated, so it never shows an activation that did not start. */
    readonly isToggleDisabled = computed(() => this.isBusy() || (!this.isToggleOn() && !this.activationVersion()));
    /** The toggle is on whenever the sandbox is on or being turned on, and on ERROR it shows the last settled state. */
    readonly isToggleOn = computed(() => {
        if (this.activationPending()) {
            return true;
        }
        if (this.deactivationPending()) {
            return false;
        }
        const status = this.status();
        if (status === SandboxCardStatus.ERROR) {
            return this.lastSettledActive();
        }
        return status === SandboxCardStatus.CONFIGURED || status === SandboxCardStatus.GENERATING;
    });

    /** Lowercase status name, which keys the state-based CSS class (sf-card--configured, etc.) and the pill label. */
    readonly statusVariant = computed(() => (this.loading() ? 'loading' : this.status().toLowerCase()));
    /** Why the sandbox is MISCONFIGURED or UNSUPPORTED, one translatable message per broken policy file or reason. */
    readonly problemMessages = computed(() => sandboxProblemMessages(this.state()));
    /** Whether a broken policy file exists that no version resolves, see {@link VERSION_INDEPENDENT_POLICY_FILE_PROBLEMS}. */
    private readonly hasVersionIndependentProblem = computed(() =>
        (this.state().policyFiles ?? []).some((file) => file.problem !== undefined && VERSION_INDEPENDENT_POLICY_FILE_PROBLEMS.has(file.problem)),
    );
    /** Whether a broken policy file exists that activating cannot repair, so Repair is disabled. */
    readonly hasUnrepairableProblem = computed(() =>
        (this.state().policyFiles ?? []).some((file) => file.problem !== undefined && UNREPAIRABLE_POLICY_FILE_PROBLEMS.has(file.problem)),
    );
    /** Whether a broken policy file kept the server from checking which versions accept the policy, so no version can be ruled out yet. */
    readonly versionsUncheckedForPolicyProblem = computed(() => this.isMisconfigured() && this.problemMessages().length > 0 && !(this.state().versionCompatibilities ?? []).length);
    /** The test classes an active policy file does not list; Ares treats them like student code. */
    readonly missingTestClasses = computed(() => (this.state().policyFiles ?? []).flatMap((file) => file.missingTestClasses ?? []));
    /** The missing test classes as the list the message names. */
    readonly missingTestClassesText = computed(() => this.missingTestClasses().join(', '));
    /** The policy files whose list of test classes could not be located, so they were not checked. */
    readonly uncheckedPolicyFiles = computed(() =>
        (this.state().policyFiles ?? []).filter((file) => file.problem === 'TEST_CLASS_LIST_NOT_FOUND').map((file) => file.policyPath ?? ''),
    );

    /** The last change started, so {@link onRetry} can re-run exactly what failed, for the exercise it changes. */
    private pendingOperation?: { visit: number; transientPatch: Partial<SandboxCardState>; run: () => Observable<SandboxConfiguration>; activation: boolean };
    /** The exercise whose configuration the card shows. */
    private loadedExerciseId?: number;
    /**
     * Counts the exercises the card has shown, including a return to an earlier one (A, B, A), so a late response of an earlier visit is discarded even if
     * it is for the same exercise.
     */
    private visit = 0;
    /** Counts the loads of the configuration, so a late load never overwrites a newer one. */
    private loadCount = 0;
    /**
     * Counts the changes of the shown exercise that started or completed, so a load that began before a change started or completed never overwrites the
     * state the change committed.
     */
    private operationCount = 0;
    /** Whether the card was visible when {@link visible} last changed, so it reloads only when it is shown again. */
    private wasVisible = true;
    /**
     * Whether the failed change was committed and only its processing failed, e.g. because the builds could not start. Reading the repository then shows
     * the change but does not start the builds, so a load keeps the failure and its Retry.
     */
    private failedAfterCommit = false;
    /** Whether the policy editor asked to read the configuration again while a change of the card ran; the change or its reconciliation read does so. */
    private policyRefreshPending = false;
    /** The number of the change of the card whose failure the card shows, so a processed policy save retires only a failure from before it started. */
    private failedOperation?: number;
    /** The number of changes of the card when the running policy save started. */
    private operationsAtPolicySave = 0;
    /**
     * Whether the failed change left open what the server did, e.g. because its answer was lost: it may be committed, and another editor may have changed
     * the sandbox since. Retry then only reads the repository again, so the instructor decides anew, with its confirmation, whether to change it.
     */
    private outcomeUnknown = false;
    /**
     * Whether a change was committed but its builds have not started yet. It outlasts a later change that the server refuses before committing anything, e.g.
     * while the exercise is saved, so that Retry still starts the builds instead of the refused change. A change that succeeds runs the builds of the head,
     * which contains the committed change, and so ends it.
     */
    private buildsPending = false;

    constructor() {
        // An editor that is removed while it saves, e.g. because a reload found the sandbox no longer configured, never reports the end of its save, so the
        // card no longer waits for it.
        effect(() => {
            if (this.policyEditor() === undefined) {
                untracked(() => this.policySaving.set(false));
            }
        });
        // The route can reuse this card for another exercise. Drop everything that belongs to the previous one, including a failed change that Retry
        // would re-run, and load the configuration and the versions of the new one. A hidden card (another language, the black-box template) reads nothing,
        // but it still drops the previous exercise, so a return to that one (A, B, A) starts afresh.
        effect(() => {
            const exerciseId = this.programmingExercise().id;
            const available = this.isAvailable();
            untracked(() => {
                if (!available || exerciseId === undefined) {
                    this.leaveExercise();
                } else if (exerciseId !== this.loadedExerciseId) {
                    this.switchToExercise(exerciseId);
                }
            });
        });
        effect(() => {
            const visible = this.visible();
            untracked(() => {
                if (visible && !this.wasVisible) {
                    this.reloadWhenVisibleAgain();
                }
                this.wasVisible = visible;
            });
        });
    }

    /**
     * Loads the configuration of the shown exercise again, and the versions if loading them failed. A change that is still running keeps the card as it
     * is: it settles the card when it completes.
     */
    private reloadWhenVisibleAgain(): void {
        const exerciseId = this.loadedExerciseId;
        if (exerciseId === undefined || exerciseId !== this.programmingExercise().id || this.isOperationRunning()) {
            return;
        }
        this.loadConfiguration(exerciseId);
        if (this.versionsLoadFailed()) {
            this.loadVersions(exerciseId);
        }
    }

    private switchToExercise(exerciseId: number): void {
        this.closeConfirmations();
        this.visit++;
        this.pendingOperation = undefined;
        this.hasFailedOperation.set(false);
        this.failedActivation.set(false);
        this.failedAfterCommit = false;
        this.outcomeUnknown = false;
        this.buildsPending = false;
        this.state.set({ status: SandboxCardStatus.CONFIGURED });
        this.lastSettledActive.set(true);
        // The policies of the previous exercise, with their unsaved changes, are not shown for this one.
        this.configuration.set(undefined);
        this.keptDraftConfiguration.set(undefined);
        this.loadVersions(exerciseId);
        this.loadConfiguration(exerciseId);
    }

    /**
     * The card is hidden for an exercise it does not support. Drops the previous exercise like {@link switchToExercise}, so its open confirmation and late
     * responses cannot act on it, and a return to it loads it again.
     */
    private leaveExercise(): void {
        if (this.loadedExerciseId === undefined) {
            return;
        }
        this.closeConfirmations();
        this.visit++;
        this.pendingOperation = undefined;
        this.loadedExerciseId = undefined;
    }

    /** A confirmation that is still open belongs to the previous exercise. */
    private closeConfirmations(): void {
        if (this.activationPending()) {
            this.confirmationService.close(ACTIVATE_CONFIRMATION_KEY);
            this.activationPending.set(false);
            this.pendingVersion.set(undefined);
        }
        if (this.deactivationPending()) {
            this.confirmationService.close(DEACTIVATE_CONFIRMATION_KEY);
            this.deactivationPending.set(false);
        }
        if (this.upgradePending()) {
            this.confirmationService.close(UPGRADE_CONFIRMATION_KEY);
            this.upgradePending.set(false);
            this.pendingVersion.set(undefined);
        }
    }

    /** Whether a change of the shown exercise is still running. A failed change stays in {@link pendingOperation} only so that Retry can re-run it. */
    private isOperationRunning(): boolean {
        return this.pendingOperation !== undefined && !this.hasFailedOperation();
    }

    private loadVersions(exerciseId: number): void {
        this.versions.set(undefined);
        this.versionsLoadFailed.set(false);
        const visit = this.visit;
        this.sandboxApi.getFrameworkVersions(exerciseId).subscribe({
            next: (versions) => {
                if (visit === this.visit) {
                    this.versions.set(versions);
                }
            },
            // Without versions the select stays disabled and the card offers to load them again; activating still works with the version the exercise pins.
            error: () => {
                if (visit === this.visit) {
                    this.versionsLoadFailed.set(true);
                }
            },
        });
    }

    /** Retry loading the versions after a load failure. */
    retryLoadVersions(): void {
        const exerciseId = this.programmingExercise().id;
        if (exerciseId !== undefined) {
            this.loadVersions(exerciseId);
        }
    }

    /** Loads the configuration; a failure shows a load error instead of a misleading INACTIVE state. */
    private loadConfiguration(exerciseId: number): void {
        this.loadedExerciseId = exerciseId;
        const load = ++this.loadCount;
        const operationsBefore = this.operationCount;
        this.loadFailed.set(false);
        this.loading.set(true);
        this.sandboxApi.getConfiguration(exerciseId).subscribe({
            next: (configuration) => {
                if (load !== this.loadCount) {
                    return;
                }
                this.loading.set(false);
                // A change that is still running, or that started or completed while the configuration was still loading, owns the state now; a late
                // load must not overwrite its result with the state from before it.
                if (this.isOperationRunning() || this.operationCount !== operationsBefore) {
                    return;
                }
                // A change that was committed but whose builds did not start keeps its failure and Retry: this load shows the repository, but reading it
                // does not start the builds.
                if (this.hasFailedOperation() && this.failedAfterCommit) {
                    this.reconcileAfterFailure(configuration);
                    return;
                }
                // Any other failed change kept only for Retry does not: this load read the repository after the change failed, e.g. after a fix
                // through Git, so the repository as it is now replaces the failure.
                this.pendingOperation = undefined;
                this.hasFailedOperation.set(false);
                this.failedActivation.set(false);
                this.failedAfterCommit = false;
                this.outcomeUnknown = false;
                this.settle(configuration);
            },
            error: () => {
                if (load !== this.loadCount) {
                    return;
                }
                this.loading.set(false);
                // A change that is still running, or that started or completed while the configuration was loading, owns the card; its result stays
                // shown instead of the load error.
                if (this.isOperationRunning() || this.operationCount !== operationsBefore) {
                    return;
                }
                this.loadFailed.set(true);
            },
        });
    }

    /** Retry loading the configuration after a load failure. */
    retryLoadConfiguration(): void {
        const exerciseId = this.programmingExercise().id;
        if (exerciseId !== undefined) {
            this.loadConfiguration(exerciseId);
        }
    }

    /** Switching the sandbox on: activates it after confirmation and settles to the state the server committed. */
    onActivate(): void {
        this.confirmActivation();
    }

    /** CONFIGURED: adds the test classes that point to a policy file but are missing from it, so Ares does not treat them like student code. */
    onAddMissingTestClasses(): void {
        const exerciseId = this.programmingExercise().id;
        // Adding test classes rewrites the policy files, after which the server would refuse to save the unsaved policy changes.
        if (exerciseId !== undefined && !this.hasUnsavedPolicyChanges()) {
            this.runOperation({ status: SandboxCardStatus.GENERATING }, () => this.sandboxApi.addMissingTestClasses(exerciseId));
        }
    }

    /** MISCONFIGURED: activating again writes the missing policy files with the selected version, after confirming what a newer version needs. */
    onRepair(): void {
        const exerciseId = this.programmingExercise().id;
        const version = this.activationVersion();
        if (exerciseId !== undefined && version) {
            // The confirmation names this version, so accepting it activates exactly this version, even if the card read another state meanwhile.
            this.confirmUpgrade(version, () => this.runActivation(exerciseId, version));
        }
    }

    /** Switching the sandbox off, or Deactivate in MISCONFIGURED: switches the policies off after confirmation. */
    onDeactivate(): void {
        this.confirmDeactivation();
    }

    /** An active exercise pins the new version right away; a misconfigured one is repaired with it; after a failed activation, it is activated with it. */
    onFrameworkVersionChanged(version: unknown): void {
        const newVersion = String(version);
        const exerciseId = this.programmingExercise().id;
        // Only selectable versions can be pinned. A version that does not accept the policy files is listed so the instructor sees why, but the select does
        // not let it be chosen and the server would refuse it; this check only guards a programmatic call.
        if (exerciseId === undefined || !this.selectableVersions().includes(newVersion) || this.isIncompatibleVersion(newVersion) || this.hasUnsavedPolicyChanges()) {
            return;
        }
        if (this.isMisconfigured()) {
            // Repairing activates with the chosen version, which checks the policy against that version: a policy that only the pinned version refuses
            // becomes usable, and Repair may be disabled exactly then, so a version picked here must not stay a local, unsaved choice.
            this.confirmUpgrade(newVersion, () => this.runActivation(exerciseId, newVersion));
        } else if (this.status() === SandboxCardStatus.ERROR && this.failedActivation()) {
            // The failed activation left the repository unchanged, so the sandbox is still off: activating with the chosen version turns it on, which the
            // instructor confirms like the switch. The server pins the chosen version only if the activation succeeds.
            this.confirmActivation(newVersion);
        } else if (this.isActive()) {
            this.confirmUpgrade(newVersion, () =>
                this.runOperation({ status: SandboxCardStatus.GENERATING, frameworkVersion: newVersion }, () =>
                    this.sandboxApi.updateFrameworkVersion(exerciseId, { frameworkVersion: newVersion }),
                ),
            );
        }
    }

    /**
     * @param version an Ares version
     * @returns what to check before the exercise moves to it from the pinned version, as the server reports it; empty for an older version or without notes
     */
    private upgradeNotesFor(version: string | undefined): string[] {
        return version ? (this.state().upgradeNotes?.[version] ?? []) : [];
    }

    /**
     * A newer Ares version may need changes to the policies, e.g. a permission it no longer grants implicitly. Before the exercise moves to a version with
     * such notes, the instructor confirms them; cancelling leaves everything as it was and the select shows the pinned version again. Without notes, the
     * change runs right away. The activation confirmation shows the notes itself, so it does not ask twice.
     *
     * @param version the version the exercise moves to
     * @param proceed the change that moves it
     */
    private confirmUpgrade(version: string, proceed: () => void): void {
        if (this.upgradeNotesFor(version).length === 0) {
            proceed();
            return;
        }
        const visit = this.visit;
        this.upgradePending.set(true);
        this.pendingVersion.set(version);
        this.confirmationService.confirm({
            key: UPGRADE_CONFIRMATION_KEY,
            header: this.translateService.instant('artemisApp.sandbox.upgradeConfirmation.header', { version }),
            message: this.translateService.instant('artemisApp.sandbox.upgradeConfirmation.message'),
            details: this.upgradeDetails(),
            acceptLabel: this.translateService.instant('artemisApp.sandbox.upgradeConfirmation.confirm'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptSeverity: 'warn',
            accept: () => {
                this.upgradePending.set(false);
                this.pendingVersion.set(undefined);
                // The card may have been reused for another exercise while the confirmation was open; never change the new one unasked.
                if (visit === this.visit) {
                    proceed();
                }
            },
            reject: () => {
                this.upgradePending.set(false);
                this.pendingVersion.set(undefined);
            },
        });
    }

    /**
     * Retry after an ERROR: re-run whichever change failed (activation, deactivation, a version change or adding test classes). A change that was saved and
     * only failed to start its builds is not run again, since another editor may have changed the sandbox since, which the change would undo; only its
     * builds are started. A change whose outcome is unknown is not run again either: Retry reads the repository, from which the instructor decides anew.
     */
    onRetry(): void {
        const pending = this.pendingOperation;
        if (pending?.visit !== this.visit) {
            return;
        }
        const exerciseId = this.loadedExerciseId;
        if (this.outcomeUnknown && exerciseId !== undefined) {
            // The change may be committed, and another editor may have changed the sandbox since, so it is not sent again: the card shows the repository as
            // it is, and the instructor changes it from there, which asks for confirmation again.
            this.pendingOperation = undefined;
            this.hasFailedOperation.set(false);
            this.failedActivation.set(false);
            this.failedAfterCommit = false;
            this.outcomeUnknown = false;
            this.loadConfiguration(exerciseId);
            return;
        }
        if (this.failedAfterCommit && exerciseId !== undefined) {
            this.runOperation(pending.transientPatch, () => this.sandboxApi.resumeProcessing(exerciseId), pending.activation, true);
            return;
        }
        if (this.retryLockedByPolicyDraft()) {
            return;
        }
        this.runOperation(pending.transientPatch, pending.run, pending.activation);
    }

    /**
     * Whether Retry waits until the unsaved policy changes are saved or discarded: running the failed change again, e.g. a version change, commits to the
     * policies the draft is based on, after which the server would refuse to save it. Retry that only starts the builds of a saved change commits nothing.
     */
    protected retryLockedByPolicyDraft(): boolean {
        return this.hasUnsavedPolicyChanges() && !this.failedAfterCommit;
    }

    /** Whether an activation can pin the version: it is selectable and does not refuse the policy files. */
    private canActivateWith(version: string): boolean {
        return this.selectableVersions().includes(version) && !this.isIncompatibleVersion(version);
    }

    private activate(): void {
        const exerciseId = this.programmingExercise().id;
        const version = this.activationVersion();
        if (exerciseId === undefined || !version) {
            return;
        }
        this.runActivation(exerciseId, version);
    }

    private runActivation(exerciseId: number, version: string): void {
        this.runOperation({ status: SandboxCardStatus.GENERATING, frameworkVersion: version }, () => this.sandboxApi.activate(exerciseId, { frameworkVersion: version }), true);
    }

    /**
     * Activating commits to the tests repository and runs the builds again, so the instructor confirms it; cancelling leaves everything as it was. Without a
     * chosen version, the version is taken when the instructor confirms, by the same rules as Repair.
     *
     * @param version the version picked in the select after a failed activation; the select shows it until the instructor decides
     */
    private confirmActivation(version?: string): void {
        const exerciseId = this.programmingExercise().id;
        if (exerciseId === undefined || !(version ?? this.activationVersion())) {
            return;
        }
        const visit = this.visit;
        this.activationPending.set(true);
        this.pendingVersion.set(version);
        this.confirmationService.confirm({
            key: ACTIVATE_CONFIRMATION_KEY,
            header: this.translateService.instant('artemisApp.sandbox.activateConfirmation.header'),
            message: this.translateService.instant('artemisApp.sandbox.activateConfirmation.message'),
            details: this.activationDetails(),
            acceptLabel: this.translateService.instant('artemisApp.sandbox.activateConfirmation.confirm'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptSeverity: 'success',
            accept: () => {
                this.activationPending.set(false);
                this.pendingVersion.set(undefined);
                // The card may have been reused for another exercise while the confirmation was open; never activate the new one unasked.
                if (visit !== this.visit) {
                    return;
                }
                if (version) {
                    this.runActivation(exerciseId, version);
                } else {
                    this.activate();
                }
            },
            reject: () => {
                this.activationPending.set(false);
                this.pendingVersion.set(undefined);
            },
        });
    }

    /** Deactivating commits to the tests repository and runs the builds again, so the instructor confirms it; cancelling leaves everything as it was. */
    private confirmDeactivation(): void {
        const exerciseId = this.programmingExercise().id;
        if (exerciseId === undefined) {
            return;
        }
        const visit = this.visit;
        this.deactivationPending.set(true);
        this.confirmationService.confirm({
            key: DEACTIVATE_CONFIRMATION_KEY,
            header: this.translateService.instant('artemisApp.sandbox.deactivateConfirmation.header'),
            message: this.translateService.instant('artemisApp.sandbox.deactivateConfirmation.message'),
            details: this.deactivationDetails(),
            acceptLabel: this.translateService.instant('artemisApp.sandbox.deactivateConfirmation.confirm'),
            rejectLabel: this.translateService.instant('entity.action.cancel'),
            acceptSeverity: 'danger',
            accept: () => {
                this.deactivationPending.set(false);
                // The card may have been reused for another exercise while the confirmation was open; never deactivate the previous one.
                if (visit !== this.visit) {
                    return;
                }
                this.runOperation({ status: SandboxCardStatus.DELETING }, () => this.sandboxApi.deactivate(exerciseId));
            },
            reject: () => this.deactivationPending.set(false),
        });
    }

    /**
     * The single place the card sends a change: show the transient state immediately, then settle to the returned configuration on success, or drop to
     * ERROR on failure, keeping the failed change so Retry re-runs exactly it. A failed change of a MISCONFIGURED exercise leaves it misconfigured, so Repair
     * and Deactivate stay available. Retry is offered too: the server may have pushed a repair with another version before it failed, which Repair, with the
     * restored version, would change again. On failure, the card shows the version pinned before the change and then the version the repository pins,
     * because a change can fail after its commit, e.g. when the builds cannot start.
     */
    private runOperation(transientPatch: Partial<SandboxCardState>, run: () => Observable<SandboxConfiguration>, activation = false, resume = false): void {
        const visit = this.visit;
        const exerciseId = this.loadedExerciseId;
        this.operationCount++;
        const statusOnFailure = this.isMisconfigured() ? SandboxCardStatus.MISCONFIGURED : SandboxCardStatus.ERROR;
        const versionBefore = this.state().frameworkVersion;
        this.pendingOperation = { visit, transientPatch, run, activation };
        this.hasFailedOperation.set(false);
        this.failedActivation.set(false);
        // A resume of the builds of a committed change stays a resume until it succeeds: the change is in the repository, whatever stopped the resume.
        this.failedAfterCommit = resume;
        this.outcomeUnknown = false;
        this.patchState(cloneWith(transientPatch, { errorDetail: undefined }));
        run().subscribe({
            next: (configuration) => {
                // The card was reused for another exercise while this ran; its state belongs to that visit now.
                if (visit !== this.visit) {
                    this.reloadIfShownAgain(exerciseId);
                    return;
                }
                this.operationCount++;
                this.pendingOperation = undefined;
                this.policyRefreshPending = false;
                this.buildsPending = false;
                this.settle(configuration);
            },
            error: (error: unknown) => {
                if (visit !== this.visit) {
                    this.reloadIfShownAgain(exerciseId);
                    return;
                }
                const operation = ++this.operationCount;
                this.failedOperation = operation;
                // A resume only starts the builds of a committed change, so repeating it changes nothing that another editor may have changed since. The same
                // holds while an earlier committed change still waits for its builds: Retry resumes them, which builds whatever the head holds now, and
                // never sends the failed change again.
                const resumes = resume || this.buildsPending;
                this.outcomeUnknown = !resumes && isOutcomeUnknown(error);
                const errorDetail = this.outcomeUnknown
                    ? this.translateService.instant('artemisApp.sandbox.outcomeUnknown', { detail: this.errorDetailOf(error) })
                    : this.errorDetailOf(error);
                this.hasFailedOperation.set(true);
                this.failedActivation.set(activation && !this.outcomeUnknown);
                this.failedAfterCommit = resumes || this.isProcessingFailure(error);
                this.buildsPending = this.failedAfterCommit;
                this.patchState({ status: statusOnFailure, errorDetail, frameworkVersion: versionBefore });
                if (exerciseId !== undefined) {
                    this.showRepositoryAfterFailure(exerciseId, operation);
                }
            },
        });
    }

    /**
     * A change of an exercise the card left can finish after the card returned to that exercise (A, B, A), and the load on return may have read the
     * repository before the change committed. Its result belongs to the earlier visit, so the card reloads the exercise instead.
     */
    private reloadIfShownAgain(exerciseId: number | undefined): void {
        if (exerciseId !== undefined && exerciseId === this.loadedExerciseId && this.programmingExercise().id === exerciseId) {
            this.loadConfiguration(exerciseId);
        }
    }

    /**
     * Shows the repository as it is after a failed change, keeping the failure and Retry, unless another change started meanwhile or a newer load already
     * replaced the failure with the repository as it is.
     */
    private showRepositoryAfterFailure(exerciseId: number, operation: number): void {
        const visit = this.visit;
        // A load that starts after this read, e.g. after a fix through Git, reads a newer repository; this read must not overwrite what it shows.
        const load = this.loadCount;
        this.sandboxApi.getConfiguration(exerciseId).subscribe({
            next: (configuration) => {
                if (
                    visit === this.visit &&
                    load === this.loadCount &&
                    operation === this.operationCount &&
                    this.hasFailedOperation() &&
                    !TRANSIENT_SANDBOX_STATUSES.has(this.status())
                ) {
                    // A refresh the policy editor asked for meanwhile reads no newer state than this read; an obsolete read leaves it pending.
                    this.policyRefreshPending = false;
                    this.reconcileAfterFailure(configuration);
                }
            },
            // The state from before the change stays shown, unless the policy editor asked for a newer one, which a load reads instead.
            error: () => {
                if (visit === this.visit && this.policyRefreshPending && !this.isOperationRunning()) {
                    this.policyRefreshPending = false;
                    this.loadConfiguration(exerciseId);
                }
            },
        });
    }

    /**
     * A change can fail before or after its commit, e.g. when the builds cannot start, so the card shows what a read of the repository found, but keeps the
     * failure and its Retry. The switch and the version follow the repository: a failure before the commit leaves them as they were, a committed
     * activation or deactivation moves them. A policy file that is broken now shows as MISCONFIGURED, where it can be repaired; Retry stays offered there.
     */
    private reconcileAfterFailure(configuration: SandboxConfiguration): void {
        // The policy editor follows what the repository holds, e.g. disappears after a committed deactivation, while the card keeps the failure.
        this.followConfiguration(configuration);
        const repository = toCardState(configuration);
        const errorDetail = this.state().errorDetail;
        this.lastSettledActive.set(repository.status === SandboxCardStatus.CONFIGURED);
        if (repository.status === SandboxCardStatus.CONFIGURED || repository.status === SandboxCardStatus.INACTIVE) {
            if (repository.status === SandboxCardStatus.CONFIGURED) {
                // The activation was committed, so another version is no longer an alternative activation; a version change pins it.
                this.failedActivation.set(false);
            }
            this.state.set(cloneWith(repository, { status: SandboxCardStatus.ERROR, errorDetail }));
        } else {
            this.state.set(cloneWith(repository, { errorDetail }));
        }
    }

    /** Whether the server committed the change and only its processing failed, e.g. because the builds could not start. */
    private isProcessingFailure(error: unknown): boolean {
        return error instanceof HttpErrorResponse && error.error?.message === 'error.sandboxProcessingFailed';
    }

    /** The message shown for a failed change: the server's translated error if it sent one, otherwise the most specific text the error carries. */
    private errorDetailOf(error: unknown): string {
        if (error instanceof HttpErrorResponse) {
            return (
                this.translatedServerError(error) ?? error.headers.get('X-artemisApp-message') ?? error.error?.title ?? error.error?.detail ?? error.error?.message ?? error.message
            );
        }
        if (error instanceof Error) {
            return error.message;
        }
        return String(error);
    }

    private isIncompatibleVersion(version: string): boolean {
        return this.versionCompatibilities().get(version)?.verdict === 'INCOMPATIBLE';
    }

    /**
     * The server names the translation of its error in the message field, and its parameters in the params field; undefined if the translations do not
     * contain it, and the English text is shown instead.
     */
    private translatedServerError(error: HttpErrorResponse): string | undefined {
        const translationKey = error.error?.message;
        if (typeof translationKey !== 'string' || !translationKey.startsWith('error.')) {
            return undefined;
        }
        const params = error.error?.params;
        const translated = this.translateService.instant(translationKey, typeof params === 'object' && params !== null ? params : undefined);
        return translated.startsWith(translationNotFoundMessage) ? undefined : translated;
    }

    private patchState(patch: Partial<SandboxCardState>): void {
        this.state.set(cloneWith(this.state(), patch));
    }

    /** The policy editor saved the policies, which committed this configuration. */
    protected onPoliciesSaved(configuration: SandboxConfiguration): void {
        // A load that started before the save may answer after it; like after a change of the card, it must not replace what the save committed. A load that
        // failed before is replaced by the configuration the save brought, so its error no longer applies.
        this.operationCount++;
        this.loadFailed.set(false);
        this.policyRefreshPending = false;
        // The save committed on top of a change of the card that failed, and its processing started the builds of the repository as it is now, so the
        // failure and its Retry, which would repeat the change on top of the save, no longer apply.
        this.pendingOperation = undefined;
        this.hasFailedOperation.set(false);
        this.failedActivation.set(false);
        this.failedAfterCommit = false;
        this.buildsPending = false;
        this.settle(configuration);
    }

    /** The policy editor started or ended a save, which locks the card while it runs. */
    protected onPolicySavingChange(saving: boolean): void {
        if (saving) {
            this.operationsAtPolicySave = this.operationCount;
        }
        this.policySaving.set(saving);
    }

    /** The policy editor recovered a save whose answer did not bring the configuration, so the card reads it again. */
    protected onPolicyConfigurationStale(processed: boolean): void {
        const exerciseId = this.loadedExerciseId;
        if (exerciseId === undefined || exerciseId !== this.programmingExercise().id) {
            return;
        }
        if (this.isOperationRunning()) {
            // The change of the card that runs reads the configuration when it ends; until then the request is kept.
            this.policyRefreshPending = true;
            return;
        }
        if (processed && (this.failedOperation === undefined || this.failedOperation <= this.operationsAtPolicySave)) {
            // Like after a save whose answer brought the configuration: its processing built the repository as it is now, so a failed change of the card
            // from before the save and its Retry, which would repeat the change on top of the save, no longer apply. A change that failed after the save
            // started keeps its failure.
            this.pendingOperation = undefined;
            this.hasFailedOperation.set(false);
            this.failedActivation.set(false);
            this.failedAfterCommit = false;
            this.buildsPending = false;
        }
        this.loadConfiguration(exerciseId);
    }

    /** Drops the unsaved changes the policy editor kept after the sandbox stopped being configured. */
    protected discardPolicyDraft(): void {
        this.keptDraftConfiguration.set(undefined);
    }

    private settle(configuration: SandboxConfiguration): void {
        this.followConfiguration(configuration);
        const state = toCardState(configuration);
        this.state.set(state);
        this.lastSettledActive.set(state.status === SandboxCardStatus.CONFIGURED);
    }

    /**
     * Takes a configuration the repository has as the one the policy editor follows: the editor shows while it is configured and otherwise disappears, or
     * stays locked with its unsaved changes until they are discarded.
     */
    private followConfiguration(configuration: SandboxConfiguration): void {
        const configured = configuration.status === SandboxConfigurationStatusEnum.Configured;
        if (configured) {
            this.keptDraftConfiguration.set(undefined);
        } else if (this.hasUnsavedPolicyChanges() && this.keptDraftConfiguration() === undefined) {
            // The editor would disappear with its unsaved changes, and the page would no longer ask before it is left; it stays, locked, until they are discarded.
            const previous = this.configuration();
            if (previous?.status === SandboxConfigurationStatusEnum.Configured) {
                this.keptDraftConfiguration.set(previous);
            }
        }
        // The server has committed this state to the tests repository; the returned configuration is the source of truth.
        this.configuration.set(configuration);
    }
}

/**
 * Whether a failed change leaves open what the server did: no answer reached the client, a gateway or server failure answered without an error of Artemis,
 * or the push failed in a way that may follow a push the remote accepted, e.g. when its acknowledgment was lost. Any other refusal of Artemis names its
 * error key, and a change it refuses that way is not committed.
 */
function isOutcomeUnknown(error: unknown): boolean {
    if (!(error instanceof HttpErrorResponse)) {
        return false;
    }
    const errorKey: unknown = error.error?.message;
    return error.status === 0 || errorKey === 'error.sandboxPushFailed' || (error.status >= 500 && !(typeof errorKey === 'string' && errorKey.startsWith('error.')));
}
