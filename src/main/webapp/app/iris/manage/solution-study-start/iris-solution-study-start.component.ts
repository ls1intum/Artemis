import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { MODULE_FEATURE_IRIS } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { finalize } from 'rxjs';

/**
 * Lets a tutor start an exercise of the Iris solution study for a student, who answers a questionnaire first and cannot start it alone.
 * Renders nothing for an exercise that is not part of the study.
 */
@Component({
    selector: 'jhi-iris-solution-study-start',
    template: `
        @if (isStudyExercise()) {
            <form class="flex items-center gap-2" (ngSubmit)="start()">
                <input
                    tumAetUiInput
                    name="studentLogin"
                    data-testid="iris-solution-study-login"
                    [(ngModel)]="studentLogin"
                    [attr.aria-label]="'artemisApp.iris.solutionStudyStart.login' | artemisTranslate"
                    [placeholder]="'artemisApp.iris.solutionStudyStart.login' | artemisTranslate"
                />
                <button
                    type="submit"
                    tumAetUiButton
                    size="small"
                    data-testid="iris-solution-study-start"
                    [disabled]="!studentLogin().trim() || isStarting()"
                    jhiTranslate="artemisApp.iris.solutionStudyStart.start"
                ></button>
            </form>
        }
    `,
    imports: [FormsModule, TumAetUiButtonDirective, TumAetUiInputDirective, ArtemisTranslatePipe, TranslateDirective],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudyStartComponent implements OnInit {
    private readonly destroyRef = inject(DestroyRef);
    private readonly profileService = inject(ProfileService);
    private readonly irisSettingsService = inject(IrisSettingsService);
    private readonly courseExerciseService = inject(CourseExerciseService);
    private readonly alertService = inject(AlertService);

    readonly exercise = input.required<Exercise>();
    readonly started = output<void>();

    protected readonly isStudyExercise = signal(false);
    protected readonly studentLogin = signal('');
    protected readonly isStarting = signal(false);

    ngOnInit(): void {
        const exercise = this.exercise();
        const courseId = exercise.course?.id;
        if (!courseId || exercise.exerciseGroup || !this.profileService.isModuleFeatureActive(MODULE_FEATURE_IRIS)) {
            return;
        }
        this.irisSettingsService
            .getCourseSettingsWithRateLimit(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((response) => this.isStudyExercise.set(!!response?.settings?.solutionStudyExerciseIds?.includes(exercise.id!)));
    }

    protected start(): void {
        const login = this.studentLogin().trim();
        this.isStarting.set(true);
        this.courseExerciseService
            .startExerciseForStudent(this.exercise().id!, login)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isStarting.set(false)),
            )
            .subscribe(() => {
                this.alertService.success('artemisApp.iris.solutionStudyStart.success', { login });
                this.studentLogin.set('');
                this.started.emit();
            });
    }
}
