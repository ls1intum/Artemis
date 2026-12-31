import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';

import { PresentationAssessmentApi } from 'app/openapi/api/presentation-assessment-api';
import { StudentPresentationAssessment } from 'app/openapi/model/student-presentation-assessment';

/**
 * Holds the presentations of the signed-in student in one course. The presentations page provides it, so the list and
 * the selected presentation in its outlet share one request.
 */
@Injectable()
export class StudentPresentationsStore {
    private readonly presentationAssessmentApi = inject(PresentationAssessmentApi);
    private readonly destroyRef = inject(DestroyRef);

    private loadSubscription?: Subscription;

    readonly presentations = signal<StudentPresentationAssessment[] | undefined>(undefined);
    readonly loadFailed = signal(false);

    /** Loads the presentations of the given course and replaces those of a previous one. */
    load(courseId: number): void {
        this.presentations.set(undefined);
        this.loadFailed.set(false);
        this.refresh(courseId);
    }

    /** Loads the presentations again. The current ones stay visible until the response arrives, and also if it fails. */
    refresh(courseId: number): void {
        this.loadSubscription?.unsubscribe();
        this.loadSubscription = this.presentationAssessmentApi
            .getPresentationsForStudent(courseId)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe({
                next: (presentations) => {
                    this.presentations.set(presentations);
                    this.loadFailed.set(false);
                },
                error: () => this.loadFailed.set(!this.presentations()),
            });
    }
}
