import { usesCanonicalProblemStatementSync } from 'app/hyperion/exercise-generation/hyperion-generation-support';
import {
    Component,
    DestroyRef,
    ElementRef,
    Injector,
    OnDestroy,
    OnInit,
    afterNextRender,
    computed,
    effect,
    inject,
    input,
    linkedSignal,
    output,
    signal,
    untracked,
    viewChild,
} from '@angular/core';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { DifficultyLevel } from 'app/exercise/shared/entities/exercise/exercise.model';
import { faBan } from '@fortawesome/free-solid-svg-icons/faBan';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProgrammingExerciseEditableInstructionComponent } from 'app/programming/manage/instructions-editor/programming-exercise-editable-instruction.component';
import { CompetencyExerciseLink, CompetencyLearningObjectLink } from 'app/atlas/shared/entities/competency.model';
import { ProgrammingExerciseCreationConfig } from 'app/programming/manage/update/programming-exercise-creation-config';
import { ProgrammingExerciseInstructionComponent } from 'app/programming/shared/instructions-render/programming-exercise-instruction.component';
import { MarkdownEditorHeight } from 'app/editor/markdown-editor/monaco/markdown-editor-monaco.component';
import { ProgrammingExerciseInputField } from 'app/programming/manage/update/programming-exercise-update.helper';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FormsModule } from '@angular/forms';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { CompetencySelectionComponent } from 'app/atlas/shared/competency-selection/competency-selection.component';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { ProblemStatementService } from 'app/hyperion/problem-statement/problem-statement.service';
import { InlineRefinementEvent, MAX_USER_PROMPT_LENGTH } from 'app/hyperion/problem-statement/problem-statement.utils';
import { facArtemisIntelligence } from 'app/foundation/icons/icons';
import { ArtemisIntelligenceService } from 'app/hyperion/editor/artemis-intelligence/artemis-intelligence.service';
import { TranslateService } from '@ngx-translate/core';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { ChecklistPanelComponent } from 'app/hyperion/problem-statement/checklist-panel/checklist-panel.component';
import { AlertService } from 'app/foundation/service/alert.service';
import { MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH } from 'app/foundation/constants/input.constants';

import { Observable } from 'rxjs';
import { LineChange } from 'app/programming/shared/utils/diff.utils';
import { ProblemStatementAiOperationsHelper } from 'app/hyperion/problem-statement/problem-statement-ai-operations.helper';
import { DiffReviewBannerComponent } from 'app/programming/shared/diff-review-banner/diff-review-banner.component';
import { FormFoldComponent } from 'app/shared-ui/form/form-section/form-fold.component';
import { FormSectionComponent } from 'app/shared-ui/form/form-section/form-section.component';

@Component({
    selector: 'jhi-programming-exercise-problem',
    templateUrl: './programming-exercise-problem.component.html',
    imports: [
        FormSectionComponent,
        FormFoldComponent,
        TranslateDirective,
        ProgrammingExerciseInstructionComponent,
        ProgrammingExerciseEditableInstructionComponent,
        CompetencySelectionComponent,
        FormsModule,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        TumAetUiMessageComponent,
        FaIconComponent,
        HelpIconComponent,
        ChecklistPanelComponent,
        DiffReviewBannerComponent,
    ],
    host: { class: 'contents' },
})
export class ProgrammingExerciseProblemComponent implements OnInit, OnDestroy {
    private translateService = inject(TranslateService);
    private readonly injector = inject(Injector);
    /** Shared helper that encapsulates all AI-powered problem statement operations. */
    readonly aiOps = new ProblemStatementAiOperationsHelper(
        inject(ProblemStatementService),
        inject(AlertService),
        inject(ArtemisIntelligenceService),
        inject(ProfileService),
        inject(DestroyRef),
        this.injector,
    );

    protected readonly MarkdownEditorHeight = MarkdownEditorHeight;
    protected readonly MAX_USER_PROMPT_LENGTH = MAX_USER_PROMPT_LENGTH;

    programmingExerciseCreationConfig = input.required<ProgrammingExerciseCreationConfig>();
    /** Separate from the creation config, which keeps its identity when a field changes and therefore cannot notify this component. */
    readonly problemStatementLoaded = input.required<boolean>();
    /** Whether the loaded statement is the template of the language, as in a new exercise. */
    readonly startsWithTemplate = input(false);
    isEditFieldDisplayedRecord = input<Record<ProgrammingExerciseInputField, boolean>>();
    programmingExercise = input<ProgrammingExercise>();
    readonly editingLocked = input(false);
    readonly beforeStatementSave = input<(() => Observable<boolean>) | undefined>();
    readonly problemStatementSaved = output<string | undefined>();
    programmingExerciseChange = output<ProgrammingExercise>();

