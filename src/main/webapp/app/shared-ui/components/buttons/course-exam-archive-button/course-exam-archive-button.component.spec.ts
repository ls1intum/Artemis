import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute } from '@angular/router';
import { FeatureToggleDirective } from 'app/foundation/feature-toggle/feature-toggle.directive';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { SessionStorageService } from 'app/foundation/service/session-storage.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { Subject, of } from 'rxjs';
import { TranslateService } from '@ngx-translate/core';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MockComponent, MockDirective, MockPipe, MockProvider } from 'ng-mocks';
import { ImageComponent } from 'app/shared-ui/image/image.component';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import dayjs from 'dayjs/esm';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { CourseManagementService } from 'app/course/manage/services/course-management.service';
import { HttpResponse, provideHttpClient } from '@angular/common/http';
import { MockRouterLinkDirective } from 'test/helpers/mocks/directive/mock-router-link.directive';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { CourseExamArchiveButtonComponent, CourseExamArchiveState } from 'app/shared-ui/components/buttons/course-exam-archive-button/course-exam-archive-button.component';
import { CourseExamArchiveCompletedWithWarningsDialogComponent } from 'app/shared-ui/components/buttons/course-exam-archive-button/course-exam-archive-dialog.component';
import { Exam } from 'app/exam/shared/entities/exam.model';
import { ExamManagementService } from 'app/exam/manage/services/exam-management.service';
import { ExamApi } from 'app/openapi/api/exam-api';
import { AccountService } from 'app/core/auth/account.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { TumAetUiDialogRef, TumAetUiDialogService } from '@tumaet/ui-angular/dialog';

