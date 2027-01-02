import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MODULE_FEATURE_ATLAS } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseGenerationRetainedArtifacts } from 'app/openapi/model/exercise-generation-retained-artifacts';
import { TeachingReview, TeachingReviewContext, teachingReview } from '../model/hyperion-teaching-review';

/** Show evidence for either the retained run or the saved exercise, keeping their different claims explicit. */
@Component({
    selector: 'jhi-hyperion-teaching-review',
    templateUrl: './hyperion-teaching-review.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [ArtemisTranslatePipe, TranslateDirective, RouterLink],
})
export class HyperionTeachingReviewComponent {
    protected readonly atlas = inject(ProfileService).isModuleFeatureActive(MODULE_FEATURE_ATLAS);

    readonly context = input<TeachingReviewContext>();
    readonly current = input<TeachingReview>();
    readonly snapshot = input<ExerciseGenerationRetainedArtifacts>();
    protected readonly review = computed(() => this.current() ?? teachingReview(this.context()!, this.snapshot()));
}
