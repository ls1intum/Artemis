import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { Subscription, finalize } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiSelectComponent } from '@tumaet/ui-angular/select';
import { getCurrentLocaleSignal } from 'app/foundation/util/global.utils';
import { FormsModule } from '@angular/forms';
import { ProgrammingExercise, ProgrammingLanguage } from 'app/programming/shared/entities/programming-exercise.model';
import { OnlineIdeExperienceLevel } from 'app/programming/shared/entities/programming-exercise-build.config';
import { TheiaService } from 'app/programming/shared/services/theia.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';

@Component({
    selector: 'jhi-programming-exercise-theia',
    templateUrl: './programming-exercise-theia.component.html',
    styleUrls: ['../../../../shared/programming-exercise-form.css'],
    imports: [FormsModule, TranslateDirective, ArtemisTranslatePipe, HelpIconComponent, TumAetUiSelectComponent],
})
export class ProgrammingExerciseTheiaComponent {
    private theiaService = inject(TheiaService);
    private readonly translateService = inject(TranslateService);
    private readonly currentLocale = getCurrentLocaleSignal(this.translateService);

    readonly programmingExercise = input.required<ProgrammingExercise>();
    readonly programmingExerciseChange = output<ProgrammingExercise>();
    /** Passed separately, because the language section changes the exercise in place, which the input above does not signal. */
    readonly programmingLanguage = input.required<ProgrammingLanguage | undefined>();

    readonly theiaImages = signal<object>({});
    /** Whether the images are on their way. Until then a missing image is nothing the user can correct. */
    readonly loading = signal(false);
    readonly experienceLevels = Object.values(OnlineIdeExperienceLevel);

    /** The entries of the image select: the name of each image the server offers for the language. */
    readonly theiaImageOptions = computed(() => Object.entries(this.theiaImages()).map(([label, value]) => ({ label, value: value as string })));

    /** The entries of the experience level select: "not set" first, then every level. */
    readonly experienceLevelOptions = computed(() => {
        this.currentLocale();
        const prefix = 'artemisApp.programmingExercise.onlineIdeExperienceLevel.';
        return [
            { value: undefined as OnlineIdeExperienceLevel | undefined, label: this.translateService.instant(prefix + 'notSet') as string },
            ...this.experienceLevels.map((level): { value: OnlineIdeExperienceLevel | undefined; label: string } => ({
                value: level,
                label: this.translateService.instant(prefix + 'levels.' + level) as string,
            })),
        ];
    });

    constructor() {
        effect((onCleanup) => {
            this.programmingLanguage();
            const subscription = untracked(() => this.loadTheiaImages());
            // A slower response for the previous language must not select its image.
            onCleanup(() => subscription?.unsubscribe());
        });
    }

    onTheiaImageChange(theiaImage: string) {
        if (this.programmingExercise().buildConfig) {
            this.programmingExercise().buildConfig!.theiaImage = theiaImage;
            this.programmingExerciseChange.emit(this.programmingExercise());
        }
    }

    onExperienceLevelChange(experienceLevel: OnlineIdeExperienceLevel | undefined) {
        if (this.programmingExercise().buildConfig) {
            this.programmingExercise().buildConfig!.onlineIdeExperienceLevel = experienceLevel;
            this.programmingExerciseChange.emit(this.programmingExercise());
        }
    }

    /**
     * In case the programming language or project type changes, we need to reset the template and the build plan
     * @private
     */
    resetImageSelection() {
        if (this.programmingExercise().buildConfig) {
            this.programmingExercise().buildConfig!.theiaImage = undefined;
            this.programmingExerciseChange.emit(this.programmingExercise());
        }
    }

    /** Loads the images for the programming language and selects the first one if none is selected. */
    loadTheiaImages(): Subscription | undefined {
        const language = this.programmingLanguage();
        if (!language) {
            return undefined;
        }

        this.loading.set(true);
        return this.theiaService
            .getTheiaImages(language)
            .pipe(
                finalize(() => {
                    this.loading.set(false);
                }),
            )
            .subscribe({
                next: (images) => {
                    if (!images) {
                        // Remove selection if no image is available
                        this.theiaImages.set({});
                        this.resetImageSelection();
                        return;
                    }

                    this.theiaImages.set(images);

                    // Set the first image as default if none is selected
                    const buildConfig = this.programmingExercise().buildConfig;
                    if (buildConfig && !buildConfig.theiaImage && Object.values(images).length > 0) {
                        buildConfig.theiaImage = Object.values(images).first();
                        this.programmingExerciseChange.emit(this.programmingExercise());
                    }
                },
                error: () => {
                    this.theiaImages.set({});
                    this.resetImageSelection();
                },
            });
    }
}
