import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { CourseCompetencyService } from 'app/atlas/shared/services/course-competency.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';

@Component({
    template: '',
})
export abstract class EditCourseCompetencyComponent implements OnInit {
    protected activatedRoute = inject(ActivatedRoute);
    protected courseCompetencyService = inject(CourseCompetencyService);
    protected lectureService = inject(LectureService);
    protected router = inject(Router);
    protected alertService = inject(AlertService);

    readonly documentationType: DocumentationType = 'Competencies';

    // Signal-backed so the form (gated via @if (isLoading())) renders under zoneless change
    // detection once the async data load completes in the subclasses.
    readonly isLoading = signal(false);
    readonly isSaving = signal(false);
    courseId!: number; // set in ngOnInit() from the route paramMap

    ngOnInit(): void {
        const paramMap = this.activatedRoute.parent!.parent!.snapshot.paramMap;
        this.courseId = Number(paramMap.get('courseId'));
    }
}
