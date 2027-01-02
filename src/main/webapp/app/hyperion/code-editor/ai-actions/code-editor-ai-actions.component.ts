import { ExerciseReadinessComponent } from 'app/hyperion/exercise-generation/review/exercise-readiness.component';
import { HyperionStatusComponent } from 'app/hyperion/shared/status/hyperion-status.component';
import { ChangeDetectionStrategy, Component, ElementRef, computed, input, linkedSignal, model, output, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { UrlTree } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faCheckDouble } from '@fortawesome/free-solid-svg-icons/faCheckDouble';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faClone } from '@fortawesome/free-solid-svg-icons/faClone';
import { faListCheck } from '@fortawesome/free-solid-svg-icons/faListCheck';
import { faPaperPlane } from '@fortawesome/free-solid-svg-icons/faPaperPlane';
import { faPen } from '@fortawesome/free-solid-svg-icons/faPen';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMenuComponent, TumAetUiMenuItemDirective, TumAetUiMenuTriggerDirective } from '@tumaet/ui-angular/menu';
import { TumAetUiPopoverComponent } from '@tumaet/ui-angular/popover';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { MAX_USER_PROMPT_LENGTH, PROMPT_LENGTH_WARNING_THRESHOLD } from 'app/hyperion/problem-statement/problem-statement.utils';

/**
 * One AI tools menu shared by the exercise list, details and editor with the run in progress, adaptation, variants, the
 * problem-statement refinement and the consistency check. Nothing here is hidden by state - an action that cannot run
 * right now is disabled with its reason as a tooltip, without adding another control to the editor toolbar.
 *
 * Presentational: the container owns every decision (feature flags, eligibility, run state) and passes the outcome in
 * as a translation key per action; `undefined` means the action is available.
 */
@Component({
    selector: 'jhi-code-editor-ai-actions',
    templateUrl: './code-editor-ai-actions.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        ExerciseReadinessComponent,
        FormsModule,
        FaIconComponent,
        ArtemisTranslatePipe,
        TranslateDirective,
        TumAetUiButtonDirective,
        TumAetUiMenuComponent,
        TumAetUiMenuItemDirective,
        TumAetUiMenuTriggerDirective,
        TumAetUiPopoverComponent,
        HyperionStatusComponent,
        TumAetUiTagComponent,
        TumAetUiInputDirective,
    ],
})
export class CodeEditorAiActionsComponent {
    /** Whether this deployment offers whole-exercise adaptation for the open exercise. */
    readonly adaptOffered = input(false);
    /**
     * Translation key for why this exercise cannot be adapted at all; `undefined` when the dialog may open. A run in
     * progress is not a reason here: the dialog explains it and links to the run.
     */
    readonly adaptUnavailableReason = input<string | undefined>();
    /** Review comments already selected as feedback, shown on the menu trigger so a selection is never invisible. */
    readonly selectedFeedbackCount = input(0);
    /** Current or most recent run, including retained drafts. */
    readonly progressLink = input<readonly unknown[] | UrlTree | undefined>();
    readonly progressRunning = input(false);
    readonly runOutcome = input<string>();
    readonly inEditor = input(true);
    readonly refinementRequested = output<void>();
    readonly reviewExerciseId = input<number>();
    readonly reviewCourseId = input<number>();
    readonly openThreads = input<number>();
    // A completed run can create threads after the course summary was fetched. Use its outcome until a fresh review arrives.
    protected readonly currentThreads = linkedSignal<{ id?: number; count?: number; running: boolean }, number | undefined>({
        source: () => ({ id: this.reviewExerciseId(), count: this.openThreads(), running: this.progressRunning() }),
        computation: (next, previous) => {
            const last = previous?.source;
            if (!this.inEditor() && last?.running && !next.running && last.id === next.id) return undefined;
            return next.count;
        },
    });
    protected readonly reviewing = signal(false);
    protected readonly needsReview = computed(() => {
        if (this.runOutcome() === 'partial') return true;
        const open = this.currentThreads();
        return open === undefined ? this.runOutcome() === 'needsReview' : open > 0;
    });
    protected readonly draftNeedsReview = computed(() => this.needsReview() && (this.runOutcome() === 'needsReview' || this.runOutcome() === 'partial'));
    protected readonly statusKey = computed(() => {
        const open = this.currentThreads();
        if (this.progressRunning()) return 'artemisApp.hyperion.generation.status.running';
        if (this.runOutcome() === 'partial') return 'artemisApp.hyperion.generation.status.partial';
        if (open) return 'artemisApp.hyperion.generation.readiness.open';
        if (this.runOutcome() === 'needsReview' && !this.needsReview()) return undefined;
        return this.runOutcome() ? 'artemisApp.hyperion.generation.status.' + this.runOutcome() : undefined;
    });
    readonly variantOffered = input(false);
    readonly variantBlockedReason = input<string>();
    readonly variantRequested = output<void>();
    readonly progressRequested = output<void>();
    /** Whether the problem statement is still the template, which turns "refine" into "generate". */
    readonly problemStatementEmpty = input(false);
    readonly refineBlockedReason = input<string | undefined>();
    readonly consistencyBlockedReason = input<string | undefined>();
    /** Open consistency issues, available directly from the toolbar. */
    readonly issueCount = input(0);
    /** Any AI operation in flight, shown as a spinner on the menu trigger. */
    readonly busy = input(false);
    /** A cancellable problem-statement operation is running. */
    readonly cancelAvailable = input(false);
    /** The refinement prompt, kept across popover dismissals so typed text is not lost. */
    readonly prompt = model('');

