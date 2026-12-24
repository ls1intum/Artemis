import { Component, computed, effect, input, model, output, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faCircleInfo } from '@fortawesome/free-solid-svg-icons/faCircleInfo';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faTriangleExclamation } from '@fortawesome/free-solid-svg-icons/faTriangleExclamation';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SandboxPolicyPreview } from 'app/openapi/model/sandbox-policy-preview';
import { CompatibilityVerdict } from 'app/openapi/model/compatibility-verdict';
import { DiffRow, diffLines, diffStats } from 'app/sandbox/manage/policy-editor/sandbox-policy-editor.util';

const PREFIX = 'artemisApp.sandbox.editor.review.';

/** The diff of one changed file. */
interface FileDiff {
    path: string;
    /** What the file is, e.g. "Stress Tests · new file" or "Test annotations". */
    description: string;
    rows: DiffRow[];
    added: number;
    removed: number;
}

/** One test case assignment the save changes. */
export interface AssignmentChange {
    sign: '+' | '−';
    entry: string;
    file: string;
    /**
     * For a test class that a policy no longer assigns as a whole while it still assigns some of its test cases on their own: the names of the test cases
     * that no policy assigns after the save, which then run under the default policy of Ares; empty if every test case stays assigned
     */
    released?: string[];
}

/** Whether the review lists every test case assignment the save changes, see {@link SandboxReviewDialogComponent.assignmentsState}. */
export type ReviewAssignmentsState = 'ready' | 'loading' | 'failed';

/**
 * Shows every unsaved change before it is saved: a side-by-side diff of each changed file, the test case assignments that change, and the problems that
 * keep the save from being made. The server renders the files and checks them against the Ares version the tests repository pins; a version that does not
 * accept a file blocks the save, because Ares would then fail every test. The save is one commit with the instructor's message.
 */
@Component({
    selector: 'jhi-sandbox-review-dialog',
    templateUrl: './sandbox-review-dialog.component.html',
    styleUrl: './sandbox-policy-editor.css',
    imports: [
        FormsModule,
        TumAetUiDialogComponent,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        TumAetUiTagComponent,
        TumAetUiProgressSpinnerComponent,
        FaIconComponent,
        TranslateDirective,
        ArtemisTranslatePipe,
    ],
})
export class SandboxReviewDialogComponent {
    protected readonly faCheck = faCheck;
    protected readonly faChevronRight = faChevronRight;
    protected readonly faCircleInfo = faCircleInfo;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faTriangleExclamation = faTriangleExclamation;
    protected readonly Verdict = CompatibilityVerdict;
    /** The tab index of the horizontally scrolling diffs: it takes keyboard focus, so keyboard users can scroll it too. */
    protected readonly scrollableRegionTabIndex = 0;

    readonly visible = model(false);
    /** The rendered files; undefined while the preview loads. */
    readonly preview = input<SandboxPolicyPreview | undefined>(undefined);
    /** What each changed file is, by its path. */
    readonly descriptions = input<Map<string, string>>(new Map());
    /** The test case assignments the save changes. */
    readonly assignments = input<AssignmentChange[]>([]);
    /** The problems that keep the changes from being saved, translated. */
    readonly problems = input<string[]>([]);
    /** The summary of the changes, e.g. "2 allowed resource accesses changed · based on commit abc1234". */
    readonly summary = input('');
    /** The short hash of the commit the changes are based on. */
    readonly baseCommit = input<string | undefined>(undefined);
    readonly defaultMessage = input('');
    /** Whether no save can start now, because one is running or the policies are loading. */
    readonly busy = input(false);
    /**
     * Whether the assignments are complete: a split test class lists the test cases it releases, which need the test structure of the commit the change is
     * based on, so the save waits for it and a failed load offers Retry.
     */
    readonly assignmentsState = input<ReviewAssignmentsState>('ready');
    /**
     * The translation keys of the texts that say where the change comes from: the explanation above the files, the heading of the new state and the button
     * that closes the review. They are those of the policy editor unless the review shows another change, e.g. a suggested one.
     */
    readonly explanationKey = input(PREFIX + 'explanation');
    readonly afterKey = input(PREFIX + 'after');
    readonly backKey = input(PREFIX + 'back');

    /** Emits the commit message the instructor confirmed. */
    readonly saveRequested = output<string>();
    readonly assignmentsRetry = output<void>();

    readonly message = signal('');

    readonly diffs = computed<FileDiff[]>(() =>
        (this.preview()?.files ?? [])
            .filter((file) => file.before !== file.after || (file.previousPath !== undefined && file.previousPath !== file.path))
            .map((file) => {
                const rows = diffLines(file.before ?? '', file.after ?? '');
                const stats = diffStats(rows);
                const path = file.path ?? file.previousPath ?? '';
                return { path, description: this.descriptions().get(path) ?? '', rows, added: stats.added, removed: stats.removed };
            }),
    );

    readonly assignmentsAdded = computed(() => this.assignments().filter((assignment) => assignment.sign === '+').length);
    readonly assignmentsRemoved = computed(() => this.assignments().filter((assignment) => assignment.sign === '−').length);
    /** The assignments as the list shows them: each entry written like a method reference, e.g. {@code de.example.SortingTest.runs}, and its released test cases. */
    readonly shownAssignments = computed(() =>
        this.assignments().map((assignment) => ({
            assignment,
            label: assignment.entry.replace('#', '.'),
            releasedText: assignment.released?.join(', '),
        })),
    );

    readonly verdict = computed(() => this.preview()?.verdict);
    /** Why the commit would refuse to rewrite the annotations of the test classes, e.g. for an assignment that a reload made invalid. */
    readonly assignmentProblem = computed(() => this.preview()?.assignmentProblem);
    readonly blocked = computed(() => this.verdict() === CompatibilityVerdict.Incompatible || this.problems().length > 0 || !!this.assignmentProblem());
    readonly canSave = computed(
        () =>
            !!this.preview() &&
            !this.blocked() &&
            !this.busy() &&
            this.assignmentsState() === 'ready' &&
            (this.diffs().length > 0 || this.assignments().length > 0) &&
            this.message().trim().length > 0,
    );

    constructor() {
        effect(() => {
            if (this.visible()) {
                const message = this.defaultMessage();
                untracked(() => this.message.set(message));
            }
        });
    }

    protected save(): void {
        if (this.canSave()) {
            this.saveRequested.emit(this.message().trim());
        }
    }
}
