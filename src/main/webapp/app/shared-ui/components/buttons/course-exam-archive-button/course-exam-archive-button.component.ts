import { Component, OnDestroy, OnInit, Type, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { AlertService } from 'app/foundation/service/alert.service';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { TranslateService } from '@ngx-translate/core';
import { tap } from 'rxjs/operators';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { ExamApi } from 'app/openapi/api/exam-api';
import { Course } from 'app/course/shared/entities/course.model';
import { Exam } from 'app/exam/shared/entities/exam.model';
import dayjs from 'dayjs/esm';
import { ButtonSize } from 'app/shared-ui/components/buttons/button/button.component';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { Subject, Subscription } from 'rxjs';
import { AccountService } from 'app/core/auth/account.service';
import { faArchive } from '@fortawesome/free-solid-svg-icons/faArchive';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faDownload } from '@fortawesome/free-solid-svg-icons/faDownload';
import { faEraser } from '@fortawesome/free-solid-svg-icons/faEraser';
import { FeatureToggle } from 'app/foundation/feature-toggle/feature-toggle.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { DeleteButtonDirective } from '../../../delete-dialog/directive/delete-button.directive';
import {
    CourseExamArchiveCompletedWithWarningsDialogComponent,
    CourseExamArchiveDialogData,
    CourseExamArchiveDialogResult,
    CourseExamArchiveOverwriteDialogComponent,
    CourseExamArchiveWarningDialogComponent,
} from 'app/shared-ui/components/buttons/course-exam-archive-button/course-exam-archive-dialog.component';
import { cloneWith } from 'app/foundation/util/deep-clone.util';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

export type CourseExamArchiveState = {
    exportState: 'COMPLETED' | 'RUNNING' | 'COMPLETED_WITH_WARNINGS' | 'COMPLETED_WITH_ERRORS';
    message: string;
    subMessage?: string;
    run?: number;
    sequence?: number;
};

@Component({
    selector: 'jhi-course-exam-archive-button',
    templateUrl: './course-exam-archive-button.component.html',
    styles: [':host {display: contents}'],
    imports: [ArtemisTranslatePipe, TranslateDirective, FeatureToggleDirective, FaIconComponent, DeleteButtonDirective, TumAetUiButtonDirective],
})
export class CourseExamArchiveButtonComponent implements OnInit, OnDestroy {
    private courseService = inject(CourseManagementService);
    private examService = inject(ExamManagementService);
    private examApi = inject(ExamApi);
    private alertService = inject(AlertService);
    private websocketService = inject(WebsocketService);
    private translateService = inject(TranslateService);
    private dialogService = inject(TumAetUiDialogService);
    private accountService = inject(AccountService);
    private websocketRegistered = false;
    private requestingExamArchive = signal(false);
    private bufferedUpdate?: CourseExamArchiveState;
    private dialogRef?: TumAetUiDialogRef<CourseExamArchiveDialogResult>;

    ButtonSize = ButtonSize;
    ActionType = ActionType;
    readonly FeatureToggle = FeatureToggle;

    // signals
    archiveMode = input<'Exam' | 'Course'>('Course');
    course = input<Course | undefined>(undefined);
    currentCourse = signal<Course | undefined>(undefined);
    exam = input<Exam | undefined>(undefined);
    currentExam = signal<Exam | undefined>(undefined);
    currentLang = signal(this.translateService.getCurrentLang() ?? '');
    archiveState = signal<CourseExamArchiveState | null>(null);

