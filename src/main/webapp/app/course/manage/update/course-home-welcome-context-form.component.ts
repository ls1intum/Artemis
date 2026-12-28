import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { TumAetUiFormFieldComponent } from '@tumaet/ui-angular/form-field';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

/** Instructor-authored learning guidance shown on the student course Home. */
@Component({
    selector: 'jhi-course-home-welcome-context-form',
    imports: [ReactiveFormsModule, TumAetUiFormFieldComponent, TumAetUiInputDirective, ArtemisTranslatePipe, TranslateDirective, HelpIconComponent],
    templateUrl: './course-home-welcome-context-form.component.html',
    host: { class: 'relative block' },
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseHomeWelcomeContextFormComponent {
    readonly control = input.required<FormControl<string>>();
}
