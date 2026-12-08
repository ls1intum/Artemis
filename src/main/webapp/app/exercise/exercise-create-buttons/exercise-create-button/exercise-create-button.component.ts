import { Component, input } from '@angular/core';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ExerciseManageButtonComponent } from 'app/exercise/exercise-create-buttons/exercise-manage-button/exercise-manage-button.component';
import { FeatureToggleLinkDirective } from 'app/foundation/feature-toggle/feature-toggle-link.directive';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';

@Component({
    selector: 'jhi-exercise-create-button',
    imports: [TranslateDirective, FaIconComponent, FeatureToggleLinkDirective, TumAetUiButtonComponent],
    templateUrl: './exercise-create-button.component.html',
})
export class ExerciseCreateButtonComponent extends ExerciseManageButtonComponent {
    readonly fromPreparation = input(false);
    protected readonly faPlus = faPlus;
    linkToExerciseCreation() {
        this.beforeNavigate.emit();
        this.dialogService.closeAll();
        const commands = ['/course-management', this.course().id, this.exerciseType() + '-exercises', 'new'];
        void this.router.navigate(commands, this.fromPreparation() ? { state: { preparationCourseId: this.course().id } } : {});
    }
}
