import { Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { ExamUserAttendanceCheckDTO } from 'app/exam/shared/entities/exam-users-attendance-check-dto.model';
import { SortService } from 'app/foundation/service/sort.service';
import { Subject, Subscription } from 'rxjs';
import { ActivatedRoute, Data } from '@angular/router';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { isRealExam } from 'app/exam/overview/exam.utils';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faXmark } from '@fortawesome/free-solid-svg-icons/faXmark';
import { ArtemisServerDateService } from 'app/foundation/service/server-date.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { addPublicFilePrefix } from 'app/app.constants';
import { CourseTitleBarTitleDirective } from 'app/course/shared/directives/course-title-bar-title.directive';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTagComponent } from '@tumaet/ui-angular/tag';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-exam-students-attendance-check',
    templateUrl: './exam-students-attendance-check.component.html',
    imports: [
        TranslateDirective,
        FormsModule,
        ArtemisTranslatePipe,
        FaIconComponent,
        CourseTitleBarTitleDirective,
        TumAetUiProgressSpinnerComponent,
        TumAetUiTableDirective,
        TumAetUiButtonDirective,
        TumAetUiTagComponent,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
    ],
})
export class ExamStudentsAttendanceCheckComponent implements OnInit, OnDestroy {
    private route = inject(ActivatedRoute);
    private alertService = inject(AlertService);
    private examManagementService = inject(ExamManagementService);
    private sortService = inject(SortService);
    private serverDateService = inject(ArtemisServerDateService);

    readonly MISSING_IMAGE = '/content/images/missing_image.png';

    courseId!: number;
    exam!: Exam;
    predicate = signal<string>('id');
    ascending = signal<boolean>(true);
    readonly isPracticeExam = signal(false);
    allExamUsersAttendanceCheck = signal<ExamUserAttendanceCheckDTO[]>([]);
    readonly uncheckedCount = computed(() => this.allExamUsersAttendanceCheck().filter((user) => user.started && !user.attendanceChecked).length);
    readonly savingAttendance = signal<number | undefined>(undefined);
    readonly attendanceReloadFailed = signal(false);
    filteredUsersSize = 0;
    paramSub?: Subscription;

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    isLoading = signal(false);
    isSearching = signal(false);
    hasExamStarted = signal(false);
    hasExamEnded = signal(false);
    searchFailed = signal(false);
    searchNoResults = signal(false);
    isTransitioning = signal(false);
    rowClass?: string;
    private attendanceDeadlineTimer?: ReturnType<typeof setTimeout>;

    // Icons
    faCheck = faCheck;
    faXmark = faXmark;

    ngOnInit() {
        this.isLoading.set(true);
        this.courseId = Number(this.route.snapshot.paramMap.get('courseId'));
        this.paramSub = this.route.data.subscribe((data: Data) => {
            const exam: Exam = data.exam;
            this.exam = exam;
            this.hasExamStarted.set(exam.startDate?.isBefore(this.serverDateService.now()) || false);
            this.scheduleAttendanceDeadline();
            this.isPracticeExam.set(!isRealExam(this.exam));
        });
        if (!this.hasExamStarted()) {
            // Nothing can be verified before the start, and the page has to say so instead of loading forever.
            this.isLoading.set(false);
            return;
        }
        this.reloadAttendance();
    }

    /** Refreshes server-derived attendance; edits remain blocked until the current records are recovered. */
    reloadAttendance() {
        this.isLoading.set(true);
        this.examManagementService.verifyExamUserAttendance(this.courseId, this.exam.id!, true).subscribe({
            next: (res: HttpResponse<ExamUserAttendanceCheckDTO[]>) => {
                this.allExamUsersAttendanceCheck.set(res.body ?? []);
                // The server order may differ from the instructor's selected sort.
                this.sortRows();
                this.attendanceReloadFailed.set(false);
                this.savingAttendance.set(undefined);
                this.isLoading.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.attendanceReloadFailed.set(true);
                this.savingAttendance.set(undefined);
                this.onError(error.message);
            },
        });
    }

    ngOnDestroy() {
        clearTimeout(this.attendanceDeadlineTimer);
        this.paramSub?.unsubscribe();
        this.dialogErrorSource.unsubscribe();
    }

    /**
     * Show an error as an alert in the top of the editor html.
     * Used by other components to display errors.
     * The error must already be provided translated by the emitting component.
     */
    onError(error: string) {
        this.alertService.error(error);
        this.isTransitioning.set(false);
        this.isLoading.set(false);
    }

    private scheduleAttendanceDeadline() {
        clearTimeout(this.attendanceDeadlineTimer);
        const remaining = this.exam.endDate?.diff(this.serverDateService.now());
        this.hasExamEnded.set(remaining !== undefined && remaining <= 0);
        if (remaining !== undefined && remaining > 0) {
            this.attendanceDeadlineTimer = setTimeout(() => this.scheduleAttendanceDeadline(), Math.min(remaining, 2_147_483_647));
        }
    }

    attendanceSelection(examUser: ExamUserAttendanceCheckDTO): string {
        const checks = [examUser.didCheckImage, examUser.didCheckName, examUser.didCheckLogin, examUser.didCheckRegistrationNumber];
        if (checks.every(Boolean)) {
            return 'true';
        }
        return checks.some(Boolean) ? '' : 'false';
    }

    setAttendance(examUser: ExamUserAttendanceCheckDTO, value: string) {
        if (!this.hasExamEnded() || this.isPracticeExam() || !examUser.id || this.isLoading() || this.attendanceReloadFailed() || this.savingAttendance() !== undefined) {
            return;
        }
        if (value !== 'true' && value !== 'false') {
            return;
        }
        const attended = value === 'true';
        this.savingAttendance.set(examUser.id);
        this.examManagementService.updateAttendance(this.courseId, this.exam.id!, examUser.id, attended).subscribe({
            next: () => {
                // Reload the confirmed identity checks and server-derived verification status.
                this.reloadAttendance();
            },
            error: (error: HttpErrorResponse) => {
                this.savingAttendance.set(undefined);
                // Re-render the select with the persisted decision when the request failed.
                this.allExamUsersAttendanceCheck.update((users) => users.map((user) => cloneWith(user, {})));
                this.onError(error.message);
            },
        });
    }

    protected onSortChange(event: TumAetUiTableSortEvent): void {
        this.predicate.set(event.field);
        this.ascending.set(event.order === 1);
        this.sortRows();
    }

    sortRows() {
        this.sortService.sortByProperty(this.allExamUsersAttendanceCheck(), this.predicate(), this.ascending());
    }

    protected readonly addPublicFilePrefix = addPublicFilePrefix;
}
