import { Component, OnDestroy, computed, effect, inject, input, model, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiInputNumberComponent } from '@tumaet/ui-angular/input-number';
import { TumAetUiMultiSelectComponent } from '@tumaet/ui-angular/multi-select';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { QuizAiGeneratedQuestionCardComponent } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generated-question-card/quiz-ai-generated-question-card.component';
import { GeneratedQuestion, GeneratedQuestionType, GenerationLanguage } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.types';
import { QuizAiGenerationService } from 'app/hyperion/quiz/quiz-ai-generation-modal/quiz-ai-generation.service';
import { finalize, map } from 'rxjs/operators';
import { Subscription } from 'rxjs';
import { QuizQuestionGenerationRequest } from 'app/openapi/model/quiz-question-generation-request';
import { CourseCompetency } from 'app/atlas/shared/entities/competency.model';
import { toCourseCompetency } from 'app/atlas/shared/dto/course-competency-response.dto';
import { CourseCompetencyApi } from 'app/openapi/api/course-competency-api';

type GenerationMode = 'free-topic' | 'competency-graph';

@Component({
    selector: 'jhi-quiz-ai-generation-modal',
    templateUrl: './quiz-ai-generation-modal.component.html',
    styleUrl: './quiz-ai-generation-modal.component.css',
    imports: [
        TumAetUiButtonDirective,
        TumAetUiDialogComponent,
        TumAetUiInputDirective,
        TumAetUiInputNumberComponent,
        TumAetUiMultiSelectComponent,
        TumAetUiTooltipDirective,
        FormsModule,
        TranslateDirective,
        FaIconComponent,
        ArtemisTranslatePipe,
        QuizAiGeneratedQuestionCardComponent,
    ],
})
export class QuizAiGenerationModalComponent implements OnDestroy {
    private alertService = inject(AlertService);
    private quizAiGenerationService = inject(QuizAiGenerationService);
    private courseCompetencyApi = inject(CourseCompetencyApi);

    protected readonly faQuestionCircle = faQuestionCircle;
    protected readonly faTimes = faTimes;
    visible = model.required<boolean>();
    courseId = input<number>();
    addQuestions = output<GeneratedQuestion[]>();

    // shared
    mode = signal<GenerationMode>('free-topic');
    optionalPrompt = signal('');
    numberOfQuestions = signal(3);
    language = signal<GenerationLanguage>('en');
    selectedQuestionTypes = signal<GeneratedQuestionType[]>(['single-choice']);
    generatedQuestions = signal<GeneratedQuestion[]>([]);
    isGenerating = signal(false);
    loadingPhraseIndex = signal(0);
    loadingDotsCount = signal(0);

    // free-topic mode
    topic = signal('');
    difficulty = signal(50);

    // competency-graph mode
    courseCompetencies = signal<CourseCompetency[]>([]);
    selectedCompetencies = signal<CourseCompetency[]>([]);
    isLoadingCompetencies = signal(false);
    /** Tracks the courseId for which a competency load was last attempted (success or failure). */
    private competenciesLoadedForCourseId = signal<number | null>(null);

    readonly questionTypes: GeneratedQuestionType[] = ['single-choice', 'multiple-choice', 'true-false'];
    readonly languages: GenerationLanguage[] = ['en', 'de'];
    readonly loadingPhraseKeys = [
        'artemisApp.quizExercise.aiGeneration.actions.loading.thinking',
        'artemisApp.quizExercise.aiGeneration.actions.loading.analyzing',
        'artemisApp.quizExercise.aiGeneration.actions.loading.generating',
        'artemisApp.quizExercise.aiGeneration.actions.loading.refining',
    ] as const;

    /** The multi-select identifies competencies by id, so the selection survives a reload of the competency list. */
    readonly selectedCompetencyIds = computed(() => this.selectedCompetencies().map((competency) => competency.id));
    readonly isCompetencyMode = computed(() => this.mode() === 'competency-graph');
    readonly hasCompetencies = computed(() => this.courseCompetencies().length > 0);
    readonly hasGeneratedQuestions = computed(() => this.generatedQuestions().length > 0);
    readonly canGenerate = computed(() => {
        if (!this.courseId() || this.selectedQuestionTypes().length === 0) {
            return false;
        }
        if (!this.isCompetencyMode()) {
            return !!this.topic().trim();
        }
        return this.selectedCompetencies().length > 0;
    });

    private loadingPhraseIntervalId?: ReturnType<typeof setInterval>;
    private loadingDotsIntervalId?: ReturnType<typeof setInterval>;
    private generationSubscription?: Subscription;
    private competencySubscription?: Subscription;

    constructor() {
        // Load competencies once per open/course cycle; guards against infinite retries on empty
        // results or request failures by keying on competenciesLoadedForCourseId, not list length.
        effect(() => {
            const courseId = this.courseId();
            if (this.visible() && courseId && this.competenciesLoadedForCourseId() !== courseId && !this.isLoadingCompetencies()) {
                this.loadCompetencies(courseId);
            }
        });
        // Reset the load-guard when the modal closes so the next open cycle triggers a fresh load.
        effect(() => {
            if (!this.visible()) {
                this.competenciesLoadedForCourseId.set(null);
            }
        });
        // If competencies finish loading and there are none, fall back to free-topic
        effect(() => {
            if (!this.isLoadingCompetencies() && !this.hasCompetencies() && this.isCompetencyMode()) {
                this.mode.set('free-topic');
            }
        });
    }

