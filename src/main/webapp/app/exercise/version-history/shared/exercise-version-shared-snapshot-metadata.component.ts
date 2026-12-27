import { ChangeDetectionStrategy, Component, Injector, afterNextRender, computed, effect, inject, input } from '@angular/core';
import { TranslateService } from '@ngx-translate/core';
import { IncludedInOverallScore } from 'app/exercise/shared/entities/exercise/exercise.model';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ExerciseSnapshotDTO } from 'app/exercise/synchronization/metadata/exercise-metadata-snapshot.dto';
import { ProgrammingExercisePlantUmlExtensionWrapper } from 'app/programming/shared/instructions-render/extensions/programming-exercise-plant-uml.extension';
import { ProgrammingExerciseTaskExtensionWrapper } from 'app/programming/shared/instructions-render/extensions/programming-exercise-task.extension';
import { ExerciseStatementStylesDirective } from 'app/foundation/directives/exercise-statement-styles.directive';
import { ProblemStatementDirective } from 'app/exercise/shared/problem-statement.directive';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { booleanLabel } from 'app/exercise/version-history/shared/version-history.utils';
import dayjs from 'dayjs/esm';
import { TumAetUiPanelComponent } from '@tumaet/ui-angular/panel';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';

/** A label/value pair for a plain-text or numeric metadata field. */
interface MetadataField {
    label: string;
    value?: string | number;
    /** Display-ready value: the raw value or a dash placeholder when missing. */
    displayValue: string | number;
}

/** A label/value pair for a date metadata field. */
interface MetadataDateField {
    label: string;
    value?: dayjs.Dayjs;
}

/**
 * Renders the exercise-type-agnostic portion of a version snapshot:
 * general settings, dates, categories, complaint flags, problem statement,
 * and grading instructions.
 */
