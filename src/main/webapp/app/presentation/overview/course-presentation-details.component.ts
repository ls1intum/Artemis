import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { map, merge } from 'rxjs';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { presentationResultText } from 'app/presentation/overview/student-presentation.util';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';

/** Shows the presentation of the signed-in student that is selected in the list of the presentations page. */
@Component({
    selector: 'jhi-course-presentation-details',
    templateUrl: './course-presentation-details.component.html',
    imports: [TranslateDirective, TumAetUiTagComponent],
})
export class CoursePresentationDetailsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly translateService = inject(TranslateService);
    protected readonly store = inject(StudentPresentationsStore);

    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));
    private readonly instanceId = toSignal(this.route.paramMap.pipe(map((params) => Number(params.get('instanceId')))), { requireSync: true });

    readonly presentation = computed(() => this.store.presentations()?.find((presentation) => presentation.instanceId === this.instanceId()));
    readonly resultText = computed(() => {
        this.translationChanges();
        const presentation = this.presentation();
        return presentation ? presentationResultText(presentation, (key) => this.translateService.instant(key)) : '';
    });
}