describe('Course Exam Archive Button Component', () => {
    let comp: CourseExamArchiveButtonComponent;
    let fixture: ComponentFixture<CourseExamArchiveButtonComponent>;
    let courseManagementService: CourseManagementService;
    let examManagementService: ExamManagementService;
    let accountService: AccountService;

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [
                CourseExamArchiveButtonComponent,
                MockComponent(ImageComponent),
                MockRouterLinkDirective,
                MockPipe(ArtemisTranslatePipe),
                MockDirective(DeleteButtonDirective),
                MockPipe(ArtemisDatePipe),
                MockDirective(TranslateDirective),
                MockDirective(FeatureToggleDirective),
            ],
            providers: [
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                LocalStorageService,
                SessionStorageService,
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: TumAetUiDialogService, useValue: { open: vi.fn(), close: vi.fn() } },
                MockProvider(AlertService),
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: AccountService, useClass: MockAccountService },
                { provide: WebsocketService, useClass: MockWebsocketService },
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(CourseExamArchiveButtonComponent);
        comp = fixture.componentInstance;
        courseManagementService = TestBed.inject(CourseManagementService);
        examManagementService = TestBed.inject(ExamManagementService);
        accountService = TestBed.inject(AccountService);
    });

    describe('onInit without required properties', () => {
        beforeEach(() => {
            fixture.componentRef.setInput('archiveMode', 'Course');
            fixture.detectChanges();
        });

        afterEach(() => {
            // Otherwise ngOnDestroy crashes
            fixture.componentRef.setInput('course', { id: 123 });
            fixture.detectChanges();
        });

        // since archiveButtonText doesnt depend on ngOnInit after migrating Angular input decorators to signals, we test the behavior of
        // what happens if nothing is set using a spy
        it('should just return (no lang subscription) when not initialized', () => {
            // Ensure inputs are absent so currentCourse/currentExam remain empty
            fixture.componentRef.setInput('course', undefined);
            fixture.componentRef.setInput('exam', undefined);
            fixture.detectChanges();

            const translate = TestBed.inject(TranslateService);
            const subSpy = vi.spyOn(translate.onLangChange, 'subscribe');

            comp.ngOnInit();

            expect(subSpy).not.toHaveBeenCalled();
        });
    });

    describe('onInit for not instructor', () => {
        const course = { id: 123, isAtLeastInstructor: false };

        beforeEach(() => {
            fixture.componentRef.setInput('archiveMode', 'Course');
            fixture.componentRef.setInput('course', course);
            fixture.detectChanges();
        });

        it('should not display archiving and cleanup controls', () => {
            comp.ngOnInit();

            expect(comp.canArchive()).toBeFalsy();
            expect(comp.canCleanup()).toBeFalsy();
            expect(comp.canDownloadArchive()).toBeFalsy();
        });
    });

    describe('onInit for course that is over but user is not instructor', () => {
        const course = { id: 123, endDate: dayjs().subtract(5, 'minutes') };

        beforeEach(() => {
            fixture.componentRef.setInput('archiveMode', 'Course');
            fixture.componentRef.setInput('course', course);
            fixture.detectChanges();
        });

        it('should not display archiving and cleanup controls', () => {
            vi.spyOn(accountService, 'isAtLeastInstructorInCourse').mockReturnValue(false);

            comp.ngOnInit();

            expect(comp.canArchive()).toBeFalsy();
            expect(comp.canCleanup()).toBeFalsy();
            expect(comp.canDownloadArchive()).toBeFalsy();
        });
    });

    describe('onInit for course that has no archive', () => {
        const course = { id: 123, isAtLeastInstructor: true, endDate: dayjs().subtract(5, 'minutes') };

        beforeEach(() => {
            fixture.componentRef.setInput('archiveMode', 'Course');
            fixture.componentRef.setInput('course', course);
            fixture.detectChanges();
        });

        it('should not display an archive course button', () => {
            comp.ngOnInit();

            expect(comp.canArchive()).toBeTruthy();
            expect(comp.canCleanup()).toBeFalsy();
            expect(comp.canDownloadArchive()).toBeFalsy();
        });
    });

    describe('onInit for course that has an archive', () => {
        const course = { id: 123, isAtLeastInstructor: true, endDate: dayjs().subtract(5, 'minutes'), courseArchivePath: 'some-path' };

        beforeEach(() => {
            fixture.componentRef.setInput('archiveMode', 'Course');
            fixture.componentRef.setInput('course', course);
            fixture.detectChanges();
            comp.ngOnInit();
        });

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should not display an archive course button', () => {
            expect(comp.canArchive()).toBeTruthy();
            expect(comp.canCleanup()).toBeTruthy();
            expect(comp.canDownloadArchive()).toBeTruthy();
        });

        it('should cleanup archive for course', () => {
            const response: HttpResponse<void> = new HttpResponse({ status: 200 });
            const cleanupStub = vi.spyOn(courseManagementService, 'cleanupCourse').mockReturnValue(of(response));

            const alertService = TestBed.inject(AlertService);
            const alertServiceSpy = vi.spyOn(alertService, 'success');

            comp.cleanup();

            expect(cleanupStub).toHaveBeenCalledOnce();
            expect(alertServiceSpy).toHaveBeenCalledOnce();
        });

        it('should download archive for course', () => {
            const downloadStub = vi.spyOn(courseManagementService, 'downloadCourseArchive').mockImplementation(() => {});

            comp.downloadArchive();

            expect(downloadStub).toHaveBeenCalledOnce();
        });

        it('should archive course', () => {
            const response: HttpResponse<void> = new HttpResponse({ status: 200 });
            const downloadStub = vi.spyOn(courseManagementService, 'archiveCourse').mockReturnValue(of(response));

            comp.archive();

            expect(downloadStub).toHaveBeenCalledOnce();
        });

        it.each(['COMPLETED', 'COMPLETED_WITH_WARNINGS', 'COMPLETED_WITH_ERRORS'] as const)('ignores delayed progress after %s and accepts the next run', (exportState) => {
            vi.spyOn(comp, 'reloadCourseOrExam').mockImplementation(() => {});
            comp.handleArchiveStateChanges({ exportState, message: 'done', sequence: 3 });
            comp.handleArchiveStateChanges({ exportState: 'RUNNING', message: 'late', sequence: 2 });
            expect(comp.isBeingArchived()).toBe(false);
            expect(comp.archiveStateMessage()).toBe('done');
            comp.handleArchiveStateChanges({ exportState: 'RUNNING', message: 'new', sequence: 4 });
            comp.handleArchiveStateChanges({ exportState, message: 'old', sequence: 3 });
            expect(comp.isBeingArchived()).toBe(true);
            expect(comp.archiveStateMessage()).toBe('new');
        });

        it('starts a new run at sequence one and ignores a late completion from the preceding run', () => {
            const reload = vi.spyOn(comp, 'reloadCourseOrExam').mockImplementation(() => {});
            comp.handleArchiveStateChanges({ exportState: 'COMPLETED', message: '', run: 1, sequence: 10 });
            comp.handleArchiveStateChanges({ exportState: 'RUNNING', message: 'new', run: 2, sequence: 1 });
            comp.handleArchiveStateChanges({ exportState: 'COMPLETED', message: '', run: 1, sequence: 11 });
            expect(comp.isBeingArchived()).toBe(true);
            expect(reload).toHaveBeenCalledOnce();
            comp.handleArchiveStateChanges({ exportState: 'COMPLETED', message: '', run: 2, sequence: 2 });
            expect(comp.isBeingArchived()).toBe(false);
            expect(reload).toHaveBeenCalledTimes(2);
        });

        it('should reload course on archive complete', () => {
            const alertService = TestBed.inject(AlertService);
            const alertServiceSpy = vi.spyOn(alertService, 'success');

            vi.spyOn(courseManagementService, 'findForInstructor').mockReturnValue(of(new HttpResponse({ status: 200, body: course })));

            const archiveState: CourseExamArchiveState = { exportState: 'COMPLETED', message: '' };
            comp.handleArchiveStateChanges(archiveState);

            expect(comp.isBeingArchived()).toBeFalsy();
            expect(alertServiceSpy).toHaveBeenCalledOnce();
            expect(comp.course()).toBeDefined();
        });

        it('should display warning and reload course on archive complete with warnings', () => {
            const dialogService = TestBed.inject(TumAetUiDialogService);

            vi.spyOn(courseManagementService, 'findForInstructor').mockReturnValue(of(new HttpResponse({ status: 200, body: course })));
            const openDialogSpy = vi.spyOn(dialogService, 'open');

            const archiveState: CourseExamArchiveState = { exportState: 'COMPLETED_WITH_WARNINGS', message: 'warning 1\nwarning 2' };
            comp.handleArchiveStateChanges(archiveState);

            expect(comp.isBeingArchived()).toBeFalsy();
            expect(comp.archiveWarnings()).toEqual(archiveState.message.split('\n'));
            expect(openDialogSpy).toHaveBeenCalledWith(
                CourseExamArchiveCompletedWithWarningsDialogComponent,
                expect.objectContaining({
                    data: expect.objectContaining({
                        warnings: archiveState.message.split('\n'),
                    }),
                }),
            );
            expect(comp.course()).toBeDefined();
        });
    });

    describe('onInit for exam that has an archive', () => {
        const course = { id: 123, isAtLeastInstructor: true, endDate: dayjs().subtract(5, 'minutes') };
        const exam: Exam = { id: 123, endDate: dayjs().subtract(5, 'minutes'), examArchivePath: 'some-path', course };

        beforeEach(() => {
            fixture.componentRef.setInput('archiveMode', 'Exam');
            fixture.componentRef.setInput('course', course);
            fixture.componentRef.setInput('exam', exam);
            fixture.detectChanges();
            comp.ngOnInit();
        });

        afterEach(() => {
            vi.restoreAllMocks();
        });

        it('should display an archive and cleanup button', () => {
            expect(comp.canArchive()).toBeTruthy();
            expect(comp.canCleanup()).toBeTruthy();
            expect(comp.canDownloadArchive()).toBeTruthy();
        });

        it('should cleanup archive for exam', () => {
            const response: HttpResponse<void> = new HttpResponse({ status: 200 });
            const cleanupStub = vi.spyOn(courseManagementService, 'cleanupCourse').mockReturnValue(of(response));

            fixture.componentRef.setInput('archiveMode', 'Exam');
            fixture.detectChanges();
            comp.cleanup();

            expect(cleanupStub).not.toHaveBeenCalled();
            expect(comp.canCleanup()).toBeTruthy();
        });

        it('should download archive for exam', () => {
            const downloadStub = vi.spyOn(examManagementService, 'downloadExamArchive').mockImplementation(() => {});

            comp.downloadArchive();

            expect(downloadStub).toHaveBeenCalledOnce();
        });

        it.each([true, false])('only acknowledges the requested exam archive when completion beats the response (%s)', (early) => {
            const response = new Subject<number>();
            vi.spyOn(TestBed.inject(ExamApi), 'archiveExam').mockReturnValue(response);
            const reload = vi.spyOn(comp, 'reloadCourseOrExam').mockImplementation(() => {});
            comp.archive();
            expect(comp.isBeingArchived()).toBe(true);
            const complete = (run: number) => comp.handleArchiveStateChanges({ exportState: 'COMPLETED', message: '', run, sequence: 3 });
            complete(41);
            if (early) {
                complete(42);
            }
            expect(reload).not.toHaveBeenCalled();
            response.next(42);
            complete(41);
            if (!early) {
                expect(comp.isBeingArchived()).toBe(true);
                expect(reload).not.toHaveBeenCalled();
                complete(42);
            }
            expect(comp.isBeingArchived()).toBe(false);
            expect(reload).toHaveBeenCalledOnce();
        });

        it('releases the controls after a rejected exam archive request', () => {
            const response = new Subject<number>();
            vi.spyOn(TestBed.inject(ExamApi), 'archiveExam').mockReturnValue(response);
            comp.archive();
            response.error(new Error('Rejected'));
            expect(comp.isBeingArchived()).toBe(false);
        });

        it('should archive exam', () => {
            const downloadStub = vi.spyOn(TestBed.inject(ExamApi), 'archiveExam').mockReturnValue(of(42));

            comp.archive();

            expect(downloadStub).toHaveBeenCalledOnce();
        });

        it('should reload exam on archive complete', () => {
            const alertService = TestBed.inject(AlertService);
            const alertServiceSpy = vi.spyOn(alertService, 'success');

            vi.spyOn(examManagementService, 'find').mockReturnValue(of(exam));

            const archiveState: CourseExamArchiveState = { exportState: 'COMPLETED', message: '' };
            comp.handleArchiveStateChanges(archiveState);

            expect(comp.isBeingArchived()).toBeFalsy();
            expect(alertServiceSpy).toHaveBeenCalledOnce();
            expect(comp.exam()).toBeDefined();
        });
    });
    it('requires overwrite confirmation before archiving an existing course archive', () => {
        fixture.componentRef.setInput('archiveMode', 'Course');
        fixture.componentRef.setInput('course', { id: 123, title: 'Archived course', isAtLeastInstructor: true, endDate: dayjs('2020-01-01'), courseArchivePath: 'archive.zip' });
        fixture.detectChanges();
        const warning = new Subject<string>();
        const overwrite = new Subject<string>();
        const dialog = TestBed.inject(TumAetUiDialogService);
        vi.mocked(dialog.open)
            .mockReturnValueOnce(
                Object.assign(
                    new TumAetUiDialogRef(
                        () => {},
                        () => {},
                    ),
                    { onClose: warning },
                ),
            )
            .mockReturnValueOnce(
                Object.assign(
                    new TumAetUiDialogRef(
                        () => {},
                        () => {},
                    ),
                    { onClose: overwrite },
                ),
            );
        const archive = vi.spyOn(courseManagementService, 'archiveCourse').mockReturnValue(of(new HttpResponse<void>()));
        comp.openArchiveWarningDialog();
        warning.next('archive-confirm');
        expect(dialog.open).toHaveBeenCalledTimes(2);
        expect(archive).not.toHaveBeenCalled();
        overwrite.next('archive');
        expect(archive).toHaveBeenCalledExactlyOnceWith(123);
    });

    it('shows the course-specific archive failure text and retains the existing archive', () => {
        fixture.componentRef.setInput('archiveMode', 'Course');
        fixture.componentRef.setInput('course', { id: 123, title: 'Archived course', isAtLeastInstructor: true, endDate: dayjs('2020-01-01'), courseArchivePath: 'archive.zip' });
        fixture.detectChanges();
        const translate = vi.spyOn(TestBed.inject(TranslateService), 'instant');
        const error = vi.spyOn(TestBed.inject(AlertService), 'error');
        comp.handleArchiveStateChanges({ exportState: 'COMPLETED_WITH_ERRORS', message: '', subMessage: 'exportFailed' });
        expect(translate).toHaveBeenCalledWith('artemisApp.courseExamArchive.archiveCourseError.exportFailed', { courseName: 'Archived course' });
        expect(error).toHaveBeenCalledOnce();
        expect(comp.canDownloadArchive()).toBe(true);
        expect(comp.isBeingArchived()).toBe(false);
    });
});
