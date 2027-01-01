import { ChangeDetectionStrategy, Component, computed, input, linkedSignal } from '@angular/core';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabPanelComponent, TumAetUiTabPanelsComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HyperionEmptyComponent } from 'app/hyperion/exercise-generation/artifacts/hyperion-empty.component';
import { HyperionMarkdownComponent } from 'app/hyperion/exercise-generation/artifacts/hyperion-markdown.component';
import { artifactFiles } from 'app/hyperion/exercise-generation/artifacts/hyperion-artifact-file';
import { getRetainedGenerationArtifactsResource } from 'app/openapi/api/hyperion-exercise-generation-resources';
import { HyperionFileChangeListComponent } from './hyperion-file-change-list.component';
import { TeachingReviewContext } from '../model/hyperion-teaching-review';
import { HyperionTeachingReviewComponent } from './hyperion-teaching-review.component';
import { ExerciseGenerationFileChange } from 'app/hyperion/exercise-generation/hyperion-generation-stream.model';

/** The approved design, live file inventory and an on-demand read-only snapshot during review. */
@Component({
    selector: 'jhi-hyperion-artifacts',
    templateUrl: './hyperion-artifacts.component.html',
    styleUrl: './hyperion-artifacts.component.css',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TranslateDirective,
        ArtemisTranslatePipe,
        HyperionEmptyComponent,
        HyperionMarkdownComponent,
        HyperionFileChangeListComponent,
        HyperionTeachingReviewComponent,
        TumAetUiTabComponent,
        TumAetUiTabListComponent,
        TumAetUiTabPanelComponent,
        TumAetUiTabPanelsComponent,
        TumAetUiTabsComponent,
    ],
})
export class HyperionArtifactsComponent {
    readonly jobId = input<string>();
    readonly previewExerciseId = input<number>();
    readonly teachingContext = input<TeachingReviewContext>();
    readonly specDocument = input<string>();
    readonly files = input<readonly ExerciseGenerationFileChange[]>([]);
    readonly running = input(false);
    readonly terminal = input(false);
    readonly savedToExercise = input(false);
    readonly adapting = input(false);
    readonly variant = input(false);

    protected readonly activeTab = linkedSignal({ source: this.jobId, computation: (): string => 'spec' });
    protected readonly artifacts = computed(() => artifactFiles(this.files()));
    protected readonly fileCount = computed(() => this.artifacts().length);
    protected readonly hasSpec = computed(() => !!this.specDocument()?.trim());
    protected readonly showDesign = computed(() => !this.adapting() && (!this.variant() || this.running() || this.hasSpec()));
    protected readonly showDraft = computed(() => this.previewExerciseId() !== undefined && !!this.jobId());
    protected readonly selectedTab = computed(() => {
        if (this.activeTab() === 'draft' && this.showDraft()) return 'draft';
        if (this.activeTab() === 'teaching' && this.teachingContext()) return 'teaching';
        return this.showDesign() && this.activeTab() !== 'files' ? 'spec' : 'files';
    });
    private readonly preview = getRetainedGenerationArtifactsResource(
        computed(() => {
            if (this.selectedTab() === 'draft') return this.previewExerciseId();
            const context = this.teachingContext();
            return this.selectedTab() === 'teaching' && context?.versionId ? context.exerciseId : undefined;
        }),
    );
    protected readonly loadingDraft = this.preview.isLoading;
    protected readonly draft = computed(() => {
        const snapshot = this.preview.hasValue() ? this.preview.value() : undefined;
        return snapshot && snapshot.jobId === this.jobId() && (snapshot.files.length || snapshot.problemStatement) ? snapshot : undefined;
    });
    protected readonly specTitleKey = computed(() => `artemisApp.hyperion.generation.artifacts.${this.variant() ? 'variantSpecTitle' : 'specTitle'}`);
    protected readonly specHintKey = computed(() => `artemisApp.hyperion.generation.artifacts.${this.variant() ? 'variantSpecHint' : 'specHint'}`);
    protected readonly hintKey = computed(() => `artemisApp.hyperion.generation.artifacts.${this.savedToExercise() ? 'savedHint' : 'notSavedHint'}`);
    protected readonly specEmptyTitleKey = computed(
        () => `artemisApp.hyperion.generation.artifacts.${this.terminal() ? 'specNone' : this.variant() ? 'variantSpecPending' : 'specPending'}`,
    );
    protected readonly specEmptyHintKey = computed(
        () => `artemisApp.hyperion.generation.artifacts.${this.terminal() ? 'notKeptHint' : this.variant() ? 'variantSpecPendingHint' : 'specPendingHint'}`,
    );
    protected readonly filesEmptyTitleKey = computed(() => `artemisApp.hyperion.generation.artifacts.${this.terminal() ? 'filesNone' : 'filesPending'}`);
    protected readonly filesEmptyHintKey = computed(() => `artemisApp.hyperion.generation.artifacts.${this.terminal() ? 'notKeptHint' : 'filesPendingHint'}`);

    protected onTabChange(value: string | number | undefined): void {
        if (value === 'files' || (value === 'spec' && this.showDesign()) || (value === 'draft' && this.showDraft()) || (value === 'teaching' && this.teachingContext())) {
            this.activeTab.set(value);
        }
    }
}