    /** Tracks the authoritative competency links state, updated whenever links change from any source. */
    readonly activeCompetencyLinks = signal<CompetencyExerciseLink[]>([]);

    // Child component reference for refreshing competency selection
    private competencySelectionComponent = viewChild(CompetencySelectionComponent);

    readonly editableInstructions = viewChild<ProgrammingExerciseEditableInstructionComponent>('editableInstructions');

    readonly canonicalBaseIsolation = computed(() => usesCanonicalProblemStatementSync(this.programmingExercise(), this.aiOps.hyperionGenerationSupported));

    // Delegate signals for template binding compatibility
    readonly userPrompt = this.aiOps.userPrompt;
    readonly generationBrief = this.aiOps.generationBrief;
    readonly isGeneratingOrRefining = this.aiOps.isGeneratingOrRefining;
    protected readonly isPromptNearLimit = this.aiOps.isPromptNearLimit;
    readonly hyperionEnabled = this.aiOps.hyperionEnabled;
    readonly showDiff = this.aiOps.showDiff;
    readonly allowSplitView = this.aiOps.allowSplitView;
    readonly addedLineCount = this.aiOps.addedLineCount;
    readonly removedLineCount = this.aiOps.removedLineCount;
    protected readonly templateLoaded = this.aiOps.templateLoaded;
    protected readonly isAiApplying = this.aiOps.isAiApplying;
    readonly shouldShowGenerateButton = this.aiOps.shouldShowGenerateButton;
    readonly maxProblemStatementLength = MAX_PROGRAMMING_EXERCISE_PROBLEM_STATEMENT_LENGTH;

    /** Whether the user opened the AI area. A suggestion takes its place, so that only the review is above the editor. */
    protected readonly aiPanelRequested = linkedSignal<boolean, boolean>({
        source: this.showDiff,
        computation: (showDiff, previous) => !showDiff && (previous?.value ?? false),
    });
    /** A running request keeps the AI area open, because it can only be cancelled there. */
    protected readonly aiPanelOpen = computed(() => this.aiPanelRequested() || this.isAiApplying());
    private readonly checklistPanel = viewChild(ChecklistPanelComponent);
    /** Whether the AI is writing a new statement, for the AI area or for a fix from the checklist. */
    readonly isAiRequestRunning = computed(() => this.isAiApplying() || !!this.checklistPanel()?.isApplyingAction());
    private readonly aiToggle = viewChild('aiToggle', { read: ElementRef<HTMLButtonElement> });
    private readonly promptField = viewChild('promptField', { read: ElementRef<HTMLTextAreaElement> });
    private readonly reviewBanner = viewChild('reviewBanner', { read: ElementRef<HTMLElement> });

    /** How many competencies the course offers. Undefined until they are loaded. */
    protected readonly competencyCount = signal<number | undefined>(undefined);

    // Icons
    facArtemisIntelligence = facArtemisIntelligence;
    faSpinner = faSpinner;
    faBan = faBan;

    constructor() {
        this.aiOps.setChangeHandler({
            onContentChanged: (_content, exercise) => this.programmingExerciseChange.emit(exercise),
        });
        // The template of a new exercise arrives after ngOnInit and is written onto the same exercise object.
        effect(() => {
            if (this.problemStatementLoaded()) {
                const exercise = untracked(this.programmingExercise);
                const problemStatement = exercise?.problemStatement ?? '';
                this.aiOps.currentProblemStatement.set(problemStatement);
                if (untracked(this.startsWithTemplate)) {
                    // A suggestion that is still open belongs to the statement that the template replaces.
                    this.showDiff.set(false);
                    this.aiOps.templateProblemStatement.set(problemStatement);
                    this.aiOps.templateLoaded.set(true);
                } else {
                    // The language or project type may have changed, and an untouched template must still count as one.
                    untracked(() => this.aiOps.loadTemplate(exercise));
                }
            }
        });
        // The suggestion takes the place of the button that asked for it. Do not take the focus from a field the user went on to.
        effect(() => {
            const banner = this.reviewBanner()?.nativeElement;
            if (banner && (!document.activeElement || document.activeElement === document.body)) {
                banner.focus();
            }
        });
    }

