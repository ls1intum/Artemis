import { Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { AlertService } from 'app/foundation/service/alert.service';
import { LectureService } from 'app/lecture/manage/services/lecture.service';
import { DocumentationType } from 'app/shared-ui/components/buttons/documentation-button/documentation-button.component';

@Component({
    template: '',
})
export abstract class CreateCourseCompetencyComponent implements OnInit {
    protected activatedRoute = inject(ActivatedRoute);
    protected router = inject(Router);
    protected alertService = inject(AlertService);
    protected lectureService = inject(LectureService);

    readonly documentationType: DocumentationType = 'Competencies';

    readonly isSaving = signal(false);
    courseId!: number; // set in ngOnInit() from the route paramMap

    ngOnInit(): void {
        const paramMap = this.activatedRoute.parent!.parent!.snapshot.paramMap;
        this.courseId = Number(paramMap.get('courseId'));
    }

    protected navigateBack() {
        // currently at /course-management/{courseId}/(competency|prerequisite)-management/create, going to /course-management/{courseId}/competency-management/, since prerequisite-management redirects to it
        void this.router.navigate(['../'], { relativeTo: this.activatedRoute });
    }
}
