import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faPlay } from '@fortawesome/free-solid-svg-icons/faPlay';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiPopoverComponent, TumAetUiPopoverTriggerDirective } from '@tumaet/ui-angular/popover';
import { UserNameAndLoginDTO } from 'app/account/user/user.model';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { IrisSolutionStudyService } from 'app/iris/manage/solution-study/iris-solution-study.service';
import { finalize } from 'rxjs';

/**
 * Lets a tutor start an exercise of the Iris solution study for the students of the course who have not started it yet, since students answer a
 * questionnaire first and cannot start it alone. Renders nothing for an exercise that is not part of the study.
 */
@Component({
    selector: 'jhi-iris-solution-study-start',
    template: `
        @if (isStudyExercise()) {
            <button
                type="button"
                tumAetUiButton
                size="small"
                severity="secondary"
                variant="outlined"
                data-testid="iris-solution-study-open"
                [tumAetUiPopoverTrigger]="startPopover"
                [attr.aria-label]="'artemisApp.iris.solutionStudyStart.open' | artemisTranslate"
            >
                <fa-icon [icon]="faPlay" />
                <span class="hidden md:inline" jhiTranslate="artemisApp.iris.solutionStudyStart.open"></span>
            </button>
            <tumaet-ui-popover class="contents" #startPopover [ariaLabel]="'artemisApp.iris.solutionStudyStart.open' | artemisTranslate" (openChange)="$event && load()">
                <div class="flex w-96 flex-col gap-2">
                    <input
                        tumAetUiInput
                        class="w-full"
                        data-testid="iris-solution-study-filter"
                        [(ngModel)]="filter"
                        [placeholder]="'artemisApp.iris.solutionStudyStart.filter' | artemisTranslate"
                    />
                    <div class="flex max-h-80 flex-col gap-1 overflow-y-auto">
                        @if (students() === undefined) {
                            <small class="text-muted-color" jhiTranslate="artemisApp.iris.solutionStudyStart.loading"></small>
                        }
                        @for (student of shownStudents(); track student.login) {
                            <div class="flex items-center justify-between gap-2">
                                <span>{{ student.name }} ({{ student.login }})</span>
                                <button
                                    type="button"
                                    tumAetUiButton
                                    size="small"
                                    [attr.data-testid]="'iris-solution-study-start-' + student.login"
                                    [disabled]="isStarting()"
                                    (click)="start(student.login!)"
                                    jhiTranslate="artemisApp.iris.solutionStudyStart.start"
                                ></button>
                            </div>
                        } @empty {
                            @if (students() !== undefined) {
                                <small class="text-muted-color" jhiTranslate="artemisApp.iris.solutionStudyStart.noStudents"></small>
                            }
                        }
                    </div>
                </div>
            </tumaet-ui-popover>
        }
    `,
    imports: [
        FormsModule,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiInputDirective,
        TumAetUiPopoverComponent,
        TumAetUiPopoverTriggerDirective,
        ArtemisTranslatePipe,
        TranslateDirective,
    ],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudyStartComponent {
    private readonly destroyRef = inject(DestroyRef);
    private readonly irisSolutionStudyService = inject(IrisSolutionStudyService);
    private readonly courseExerciseService = inject(CourseExerciseService);
    private readonly alertService = inject(AlertService);

    readonly exercise = input.required<Exercise>();
    readonly started = output<void>();

    protected readonly faPlay = faPlay;
    protected readonly isStudyExercise = signal(false);
    protected readonly isStarting = signal(false);
    protected readonly filter = signal('');
    /** Undefined while the list loads. */
    protected readonly students = signal<UserNameAndLoginDTO[] | undefined>(undefined);
    protected readonly shownStudents = computed(() => {
        const filter = this.filter().trim().toLowerCase();
        return (this.students() ?? []).filter((student) => `${student.name ?? ''} ${student.login ?? ''}`.toLowerCase().includes(filter));
    });

    constructor() {
        effect(() => {
            const exercise = this.exercise();
            // An exam exercise has no course and is never part of the study
            if (!exercise.id || !exercise.course) {
                return;
            }
            untracked(() =>
                this.irisSolutionStudyService
                    .isStudyExercise(exercise.id!)
                    .pipe(takeUntilDestroyed(this.destroyRef))
                    .subscribe((inStudy) => this.isStudyExercise.set(inStudy)),
            );
        });
    }

    /** Loads the students on every opening, so students who started elsewhere in the meantime disappear. */
    protected load(): void {
        this.students.set(undefined);
        this.filter.set('');
        this.courseExerciseService
            .getStudentsWithoutParticipation(this.exercise().id!)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe((students) => this.students.set(students));
    }

    protected start(login: string): void {
        this.isStarting.set(true);
        this.courseExerciseService
            .startExerciseForStudent(this.exercise().id!, login)
            .pipe(
                takeUntilDestroyed(this.destroyRef),
                finalize(() => this.isStarting.set(false)),
            )
            .subscribe(() => {
                this.alertService.success('artemisApp.iris.solutionStudyStart.success', { login });
                this.students.update((students) => students?.filter((student) => student.login !== login));
                this.started.emit();
            });
    }
}
