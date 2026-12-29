import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import dayjs from 'dayjs/esm';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { captureException } from 'app/core/error-reporting/capture-exception';

vi.mock('app/core/error-reporting/capture-exception', async (importOriginal) => ({
    ...(await importOriginal<typeof import('app/core/error-reporting/capture-exception')>()),
    captureException: vi.fn(),
}));

import { BuildJobDetailComponent } from './build-job-detail.component';
import { BuildOverviewService } from 'app/localci/build-queue/build-overview.service';
import { BuildAgentsService } from 'app/localci/build-agents.service';
import { ActivatedRoute } from '@angular/router';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { EMPTY, Subject, of, throwError } from 'rxjs';
import { HttpErrorResponse } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { BuildJobDetail } from 'app/localci/shared/entities/build-job.model';
import { AccountService } from 'app/core/auth/account.service';
import { MockAccountService } from 'test/helpers/mocks/service/mock-account.service';

describe('BuildJobDetailComponent', () => {
    let component: BuildJobDetailComponent;
    let fixture: ComponentFixture<BuildJobDetailComponent>;
    let buildQueueService: BuildOverviewService;
    let websocketService: WebsocketService;

    const mockRunningJob = {
        id: 'test-job-1',
        name: 'Test Job',
        buildAgent: { name: 'agent1', displayName: 'Agent 1', memberAddress: '127.0.0.1' },
        participationId: 42,
        courseId: 1,
        exerciseId: 10,
        retryCount: 0,
        priority: 5,
        status: 'BUILDING',
        repositoryInfo: { repositoryName: 'testrepo', repositoryType: 'USER', triggeredByPushTo: 'USER' },
        jobTimingInfo: {
            submissionDate: '2024-01-01T10:00:00Z',
            buildStartDate: '2024-01-01T10:00:05Z',
        },
        buildConfig: { commitHashToBuild: 'abc123def456' },
    } as unknown as BuildJobDetail;

    const mockFinishedJob = {
        id: 'test-job-2',
        name: 'Finished Job',
        buildAgentAddress: 'agent1',
        participationId: 43,
        courseId: 1,
        exerciseId: 10,
        status: 'SUCCESSFUL',
        repositoryName: 'testrepo',
        repositoryType: 'USER',
        triggeredByPushTo: 'USER',
        buildSubmissionDate: '2024-01-01T10:00:00Z',
        buildStartDate: '2024-01-01T10:00:05Z',
        buildCompletionDate: '2024-01-01T10:00:35Z',
        commitHash: 'abc123def456',
        buildDuration: '30s',
    } as unknown as BuildJobDetail;

    const mockRoute = {
        snapshot: {
            paramMap: {
                get: (key: string): string | null => {
                    if (key === 'jobId') return 'test-job-1';
                    if (key === 'courseId') return null;
                    return null;
                },
            },
        },
    };

    beforeEach(() => {
        vi.mocked(captureException).mockClear();
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: mockRoute },
                { provide: AccountService, useClass: MockAccountService },
                {
                    provide: BuildOverviewService,
                    useValue: {
                        getBuildJobById: vi.fn().mockReturnValue(of(mockRunningJob)),
                        getBuildJobByIdForCourse: vi.fn().mockReturnValue(of(mockRunningJob)),
                        getBuildJobLogs: vi.fn().mockReturnValue(of('Build log content')),
                    },
                },
                {
                    provide: WebsocketService,
                    useValue: {
                        subscribe: vi.fn().mockReturnValue(EMPTY),
                    },
                },
                {
                    provide: AlertService,
                    useValue: {
                        error: vi.fn(),
                    },
                },
                {
                    provide: BuildAgentsService,
                    useValue: {
                        getBuildAgentSummary: vi.fn().mockReturnValue(of([])),
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });

        fixture = TestBed.createComponent(BuildJobDetailComponent);
        component = fixture.componentInstance;
        buildQueueService = TestBed.inject(BuildOverviewService);
        websocketService = TestBed.inject(WebsocketService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    it('should load build job on init', () => {
        fixture.detectChanges();
        expect(buildQueueService.getBuildJobById).toHaveBeenCalledWith('test-job-1');
        expect(component.buildJob()).toEqual(mockRunningJob);
        expect(component.isLoading()).toBe(false);
        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).toHaveBeenCalledOnce();
    });

    it('should subscribe to websocket topic for admin view', () => {
        fixture.detectChanges();
        expect(websocketService.subscribe).toHaveBeenCalledWith('/topic/admin/build-job/test-job-1');
    });

    it.each(['course', 'administration'])('should retain agent name mapping for approved administrators in the %s view', (view) => {
        vi.spyOn(mockRoute.snapshot.paramMap, 'get').mockImplementation((key) => (key === 'courseId' ? (view === 'course' ? '123' : null) : 'test-job-1'));
        const accountService = TestBed.inject(AccountService);
        vi.spyOn(accountService, 'isPasskeyRequiredForAdministratorFeatures').mockReturnValue(true);
        vi.mocked(buildQueueService.getBuildJobByIdForCourse).mockReturnValue(of(mockFinishedJob));
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        vi.mocked(TestBed.inject(BuildAgentsService).getBuildAgentSummary).mockReturnValue(
            of([{ buildAgent: { name: 'agent1', displayName: 'Agent 1', memberAddress: 'agent1' } }]),
        );

        fixture.detectChanges();

        expect(component.isAdministrationView()).toBe(view === 'administration');
        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).toHaveBeenCalledOnce();
        expect(component.getBuildAgentName()).toBe('Agent 1');
        expect(component.getBuildAgentLinkName()).toBe('agent1');
    });

    it('should skip the agent summary for course instructors', () => {
        vi.spyOn(mockRoute.snapshot.paramMap, 'get').mockImplementation((key) => (key === 'courseId' ? '123' : 'test-job-1'));
        vi.spyOn(TestBed.inject(AccountService), 'isAdmin').mockReturnValue(false);

        fixture.detectChanges();

        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).not.toHaveBeenCalled();
        expect(component.buildJob()).toEqual(mockRunningJob);
    });

    it.each(['course', 'administration'])('should skip the agent summary for an unapproved administrator in the %s view', (view) => {
        vi.spyOn(mockRoute.snapshot.paramMap, 'get').mockImplementation((key) => (key === 'courseId' ? (view === 'course' ? '123' : null) : 'test-job-1'));
        const accountService = TestBed.inject(AccountService);
        vi.spyOn(accountService, 'isPasskeyRequiredForAdministratorFeatures').mockReturnValue(true);
        vi.spyOn(accountService, 'isUserLoggedInWithApprovedPasskey').mockReturnValue(false);

        fixture.detectChanges();

        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).not.toHaveBeenCalled();
        expect(component.buildJob()).toEqual(mockRunningJob);
    });

    it('should reject an invalid course route before requesting build or administrator data', () => {
        vi.spyOn(mockRoute.snapshot.paramMap, 'get').mockImplementation((key) => (key === 'courseId' ? 'invalid' : 'test-job-1'));

        fixture.detectChanges();

        expect(component.notFound()).toBe(true);
        expect(component.isLoading()).toBe(false);
        expect(buildQueueService.getBuildJobById).not.toHaveBeenCalled();
        expect(buildQueueService.getBuildJobByIdForCourse).not.toHaveBeenCalled();
        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).not.toHaveBeenCalled();
        expect(websocketService.subscribe).not.toHaveBeenCalled();
    });

    it('should reject a missing job ID before requesting build or administrator data', () => {
        vi.spyOn(mockRoute.snapshot.paramMap, 'get').mockReturnValue(null);

        fixture.detectChanges();

        expect(component.notFound()).toBe(true);
        expect(component.isLoading()).toBe(false);
        expect(buildQueueService.getBuildJobById).not.toHaveBeenCalled();
        expect(buildQueueService.getBuildJobByIdForCourse).not.toHaveBeenCalled();
        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).not.toHaveBeenCalled();
        expect(websocketService.subscribe).not.toHaveBeenCalled();
    });

    it('should set notFound on 404 error', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
        fixture.detectChanges();

        expect(component.notFound()).toBe(true);
    });

    it('should show alert on non-404 error', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500, statusText: 'Server Error' })));
        fixture.detectChanges();

        expect(component.notFound()).toBe(false);
    });

    it('should auto-load logs for finished jobs', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        expect(buildQueueService.getBuildJobLogs).toHaveBeenCalledWith('test-job-1');
        expect(component.buildLogs()).toBe('Build log content');
    });

    it('should auto-load logs when running job finishes via websocket', () => {
        const wsSubject = new Subject<any>();
        vi.mocked(websocketService.subscribe).mockReturnValue(wsSubject.asObservable());

        fixture.detectChanges();
        expect(component.isFinished()).toBe(false);

        // Simulate job finishing via websocket
        wsSubject.next({ ...mockRunningJob, status: 'SUCCESSFUL', buildCompletionDate: '2024-01-01T10:00:35Z' });

        expect(component.isFinished()).toBe(true);
        expect(buildQueueService.getBuildJobLogs).toHaveBeenCalledWith('test-job-1');
    });

    it('keeps a finalized result when its original in-progress notification arrives late', () => {
        const updates = new Subject<BuildJobDetail>();
        vi.mocked(websocketService.subscribe).mockReturnValue(updates.asObservable());
        fixture.detectChanges();

        const result = { id: 42, assessmentType: AssessmentType.AUTOMATIC };
        updates.next({ ...mockFinishedJob, submissionResult: { ...result, score: 100, completionDate: dayjs('2026-01-02') } });
        updates.next({ ...mockFinishedJob, submissionResult: result });

        expect(component.buildJob()?.submissionResult?.score).toBe(100);
    });

    it('should compute queue wait time', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();

        // queueWaitTime now returns a formatted string with 1 decimal place
        expect(component.queueWaitTime()).toBe('5.0s');
    });

    it('should return correct job status', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();

        expect(component.jobStatus()).toBe('BUILDING');
    });

    it('should compute isFinished correctly for finished job', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        expect(component.isFinished()).toBe(true);
    });

    it('should compute isFinished correctly for running job', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();

        expect(component.isFinished()).toBe(false);
    });

    it('should return helper values from build job', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();

        expect(component.getJobName()).toBe('Test Job');
        expect(component.getBuildAgentName()).toBe('Agent 1');
        expect(component.getParticipationId()).toBe(42);
        expect(component.getJobCourseId()).toBe(1);
        expect(component.getExerciseId()).toBe(10);
        expect(component.getCommitHash()).toBe('abc123def456');
        expect(component.getPriority()).toBe(5);
        expect(component.getRetryCount()).toBe(0);
    });

    it('should use the display name of the build agent that the course view of a finished job carries', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of({ ...mockFinishedJob, buildAgentAddress: undefined, buildAgentDisplayName: 'Agent One' }));
        fixture.detectChanges();

        expect(component.getBuildAgentName()).toBe('Agent One');
    });

    it('should return helper values from finished build job', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        expect(component.getJobName()).toBe('Finished Job');
        // getBuildAgentName returns undefined for finished jobs when agent is offline (not in addressToAgentInfoMap)
        expect(component.getBuildAgentName()).toBeUndefined();
        expect(component.getRepositoryName()).toBe('testrepo');
        expect(component.getRepositoryType()).toBe('USER');
    });

    it('should download build logs', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        // Mock URL.createObjectURL and revokeObjectURL
        const createObjectURLSpy = vi.fn().mockReturnValue('blob:test');
        const revokeObjectURLSpy = vi.fn();
        globalThis.URL.createObjectURL = createObjectURLSpy;
        globalThis.URL.revokeObjectURL = revokeObjectURLSpy;

        component.downloadBuildLogs();

        expect(createObjectURLSpy).toHaveBeenCalledExactlyOnceWith(expect.any(Blob));
        expect(revokeObjectURLSpy).toHaveBeenCalledExactlyOnceWith('blob:test');
    });

    it('should unsubscribe and clear interval on destroy', () => {
        const updates = new Subject<BuildJobDetail>();
        vi.mocked(websocketService.subscribe).mockReturnValue(updates.asObservable());
        const clearIntervalSpy = vi.spyOn(window, 'clearInterval');
        fixture.detectChanges();
        expect(updates.observed).toBe(true);

        fixture.destroy();

        expect(updates.observed).toBe(false);
        expect(clearIntervalSpy).toHaveBeenCalledWith(component['durationInterval']);
    });

    it('should handle error when loading build logs', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        vi.mocked(buildQueueService.getBuildJobLogs).mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        fixture.detectChanges();

        expect(component.isLoadingLogs()).toBe(false);
    });

    it('should not download logs if buildJobId is empty', () => {
        fixture.detectChanges();
        component['buildJobId'] = '';
        const createObjectURLSpy = vi.fn();
        globalThis.URL.createObjectURL = createObjectURLSpy;

        component.downloadBuildLogs();

        expect(createObjectURLSpy).not.toHaveBeenCalled();
    });

    it('should not download logs if buildLogs is empty', () => {
        fixture.detectChanges();
        component.buildLogs.set('');
        const createObjectURLSpy = vi.fn();
        globalThis.URL.createObjectURL = createObjectURLSpy;

        component.downloadBuildLogs();

        expect(createObjectURLSpy).not.toHaveBeenCalled();
    });

    it('should handle error when downloading build logs', () => {
        const alertService = TestBed.inject(AlertService);
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        // Mock URL.createObjectURL to throw an error
        globalThis.URL.createObjectURL = vi.fn().mockImplementation(() => {
            throw new Error('Failed to create object URL');
        });

        component.downloadBuildLogs();

        expect(vi.mocked(captureException)).toHaveBeenCalled();
        expect(alertService.error).toHaveBeenCalledWith('artemisApp.buildQueue.logs.downloadError');
    });

    it('should not load logs if already loading', () => {
        // Use a finished job so logs are loaded initially
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        // Logs were loaded once during initialization for finished job
        expect(buildQueueService.getBuildJobLogs).toHaveBeenCalledTimes(1);

        // Set loading to true and try to load again
        component.isLoadingLogs.set(true);
        component.loadBuildLogs();

        // Should still be 1 because the second call was blocked
        expect(buildQueueService.getBuildJobLogs).toHaveBeenCalledTimes(1);
    });

    it('should not load logs if buildJobId is empty', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();
        component['buildJobId'] = '';

        component.loadBuildLogs();

        expect(component.isLoadingLogs()).toBe(false);
    });

    it('should return undefined for helper functions when buildJob is undefined', () => {
        fixture.detectChanges();
        component.buildJob.set(undefined);

        expect(component.getBuildAgentName()).toBeUndefined();
        expect(component.getBuildAgentLinkName()).toBeUndefined();
        expect(component.getParticipationId()).toBeUndefined();
        expect(component.getJobCourseId()).toBeUndefined();
        expect(component.getExerciseId()).toBeUndefined();
        expect(component.getCommitHash()).toBeUndefined();
        expect(component.getTriggeredByPushTo()).toBeUndefined();
        expect(component.getRepositoryName()).toBeUndefined();
        expect(component.getRepositoryType()).toBeUndefined();
        expect(component.getJobName()).toBeUndefined();
        expect(component.getJobId()).toBeUndefined();
        expect(component.getSubmissionDate()).toBeUndefined();
        expect(component.getBuildStartDate()).toBeUndefined();
        expect(component.getBuildCompletionDate()).toBeUndefined();
        expect(component.getPriority()).toBeUndefined();
        expect(component.getRetryCount()).toBeUndefined();
        expect(component.getSubmissionResult()).toBeUndefined();
    });

    it('should return undefined for queueWaitTime when buildJob is undefined', () => {
        fixture.detectChanges();
        component.buildJob.set(undefined);

        expect(component.queueWaitTime()).toBeUndefined();
    });

    it('should return undefined for buildDuration when buildJob is undefined', () => {
        fixture.detectChanges();
        component.buildJob.set(undefined);

        expect(component.buildDuration()).toBeUndefined();
    });

    it('should return undefined for jobStatus when buildJob is undefined', () => {
        fixture.detectChanges();
        component.buildJob.set(undefined);

        expect(component.jobStatus()).toBeUndefined();
    });

    it('should format build duration for finished jobs over 60 seconds', () => {
        const longDurationJob = {
            ...mockFinishedJob,
            buildStartDate: '2024-01-01T10:00:05Z',
            buildCompletionDate: '2024-01-01T10:02:08Z', // 2 minutes and 3 seconds
        } as unknown as BuildJobDetail;
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(longDurationJob));
        fixture.detectChanges();

        expect(component.buildDuration()).toBe('2m 3s');
    });

    it('should return buildDuration as string if already formatted', () => {
        const jobWithStringDuration = {
            ...mockFinishedJob,
            buildStartDate: undefined,
            buildCompletionDate: undefined,
            buildDuration: '45s',
        };
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(jobWithStringDuration));
        fixture.detectChanges();

        expect(component.buildDuration()).toBe('45s');
    });

    it('should format buildDuration if it is a number', () => {
        const jobWithNumericDuration = {
            ...mockFinishedJob,
            buildStartDate: undefined,
            buildCompletionDate: undefined,
            buildDuration: 75.5,
        };
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(jobWithNumericDuration));
        fixture.detectChanges();

        expect(component.buildDuration()).toBe('1m 16s');
    });

    it('should compute isFinished for CANCELLED status', () => {
        const cancelledJob = { ...mockRunningJob, status: 'CANCELLED' };
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(cancelledJob));
        fixture.detectChanges();

        expect(component.isFinished()).toBe(true);
    });

    it('should compute isFinished for ERROR status', () => {
        const errorJob = { ...mockRunningJob, status: 'ERROR' };
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(errorJob));
        fixture.detectChanges();

        expect(component.isFinished()).toBe(true);
    });

    it('should compute isFinished for TIMEOUT status', () => {
        const timeoutJob = { ...mockRunningJob, status: 'TIMEOUT' };
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(timeoutJob));
        fixture.detectChanges();

        expect(component.isFinished()).toBe(true);
    });

    it('should return QUEUED status when job has no build start date', () => {
        const queuedJob = {
            ...mockRunningJob,
            status: undefined,
            jobTimingInfo: { submissionDate: '2024-01-01T10:00:00Z' },
        } as unknown as BuildJobDetail;
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(queuedJob));
        fixture.detectChanges();

        expect(component.jobStatus()).toBe('QUEUED');
    });

    it('should return BUILDING status when job has build start date but no status', () => {
        const buildingJob = {
            ...mockRunningJob,
            status: undefined,
            buildStartDate: '2024-01-01T10:00:05Z',
        } as unknown as BuildJobDetail;
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(buildingJob));
        fixture.detectChanges();

        expect(component.jobStatus()).toBe('BUILDING');
    });

    it('should return undefined for build agent link name when agent is offline', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        // getBuildAgentLinkName returns undefined for finished jobs when agent is offline (not in addressToAgentInfoMap)
        expect(component.getBuildAgentLinkName()).toBeUndefined();
    });

    it('should return build agent link name from buildAgent.name', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();

        expect(component.getBuildAgentLinkName()).toBe('agent1');
    });

    it('should return triggered by push to from job property', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockFinishedJob));
        fixture.detectChanges();

        expect(component.getTriggeredByPushTo()).toBe('USER');
    });

    it('should return triggered by push to from repositoryInfo', () => {
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(mockRunningJob));
        fixture.detectChanges();

        expect(component.getTriggeredByPushTo()).toBe('USER');
    });

    it('should return undefined queueWaitTime when missing dates', () => {
        const jobWithoutDates = {
            ...mockRunningJob,
            jobTimingInfo: {},
        };
        vi.mocked(buildQueueService.getBuildJobById).mockReturnValue(of(jobWithoutDates));
        fixture.detectChanges();

        expect(component.queueWaitTime()).toBeUndefined();
    });

    it('should use course-specific endpoint when courseId is provided', () => {
        // Create a new route mock with courseId
        const courseRoute = {
            snapshot: {
                paramMap: {
                    get: (key: string) => {
                        if (key === 'jobId') return 'test-job-1';
                        if (key === 'courseId') return '123';
                        return null;
                    },
                },
            },
        };

        TestBed.resetTestingModule();
        TestBed.configureTestingModule({
            providers: [
                { provide: ActivatedRoute, useValue: courseRoute },
                { provide: AccountService, useValue: { hasAdministratorAccess: () => false } },
                {
                    provide: BuildOverviewService,
                    useValue: {
                        getBuildJobById: vi.fn().mockReturnValue(of(mockRunningJob)),
                        getBuildJobByIdForCourse: vi.fn().mockReturnValue(of(mockRunningJob)),
                        getBuildJobLogs: vi.fn().mockReturnValue(of('Build log content')),
                    },
                },
                {
                    provide: WebsocketService,
                    useValue: {
                        subscribe: vi.fn().mockReturnValue(EMPTY),
                    },
                },
                {
                    provide: AlertService,
                    useValue: {
                        error: vi.fn(),
                    },
                },
                {
                    provide: BuildAgentsService,
                    useValue: {
                        getBuildAgentSummary: vi.fn().mockReturnValue(of([])),
                    },
                },
                { provide: TranslateService, useClass: MockTranslateService },
            ],
        });

        const courseFixture = TestBed.createComponent(BuildJobDetailComponent);
        const courseComponent = courseFixture.componentInstance;
        const courseBuildQueueService = TestBed.inject(BuildOverviewService);
        const courseWebsocketService = TestBed.inject(WebsocketService);

        courseFixture.detectChanges();

        expect(courseBuildQueueService.getBuildJobByIdForCourse).toHaveBeenCalledWith(123, 'test-job-1');
        expect(courseWebsocketService.subscribe).toHaveBeenCalledWith('/topic/courses/123/build-job/test-job-1');
        expect(courseComponent.isAdministrationView()).toBe(false);
        expect(TestBed.inject(BuildAgentsService).getBuildAgentSummary).not.toHaveBeenCalled();
        expect(courseComponent.buildJob()).toEqual(mockRunningJob);
    });
});
