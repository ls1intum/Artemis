import { Component, computed, input } from '@angular/core';
import type { ExerciseCategory } from 'app/exercise/shared/entities/exercise/exercise-category.model';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { getReadableTextColor } from 'app/foundation/util/color.utils';
import { FaqCategory } from 'app/communication/shared/entities/faq-category.model';

@Component({
    selector: 'jhi-custom-exercise-category-badge',
    templateUrl: './custom-exercise-category-badge.component.html',
    styleUrls: ['custom-exercise-category-badge.component.css'],
    imports: [FontAwesomeModule],
})
export class CustomExerciseCategoryBadgeComponent {
    protected readonly faTimes = faTimes;

    readonly category = input.required<ExerciseCategory | FaqCategory>();
    readonly displayRemoveButton = input(false);
    readonly onClick = input<() => void>(() => {});

    /** Black or white text, whichever stays readable on the category color. */
    protected readonly textColor = computed(() => getReadableTextColor(this.category().color));
}
