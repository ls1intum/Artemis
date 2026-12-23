import { Component, input } from '@angular/core';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

/** A section of a form: a panel with a heading, optional actions beside it (`formSectionActions`) and the fields below. */
@Component({
    selector: 'jhi-form-section',
    templateUrl: './form-section.component.html',
    styleUrl: './form-section.component.css',
    imports: [TranslateDirective, HelpIconComponent],
})
export class FormSectionComponent {
    /** Translation key of the title. It is also the id of the heading, which the section navigation scrolls to. */
    readonly titleKey = input.required<string>();
    readonly helpKey = input<string>();
}
