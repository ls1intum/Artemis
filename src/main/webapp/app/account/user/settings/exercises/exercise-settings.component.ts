import { Component } from '@angular/core';
import { QuizTrainingSettingsComponent } from 'app/account/user/settings/exercises/quiz-training-settings/quiz-training-settings.component';
import { IdeSettingsComponent } from 'app/account/user/settings/exercises/ide-preferences/ide-settings.component';

@Component({
    selector: 'jhi-exercise-settings',
    templateUrl: './exercise-settings.component.html',
    imports: [QuizTrainingSettingsComponent, IdeSettingsComponent],
})
export class ExerciseSettingsComponent {}
