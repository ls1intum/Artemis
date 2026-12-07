import { Component, computed, inject, input, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ButtonSize, ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { Course } from 'app/course/shared/entities/course.model';
import { FeatureToggle, FeatureToggleService } from 'app/foundation/feature-toggle/feature-toggle.service';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiPopoverComponent } from '@tumaet/ui-angular/popover';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { ExerciseCreateButtonComponent } from 'app/exercise/exercise-create-buttons/exercise-create-button/exercise-create-button.component';
import { ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ExerciseImportButtonComponent } from 'app/exercise/exercise-create-buttons/exercise-import-button/exercise-import-button.component';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_FILEUPLOAD, MODULE_FEATURE_MODELING, MODULE_FEATURE_TEXT } from 'app/app.constants';

interface ExerciseModalRow {
    type: ExerciseType;
    translationKey: string;
    featureToggle?: FeatureToggle;
}

@Component({
    selector: 'jhi-add-exercise-popover',
    imports: [
        TranslateDirective,
        ExerciseCreateButtonComponent,
        ExerciseImportButtonComponent,
        TumAetUiPopoverComponent,
        TumAetUiButtonDirective,
        FaIconComponent,
        ArtemisTranslatePipe,
    ],
    templateUrl: './add-exercise-popover.component.html',
    styleUrls: ['./add-exercise-popover.component.css'],
    exportAs: 'addExercisePopover',
})
export class AddExercisePopoverComponent {
    private readonly profileService = inject(ProfileService);

    private readonly featureToggles = inject(FeatureToggleService);
    private readonly programmingEnabled = toSignal(this.featureToggles.getFeatureToggleActive(FeatureToggle.ProgrammingExercises), { initialValue: false });

    protected readonly ButtonType = ButtonType;
    protected readonly ButtonSize = ButtonSize;
    protected readonly FeatureToggle = FeatureToggle;
    protected readonly ExerciseType = ExerciseType;
    protected readonly faTimes = faTimes;

    private readonly allExerciseTypes: ExerciseModalRow[] = [
        {
            type: ExerciseType.PROGRAMMING,
            translationKey: 'global.menu.entities.exerciseTypes.programming',
            featureToggle: FeatureToggle.ProgrammingExercises,
        },
        {
            type: ExerciseType.QUIZ,
            translationKey: 'global.menu.entities.exerciseTypes.quiz',
        },
        {
            type: ExerciseType.MODELING,
            translationKey: 'global.menu.entities.exerciseTypes.modeling',
        },
        {
            type: ExerciseType.TEXT,
            translationKey: 'global.menu.entities.exerciseTypes.text',
        },
        {
            type: ExerciseType.FILE_UPLOAD,
            translationKey: 'global.menu.entities.exerciseTypes.fileUpload',
        },
    ];

    protected readonly exerciseTypes = computed(() => {
        return this.allExerciseTypes.filter((exerciseType) => {
            switch (exerciseType.type) {
                case ExerciseType.PROGRAMMING:
                    return this.programmingEnabled();
                case ExerciseType.TEXT:
                    return this.profileService.isModuleFeatureActive(MODULE_FEATURE_TEXT);
                case ExerciseType.MODELING:
                    return this.profileService.isModuleFeatureActive(MODULE_FEATURE_MODELING);
                case ExerciseType.FILE_UPLOAD:
                    return this.profileService.isModuleFeatureActive(MODULE_FEATURE_FILEUPLOAD);
                default:
                    return true;
            }
        });
    });

    course = input.required<Course>();
    readonly fromPreparation = input(false);

    addExercisePopover = viewChild<TumAetUiPopoverComponent>('addExercisePopover');

    /**
     * Show the overlay panel, anchored to the element that was clicked
     * @param event The click event
     */
    public showPopover(event: Event): void {
        const origin = event.currentTarget ?? event.target;
        if (origin instanceof HTMLElement) {
            this.addExercisePopover()?.open(origin);
        }
    }

    /**
     * Hide the overlay panel
     */
    hidePopover(): void {
        this.addExercisePopover()?.close();
    }
}