    // Derived State / Computed
    isBeingArchived = computed(() => this.requestingExamArchive() || this.archiveState()?.exportState === 'RUNNING');
    archiveStateMessage = computed(() => this.archiveState()?.message ?? '');
    archiveWarnings = computed(() => (this.archiveState()?.exportState === 'COMPLETED_WITH_WARNINGS' ? (this.archiveState()?.message ?? '').split('\n') : []));
    displayDownloadArchiveButton = computed(() => this.canDownloadArchive());
    archiveButtonText = computed(() => {
        // recompute whenever language changes
        this.currentLang();
        if (this.archiveState()?.exportState === 'RUNNING' && this.archiveStateMessage()) {
            // show the websocket-provided message while running
            return this.archiveStateMessage();
        }

        return this.archiveMode() === 'Course'
            ? this.translateService.instant('artemisApp.courseExamArchive.archiveCourse')
            : this.translateService.instant('artemisApp.courseExamArchive.archiveExam');
    });
    canArchive = computed(() => {
        const mode = this.archiveMode();
        const course = this.currentCourse();
        const exam = this.currentExam();
        let isOver = false;
        if (mode === 'Exam' && exam) {
            isOver = !!exam.endDate?.isBefore(dayjs());
        } else if (course) {
            isOver = !!course.endDate?.isBefore(dayjs());
        }
        return this.accountService.isAtLeastInstructorInCourse(course) && isOver;
    });
    canDownloadArchive = computed(() => {
        const mode = this.archiveMode();
        const exam = this.currentExam();
        const course = this.currentCourse();

        let hasArchive = false;

        if (mode === 'Exam' && exam) {
            hasArchive = (exam.examArchivePath?.length ?? 0) > 0;
        } else if (course) {
            hasArchive = (course.courseArchivePath?.length ?? 0) > 0;
        }
        // You can only download one if the path to the archive is present
        return this.accountService.isAtLeastInstructorInCourse(course) && hasArchive;
    });
    canCleanup = computed(() => {
        const mode = this.archiveMode();
        const exam = this.currentExam();
        const course = this.currentCourse();

        let hasBeenArchived = false;

        if (mode === 'Exam' && exam) {
            hasBeenArchived = !!exam.examArchivePath && exam.examArchivePath.length > 0;
        } else if (course) {
            hasBeenArchived = !!course.courseArchivePath && course.courseArchivePath.length > 0;
        }

        // A course / exam can only be cleaned up if the course / exam has been archived.
        return this.accountService.isAtLeastInstructorInCourse(course) && hasBeenArchived;
    });

    // Subscriptions
    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();
    private archiveSubscription?: Subscription;
    private changeLangSubscription?: Subscription;

    // Icons
    faDownload = faDownload;
    faCircleNotch = faCircleNotch;
    faEraser = faEraser;
    faArchive = faArchive;

    /**
     * Since course and exam are input signals, their state should not be owned by this component, instead we use
     * writeable signals (currentCourse, currentExam) for each of these input signals which controls the internal
     * state of this component.
     */
    constructor() {
        effect(() => {
            const courseFromParent = this.course();
            const courseId = courseFromParent?.id ?? null;
            const currentCourseId = this.currentCourse()?.id ?? null;

            // only set value from parent if course has not been fetched in this component or refetched course id differs for some reason
            if (currentCourseId === null || courseId !== currentCourseId) {
                // current Course is registered in effect, we do not track it to prevent feedback loop
                untracked(() => this.currentCourse.set(courseFromParent));
            }
        });

        effect(() => {
            const examFromParent = this.exam();
            const examId = examFromParent?.id ?? null;
            const currentExamId = this.currentExam()?.id ?? null;

            // only set value from parent if exam has not been fetched in this component or refetched exam id differs for some reason
            if (currentExamId === null || examId !== currentExamId) {
                // current Exam is registered in effect, we do not track it to prevent feedback loop
                untracked(() => this.currentExam.set(examFromParent));
            }
        });

        // NOTE: The websocket subscription is registered only once and will NOT re-register
        // if the course/exam inputs change after initial render. This is acceptable because the
        // archive button is rendered once per course/exam page and the inputs do not change.
        effect(() => {
            if (this.websocketRegistered) return;

            const topic = this.getArchiveStateTopic();
            if (!topic) return;

            this.websocketRegistered = true;
            this.registerArchiveWebsocket(topic);
        });
    }

