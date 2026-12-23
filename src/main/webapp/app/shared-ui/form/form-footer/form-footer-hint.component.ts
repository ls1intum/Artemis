import { Component, computed, input } from '@angular/core';
import { ValidationField, ValidationReason } from 'app/exercise/shared/entities/exercise/exercise.model';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { scrollToFormField, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';

/**
 * Says in the footer of a form how many fields have to be corrected, names the first one and jumps to it. The host has no box, so that
 * the hint is an item of the bar.
 */
@Component({
    selector: 'jhi-form-footer-hint',
    templateUrl: './form-footer-hint.component.html',
    host: { class: 'contents' },
    imports: [TranslateDirective],
})
export class FormFooterHintComponent {
    /** What blocks saving, in the order of the page. The hint is about the first reason. */
    readonly invalidReasons = input.required<ValidationReason[]>();
    /** The sections of the form. The hint names the first invalid one if the first reason does not name its field. */
    readonly sections = input.required<FormSectionStatus[]>();

    protected readonly hintTextId = 'form-footer-hint-text';

    /** How many fields the user has to correct. A field can have several reasons. The same reason with other values is about something else, such as another question. */
    readonly fieldCount = computed<number>(
        () => new Set(this.invalidReasons().map((reason) => reason.field?.elementId ?? JSON.stringify([reason.translateKey, reason.translateValues]))).size,
    );

    /** The field of the first reason. If that reason has none, a later one must not take its place: the hint then names the section. */
    private readonly firstField = computed<ValidationField | undefined>(() => this.invalidReasons()[0]?.field);
    private readonly firstInvalidSection = computed<string | undefined>(() => this.sections().find((section) => !section.valid)?.title);

    /** The place the hint leads to: the field, or the section. A reason with an index is about a question, which the hint then names instead of its section. */
    protected readonly hintLabel = computed<{ key: string; values: ValidationReason['translateValues'] } | undefined>(() => {
        const key = this.firstField()?.labelKey ?? this.firstInvalidSection();
        if (!key) {
            return undefined;
        }
        const index = this.firstField() ? undefined : this.invalidReasons()[0]?.translateValues['index'];
        return index === undefined ? { key, values: {} } : { key: 'artemisApp.exercise.form.footer.question', values: { index } };
    });

    protected goToFirstProblem(): void {
        const field = this.firstField();
        if (field && scrollToFormField(field.elementId)) {
            return;
        }
        const section = this.firstInvalidSection();
        if (section) {
            scrollToFormSection(section);
        }
    }
}