@Component({
    selector: 'jhi-exercise-version-shared-snapshot-metadata',
    templateUrl: './exercise-version-shared-snapshot-metadata.component.html',
    styleUrls: ['./exercise-version-shared-snapshot-metadata.component.css'],
    imports: [ExerciseStatementStylesDirective, ProblemStatementDirective, TumAetUiPanelComponent, TumAetUiTagComponent, TranslateDirective, ArtemisDatePipe],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExerciseVersionSharedSnapshotMetadataComponent {
    private readonly injector = inject(Injector);
    private readonly translateService = inject(TranslateService);
    private readonly plantUmlWrapper = inject(ProgrammingExercisePlantUmlExtensionWrapper);
    private readonly taskWrapper = inject(ProgrammingExerciseTaskExtensionWrapper);

    /** Used only if the browser has to render the texts. */
    protected readonly extensions = [this.taskWrapper.getExtension(), this.plantUmlWrapper.getExtension()];
    private diagramCallbacks: Array<() => void> = [];

    /** The full exercise snapshot to render. */
    readonly snapshot = input.required<ExerciseSnapshotDTO>();

    constructor() {
        this.plantUmlWrapper
            .subscribeForInjectableElementsFound()
            .pipe(takeUntilDestroyed())
            .subscribe((callback) => this.diagramCallbacks.push(callback));
        effect(() => {
            this.diagramCallbacks = [];
            this.plantUmlWrapper.setExerciseId(this.snapshot().id);
            // The wrapper is shared: clear the instance that the instructions of a programming exercise may have left behind.
            this.plantUmlWrapper.setInstanceId(undefined);
        });
    }

    /** Loads the diagrams into the placeholders of a text that the browser has rendered. */
    protected insertDiagrams(): void {
        // The placeholders exist after Angular has written the HTML.
        afterNextRender(
            () => {
                const callbacks = this.diagramCallbacks;
                this.diagramCallbacks = [];
                callbacks.forEach((callback) => callback());
            },
            { injector: this.injector },
        );
    }

    /** General exercise properties (title, short name, difficulty, points, etc.). */
    readonly generalFields = computed<MetadataField[]>(() => {
        const snapshot = this.snapshot();
        return [
            this.toField('artemisApp.exercise.title', snapshot.title),
            this.toField('artemisApp.exercise.shortName', snapshot.shortName),
            this.toField('artemisApp.lecture.channelName', snapshot.channelName),
            this.toField('artemisApp.assessmentMode', this.translateEnum('artemisApp.AssessmentType', snapshot.assessmentType)),
            this.toField('artemisApp.exercise.difficulty', this.translateEnum('artemisApp.DifficultyLevel', snapshot.difficulty)),
            this.toField('artemisApp.exercise.mode', this.humanizeEnum(snapshot.mode)),
            this.toField('artemisApp.exercise.points', snapshot.maxPoints),
            this.toField('artemisApp.exercise.bonusPoints', snapshot.bonusPoints),
            this.toField('artemisApp.exercise.includedInOverallScore', this.getIncludedInScoreLabel(snapshot.includedInOverallScore)),
        ];
    });

    /** Exercise lifecycle dates (release, start, due, assessment due, example solution). */
    readonly dateFields = computed<MetadataDateField[]>(() => {
        const snapshot = this.snapshot();
        return [
            { label: 'artemisApp.exercise.releaseDate', value: this.toDate(snapshot.releaseDate) },
            { label: 'artemisApp.exercise.startDate', value: this.toDate(snapshot.startDate) },
            { label: 'artemisApp.exercise.dueDate', value: this.toDate(snapshot.dueDate) },
            { label: 'artemisApp.exercise.assessmentDueDate', value: this.toDate(snapshot.assessmentDueDate) },
            { label: 'artemisApp.exercise.exampleSolutionPublicationDate', value: this.toDate(snapshot.exampleSolutionPublicationDate) },
        ];
    });

    /** Boolean flags for feedback requests and complaint settings. */
    readonly flagFields = computed<MetadataField[]>(() => {
        const snapshot = this.snapshot();
        return [
            this.toField(
                'artemisApp.programmingExercise.timeline.complaintOnAutomaticAssessment',
                booleanLabel(this.translateService, snapshot.allowComplaintsForAutomaticAssessments),
            ),
        ];
    });

    /** Exercise category tags, falling back to an empty array. */
    readonly categories = computed(() => this.snapshot().categories ?? []);

    /** Creates a metadata field with a pre-computed display value. */
    private toField(label: string, value?: string | number): MetadataField {
        return { label, value, displayValue: value ?? '-' };
    }

    /** Parses an ISO date string into a dayjs instance, or returns `undefined`. */
    private toDate(value?: string): dayjs.Dayjs | undefined {
        return value ? dayjs(value) : undefined;
    }

    /** Replaces underscores with spaces (e.g. `SOME_VALUE` → `SOME VALUE`). */
    private humanizeEnum(value?: string): string | undefined {
        return value ? value.replaceAll('_', ' ') : undefined;
    }

    /** Translates an enum value via i18n, falling back to humanized form if no key exists. */
    private translateEnum(prefix: string, value?: string): string | undefined {
        if (!value) {
            return undefined;
        }
        const key = `${prefix}.${value}`;
        const translated = this.translateService.instant(key);
        return translated === key ? this.humanizeEnum(value) : translated;
    }

    /** Maps an {@link IncludedInOverallScore} enum to a translated display label. */
    private getIncludedInScoreLabel(value?: IncludedInOverallScore): string | undefined {
        if (!value) {
            return undefined;
        }

        switch (value) {
            case IncludedInOverallScore.INCLUDED_COMPLETELY:
                return this.translateService.instant('artemisApp.exercise.yes');
            case IncludedInOverallScore.NOT_INCLUDED:
                return this.translateService.instant('artemisApp.exercise.no');
            case IncludedInOverallScore.INCLUDED_AS_BONUS:
                return this.translateService.instant('artemisApp.exercise.bonus');
            default:
                return this.humanizeEnum(value);
        }
    }
}