    ngOnInit() {
        // Our current state is the writable signal
        if (!this.currentCourse() && !this.currentExam()) {
            // Component isn't initialized
            return;
        }

        // Store subscription to unsubscribe and prevent memory leaks
        this.changeLangSubscription = this.translateService.onLangChange.subscribe((selectedLang) => {
            this.currentLang.set(selectedLang.lang);
        });
    }

    /**
     * On destroy unsubscribe all subscriptions.
     */
    ngOnDestroy() {
        this.archiveSubscription?.unsubscribe();
        this.dialogErrorSource.complete();
        this.changeLangSubscription?.unsubscribe();
        this.dialogRef?.close();
    }

    registerArchiveWebsocket(topic: string) {
        if (topic) {
            this.archiveSubscription = this.websocketService
                .subscribe<CourseExamArchiveState>(topic)
                .pipe(tap((archiveState: CourseExamArchiveState) => this.handleArchiveStateChanges(archiveState)))
                .subscribe();
        }
    }

    handleArchiveStateChanges(courseArchiveState: CourseExamArchiveState) {
        // WebSocket sends run on independent workers and can arrive out of order.
        const previous = this.bufferedUpdate ?? this.archiveState();
        const previousRun = previous?.run ?? 0;
        const run = courseArchiveState.run ?? 0;
        if (run < previousRun || (run === previousRun && previous?.sequence !== undefined && (courseArchiveState.sequence ?? 0) <= previous.sequence)) {
            return;
        }
        // The socket may beat the HTTP response, even for the new run's completion.
        if (this.requestingExamArchive()) {
            this.bufferedUpdate = courseArchiveState;
            return;
        }
        this.archiveState.set(courseArchiveState);
        const { exportState, subMessage } = courseArchiveState;

        if (exportState === 'COMPLETED') {
            this.alertService.success(this.getArchiveSuccessText());
            this.reloadCourseOrExam();
        } else if (exportState === 'COMPLETED_WITH_WARNINGS') {
            this.openCompletedWithWarningsDialog();
            this.reloadCourseOrExam();
        } else if (exportState === 'COMPLETED_WITH_ERRORS') {
            this.alertService.error(this.getArchiveErrorText(subMessage!));
        }
    }

    reloadCourseOrExam() {
        const course = this.currentCourse();
        if (!course?.id) return;
        const exam = this.currentExam();

        if (this.archiveMode() === 'Exam' && exam?.id) {
            this.examService.find(course.id, exam.id).subscribe((reloadedExam) => {
                this.currentExam.set(reloadedExam);
            });
        } else {
            this.courseService.findForInstructor(course.id).subscribe((res) => {
                this.currentCourse.set(res.body ?? undefined);
            });
        }
    }

    getArchiveSuccessText() {
        if (this.archiveMode() === 'Course') {
            return this.translateService.instant('artemisApp.courseExamArchive.archiveCourseSuccess');
        } else {
            return this.translateService.instant('artemisApp.courseExamArchive.archiveExamSuccess');
        }
    }

    getArchiveErrorText(message: string) {
        if (this.archiveMode() === 'Course') {
            return this.translateService.instant(`artemisApp.courseExamArchive.archiveCourseError.${message}`, { courseName: this.currentCourse()?.title });
        } else {
            return this.translateService.instant('artemisApp.courseExamArchive.archiveExamError', { examName: this.currentExam()?.title });
        }
    }

    getArchiveStateTopic() {
        const exam = this.currentExam();
        const course = this.currentCourse();
        if (this.archiveMode() === 'Exam' && exam) {
            return '/topic/exams/' + exam.id + '/export';
        } else if (course) {
            return '/topic/courses/' + course.id + '/export-course';
        } else return null;
    }

    openArchiveWarningDialog() {
        const dialogRef = this.openArchiveDialog(CourseExamArchiveWarningDialogComponent, this.getWarningDialogHeaderKey(), true);
        dialogRef?.onClose.subscribe((result: CourseExamArchiveDialogResult) => this.handleArchiveDialogResult(result));
    }

