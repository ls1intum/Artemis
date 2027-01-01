import { Component, computed, input } from '@angular/core';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { EntitySummaryCategory } from 'app/shared-ui/delete-dialog/delete-dialog.model';

/** Shows the warnings of a deletion summary, for example the exams that lose their bonus. */
@Component({
    selector: 'jhi-delete-dialog-warnings',
    template: `
        @for (warning of warnings(); track warning.titleKey) {
            <tumaet-ui-message class="mb-4 block" severity="error" data-testid="delete-dialog-warning">
                <p class="m-0 font-semibold" [jhiTranslate]="warning.titleKey"></p>
                <ul class="mt-2 mb-0 ps-5">
                    @for (line of warning.warningLines; track $index) {
                        <li>{{ line }}</li>
                    }
                </ul>
            </tumaet-ui-message>
        }
    `,
    imports: [TranslateDirective, TumAetUiMessageComponent],
})
export class DeleteDialogWarningsComponent {
    readonly categories = input<EntitySummaryCategory[]>();

    protected readonly warnings = computed(() => this.categories()?.filter((category) => category.warningLines) ?? []);
}
