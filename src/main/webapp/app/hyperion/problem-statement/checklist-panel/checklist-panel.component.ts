import { Component, DestroyRef, WritableSignal, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { DecimalPipe } from '@angular/common';
import { TranslateService } from '@ngx-translate/core';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { IconDefinition } from '@fortawesome/fontawesome-svg-core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { faArrowDown } from '@fortawesome/free-solid-svg-icons/faArrowDown';
import { faArrowUp } from '@fortawesome/free-solid-svg-icons/faArrowUp';
import { faBolt } from '@fortawesome/free-solid-svg-icons/faBolt';
import { faCheckCircle } from '@fortawesome/free-solid-svg-icons/faCheckCircle';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { faEquals } from '@fortawesome/free-solid-svg-icons/faEquals';
import { faExclamationTriangle } from '@fortawesome/free-solid-svg-icons/faExclamationTriangle';
import { faInfoCircle } from '@fortawesome/free-solid-svg-icons/faInfoCircle';
import { faLink } from '@fortawesome/free-solid-svg-icons/faLink';
import { faMagic } from '@fortawesome/free-solid-svg-icons/faMagic';
import { faQuestion } from '@fortawesome/free-solid-svg-icons/faQuestion';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { faTrashCan } from '@fortawesome/free-solid-svg-icons/faTrashCan';
import { faWrench } from '@fortawesome/free-solid-svg-icons/faWrench';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { HyperionProblemStatementApi } from 'app/openapi/api/hyperion-problem-statement-api';
import { ChecklistAnalysisResponse } from 'app/openapi/model/checklist-analysis-response';
import { ChecklistActionRequest } from 'app/openapi/model/checklist-action-request';
import { SuggestedDifficulty } from 'app/openapi/model/suggested-difficulty';
import { DifficultyDelta } from 'app/openapi/model/difficulty-delta';
import { QualityIssue } from 'app/openapi/model/quality-issue';
import { InferredCompetency } from 'app/openapi/model/inferred-competency';
import { AlertService } from 'app/foundation/service/alert.service';
import { CompetencyService } from 'app/atlas/manage/services/competency.service';
import {
    Competency,
    CompetencyExerciseLink,
    CompetencyTaxonomy,
    CourseCompetency,
    HIGH_COMPETENCY_LINK_WEIGHT,
    LOW_COMPETENCY_LINK_WEIGHT,
    MEDIUM_COMPETENCY_LINK_WEIGHT,
} from 'app/atlas/shared/entities/competency.model';
import { EMPTY, Observable, from, of } from 'rxjs';
import { catchError, concatMap, map, pairwise, switchMap, tap, toArray } from 'rxjs/operators';
import { taskRegex } from 'app/programming/shared/instructions-render/extensions/programming-exercise-task.extension';
import { FormsModule } from '@angular/forms';
import { MAX_PROBLEM_STATEMENT_LENGTH } from 'app/hyperion/problem-statement/problem-statement.utils';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

/**
 * Type-safe section identifier used for stale tracking and section-level re-analysis.
 */
export type ChecklistSectionType = 'competencies' | 'difficulty' | 'quality';

/**
 * Maps client-side section names to their corresponding field in ChecklistAnalysisResponse.
 */
const SECTION_TO_FIELD: Record<ChecklistSectionType, keyof ChecklistAnalysisResponse> = {
    quality: 'qualityIssues',
    competencies: 'inferredCompetencies',
    difficulty: 'difficultyAssessment',
};

/**
 * Maps client-side section names to the API-level section parameter.
 */
const SECTION_TO_API: Record<ChecklistSectionType, 'COMPETENCIES' | 'DIFFICULTY' | 'QUALITY'> = {
    competencies: 'COMPETENCIES',
    difficulty: 'DIFFICULTY',
    quality: 'QUALITY',
};

/** Default quality score before penalties are applied. */
const DEFAULT_QUALITY_SCORE = 1.0;
/** Minimum confidence score (inclusive) for a competency to receive MEDIUM link weight. */
const CONFIDENCE_MEDIUM_THRESHOLD = 0.7;
/** Penalty subtracted per HIGH-severity quality issue. */
const PENALTY_HIGH = 0.3;
/** Penalty subtracted per MEDIUM-severity quality issue. */
const PENALTY_MEDIUM = 0.2;
/** Penalty subtracted per LOW-severity quality issue. */
const PENALTY_LOW = 0.1;

@Component({
    selector: 'jhi-checklist-panel',
    templateUrl: './checklist-panel.component.html',
    standalone: true,
    imports: [
        DecimalPipe,
        FontAwesomeModule,
        FormsModule,
        ArtemisTranslatePipe,
        TranslateDirective,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiPanelComponent,
        TumAetUiTagComponent,
    ],
})
export class ChecklistPanelComponent {
    private hyperionApiService = inject(HyperionProblemStatementApi);
    private alertService = inject(AlertService);
    private competencyService = inject(CompetencyService);
    private destroyRef = inject(DestroyRef);
    private translateService = inject(TranslateService);

    exercise = input.required<ProgrammingExercise>();
    courseId = input.required<number>();
    problemStatement = input.required<string>();
    /** Whether a suggestion for the statement is under review. */
    readonly suggestionOpen = input(false);
    /** Current declared difficulty of the exercise, passed as a primitive so the panel reacts even when the exercise object is mutated in-place. */
    declaredDifficulty = input<string | undefined>(undefined);
    readonly showCompetencies = input(true);
    /** Authoritative list of competency links for this exercise, kept in sync by the parent. */
    competencyLinks = input<CompetencyExerciseLink[]>([]);

    problemStatementDiffRequest = output<string>();
    competencyLinksChange = output<CompetencyExerciseLink[]>();
    difficultyChange = output<string>();

    analysisResult = signal<ChecklistAnalysisResponse | undefined>(undefined);
    isLoading = signal<boolean>(false);
    isApplyingAction = signal<boolean>(false);
    actionLoadingKey = signal<string | undefined>(undefined);

    // Competency linking state
    courseCompetencies = signal<CourseCompetency[]>([]);
    linkedCompetencyTitles = signal<Set<string>>(new Set());
    createdCompetencyTitles = signal<Set<string>>(new Set());
    isSyncingCompetencies = signal<boolean>(false);

    // Expanded state for competency evidence
    expandedCompetencies = signal<Set<number>>(new Set());

    // Quality issue multi-select state
    selectedIssueIndices = signal<Set<number>>(new Set());

    // Competency multi-select state
    selectedCompetencyIndices = signal<Set<number>>(new Set());

    // Stale tracking: sections that may be outdated after an AI action modified the problem statement
    staleSections = signal<Set<ChecklistSectionType>>(new Set());
    sectionLoading = signal<Set<ChecklistSectionType>>(new Set());

    // Track the latest problem statement (may be updated by AI actions before the input signal refreshes)
    private latestProblemStatement = signal<string | undefined>(undefined);

    /**
     * Effective problem statement: the latest AI-modified version, or the input signal.
     */
    private readonly effectiveProblemStatement = computed(() => this.latestProblemStatement() ?? this.problemStatement());

    /**
     * Locally tracked declared difficulty. Initialized from exercise().difficulty and updated
     * immediately when the instructor adapts difficulty via the checklist panel, without waiting
     * for the exercise input reference to change.
     */
    localDeclaredDifficulty = signal<string | undefined>(undefined);

    constructor() {
        /**
         * Clear latestProblemStatement once the input signal catches up to the
         * AI-emitted value, ensuring subsequent manual edits are respected.
         */
        effect(() => {
            const inputPS = this.problemStatement();
            const latest = this.latestProblemStatement();
            if (latest !== undefined && inputPS === latest) {
                untracked(() => this.latestProblemStatement.set(undefined));
            }
        });

        // After the review the editor has the statement that counts, which is not the suggested one if the user discarded or changed it.
        effect(() => {
            if (!this.suggestionOpen()) {
                this.latestProblemStatement.set(undefined);
            }
        });

        /**
         * Sync localDeclaredDifficulty from the dedicated declaredDifficulty input whenever
         * it changes. Because it is a primitive string, Angular always updates the signal by
         * value — even when the exercise object is mutated in-place.
         * Fallback to exercise().difficulty to handle the initial render.
         */
        effect(() => {
            const difficulty = this.declaredDifficulty() ?? this.exercise().difficulty;
            untracked(() => this.localDeclaredDifficulty.set(difficulty));
        });

        /**
         * When the problem statement input changes (external edit), mark all
         * checklist sections as stale so the user knows results may be outdated.
         */
        toObservable(this.problemStatement)
            .pipe(pairwise(), takeUntilDestroyed(this.destroyRef))
            .subscribe(([prev, curr]) => {
                if (prev !== curr && this.analysisResult()) {
                    this.staleSections.set(new Set<ChecklistSectionType>(['competencies', 'difficulty', 'quality']));
                }
            });
    }

    /**
     * Locally computed task and test counts by parsing [task] markers (no AI needed).
     */
    localTaskTestCounts = computed(() => {
        return this.countTasksAndTests(this.effectiveProblemStatement());
    });

    /**
     * Dynamically computes the difficulty delta from the locally tracked declared difficulty
     * and the AI-suggested difficulty. Reacts immediately when the instructor adapts difficulty
     * via the checklist panel or when the exercise input changes reference.
     */
    readonly effectiveDelta = computed((): DifficultyDelta => {
        const suggested = this.analysisResult()?.difficultyAssessment?.suggested;
        const declared = this.localDeclaredDifficulty();
        const RANKS: Record<string, number> = { EASY: 1, MEDIUM: 2, HARD: 3 };
        const s = suggested !== undefined ? RANKS[suggested] : undefined;
        const d = declared !== undefined ? RANKS[declared] : undefined;
        if (s === undefined || d === undefined) return 'UNKNOWN';
        if (s === d) return 'MATCH';
        return s < d ? 'LOWER' : 'HIGHER';
    });

    sectionExpanded: Record<ChecklistSectionType, ReturnType<typeof signal<boolean>>> = {
        competencies: signal(true),
        difficulty: signal(true),
        quality: signal(true),
    };

    toggleSection(section: ChecklistSectionType) {
        this.sectionExpanded[section].update((v) => !v);
    }

    readonly difficultyLevels = ['EASY', 'MEDIUM', 'HARD'] as const;

    // Icons
    readonly faCheckCircle = faCheckCircle;
    readonly faInfoCircle = faInfoCircle;
    readonly faSpinner = faSpinner;
    readonly faMagic = faMagic;
    readonly faChevronDown = faChevronDown;
    readonly faChevronRight = faChevronRight;
    readonly faArrowUp = faArrowUp;
    readonly faArrowDown = faArrowDown;
    readonly faEquals = faEquals;
    readonly faQuestion = faQuestion;
    readonly faWrench = faWrench;
    readonly faBolt = faBolt;
    readonly faSync = faSync;
    readonly faLink = faLink;
    readonly faExclamationTriangle = faExclamationTriangle;
    readonly faTrashCan = faTrashCan;

    analyze() {
        const cId = this.courseId();
        if (cId == null || this.isLoading() || this.isApplyingAction() || this.sectionLoading().size > 0) {
            return;
        }

        if (!this.validateProblemStatementLength()) {
            return;
        }

        const ex = this.exercise();
        this.isLoading.set(true);
        const request = {
            problemStatementMarkdown: this.effectiveProblemStatement(),
            declaredDifficulty: ex.difficulty,
            language: ex.programmingLanguage,
            exerciseId: ex.id,
        };

        this.hyperionApiService
            .analyzeChecklist(cId, request)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (res: ChecklistAnalysisResponse) => {
                    this.analysisResult.set(res);
                    this.isLoading.set(false);
                    this.staleSections.set(new Set());
                    // Clear suggestion badges and selections for the new analysis. Exercise links survive reanalysis.
                    this.linkedCompetencyTitles.set(new Set());
                    this.createdCompetencyTitles.set(new Set());
                    this.selectedCompetencyIndices.set(new Set());
                },
                error: () => {
                    this.alertService.error('artemisApp.programmingExercise.instructorChecklist.actions.error');
                    this.isLoading.set(false);
                },
            });
    }

    toggleCompetencyExpand(rank: number) {
        this.expandedCompetencies.update((s) => {
            const n = new Set(s);
            if (n.has(rank)) {
                n.delete(rank);
            } else {
                n.add(rank);
            }
            return n;
        });
    }

    isCompetencyExpanded(rank: number): boolean {
        return this.expandedCompetencies().has(rank);
    }

    private static readonly SEVERITY_TAG_MAP: Record<string, 'danger' | 'warn' | 'info'> = { HIGH: 'danger', MEDIUM: 'warn', LOW: 'info' };
    /** The category chips use the colours of the matching radar axis. */
    private static readonly CATEGORY_COLOR_MAP: Record<string, string> = {
        CLARITY: 'bg-(--primary) text-white',
        COHERENCE: 'bg-(--category-teal) text-white',
        COMPLETENESS: 'bg-state-success text-(--module-bg)',
    };
    private static readonly CATEGORY_DEFAULT_COLOR = 'bg-(--category-slate) text-white';
    private static readonly DIFFICULTY_SEVERITY_MAP: Record<string, 'success' | 'warn' | 'danger'> = { EASY: 'success', MEDIUM: 'warn', HARD: 'danger' };
    private static readonly DELTA_CLASS_MAP: Record<string, string> = { HIGHER: 'text-state-danger', LOWER: 'text-state-warning', MATCH: 'text-state-success' };
    private static readonly DELTA_LABEL_KEYS: Record<string, string> = {
        HIGHER: 'artemisApp.programmingExercise.instructorChecklist.difficulty.harderThanDeclared',
        LOWER: 'artemisApp.programmingExercise.instructorChecklist.difficulty.easierThanDeclared',
        MATCH: 'artemisApp.programmingExercise.instructorChecklist.difficulty.matchesDeclared',
    };

    getSeverityTagSeverity(severity: string | undefined): 'danger' | 'warn' | 'info' {
        return ChecklistPanelComponent.SEVERITY_TAG_MAP[severity?.toUpperCase() ?? ''] ?? 'info';
    }

    getCategoryColorClass(category: string | undefined): string {
        return ChecklistPanelComponent.CATEGORY_COLOR_MAP[category?.toUpperCase() ?? ''] ?? ChecklistPanelComponent.CATEGORY_DEFAULT_COLOR;
    }

    /**
     * Classes of one "Adapt to" chip: the declared level is shown as the current one with a ring, the level the analysis
     * suggested is fully opaque, and the others dim until hovered.
     */
    difficultyChipClass(level: string): string {
        const base = 'rounded-2xl!';
        if (this.localDeclaredDifficulty() === level) {
            return `${base} cursor-default opacity-100! shadow-[0_0_0_0.125rem_var(--module-bg),0_0_0_0.25rem_currentcolor]`;
        }
        const suggested = this.analysisResult()?.difficultyAssessment?.suggested === level;
        return `${base} focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-primary ${suggested ? 'opacity-100' : 'opacity-75 hover:enabled:opacity-100'}`;
    }

    getDifficultySeverity(level: string | undefined): 'success' | 'warn' | 'danger' {
        return ChecklistPanelComponent.DIFFICULTY_SEVERITY_MAP[level?.toUpperCase() ?? ''] ?? 'warn';
    }

    getDeltaIcon(delta: string | undefined): IconDefinition {
        return { HIGHER: this.faArrowUp, LOWER: this.faArrowDown, MATCH: this.faEquals }[delta ?? ''] ?? this.faQuestion;
    }

    getDeltaLabel(delta: string | undefined): string {
        const key = ChecklistPanelComponent.DELTA_LABEL_KEYS[delta ?? ''] ?? 'artemisApp.programmingExercise.instructorChecklist.difficulty.unknown';
        return this.translateService.instant(key);
    }

    getDeltaClass(delta: string | undefined): string {
        return ChecklistPanelComponent.DELTA_CLASS_MAP[delta ?? ''] ?? 'text-muted-color';
    }

    // Quality radar chart for Clarity, Coherence, Completeness
    private readonly QUALITY_RADAR_RADIUS = 80;
    private readonly QUALITY_CATEGORIES = ['CLARITY', 'COHERENCE', 'COMPLETENESS'] as const;
    private readonly QUALITY_COLORS: Record<string, string> = {
        CLARITY: 'var(--primary)',
        COHERENCE: 'var(--category-teal)',
        COMPLETENESS: 'var(--success)',
    };

    qualityScores = computed(() => {
        const issues = this.analysisResult()?.qualityIssues || [];
        const scores: Record<string, number> = {
            CLARITY: DEFAULT_QUALITY_SCORE,
            COHERENCE: DEFAULT_QUALITY_SCORE,
            COMPLETENESS: DEFAULT_QUALITY_SCORE,
        };

        for (const issue of issues) {
            const cat = issue.category?.toUpperCase() || '';
            if (cat in scores) {
                const sev = issue.severity?.toUpperCase();
                const penalty = sev === 'HIGH' ? PENALTY_HIGH : sev === 'MEDIUM' ? PENALTY_MEDIUM : PENALTY_LOW;
                scores[cat] = Math.max(0, scores[cat] - penalty);
            }
        }
        return scores;
    });

    qualityRadarPoints = computed(() => {
        const scores = this.qualityScores();
        const count = this.QUALITY_CATEGORIES.length;
        const angleStep = (2 * Math.PI) / count;
        const startAngle = -Math.PI / 2;

        return this.QUALITY_CATEGORIES.map((cat, i) => {
            const angle = startAngle + i * angleStep;
            const cos = Math.cos(angle);
            const sin = Math.sin(angle);
            const value = scores[cat];
            const dataRadius = value * this.QUALITY_RADAR_RADIUS;

            return {
                label: cat.charAt(0) + cat.slice(1).toLowerCase(),
                value,
                color: this.QUALITY_COLORS[cat],
                axisX: cos * this.QUALITY_RADAR_RADIUS,
                axisY: sin * this.QUALITY_RADAR_RADIUS,
                dataX: cos * dataRadius,
                dataY: sin * dataRadius,
                labelX: cos * (this.QUALITY_RADAR_RADIUS + 25),
                labelY: sin * (this.QUALITY_RADAR_RADIUS + 25),
            };
        });
    });

    getQualityGridPoints(scale: number): string {
        const count = this.QUALITY_CATEGORIES.length;
        const angleStep = (2 * Math.PI) / count;
        const startAngle = -Math.PI / 2;

        return Array.from({ length: count }, (_, i) => {
            const angle = startAngle + i * angleStep;
            const x = Math.cos(angle) * this.QUALITY_RADAR_RADIUS * scale;
            const y = Math.sin(angle) * this.QUALITY_RADAR_RADIUS * scale;
            return `${x},${y}`;
        }).join(' ');
    }

    /**
     * Pre-computed grid polygon strings for the 4 scale levels.
     */
    readonly qualityGridStrings = [0.25, 0.5, 0.75, 1.0].map((level) => this.getQualityGridPoints(level));

    qualityPolygonPoints = computed(() => {
        return this.qualityRadarPoints()
            .map((p) => `${p.dataX},${p.dataY}`)
            .join(' ');
    });

    private applyAction(request: ChecklistActionRequest, loadingKey: string, staleMark: ChecklistSectionType[], onApplied?: () => void) {
        const cId = this.courseId();
        if (cId == null || this.isApplyingAction() || this.sectionLoading().size > 0) return;

        if (!this.validateProblemStatementLength(request.problemStatementMarkdown)) {
            return;
        }

        this.isApplyingAction.set(true);
        this.actionLoadingKey.set(loadingKey);

        this.hyperionApiService
            .applyChecklistAction(cId, request)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (res) => {
                    if (res.applied) {
                        const newProblemStatement = res.updatedProblemStatement ?? this.latestProblemStatement() ?? this.problemStatement();
                        this.latestProblemStatement.set(newProblemStatement);
                        this.problemStatementDiffRequest.emit(newProblemStatement);
                        this.alertService.info('artemisApp.programmingExercise.instructorChecklist.actions.success');
                        onApplied?.();
                        // Mark other sections as stale instead of re-analyzing
                        this.markSectionsStale(staleMark);
                    } else {
                        this.alertService.warning('artemisApp.programmingExercise.instructorChecklist.actions.noChanges');
                    }
                    this.isApplyingAction.set(false);
                    this.actionLoadingKey.set(undefined);
                },
                error: () => {
                    this.alertService.error('artemisApp.programmingExercise.instructorChecklist.actions.error');
                    this.isApplyingAction.set(false);
                    this.actionLoadingKey.set(undefined);
                },
            });
    }

    private markSectionsStale(sections: ChecklistSectionType[]) {
        this.staleSections.update((current) => {
            const n = new Set(current);
            for (const s of sections) {
                n.add(s);
            }
            return n;
        });
    }

    isSectionStale(section: ChecklistSectionType): boolean {
        return this.staleSections().has(section);
    }

    isSectionLoading(section: ChecklistSectionType): boolean {
        return this.sectionLoading().has(section);
    }

    /**
     * Re-analyzes a single section via the section-specific endpoint.
     */
    reanalyzeSection(section: ChecklistSectionType) {
        const cId = this.courseId();
        if (cId == null || this.isLoading() || this.sectionLoading().has(section) || this.isApplyingAction()) return;

        if (!this.validateProblemStatementLength()) {
            return;
        }

        this.updateSet(this.sectionLoading, section, 'add');
        const ex = this.exercise();
        const request = {
            problemStatementMarkdown: this.effectiveProblemStatement(),
            declaredDifficulty: ex.difficulty,
            language: ex.programmingLanguage,
            exerciseId: ex.id,
        };

        this.hyperionApiService
            .analyzeChecklistSection(cId, SECTION_TO_API[section], request)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (res: ChecklistAnalysisResponse) => {
                    const current = this.analysisResult();
                    if (current) {
                        const updated = cloneWith(current, { [SECTION_TO_FIELD[section]]: res[SECTION_TO_FIELD[section]] });
                        this.analysisResult.set(updated);
                    } else {
                        this.analysisResult.set(res);
                    }
                    if (section === 'competencies') {
                        this.linkedCompetencyTitles.set(new Set());
                        this.createdCompetencyTitles.set(new Set());
                        this.selectedCompetencyIndices.set(new Set());
                    }
                    this.updateSet(this.staleSections, section, 'delete');
                    this.updateSet(this.sectionLoading, section, 'delete');
                },
                error: () => {
                    this.alertService.error('artemisApp.programmingExercise.instructorChecklist.actions.error');
                    this.updateSet(this.sectionLoading, section, 'delete');
                },
            });
    }

    private updateAnalysisOptimistically(updater: (current: ChecklistAnalysisResponse) => ChecklistAnalysisResponse) {
        this.analysisResult.update((current) => (current ? updater(current) : current));
    }

    /**
     * Checks if problem statement does not exceed maximum length.
     */
    private validateProblemStatementLength(problemStatement: string = this.effectiveProblemStatement()): boolean {
        if (problemStatement.length <= MAX_PROBLEM_STATEMENT_LENGTH) {
            return true;
        }
        this.alertService.error('artemisApp.programmingExercise.instructorChecklist.problemStatementTooLong', { max: MAX_PROBLEM_STATEMENT_LENGTH });
        return false;
    }

    fixQualityIssue(issue: QualityIssue, index: number) {
        this.applyAction(
            {
                actionType: 'FIX_QUALITY_ISSUE',
                problemStatementMarkdown: this.effectiveProblemStatement(),
                context: {
                    issueDescription: issue.description || '',
                    suggestedFix: issue.suggestedFix || '',
                    category: issue.category || '',
                },
            },
            `fix-issue-${index}`,
            ['competencies', 'difficulty'],
            () => this.updateAnalysisOptimistically((r) => cloneWith(r, { qualityIssues: (r.qualityIssues ?? []).filter((_, i) => i !== index) })),
        );
    }

    fixAllQualityIssues() {
        const issues = this.analysisResult()?.qualityIssues || [];
        const allIssues = issues.map((i, idx) => `${idx + 1}. [${i.category}/${i.severity}] ${i.description} (Fix: ${i.suggestedFix || 'N/A'})`).join('\n');

        this.applyAction(
            {
                actionType: 'FIX_ALL_QUALITY_ISSUES',
                problemStatementMarkdown: this.effectiveProblemStatement(),
                context: { allIssues },
            },
            'fix-all',
            ['competencies', 'difficulty'],
            () => {
                this.updateAnalysisOptimistically((r) => cloneWith(r, { qualityIssues: [] }));
                this.selectedIssueIndices.set(new Set());
            },
        );
    }

    /**
     * Discards a single quality issue from the list without AI action.
     * The quality radar graph updates reactively since qualityScores is a computed signal.
     */
    discardQualityIssue(index: number) {
        this.updateAnalysisOptimistically((r) => cloneWith(r, { qualityIssues: (r.qualityIssues ?? []).filter((_, i) => i !== index) }));
        // Reindex selected indices after removal
        this.selectedIssueIndices.update((current) => {
            const updated = new Set<number>();
            for (const idx of current) {
                if (idx < index) updated.add(idx);
                else if (idx > index) updated.add(idx - 1);
                // idx === index is removed (discarded)
            }
            return updated;
        });
        this.alertService.success('artemisApp.programmingExercise.instructorChecklist.quality.discarded');
    }

    /**
     * Toggles selection state of a quality issue at the given index.
     */
    toggleIssueSelection(index: number) {
        this.selectedIssueIndices.update((current) => {
            const updated = new Set(current);
            if (updated.has(index)) {
                updated.delete(index);
            } else {
                updated.add(index);
            }
            return updated;
        });
    }

    /**
     * Returns whether a quality issue at the given index is selected.
     */
    isIssueSelected(index: number): boolean {
        return this.selectedIssueIndices().has(index);
    }

    /**
     * Selects all quality issues.
     */
    selectAllIssues() {
        const count = this.analysisResult()?.qualityIssues?.length ?? 0;
        this.selectedIssueIndices.set(new Set(Array.from({ length: count }, (_, i) => i)));
    }

    /**
     * Deselects all quality issues.
     */
    deselectAllIssues() {
        this.selectedIssueIndices.set(new Set());
    }

    /**
     * Whether all quality issues are currently selected.
     */
    allIssuesSelected(): boolean {
        const count = this.analysisResult()?.qualityIssues?.length ?? 0;
        return count > 0 && this.selectedIssueIndices().size === count;
    }

    /**
     * Fixes all currently selected quality issues via AI in a single batch action.
     */
    fixSelectedIssues() {
        const issues = this.analysisResult()?.qualityIssues ?? [];
        const selected = this.selectedIssueIndices();
        if (selected.size === 0) return;

        const selectedIssues = [...selected]
            .sort((a, b) => a - b)
            .map((i) => issues[i])
            .filter(Boolean);
        const allIssues = selectedIssues.map((i, idx) => `${idx + 1}. [${i.category}/${i.severity}] ${i.description} (Fix: ${i.suggestedFix || 'N/A'})`).join('\n');

        this.applyAction(
            {
                actionType: 'FIX_ALL_QUALITY_ISSUES',
                problemStatementMarkdown: this.effectiveProblemStatement(),
                context: { allIssues },
            },
            'fix-selected',
            ['competencies', 'difficulty'],
            () => {
                this.updateAnalysisOptimistically((r) => cloneWith(r, { qualityIssues: (r.qualityIssues ?? []).filter((_, i) => !selected.has(i)) }));
                this.selectedIssueIndices.set(new Set());
            },
        );
    }

    /**
     * Discards all currently selected quality issues from the list without AI action.
     * The quality radar graph updates reactively since qualityScores is a computed signal.
     */
    discardSelectedIssues() {
        const selected = this.selectedIssueIndices();
        if (selected.size === 0) return;

        this.updateAnalysisOptimistically((r) => cloneWith(r, { qualityIssues: (r.qualityIssues ?? []).filter((_, i) => !selected.has(i)) }));
        this.selectedIssueIndices.set(new Set());
        this.alertService.success('artemisApp.programmingExercise.instructorChecklist.quality.discardedMultiple');
    }

    /**
     * Toggles selection state of a competency at the given index.
     */
    toggleCompetencySelection(index: number) {
        this.selectedCompetencyIndices.update((current) => {
            const updated = new Set(current);
            if (updated.has(index)) {
                updated.delete(index);
            } else {
                updated.add(index);
            }
            return updated;
        });
    }

    /**
     * Returns whether a competency at the given index is selected.
     */
    isCompetencySelected(index: number): boolean {
        return this.selectedCompetencyIndices().has(index);
    }

    /**
     * Selects all competencies.
     */
    selectAllCompetencies() {
        const count = this.analysisResult()?.inferredCompetencies?.length ?? 0;
        this.selectedCompetencyIndices.set(new Set(Array.from({ length: count }, (_, i) => i)));
    }

    /**
     * Deselects all competencies.
     */
    deselectAllCompetencies() {
        this.selectedCompetencyIndices.set(new Set());
    }

    /**
     * Whether all competencies are currently selected.
     */
    allCompetenciesSelected = computed(() => {
        const count = this.analysisResult()?.inferredCompetencies?.length ?? 0;
        return count > 0 && this.selectedCompetencyIndices().size === count;
    });

    /**
     * Discards a single inferred competency from the list without any server action.
     */
    discardCompetency(index: number) {
        const toDiscard = this.analysisResult()?.inferredCompetencies?.[index];
        if (!toDiscard) return;
        this.unlinkDiscardedCompetencies([toDiscard]);
        this.updateAnalysisOptimistically((r) => cloneWith(r, { inferredCompetencies: (r.inferredCompetencies ?? []).filter((_, i) => i !== index) }));
        this.selectedCompetencyIndices.update((current) => {
            const updated = new Set<number>();
            for (const idx of current) {
                if (idx < index) updated.add(idx);
                else if (idx > index) updated.add(idx - 1);
            }
            return updated;
        });
        this.expandedCompetencies.update((current) => {
            const updated = new Set<number>();
            for (const idx of current) {
                if (idx < index) updated.add(idx);
                else if (idx > index) updated.add(idx - 1);
            }
            return updated;
        });
        this.alertService.success('artemisApp.programmingExercise.instructorChecklist.competencies.discarded');
    }

    /**
     * Discards all currently selected competencies from the list without any server action.
     */
    discardSelectedCompetencies() {
        const selected = this.selectedCompetencyIndices();
        if (selected.size === 0) return;

        const allInferred = this.analysisResult()?.inferredCompetencies ?? [];
        const toDiscard = allInferred.filter((_, i) => selected.has(i));
        this.unlinkDiscardedCompetencies(toDiscard);
        this.updateAnalysisOptimistically((r) => cloneWith(r, { inferredCompetencies: (r.inferredCompetencies ?? []).filter((_, i) => !selected.has(i)) }));
        this.selectedCompetencyIndices.set(new Set());
        // Reindex expanded competencies: remove discarded, shift down indices above removed ones
        this.expandedCompetencies.update((current) => {
            const sortedRemoved = [...selected].sort((a, b) => a - b);
            const updated = new Set<number>();
            for (const idx of current) {
                if (selected.has(idx)) continue;
                const shift = sortedRemoved.filter((r) => r < idx).length;
                updated.add(idx - shift);
            }
            return updated;
        });
        this.alertService.success(
            selected.size === 1
                ? 'artemisApp.programmingExercise.instructorChecklist.competencies.discarded'
                : 'artemisApp.programmingExercise.instructorChecklist.competencies.discardedMultiple',
        );
    }

    /**
     * Applies only the currently selected inferred competencies (link or create).
     */
    applySelectedCompetencies() {
        const selected = this.selectedCompetencyIndices();
        if (selected.size === 0) return;
        const allInferred = this.analysisResult()?.inferredCompetencies ?? [];
        const selectedInferred = [...selected]
            .sort((a, b) => a - b)
            .map((i) => allInferred[i])
            .filter(Boolean);
        if (selectedInferred.length === 0) return;
        this.selectedCompetencyIndices.set(new Set());
        this.applyCompetenciesFromList(selectedInferred);
    }

    adaptDifficulty(targetDifficulty: SuggestedDifficulty) {
        const current = this.exercise()?.difficulty || 'unknown';
        const assessment = this.analysisResult()?.difficultyAssessment;
        const reasoning = assessment?.reasoning || '';

        this.applyAction(
            {
                actionType: 'ADAPT_DIFFICULTY',
                problemStatementMarkdown: this.effectiveProblemStatement(),
                context: {
                    targetDifficulty,
                    currentDifficulty: current,
                    reasoning,
                    taskCount: String(assessment?.taskCount ?? 'unknown'),
                    testCount: String(assessment?.testCount ?? 'unknown'),
                },
            },
            `adapt-${targetDifficulty}`,
            ['quality', 'competencies'],
            () => {
                this.updateAnalysisOptimistically((r) =>
                    cloneWith(r, {
                        // `?? {}` preserves the previous Object.assign behaviour when no assessment exists yet.
                        difficultyAssessment: cloneWith(r.difficultyAssessment ?? {}, {
                            suggested: targetDifficulty,
                            delta: 'MATCH',
                            reasoning: this.translateService.instant('artemisApp.programmingExercise.instructorChecklist.actions.adaptedReasoning', {
                                difficulty: targetDifficulty,
                            }),
                        }),
                    }),
                );
                this.localDeclaredDifficulty.set(targetDifficulty);
                this.difficultyChange.emit(targetDifficulty);
            },
        );
    }

    isActionLoading(key: string): boolean {
        return this.actionLoadingKey() === key;
    }

    /**
     * Maps an inferred taxonomy level string to CompetencyTaxonomy enum
     */
    private mapTaxonomy(level: string | undefined): CompetencyTaxonomy | undefined {
        if (!level) return undefined;
        const upper = level.toUpperCase();
        if (Object.values(CompetencyTaxonomy).includes(upper as CompetencyTaxonomy)) {
            return upper as CompetencyTaxonomy;
        }
        return undefined;
    }

    /**
     * Loads course competencies, using the cached value if already populated.
     * @param forceReload if true, bypasses the cache and fetches fresh data from the server
     */
    private loadCourseCompetencies(forceReload = false): Observable<CourseCompetency[]> {
        if (!forceReload) {
            const cached = this.courseCompetencies();
            if (cached.length > 0) {
                return of(cached);
            }
        }
        return this.competencyService.getAllForCourse(this.courseId()).pipe(
            map((res) => {
                const competencies = res.body ?? [];
                this.courseCompetencies.set(competencies);
                return competencies;
            }),
        );
    }

    /**
     * Applies all inferred competencies (link or create).
     */
    applyCompetencies(): void {
        const inferred = this.analysisResult()?.inferredCompetencies ?? [];
        this.applyCompetenciesFromList(inferred);
    }

    /**
     * Unified method: links inferred competencies to matching course competencies,
     * then creates new course competencies for any that couldn't be matched and links those too.
     *
     * Matching strategy (per inferred competency):
     *   1. Use AI-provided matchedCourseCompetencyId if available and still exists
     *   2. If unmatched, create a new course competency and link it
     */
    private applyCompetenciesFromList(inferred: InferredCompetency[]): void {
        if (this.isSyncingCompetencies()) return;

        this.isSyncingCompetencies.set(true);
        const exercise = this.exercise();
        const courseId = this.courseId();

        this.loadCourseCompetencies(true)
            .pipe(
                switchMap(() => {
                    const { allLinks, newlyLinked, toCreate, toCreateInferred, linkedIds } = this.reconcileCompetencies(inferred, exercise);
                    if (toCreate.length === 0) {
                        this.finishApply(allLinks, newlyLinked, new Set());
                        return EMPTY;
                    }
                    const create$ = toCreate.map((comp) =>
                        this.competencyService.createFromHyperionChecklist(comp, courseId).pipe(
                            map((response) => ({ success: true as const, response })),
                            catchError(() => of({ success: false as const, response: undefined })),
                        ),
                    );
                    return from(create$).pipe(
                        concatMap((obs) => obs),
                        toArray(),
                        tap((results) => {
                            const newlyCreated = new Set<string>();
                            let failureCount = 0;
                            for (let i = 0; i < results.length; i++) {
                                const result = results[i];
                                if (!result.success) {
                                    failureCount++;
                                    continue;
                                }
                                const created = result.response?.body;
                                if (created?.id && !linkedIds.has(created.id)) {
                                    allLinks.push(new CompetencyExerciseLink(created, exercise, this.computeRelevanceWeight(toCreateInferred[i]), true));
                                    linkedIds.add(created.id);
                                    newlyCreated.add((created.title ?? '').toLowerCase());
                                    this.courseCompetencies.update((current) => [...current, created]);
                                }
                            }
                            this.finishApply(allLinks, newlyLinked, newlyCreated);
                            if (failureCount > 0 && failureCount < results.length) {
                                this.alertService.warning('artemisApp.programmingExercise.instructorChecklist.competencies.syncError');
                            } else if (failureCount === results.length) {
                                this.alertService.error('artemisApp.programmingExercise.instructorChecklist.competencies.syncError');
                            }
                        }),
                        catchError(() => {
                            this.finishApply(allLinks, newlyLinked, new Set());
                            this.alertService.error('artemisApp.programmingExercise.instructorChecklist.competencies.syncError');
                            return EMPTY;
                        }),
                    );
                }),
                takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
                error: () => {
                    this.alertService.error('artemisApp.programmingExercise.instructorChecklist.competencies.syncError');
                    this.isSyncingCompetencies.set(false);
                },
            });
    }

    /**
     * Helper to finalize applyCompetencies: emits links, updates tracking sets, shows alerts.
     */
    private finishApply(allLinks: CompetencyExerciseLink[], linked: Set<string>, created: Set<string>): void {
        const totalNew = linked.size + created.size;
        if (totalNew > 0) {
            this.competencyLinksChange.emit(allLinks);
            this.linkedCompetencyTitles.set(new Set([...this.linkedCompetencyTitles(), ...linked, ...created]));
            if (created.size > 0) {
                this.createdCompetencyTitles.set(new Set([...this.createdCompetencyTitles(), ...created]));
            }
            this.alertService.success('artemisApp.programmingExercise.instructorChecklist.competencies.syncSuccess');
        } else {
            this.alertService.warning('artemisApp.programmingExercise.instructorChecklist.competencies.allLinked');
        }
        this.isSyncingCompetencies.set(false);
    }

    /**
     * Reconciles inferred competencies against existing course competencies.
     * Links matching competencies and queues unmatched ones for creation.
     */
    private reconcileCompetencies(inferred: InferredCompetency[], exercise: ProgrammingExercise) {
        const courseComps = this.courseCompetencies();
        const competencyById = new Map(courseComps.filter((c) => c.id != null).map((c) => [c.id!, c]));
        const existingCompIds = new Set(courseComps.filter((c) => c.id != null).map((c) => c.id!));

        const existingTitles = new Set(courseComps.map((c) => c.title?.toLowerCase().trim()).filter((t): t is string => !!t));
        const reconciledCreated = new Set([...this.createdCompetencyTitles()].filter((t) => existingTitles.has(t)));
        this.createdCompetencyTitles.set(reconciledCreated);

        const existingLinks = exercise?.competencyLinks ?? [];
        const linkedIds = new Set(existingLinks.map((link) => link.competency?.id).filter((id): id is number => id != null));
        const allLinks: CompetencyExerciseLink[] = [...existingLinks];
        const newlyLinked = new Set<string>();
        const toCreate: Competency[] = [];
        const toCreateInferred: InferredCompetency[] = [];

        for (const comp of inferred) {
            const title = comp.competencyTitle?.trim();
            if (!title) continue;

            let courseComp: CourseCompetency | undefined;
            const matchId = comp.matchedCourseCompetencyId;
            if (matchId != null && matchId > 0 && existingCompIds.has(matchId)) {
                courseComp = competencyById.get(matchId);
            }

            if (courseComp?.id && !linkedIds.has(courseComp.id)) {
                allLinks.push(new CompetencyExerciseLink(courseComp, exercise, this.computeRelevanceWeight(comp), true));
                linkedIds.add(courseComp.id);
                newlyLinked.add(title.toLowerCase());
            } else if (!courseComp && !reconciledCreated.has(title.toLowerCase())) {
                const newComp = new Competency();
                newComp.title = title;
                newComp.description = comp.whyThisMatches ?? `Inferred from problem statement analysis. Evidence: ${(comp.evidence ?? []).join('; ')}`;
                newComp.taxonomy = this.mapTaxonomy(comp.taxonomyLevel);
                toCreate.push(newComp);
                toCreateInferred.push(comp);
            }
        }

        return { allLinks, newlyLinked, toCreate, toCreateInferred, linkedIds };
    }

    /**
     * Removes exercise competency links for the given discarded inferred competencies and
     * emits the updated link list. Also cleans up tracking sets.
     */
    private unlinkDiscardedCompetencies(discarded: InferredCompetency[]): void {
        if (discarded.length === 0) return;

        // Collect IDs and titles for unlink logic.
        // - idsToRemove: precise — always used to remove a matching link by ID.
        // - titlesForLinkFilter: only used to remove a link by title when no ID is available
        //   (avoids false-positive removal of a different competency that shares the same title).
        // - allTitles: always used to clean the title-indexed tracking sets.
        const idsToRemove = new Set<number>();
        const titlesForLinkFilter = new Set<string>();
        const allTitles = new Set<string>();
        for (const comp of discarded) {
            const matchId = comp.matchedCourseCompetencyId;
            const title = (comp.competencyTitle ?? '').toLowerCase().trim();
            if (matchId != null && matchId > 0) {
                idsToRemove.add(matchId);
            } else if (title) {
                // Only fall back to title matching for links when there is no precise ID —
                // otherwise a different competency sharing the same title could be unlinked.
                titlesForLinkFilter.add(title);
            }
            if (title) {
                allTitles.add(title);
            }
        }

        // Filter out those links from the current authoritative list
        const updatedLinks = this.competencyLinks().filter((link) => {
            const linkId = link.competency?.id;
            if (linkId != null && idsToRemove.has(linkId)) return false;
            const linkTitle = (link.competency?.title ?? '').toLowerCase().trim();
            return !titlesForLinkFilter.has(linkTitle);
        });

        if (updatedLinks.length !== this.competencyLinks().length) {
            this.competencyLinksChange.emit(updatedLinks);
            this.linkedCompetencyTitles.update((current) => {
                const updated = new Set(current);
                for (const t of allTitles) updated.delete(t);
                return updated;
            });
            this.createdCompetencyTitles.update((current) => {
                const updated = new Set(current);
                for (const t of allTitles) updated.delete(t);
                return updated;
            });
        }
    }

    /**
     * Checks if an inferred competency has been linked to the exercise.
     * Uses the authoritative competencyLinks input kept in sync by the parent so
     * that manual unchecks in the competency selector are reflected immediately.
     */
    isCompetencyLinked(comp: InferredCompetency): boolean {
        const links = this.competencyLinks();
        const matchId = comp.matchedCourseCompetencyId;
        if (matchId != null && matchId > 0) {
            if (links.some((link) => link.competency?.id === matchId)) return true;
        }
        const title = (comp.competencyTitle ?? '').toLowerCase().trim();
        return links.some((link) => (link.competency?.title ?? '').toLowerCase().trim() === title);
    }

    /**
     * Computes the relevance weight for a competency link based on AI-inferred data.
     * Primary competencies get HIGH weight, high-confidence ones get MEDIUM, others get LOW.
     */
    private computeRelevanceWeight(comp: InferredCompetency): number {
        if (comp.isLikelyPrimary) {
            return HIGH_COMPETENCY_LINK_WEIGHT;
        }
        if (comp.confidence != null && comp.confidence >= CONFIDENCE_MEDIUM_THRESHOLD) {
            return MEDIUM_COMPETENCY_LINK_WEIGHT;
        }
        return LOW_COMPETENCY_LINK_WEIGHT;
    }

    private updateSet<T>(sig: WritableSignal<Set<T>>, item: T, op: 'add' | 'delete') {
        sig.update((s) => {
            const n = new Set(s);
            n[op](item);
            return n;
        });
    }

    /** Counts tasks and unique test cases by parsing [task] markers in the problem statement. */
    private countTasksAndTests(problemStatement: string): { tasks: number; tests: number } {
        const matches = [...problemStatement.matchAll(taskRegex)];
        let taskCount = 0;
        const testNames = new Set<string>();

        for (const match of matches) {
            taskCount++;
            // taskRegex capture group 2: comma-separated test case names
            const testList = match[2]?.trim();
            if (testList) {
                testList
                    .split(',')
                    .map((t) => t.trim())
                    .filter(Boolean)
                    .forEach((t) => {
                        testNames.add(t);
                    });
            }
        }

        return { tasks: taskCount, tests: testNames.size };
    }
}
