import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed, toSignal } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { MODULE_FEATURE_IRIS } from 'app/app.constants';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { User } from 'app/account/user/user.model';
import { CourseExerciseService } from 'app/exercise/course-exercises/course-exercise.service';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { IrisSettingsService } from 'app/iris/manage/settings/shared/iris-settings.service';
import { Subject, catchError, debounceTime, distinctUntilChanged, finalize, map, of, switchMap } from 'rxjs';

const MIN_QUERY_LENGTH = 3;

/**
 * Lets a tutor find a student of the course and start an exercise of the Iris solution study for them, since students answer a
 * questionnaire first and cannot start it alone. Renders nothing for an exercise that is not part of the study.
 */
@Component({
    selector: 'jhi-iris-solution-study-start',
    template: `
        @if (isStudyExercise()) {
            <section class="mb-4 flex flex-col gap-2">
                <label class="mb-0 font-bold" for="irisSolutionStudySearch" jhiTranslate="artemisApp.iris.solutionStudyStart.title"></label>
                <input
                    tumAetUiInput
                    id="irisSolutionStudySearch"
                    class="w-full max-w-md"
                    data-testid="iris-solution-study-search"
                    [ngModel]="query()"
                    (ngModelChange)="search($event)"
                    [placeholder]="'artemisApp.iris.solutionStudyStart.search' | artemisTranslate"
                />
                @for (student of students(); track student.id) {
                    <div class="flex items-center gap-2">
                        <span>{{ student.name }} ({{ student.login }})</span>
                        @if (startedLogins().includes(student.login!)) {
                            <span class="text-muted-color" jhiTranslate="artemisApp.iris.solutionStudyStart.started"></span>
                        } @else {
                            <button
                                type="button"
                                tumAetUiButton
                                size="small"
                                [attr.data-testid]="'iris-solution-study-start-' + student.login"
                                [disabled]="isStarting()"
                                (click)="start(student.login!)"
                                jhiTranslate="artemisApp.iris.solutionStudyStart.start"
                            ></button>
                        }
                    </div>
                } @empty {
                    @if (query().trim().length >= MIN_QUERY_LENGTH) {
                        <small class="text-muted-color" jhiTranslate="artemisApp.iris.solutionStudyStart.noMatches"></small>
                    }
                }
            </section>
        }
    `,
    imports: [FormsModule, TumAetUiButtonDirective, TumAetUiInputDirective, ArtemisTranslatePipe, TranslateDirective],
    changeDetection: ChangeDetectionStrategy.OnPush,
})
export class IrisSolutionStudyStartComponent implements OnInit {
    private readonly destroyRef = inject(DestroyRef);
    private readonly profileService = inject(ProfileService);
    private readonly irisSettingsService = inject(IrisSettingsService);
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly courseExerciseService = inject(CourseExerciseService);
    private readonly alertService = inject(AlertService);

    readonly exercise = input.required<Exercise>();
    readonly started = output<void>();

    protected readonly MIN_QUERY_LENGTH = MIN_QUERY_LENGTH;
    protected readonly isStudyExercise = signal(false);
    protected readonly query = signal('');
    protected readonly isStarting = signal(false);
    /** Students started on this page; one who started earlier shows up in the participations table below instead. */
    protected readonly startedLogins = signal<string[]>([]);

    private readonly queries = new Subject<string>();
    protected readonly students = toSignal(
        this.queries.pipe(
            map((query) => query.trim()),
            debounceTime(200),
            distinctUntilChanged(),
            switchMap((query) =>
                query.length < MIN_QUERY_LENGTH
                    ? of([])
                    : this.courseManagementService.searchStudents(this.exercise().course!.id!, query, 0, 25).pipe(
                          map((response) => response.body ?? []),
                          catchError(() => of([])),
                      ),
            ),
        ),
        { initialValue: [] as User[] },
    );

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

    protected search(query: string): void {
        this.query.set(query);
        this.queries.next(query);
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
                this.startedLogins.update((logins) => [...logins, login]);
                this.started.emit();
            });
    }
}