    readonly adaptRequested = output<void>();
    readonly refineSubmitted = output<void>();
    readonly consistencyRequested = output<void>();
    readonly issuesToggled = output<void>();
    readonly cancelRequested = output<void>();

    protected readonly MAX_USER_PROMPT_LENGTH = MAX_USER_PROMPT_LENGTH;
    protected readonly facArtemisIntelligence = facArtemisIntelligence;
    protected readonly faBan = faBan;
    protected readonly faCheckDouble = faCheckDouble;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faClone = faClone;
    protected readonly faListCheck = faListCheck;
    protected readonly faPen = faPen;
    protected readonly faPaperPlane = faPaperPlane;
    protected readonly faSpinner = faSpinner;
    protected readonly faTimes = faTimes;
    protected readonly faTriangleExclamation = faTriangleExclamation;

    private readonly refinementPopover = viewChild<TumAetUiPopoverComponent>('refinementPopover');
    // `tumAetUiButton` is a component, so the reference must be read as the element for the popover to anchor to it.
    private readonly menuTrigger = viewChild.required('menuTrigger', { read: ElementRef<HTMLElement> });

    protected readonly refineLabelKey = computed(() =>
        this.problemStatementEmpty()
            ? 'artemisApp.programmingExercise.problemStatement.generationAssistance'
            : 'artemisApp.programmingExercise.problemStatement.refinementAssistance',
    );
    protected readonly refineSubmitKey = computed(() =>
        this.problemStatementEmpty() ? 'artemisApp.programmingExercise.problemStatement.generate' : 'artemisApp.programmingExercise.problemStatement.refine',
    );
    protected readonly promptNearLimit = computed(() => this.prompt().length >= MAX_USER_PROMPT_LENGTH * PROMPT_LENGTH_WARNING_THRESHOLD);
    protected readonly promptSubmittable = computed(() => this.prompt().trim().length > 0 && !this.refineBlockedReason());
    protected readonly issueCountLabel = computed(() => String(this.issueCount()));

    protected requestVariant(): void {
        if (this.variantOffered() && !this.variantBlockedReason()) {
            this.variantRequested.emit();
        }
    }

    protected requestAdapt(): void {
        if (this.adaptOffered() && !this.adaptUnavailableReason()) {
            this.adaptRequested.emit();
        }
    }

    /** Opens the prompt next to the trigger the menu was opened from, so the popover appears where the instructor was. */
    openRefinement(): void {
        if (this.refineBlockedReason()) return;
        if (this.inEditor()) {
            this.refinementPopover()?.open(this.menuTrigger());
        } else {
            this.refinementRequested.emit();
        }
    }

    protected submitRefinement(): void {
        if (!this.promptSubmittable()) {
            return;
        }
        this.refinementPopover()?.close();
        this.refineSubmitted.emit();
    }

    /** Closes the refinement prompt, e.g. when the exercise changes underneath the editor. The typed text is kept. */
    close(): void {
        this.refinementPopover()?.close();
    }
}
