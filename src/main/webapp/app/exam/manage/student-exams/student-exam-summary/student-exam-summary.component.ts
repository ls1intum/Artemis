import { Component, OnInit, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { StudentExamWithGradeDTO } from 'app/exam/manage/exam-scores/exam-score-dtos.model';
import { StudentExam } from 'app/exam/shared/entities/student-exam.model';
import { ExamResultSummaryComponent } from '../../../overview/summary/exam-result-summary.component';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { CourseTitleBarActionsDirective } from 'app/course/shared/directives/course-title-bar-actions.directive';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faFilePdf } from '@fortawesome/free-solid-svg-icons/faFilePdf';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MODULE_FEATURE_EXAM_PDF } from 'app/app.constants';
import { TranslateDirective } from 'app/foundation/language/translate.directive';

@Component({
    selector: 'jhi-student-exam-summary',
    template: `
        <div *titleBarTitle class="flex items-center gap-2">
            <h5 class="mb-0" jhiTranslate="artemisApp.exam.examSummary.examResults"></h5>
            @if (studentExam()?.testRun) {
                <tumaet-ui-tag id="testRunRibbon" severity="danger" class="shrink-0">
                    <span jhiTranslate="artemisApp.examManagement.testRun.testRun"></span>
                </tumaet-ui-tag>
            }
        </div>
        <ng-template titleBarActions>
            @if (examPdfEnabled) {
                <button tumAetUiButton size="small" severity="secondary" [disabled]="summaryComponent()?.isExportingPdf()" (click)="exportPdf()">
                    <fa-icon [icon]="faFilePdf" />
                    <span class="title-bar-collapsible-label" jhiTranslate="artemisApp.exam.examSummary.exportPDF"></span>
                </button>
            }
        </ng-template>
        <jhi-exam-participation-summary #summary [studentExam]="studentExam()!" [instructorView]="true" [managementGradeInfo]="studentExamWithGrade()" />
    `,
    imports: [
        ExamResultSummaryComponent,
        CourseTitleBarTitleDirective,
        CourseTitleBarActionsDirective,
        TumAetUiButtonDirective,
        TumAetUiTagComponent,
        FaIconComponent,
        TranslateDirective,
    ],
})
export class StudentExamSummaryComponent implements OnInit {
    private route = inject(ActivatedRoute);
    private profileService = inject(ProfileService);

    readonly studentExamWithGrade = signal<StudentExamWithGradeDTO | undefined>(undefined);
    readonly studentExam = signal<StudentExam | undefined>(undefined);
    readonly summaryComponent = viewChild<ExamResultSummaryComponent>('summary');
    readonly faFilePdf = faFilePdf;
    /** Without the exam PDF renderer the export is not offered. */
    readonly examPdfEnabled = this.profileService.isModuleFeatureActive(MODULE_FEATURE_EXAM_PDF);

    exportPdf(): void {
        this.summaryComponent()?.exportPdf();
    }

    /**
     * Initialize the studentExam
     */
    ngOnInit(): void {
        this.route.data.subscribe(({ studentExam: studentExamWithGrade }) => {
            this.studentExamWithGrade.set(studentExamWithGrade);
            this.studentExam.set(studentExamWithGrade.studentExam);
        });
    }
}