    ngOnInit(): void {
        const exercise = this.programmingExercise();
        this.activeCompetencyLinks.set([...(exercise?.competencyLinks ?? [])]);
        this.aiOps.currentProblemStatement.set(exercise?.problemStatement ?? '');
    }

    ngOnDestroy(): void {
        this.aiOps.destroy();
    }

    protected closeAiPanel(): void {
        this.aiPanelRequested.set(false);
        this.aiToggle()?.nativeElement.focus();
    }

    cancelAiOperation(): void {
        this.aiOps.cancelAiOperation();
        // The cancel button is gone after rendering. NgModel enables the prompt again one microtask later.
        afterNextRender(() => queueMicrotask(() => this.promptField()?.nativeElement.focus()), { injector: this.injector });
    }

    handleProblemStatementAction(): void {
        this.aiOps.handleProblemStatementAction(this.programmingExercise(), this.editableInstructions());
    }

    closeDiffView(): void {
        this.aiOps.closeDiffView(this.programmingExercise(), this.editableInstructions());
    }

    revertAllChanges(): void {
        this.aiOps.revertAllChanges(this.programmingExercise(), this.editableInstructions());
    }

    onInlineRefinement(event: InlineRefinementEvent): void {
        this.aiOps.onInlineRefinement(this.programmingExercise(), this.editableInstructions(), event);
    }

    onDiffLineChange(event: { ready: boolean; lineChange: LineChange }): void {
        this.aiOps.onDiffLineChange(event);
    }

    getTranslatedPlaceholder(): string {
        return this.translateService.instant('artemisApp.programmingExercise.problemStatement.examplePlaceholder');
    }

    /**
     * Handles changes to competency links from either the checklist panel or the competency selection.
     * Also refreshes the CompetencySelectionComponent to reflect changes (e.g., newly created/linked competencies).
     */
    onCompetencyLinksChange(competencyLinks: CompetencyExerciseLink[] | CompetencyLearningObjectLink[] | undefined): void {
        if (this.programmingExerciseCreationConfig().isExamMode) return;
        const exercise = this.programmingExercise();
        if (exercise) {
            // undefined means all competencies were unlinked — treat as empty array.
            const updatedLinks = (competencyLinks ?? []).map((link) =>
                link instanceof CompetencyExerciseLink ? link : new CompetencyExerciseLink(link.competency, exercise, link.weight, link.generatedByAi),
            );
            exercise.competencyLinks = updatedLinks;
            // Update the reactive signal so the checklist panel badges update immediately.
            this.activeCompetencyLinks.set(updatedLinks);
            this.programmingExerciseChange.emit(exercise);
            this.refreshCompetencySelection(competencyLinks ?? []);
        }
    }

    /**
     * Refreshes the CompetencySelectionComponent so newly linked/created competencies are visible.
     */
    private refreshCompetencySelection(competencyLinks: CompetencyExerciseLink[] | CompetencyLearningObjectLink[]): void {
        const selection = this.competencySelectionComponent();
        if (!selection) return;

        selection.refreshWithLinks(competencyLinks);
    }

    onDifficultyChange(difficulty: string): void {
        const exercise = this.programmingExercise();
        if (exercise) {
            const level = DifficultyLevel[difficulty as keyof typeof DifficultyLevel];
            if (level === undefined) {
                return;
            }
            exercise.difficulty = level;
            this.programmingExerciseChange.emit(exercise);
        }
    }

    /**
     * Opens the diff view to show changes proposed by a checklist AI action.
     * Uses the same diff review flow as refineProblemStatement().
     */
    onChecklistActionDiffRequest(proposedContent: string): void {
        this.aiOps.applyChecklistActionDiff(proposedContent, this.editableInstructions());
    }

    onInstructionChange(problemStatement: string) {
        const exercise = this.programmingExercise();
        const previousContent = this.aiOps.currentProblemStatement();
        this.aiOps.currentProblemStatement.set(problemStatement);
        if (problemStatement !== previousContent) {
            if (exercise) {
                exercise.problemStatement = problemStatement;
                this.programmingExerciseChange.emit(exercise);
            }
        }
    }

    problemStatementLength = computed(() => this.aiOps.currentProblemStatement()?.length ?? 0);

    isProblemStatementTooLong = computed(() => this.problemStatementLength() > this.maxProblemStatementLength);
}