    private loadCompetencies(courseId: number): void {
        this.isLoadingCompetencies.set(true);
        this.competencySubscription = this.courseCompetencyApi
            .getCourseCompetenciesWithProgress(courseId)
            .pipe(
                map((competencies) => competencies.map(toCourseCompetency)),
                finalize(() => {
                    this.isLoadingCompetencies.set(false);
                    // Mark this courseId as attempted so the effect does not retry on empty list or error.
                    this.competenciesLoadedForCourseId.set(courseId);
                }),
            )
            .subscribe({
                next: (competencies) => this.courseCompetencies.set(competencies),
                error: () => this.alertService.error('artemisApp.quizExercise.aiGeneration.errors.competencyLoadFailed'),
            });
    }

    close(): void {
        this.visible.set(false);
    }

    selectMode(mode: GenerationMode): void {
        this.mode.set(mode);
    }

    onCompetencySelectionChange(selectedIds: unknown[]): void {
        this.selectedCompetencies.set(this.courseCompetencies().filter((competency) => selectedIds.includes(competency.id)));
    }

    toggleQuestionType(type: GeneratedQuestionType): void {
        const currentlySelectedTypes = this.selectedQuestionTypes();
        if (currentlySelectedTypes.includes(type)) {
            this.selectedQuestionTypes.set(currentlySelectedTypes.filter((selectedType) => selectedType !== type));
            return;
        }
        this.selectedQuestionTypes.set([...currentlySelectedTypes, type]);
    }

    selectLanguage(language: GenerationLanguage): void {
        this.language.set(language);
    }

    isLanguageSelected(language: GenerationLanguage): boolean {
        return this.language() === language;
    }

    isQuestionTypeSelected(type: GeneratedQuestionType): boolean {
        return this.selectedQuestionTypes().includes(type);
    }

    generateQuestions(): void {
        const courseId = this.courseId();
        if (!courseId || !this.canGenerate()) {
            this.alertService.error('artemisApp.quizExercise.aiGeneration.errors.invalidConfiguration');
            return;
        }

        const difficulty = Math.max(0, Math.min(100, this.difficulty()));
        const request: QuizQuestionGenerationRequest = this.isCompetencyMode()
            ? {
                  competencyIds: this.selectedCompetencies()
                      .map((c) => c.id)
                      .filter((id): id is number => id !== undefined),
                  optionalPrompt: this.optionalPrompt().trim() || undefined,
                  language: this.language(),
                  questionTypes: this.selectedQuestionTypes(),
                  numberOfQuestions: Math.max(1, this.numberOfQuestions() ?? 1),
                  difficulty,
              }
            : {
                  topic: this.topic().trim(),
                  optionalPrompt: this.optionalPrompt().trim() || undefined,
                  language: this.language(),
                  questionTypes: this.selectedQuestionTypes(),
                  numberOfQuestions: Math.max(1, this.numberOfQuestions() ?? 1),
                  difficulty,
              };

        this.startLoadingAnimation();
        this.generationSubscription = this.quizAiGenerationService
            .generateQuizQuestions(courseId, request)
            .pipe(finalize(() => this.stopLoadingAnimation()))
            .subscribe({
                next: (generatedQuestions) => {
                    this.generatedQuestions.set(generatedQuestions);
                },
                error: () => {
                    this.alertService.error('artemisApp.quizExercise.aiGeneration.errors.generationFailed');
                },
            });
    }

    getQuestionTypeLabelKey(type: GeneratedQuestionType): string {
        return `artemisApp.quizExercise.aiGeneration.types.${type}`;
    }

    getLanguageLabelKey(language: GenerationLanguage): string {
        return `artemisApp.quizExercise.aiGeneration.languages.${language}`;
    }

    getResultCountTextKey(): string {
        return this.generatedQuestions().length === 1
            ? 'artemisApp.quizExercise.aiGeneration.preview.oneResultGenerated'
            : 'artemisApp.quizExercise.aiGeneration.preview.multipleResultsGenerated';
    }

    getResultCountTranslateValues() {
        return { count: this.generatedQuestions().length };
    }

    addGeneratedQuestionsToQuiz(): void {
        const questions = this.generatedQuestions();
        if (!questions.length) {
            return;
        }
        this.addQuestions.emit(questions);
        this.generatedQuestions.set([]);
        this.close();
    }

    getCurrentLoadingPhraseKey(): string {
        return this.loadingPhraseKeys[this.loadingPhraseIndex()];
    }

    getLoadingDots(): string {
        return '.'.repeat(this.loadingDotsCount());
    }

    ngOnDestroy(): void {
        this.generationSubscription?.unsubscribe();
        this.competencySubscription?.unsubscribe();
        this.stopLoadingAnimation();
    }

    private startLoadingAnimation(): void {
        this.stopLoadingAnimation();
        this.isGenerating.set(true);
        this.loadingPhraseIndex.set(0);
        this.loadingDotsCount.set(0);

        this.loadingPhraseIntervalId = setInterval(() => {
            this.loadingPhraseIndex.update((index) => (index + 1) % this.loadingPhraseKeys.length);
        }, 2200);

        this.loadingDotsIntervalId = setInterval(() => {
            this.loadingDotsCount.update((count) => (count + 1) % 4);
        }, 400);
    }

    private stopLoadingAnimation(): void {
        this.isGenerating.set(false);
        if (this.loadingPhraseIntervalId) {
            clearInterval(this.loadingPhraseIntervalId);
            this.loadingPhraseIntervalId = undefined;
        }
        if (this.loadingDotsIntervalId) {
            clearInterval(this.loadingDotsIntervalId);
            this.loadingDotsIntervalId = undefined;
        }
    }
}
