import { Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { ExerciseUnit } from 'app/lecture/shared/entities/lecture-unit/exerciseUnit.model';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { HttpErrorResponse } from '@angular/common/http';
import { onError } from 'app/foundation/util/global.utils';
import { AlertService } from 'app/foundation/service/alert.service';
import { concatMap, finalize, map } from 'rxjs/operators';
import { Exercise } from 'app/exercise/shared/entities/exercise/exercise.model';
import { SortService } from 'app/foundation/service/sort.service';
import { Observable, forkJoin, from } from 'rxjs';
import { ExerciseUnitApi } from 'app/openapi/api/exercise-unit-api';
import { toLectureUnit, toLectureUnitRequest } from 'app/lecture/shared/util/generated-lecture.util';
import { faTimes } from '@fortawesome/free-solid-svg-icons/faTimes';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-create-exercise-unit',
    templateUrl: './create-exercise-unit.component.html',
    styleUrl: './create-exercise-unit.component.css',
    imports: [
        TranslateDirective,
        FaIconComponent,
        TumAetUiButtonDirective,
        TumAetUiCheckboxComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
    ],
})
export class CreateExerciseUnitComponent implements OnInit {
    private readonly courseManagementService = inject(CourseManagementService);
    private readonly alertService = inject(AlertService);
    private readonly sortService = inject(SortService);
    private readonly exerciseUnitApi = inject(ExerciseUnitApi);

    protected readonly faTimes = faTimes;

    readonly lectureId = input.required<number>();
    readonly courseId = input.required<number>();
    /** Lets the lecture editor follow the create requests, also after this form is closed, so it asks before it is left while they run. */
    readonly trackRequest = input<<T>(request: Observable<T>) => Observable<T>>((request) => request);

    onCancel = output<void>();
    onExerciseUnitCreated = output<void>();

    readonly predicate = signal('type');
    /** Starts descending, which lists the exercises in the order this page always had. */
    readonly ascending = signal(false);
    isLoading = signal(false);

    exercisesAvailableForUnitCreation = signal<Exercise[]>([]);
    /** Whether the course has exercises at all, which tells an empty list apart from one whose exercises are all content already. */
    readonly hasCourseExercises = signal(false);
    exercisesToCreateUnitFor = signal<Exercise[]>([]);
    /** Whether exercises are selected that are not added yet. */
    readonly hasInput = computed(() => this.exercisesToCreateUnitFor().length > 0);
    /** Set once the form is closed; create requests that still run complete without it, and the page that follows them reloads its list. */
    private isDestroyed = false;

    constructor() {
        inject(DestroyRef).onDestroy(() => (this.isDestroyed = true));
    }

    ngOnInit(): void {
        this.isLoading.set(true);
        const courseObservable = this.courseManagementService.findWithExercises(this.courseId());
        const exerciseUnitObservable = this.exerciseUnitApi
            .getAllExerciseUnitsOfLecture(this.lectureId())
            .pipe(map((units) => units.map((unit) => toLectureUnit<ExerciseUnit>(unit))));
        forkJoin([courseObservable, exerciseUnitObservable])
            .pipe(finalize(() => this.isLoading.set(false)))
            .subscribe({
                next: ([courseResult, exerciseUnitResult]) => {
                    const allExercisesOfCourse = courseResult?.body?.exercises ? courseResult?.body?.exercises : [];
                    this.hasCourseExercises.set(allExercisesOfCourse.length > 0);
                    const idsOfExercisesAlreadyConnectedToUnit = exerciseUnitResult.map((exerciseUnit: ExerciseUnit) => exerciseUnit.exercise?.id);
                    this.exercisesAvailableForUnitCreation.set(allExercisesOfCourse.filter((exercise: Exercise) => !idsOfExercisesAlreadyConnectedToUnit.includes(exercise.id)));
                },
                error: (res: HttpErrorResponse) => onError(this.alertService, res),
            });
    }

    createExerciseUnits() {
        const exerciseUnitsToCreate = this.exercisesToCreateUnitFor().map((exercise: Exercise) => {
            const unit = new ExerciseUnit();
            unit.exercise = exercise;
            return unit;
        });

        this.trackRequest()(
            from(exerciseUnitsToCreate).pipe(
                concatMap((unit) => this.exerciseUnitApi.createExerciseUnit(this.lectureId(), toLectureUnitRequest(unit))),
                finalize(() => {
                    if (!this.isDestroyed) {
                        this.onExerciseUnitCreated.emit();
                    }
                }),
            ),
        ).subscribe({
            error: (res: HttpErrorResponse) => onError(this.alertService, res),
        });
    }

    onSortChange(event: TumAetUiTableSortEvent): void {
        this.predicate.set(event.field);
        this.ascending.set(event.order > 0);
        this.sortRows();
    }

    sortRows() {
        const sorted = [...this.exercisesAvailableForUnitCreation()];
        this.sortService.sortByProperty(sorted, this.predicate(), this.ascending());
        this.exercisesAvailableForUnitCreation.set(sorted);
    }

    selectExerciseForUnitCreation(exercise: Exercise) {
        if (this.isExerciseSelectedForUnitCreation(exercise)) {
            this.exercisesToCreateUnitFor.update((exercises) => exercises.filter((e) => e !== exercise));
        } else {
            this.exercisesToCreateUnitFor.update((exercises) => [...exercises, exercise]);
        }
    }

    isExerciseSelectedForUnitCreation(exercise: Exercise) {
        return this.exercisesToCreateUnitFor().includes(exercise);
    }

    cancelForm() {
        this.onCancel.emit();
    }
}