    private openArchiveOverwriteDialog() {
        const dialogRef = this.openArchiveDialog(CourseExamArchiveOverwriteDialogComponent, 'artemisApp.courseExamArchive.confirmArchive.title', false);
        dialogRef?.onClose.subscribe((result: CourseExamArchiveDialogResult) => this.handleArchiveDialogResult(result));
    }

    private openCompletedWithWarningsDialog() {
        const headerKey = this.archiveMode() === 'Course' ? 'artemisApp.courseExamArchive.archiveCourseSuccess' : 'artemisApp.courseExamArchive.archiveExamSuccess';
        this.openArchiveDialog(CourseExamArchiveCompletedWithWarningsDialogComponent, headerKey, true, { warnings: this.archiveWarnings() });
    }

    private handleArchiveDialogResult(result: CourseExamArchiveDialogResult) {
        if (result === 'archive-confirm' && this.canDownloadArchive()) {
            this.openArchiveOverwriteDialog();
        } else if (result === 'archive' || (result === 'archive-confirm' && !this.canDownloadArchive())) {
            this.archive();
        }
    }

    private getWarningDialogHeaderKey(): string {
        return this.archiveMode() === 'Course' ? 'artemisApp.courseExamArchive.popup.course.title' : 'artemisApp.courseExamArchive.popup.exam.title';
    }

    private openArchiveDialog<T>(component: Type<T>, headerKey: string, closable: boolean, data: Partial<CourseExamArchiveDialogData> = {}) {
        this.dialogRef = this.dialogService.open<T, CourseExamArchiveDialogResult, CourseExamArchiveDialogData>(component, {
            header: this.translateService.instant(headerKey),
            size: 'medium',
            closable,
            closeOnEscape: true,
            dismissableMask: false,
            data: cloneWith(
                { archiveMode: this.archiveMode(), courseTitle: this.currentCourse()?.title, examTitle: this.currentExam()?.title },
                data,
            ) satisfies CourseExamArchiveDialogData,
        });
        return this.dialogRef;
    }

    archive() {
        const exam = this.currentExam();
        const course = this.currentCourse();
        if (!course?.id) {
            return;
        }
        if (this.archiveMode() === 'Exam' && exam) {
            this.requestingExamArchive.set(true);
            this.examApi.archiveExam(course.id, exam.id!).subscribe({
                next: (run) => this.finishArchiveRequest(run),
                error: () => this.finishArchiveRequest(),
            });
        } else {
            this.courseService.archiveCourse(course.id).subscribe();
        }
    }

    private finishArchiveRequest(run?: number) {
        this.requestingExamArchive.set(false);
        if (run !== undefined) {
            this.archiveState.set({ exportState: 'RUNNING', run, sequence: 0, message: '' });
        }
        if (this.bufferedUpdate) {
            const update = this.bufferedUpdate;
            this.bufferedUpdate = undefined;
            this.handleArchiveStateChanges(update);
        }
    }

    downloadArchive() {
        const exam = this.currentExam();
        const course = this.currentCourse();
        if (!course?.id) {
            return;
        }
        if (this.archiveMode() === 'Exam' && exam) {
            this.examService.downloadExamArchive(course.id, exam.id!);
        } else {
            this.courseService.downloadCourseArchive(course.id);
        }
    }

    cleanup() {
        const exam = this.currentExam();
        const course = this.currentCourse();
        if (this.archiveMode() === 'Exam' && exam && course?.id) {
            this.examApi.cleanup(course.id, exam.id!).subscribe({
                next: () => {
                    this.alertService.success('artemisApp.programmingExercise.cleanup.successMessageCleanup');
                    this.dialogErrorSource.next('');
                },
                error: (error) => {
                    this.dialogErrorSource.next(error.error.title);
                },
            });
        } else if (course?.id) {
            this.courseService.cleanupCourse(course.id).subscribe({
                next: () => {
                    this.alertService.success('artemisApp.programmingExercise.cleanup.successMessageCleanup');
                    this.dialogErrorSource.next('');
                },
                error: (error) => {
                    this.dialogErrorSource.next(error.error.title);
                },
            });
        }
    }
}
