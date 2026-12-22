import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { serverTimeSignal } from 'app/hyperion/exercise-generation/hyperion-server-time.util';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';

@Component({
    selector: 'jhi-programming-exercise-build-warning',
    imports: [TumAetUiMessageComponent, TranslateDirective],
    changeDetection: ChangeDetectionStrategy.OnPush,
    template: `
        @if (isRunning()) {
            <tumaet-ui-message severity="warn" class="mb-2" data-testid="active-exercise-build-warning">
                <span jhiTranslate="artemisApp.programmingExercise.activeExerciseBuildWarning"></span>
            </tumaet-ui-message>
        }
    `,
})
export class ProgrammingExerciseBuildWarningComponent {
    readonly exercise = input.required<ProgrammingExercise | undefined>();
    private readonly now = serverTimeSignal();

    // Mirror Exercise.getParticipationStartDate. A course exercise without a deadline stays open.
    protected readonly isRunning = computed(() => {
        const exercise = this.exercise();
        if (!exercise?.id) {
            return false;
        }
        const exam = exercise.exerciseGroup?.exam;
        if (exercise.exerciseGroup && (!exam?.startDate || !exam.endDate)) {
            return false;
        }
        const start = exam ? exam.startDate : (exercise.startDate ?? exercise.releaseDate);
        const end = exam ? exam.endDate : exercise.dueDate;
        const now = this.now();
        return (!start || now >= dayjs(start).valueOf()) && (!end || now < dayjs(end).valueOf());
    });
}
