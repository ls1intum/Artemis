import { Component, linkedSignal, model, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { ExampleSubmissionMode } from 'app/assessment/shared/entities/example-submission.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import type { ExampleSubmissionImportRequest } from 'app/openapi/model/example-submission-import-request';

/**
 * Asks how tutors train with an assessed submission before it becomes an example.
 */
@Component({
    selector: 'jhi-assessment-training-dialog',
    templateUrl: './assessment-training-dialog.component.html',
    imports: [
        FormsModule,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiButtonDirective,
        TumAetUiDialogComponent,
        TumAetUiFormFieldComponent,
        TumAetUiInputDirective,
        TumAetUiRadioButtonComponent,
    ],
})
export class AssessmentTrainingDialogComponent {
    protected readonly ExampleSubmissionMode = ExampleSubmissionMode;

    readonly visible = model(false);
    readonly confirmed = output<ExampleSubmissionImportRequest>();

    // Every opening starts over.
    readonly title = linkedSignal<boolean, string>({ source: this.visible, computation: () => '' });
    readonly mode = linkedSignal<boolean, ExampleSubmissionMode>({ source: this.visible, computation: () => ExampleSubmissionMode.READ_AND_CONFIRM });

    confirm(): void {
        this.confirmed.emit({ title: this.title().trim() || undefined, usedForTutorial: this.mode() === ExampleSubmissionMode.ASSESS_CORRECTLY });
        this.visible.set(false);
    }
}
