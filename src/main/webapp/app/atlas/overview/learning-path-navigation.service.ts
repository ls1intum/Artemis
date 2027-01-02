import { Service, computed, inject, linkedSignal, signal } from '@angular/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { LearningPathApi } from 'app/openapi/api/learning-path-api';
import { LearningPathNavigation } from 'app/openapi/model/learning-path-navigation';
import { LearningPathNavigationObject } from 'app/openapi/model/learning-path-navigation-object';
import { getErrorMessage } from 'app/foundation/util/global.utils';
import { lastValueFrom } from 'rxjs';

@Service()
export class LearningPathNavigationService {
    private readonly learningPathApi = inject(LearningPathApi);
    private readonly alertService = inject(AlertService);

    readonly isLoading = signal<boolean>(false);

    readonly learningPathNavigation = signal<LearningPathNavigation | undefined>(undefined);
    readonly currentLearningObject = computed(() => this.learningPathNavigation()?.currentLearningObject);

    readonly isCurrentLearningObjectCompleted = linkedSignal(() => !!this.currentLearningObject()?.completed);

    async loadLearningPathNavigation(learningPathId: number): Promise<void> {
        try {
            this.isLoading.set(true);
            const learningPathNavigation = await lastValueFrom(this.learningPathApi.getLearningPathNavigation(learningPathId));
            this.learningPathNavigation.set(learningPathNavigation);
        } catch (error) {
            this.alertService.error(getErrorMessage(error));
        } finally {
            this.isLoading.set(false);
        }
    }

    async loadRelativeLearningPathNavigation(learningPathId: number, selectedLearningObject: LearningPathNavigationObject): Promise<void> {
        try {
            const learningPathNavigation = await lastValueFrom(
                this.learningPathApi.getRelativeLearningPathNavigation(learningPathId, selectedLearningObject.id, selectedLearningObject.type, selectedLearningObject.competencyId),
            );
            this.learningPathNavigation.set(learningPathNavigation);
        } catch (error) {
            this.alertService.error(getErrorMessage(error));
        }
    }

    completeLearningPath(): void {
        this.learningPathNavigation.set({ predecessorLearningObject: this.currentLearningObject(), progress: 100 });
    }

    setCurrentLearningObjectCompletion(completed: boolean): void {
        this.isCurrentLearningObjectCompleted.set(completed);
    }
}
