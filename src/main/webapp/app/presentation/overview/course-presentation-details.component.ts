import { Component, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faArrowUpRightFromSquare } from '@fortawesome/free-solid-svg-icons/faArrowUpRightFromSquare';
import { faCalendar } from '@fortawesome/free-solid-svg-icons/faCalendar';
import { faCircleCheck } from '@fortawesome/free-solid-svg-icons/faCircleCheck';
import { faCircleXmark } from '@fortawesome/free-solid-svg-icons/faCircleXmark';
import { faClock } from '@fortawesome/free-solid-svg-icons/faClock';
import { faGlobe } from '@fortawesome/free-solid-svg-icons/faGlobe';
import { faLink } from '@fortawesome/free-solid-svg-icons/faLink';
import { faLocationDot } from '@fortawesome/free-solid-svg-icons/faLocationDot';
import { faPersonChalkboard } from '@fortawesome/free-solid-svg-icons/faPersonChalkboard';
import { faStar } from '@fortawesome/free-solid-svg-icons/faStar';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressBarComponent } from '@tumaet/ui-angular/progress-bar';
import { map, merge } from 'rxjs';

import { CourseStorageService } from 'app/course/manage/services/course-storage.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { roundScorePercentSpecifiedByCourseSettings } from 'app/foundation/util/utils';
import { PresentationAssessmentMode } from 'app/openapi/model/presentation-assessment-mode';
import { PresentationGradingMethod } from 'app/openapi/model/presentation-grading-method';
import { isAssessed, presentationResultText } from 'app/presentation/overview/student-presentation.util';
import { StudentPresentationsStore } from 'app/presentation/overview/student-presentations.store';

/** Shows the presentation of the signed-in student that is selected in the list of the presentations page. */
@Component({
    selector: 'jhi-course-presentation-details',
    templateUrl: './course-presentation-details.component.html',
    imports: [FaIconComponent, RouterLink, TranslateDirective, TumAetUiButtonDirective, TumAetUiProgressBarComponent, ArtemisDatePipe, ArtemisTranslatePipe],
})
export class CoursePresentationDetailsComponent {
    private readonly route = inject(ActivatedRoute);
    private readonly translateService = inject(TranslateService);
    private readonly courseStorageService = inject(CourseStorageService);
    protected readonly store = inject(StudentPresentationsStore);

    protected readonly PresentationAssessmentMode = PresentationAssessmentMode;
    protected readonly PresentationGradingMethod = PresentationGradingMethod;
    protected readonly faArrowUpRightFromSquare = faArrowUpRightFromSquare;
    protected readonly faCalendar = faCalendar;
    protected readonly faCircleCheck = faCircleCheck;
    protected readonly faCircleXmark = faCircleXmark;
    protected readonly faClock = faClock;
    protected readonly faGlobe = faGlobe;
    protected readonly faLink = faLink;
    protected readonly faLocationDot = faLocationDot;
    protected readonly faPersonChalkboard = faPersonChalkboard;
    protected readonly faStar = faStar;

    private readonly translationChanges = toSignal(merge(this.translateService.onLangChange, this.translateService.onTranslationChange));
    private readonly instanceId = toSignal(this.route.paramMap.pipe(map((params) => Number(params.get('instanceId')))), { requireSync: true });

    readonly presentation = computed(() => this.store.presentations()?.find((presentation) => presentation.instanceId === this.instanceId()));
    readonly resultText = computed(() => {
        this.translationChanges();
        const presentation = this.presentation();
        return presentation ? presentationResultText(presentation, (key) => this.translateService.instant(key)) : '';
    });
    readonly assessed = computed(() => {
        const presentation = this.presentation();
        return !!presentation && isAssessed(presentation);
    });
    /** The share of the maximum points or the score of the rubric. A presentation that is only passed or failed has none. */
    readonly resultPercentage = computed(() => {
        const presentation = this.presentation();
        const assessment = presentation?.presentationAssessment;
        if (presentation?.resultPoints === undefined || !assessment?.maxPoints) {
            return presentation?.rubricScore;
        }
        return roundScorePercentSpecifiedByCourseSettings(presentation.resultPoints / assessment.maxPoints, this.courseStorageService.getCourse(assessment.courseId!));
    });
    /** The result of an assessed presentation already contains the maximum points. */
    readonly pendingMaxPoints = computed(() => {
        const presentation = this.presentation();
        const isPendingScore = presentation?.presentationAssessment?.gradingMethod === PresentationGradingMethod.Score && !this.assessed();
        return isPendingScore ? presentation.presentationAssessment?.maxPoints : undefined;
    });
}
