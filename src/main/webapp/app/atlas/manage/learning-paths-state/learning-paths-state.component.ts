import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { HealthStatus } from 'app/openapi/model/health-status';
import { LearningPathHealth } from 'app/openapi/model/learning-path-health';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { ActivatedRoute, Router } from '@angular/router';
import { faSpinner } from '@fortawesome/free-solid-svg-icons/faSpinner';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { lastValueFrom } from 'rxjs';

@Component({
    selector: 'jhi-learning-paths-state',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [TranslateDirective, ArtemisTranslatePipe, FaIconComponent, TumAetUiButtonDirective, TumAetUiProgressSpinnerComponent],
    templateUrl: './learning-paths-state.component.html',
})
export class LearningPathsStateComponent {
    private readonly learningPathApi = inject(LearningPathApi);
    private readonly alertService = inject(AlertService);
    private readonly router = inject(Router);
    private readonly activatedRoute = inject(ActivatedRoute);

    protected readonly faSpinner = faSpinner;

    private readonly baseTranslationKey = 'artemisApp.learningPathManagement.learningPathsState.type';
    readonly translationKeys: Record<HealthStatus, string> = {
        [HealthStatus.Missing]: `${this.baseTranslationKey}.missing`,
        [HealthStatus.NoCompetencies]: `${this.baseTranslationKey}.noCompetencies`,
        [HealthStatus.NoRelations]: `${this.baseTranslationKey}.noRelations`,
    };

    readonly stateBorderClasses: Record<HealthStatus, string> = {
        [HealthStatus.Missing]: 'border-state-warning',
        [HealthStatus.NoCompetencies]: 'border-state-danger',
        [HealthStatus.NoRelations]: 'border-state-warning',
    };

    readonly courseId = input.required<number>();

    readonly isLoading = signal<boolean>(false);
    private readonly learningPathHealth = signal<LearningPathHealth | undefined>(undefined);
    readonly learningPathHealthState = computed(() => this.learningPathHealth()?.status ?? []);

    constructor() {
        effect(() => {
            const courseId = this.courseId();
            untracked(() => void this.loadLearningPathHealthState(courseId));
        });
    }

    protected async loadLearningPathHealthState(courseId: number): Promise<void> {
        try {
            this.isLoading.set(true);
            const learningPathHealthState = await lastValueFrom(this.learningPathApi.getHealthStatusForCourse(courseId));
            this.learningPathHealth.set(learningPathHealthState);
        } catch (error) {
            onError(this.alertService, error);
        } finally {
            this.isLoading.set(false);
        }
    }

    protected async handleHealthStateAction(healthState: HealthStatus): Promise<void> {
        switch (healthState) {
            case HealthStatus.Missing:
                await this.generateMissingLearningPaths();
                break;
            case HealthStatus.NoCompetencies:
            case HealthStatus.NoRelations:
                await this.navigateToManageCompetencyPage();
                break;
        }
    }

    private async navigateToManageCompetencyPage(): Promise<void> {
        await this.router.navigate(['../competency-management'], { relativeTo: this.activatedRoute });
    }

    private async generateMissingLearningPaths(): Promise<void> {
        try {
            await lastValueFrom(this.learningPathApi.generateMissingLearningPathsForCourse(this.courseId()));
            this.alertService.success(`${this.baseTranslationKey}.missing.successAlert`);
            await this.loadLearningPathHealthState(this.courseId());
        } catch (error) {
            onError(this.alertService, error);
        }
    }
}
