import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';

import { Component, DoCheck, OnDestroy, inject, input, output, signal } from '@angular/core';
import { faQuestionCircle } from '@fortawesome/free-solid-svg-icons/faQuestionCircle';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { IS_AT_LEAST_EDITOR } from 'app/foundation/constants/authority.constants';
import { GradingService } from 'app/assessment/manage/grading/grading-service';
import { Subscription } from 'rxjs';
import { GradeStepsDTO } from 'app/assessment/shared/entities/grade-step.model';
import { HasAnyAuthorityDirective } from 'app/foundation/auth/has-any-authority.directive';
import { FormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';

import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-presentation-score-checkbox',
    template: `
        <ng-container *jhiHasAnyAuthority="IS_AT_LEAST_EDITOR">
            @if (this.showPresentationScoreCheckbox()) {
                <div class="flex flex-col gap-1 mb-4!">
                    <div class="flex items-center gap-2">
                        <tumaet-ui-checkbox
                            inputId="field_presentationScoreEnabled"
                            name="presentationScoreEnabled"
                            [ngModel]="exercise().presentationScoreEnabled"
                            (ngModelChange)="exercise().presentationScoreEnabled = $event; exerciseChange.emit(exercise())"
                        />
                        <label class="" for="field_presentationScoreEnabled" jhiTranslate="artemisApp.exercise.presentationScoreEnabled.title">Presentation Score Enabled</label>
                        <fa-icon
                            [icon]="faQuestionCircle"
                            class="text-muted-color"
                            tumAetUiTooltip="{{ 'artemisApp.exercise.presentationScoreEnabled.description' | artemisTranslate }}"
                        />
                    </div>
                </div>
            }
        </ng-container>
    `,
    imports: [TumAetUiCheckboxComponent, TumAetUiTooltipDirective, HasAnyAuthorityDirective, FormsModule, TranslateDirective, FaIconComponent, ArtemisTranslatePipe],
})
export class PresentationScoreComponent implements DoCheck, OnDestroy {
    private readonly gradingService = inject(GradingService);

    protected readonly faQuestionCircle = faQuestionCircle;

    protected readonly IS_AT_LEAST_EDITOR = IS_AT_LEAST_EDITOR;

    readonly exercise = input<Exercise>(undefined!);
    readonly exerciseChange = output<Exercise>();

    private readonly gradeStepsDTO = signal<GradeStepsDTO | undefined>(undefined);
    private gradeStepsDTOSub?: Subscription;

    ngDoCheck(): void {
        const exercise = this.exercise();
        if (!this.gradeStepsDTOSub && exercise.course?.id) {
            this.gradeStepsDTOSub = this.gradingService.findGradeStepsForCourse(exercise.course.id).subscribe((gradeStepsDTO) => {
                if (gradeStepsDTO.body) {
                    this.gradeStepsDTO.set(gradeStepsDTO.body);
                }
            });
        }
    }

    ngOnDestroy(): void {
        if (this.gradeStepsDTOSub) {
            this.gradeStepsDTOSub.unsubscribe();
        }
    }

    /** Also read by a host that hides the group around the checkbox, possibly before the exercise is bound. */
    showPresentationScoreCheckbox(): boolean {
        return this.isBasicPresentation() || this.isGradedPresentation();
    }

    private isBasicPresentation(): boolean {
        return !!this.exercise()?.course?.presentationScore;
    }

    private isGradedPresentation(): boolean {
        return !!(this.exercise()?.course && (this.gradeStepsDTO()?.presentationsNumber ?? 0) > 0);
    }
}
