import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import dayjs from 'dayjs/esm';
import { map, merge } from 'rxjs';

import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { PresentationAssessmentMode } from 'app/openapi/model/presentation-assessment-mode';
import { PresentationGradingMethod } from 'app/openapi/model/presentation-grading-method';
import { isAssessed, presentationResultText } from 'app/presentation/overview/student-presentation.util';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';

/** Shows the presentation of the signed-in student that is selected in the list of the presentations page. */
@Component({
    selector: 'jhi-course-presentation-details',
    templateUrl: './course-presentation-details.component.html',
    imports: [TranslateDirective, TumAetUiTagComponent, ArtemisDatePipe],
})
export class CoursePresentationDetailsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly translateService = inject(TranslateService);
    protected readonly store = inject(StudentPresentationsStore);

    protected readonly PresentationAssessmentMode = PresentationAssessmentMode;

    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));
    private readonly instanceId = toSignal(this.route.paramMap.pipe(map((params) => Number(params.get('instanceId')))), { requireSync: true });

    readonly presentation = computed(() => this.store.presentations()?.find((presentation) => presentation.instanceId === this.instanceId()));
    readonly resultText = computed(() => {
        this.translationChanges();
        const presentation = this.presentation();
        return presentation ? presentationResultText(presentation, (key) => this.translateService.instant(key)) : '';
    });
    /** A presentation planned without a time is stored at midnight, so only its date is shown. */
    readonly dateFormat = computed(() => (dayjs(this.presentation()?.presentationDate).format('HH:mm') === '00:00' ? 'long-date' : 'long'));
    /** The result of an assessed presentation already contains the maximum points. */
    readonly pendingMaxPoints = computed(() => {
        const presentation = this.presentation();
        const isPendingScore = presentation?.presentationAssessment?.gradingMethod === PresentationGradingMethod.Score && !isAssessed(presentation);
        return isPendingScore ? presentation.presentationAssessment?.maxPoints : undefined;
    });
}
