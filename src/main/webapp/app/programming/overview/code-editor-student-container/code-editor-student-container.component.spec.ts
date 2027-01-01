import { LecturePlaybackService } from 'app/lecture/shared/playback/lecture-playback.service';
import { UpdatingResultComponent } from 'app/exercise/result/updating-result/updating-result.component';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { signal } from '@angular/core';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CodeEditorStudentContainerComponent } from 'app/programming/overview/code-editor-student-container/code-editor-student-container.component';
import { ResultService } from 'app/exercise/result/result.service';
import { MockResultService } from 'test/helpers/mocks/service/mock-result.service';
import { DomainService } from 'app/programming/shared/code-editor/services/code-editor-domain.service';
import { MockProvider } from 'ng-mocks';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { MockProgrammingExerciseParticipationService } from 'test/helpers/mocks/service/mock-programming-exercise-participation.service';
import { SubmissionPolicyService } from 'app/programming/manage/services/submission-policy.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { of } from 'rxjs';
import dayjs from 'dayjs/esm';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { ActivatedRoute } from '@angular/router';
import { SubmissionPolicy } from 'app/exercise/shared/entities/submission/submission-policy.model';

describe('CodeEditorStudentContainerComponent', () => {
    let comp: CodeEditorStudentContainerComponent;
    let fixture: ComponentFixture<CodeEditorStudentContainerComponent>;

    let programmingExerciseParticipationService: ProgrammingExerciseParticipationService;
    let submissionPolicyService: SubmissionPolicyService;
    let routeData: Record<string, unknown>;
    const finish = vi.fn();

    const studentParticipation: ProgrammingExerciseStudentParticipation = {
        id: 21,
        exercise: { id: 42, numberOfAssessmentsOfCorrectionRounds: [], secondCorrectionEnabled: false, studentAssignedTeamIdComputed: false },
    };

    beforeEach(() => {
        routeData = {};
        TestBed.configureTestingModule({
            providers: [
                { provide: LecturePlaybackService, useValue: { current: () => ({ id: 8, exerciseId: 42 }), finish, replaying: vi.fn(), guardExercise: vi.fn() } },
                { provide: ResultService, useClass: MockResultService },
                { provide: ProgrammingExerciseParticipationService, useClass: MockProgrammingExerciseParticipationService },
                {
                    provide: ActivatedRoute,
                    useValue: {
                        params: of({ participationId: studentParticipation.id }),
                        snapshot: {
                            get data() {
                                return routeData;
                            },
                        },
                    },
                },
                MockProvider(DomainService),
                MockProvider(SubmissionPolicyService),
                MockProvider(AlertService),
            ],
        });
        fixture = TestBed.createComponent(CodeEditorStudentContainerComponent);
        comp = fixture.componentInstance;
        programmingExerciseParticipationService = TestBed.inject(ProgrammingExerciseParticipationService);
        submissionPolicyService = TestBed.inject(SubmissionPolicyService);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    describe('layout', () => {
        beforeEach(() => {
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of(studentParticipation));
            vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));
        });

        it('ignores a cached full score while a newer loaded submission is still pending', async () => {
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(
                of({ ...studentParticipation, submissions: [{ id: 101 }] }),
            );
            vi.spyOn(comp, 'getNumberOfSubmissionsForSubmissionPolicy').mockImplementation(() => undefined);
            comp.ngOnInit();
            finish.mockClear();
            const cached: Result = {
                assessmentType: AssessmentType.AUTOMATIC,
                completionDate: dayjs(),
                rated: true,
                score: 100,
                submission: { id: 100, type: SubmissionType.MANUAL, participation: { id: 21 } },
            };
            comp.receivedNewResult({ result: () => cached } as UpdatingResultComponent);
            await Promise.resolve();
            expect(finish).not.toHaveBeenCalled();
        });

        it('matches only a new full-score build and keeps checking the editor while counting down', async () => {
            vi.spyOn(comp, 'getNumberOfSubmissionsForSubmissionPolicy').mockImplementation(() => undefined);
            comp.ngOnInit();
            let clean = true;
            const canLeave = () => clean;
            Object.defineProperty(comp, 'codeEditorContainer', { value: () => ({ canDeactivate: canLeave, hasCleanRepositoryState: canLeave }) });
            const result = (submission: number, score: number, participationId = 21): Result => ({
                id: submission,
                assessmentType: AssessmentType.AUTOMATIC,
                completionDate: dayjs(),
                rated: true,
                score,
                submission: { id: submission, type: SubmissionType.MANUAL, participation: { id: participationId } },
            });
            const received = signal(result(1, 80));
            const building = signal(false);
            const build = { result: received, isBuilding: building, isQueued: signal(false), latestBuildSubmissionId: signal(2) } as unknown as UpdatingResultComponent;
            finish.mockClear();
            comp.receivedNewResult(build);
            received.set(result(2, 100, 99));
            comp.receivedNewResult(build);
            await Promise.resolve();
            expect(finish).not.toHaveBeenCalled();
            received.set(result(2, 100));
            comp.receivedNewResult(build);
            comp.receivedNewResult(build);
            await Promise.resolve();
            expect(finish).toHaveBeenCalledExactlyOnceWith(8, expect.any(Function));
            const safe = finish.mock.calls[0][1];
            expect(safe()).toBe(true);
            clean = false;
            expect(safe()).toBe(false);
            clean = true;
            building.set(true);
            expect(safe()).toBe(false);
        });

        it('should leave out the instructions and the navbar when the exercise page shows them next to the editor', () => {
            comp.ngOnInit();

            expect(comp.fullPage()).toBe(false);
            expect(comp.lightweight()).toBe(true);
        });

        it('should show the instructions and the navbar when the editor is the whole page', () => {
            routeData = { fullPageEditor: true };

            comp.ngOnInit();

            expect(comp.fullPage()).toBe(true);
            expect(comp.lightweight()).toBe(false);
        });
    });

    it('should correctly initialize the number of submissions for submission policy', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of(studentParticipation));
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of({ active: true }));
        const getParticipationSubmissionCountSpy = vi.spyOn(submissionPolicyService, 'getParticipationSubmissionCount').mockReturnValue(of(5));

        comp.ngOnInit();

        expect(getParticipationSubmissionCountSpy).toHaveBeenCalledOnce();
        expect(comp.numberOfSubmissionsForSubmissionPolicy()).toBe(5);
    });

    it.each([true, false])('opens the practice editor read-only when the course has ended: %s', (ended) => {
        const exercise = { ...studentParticipation.exercise!, course: { endDate: dayjs().add(ended ? -1 : 1, 'day') }, dueDate: dayjs().subtract(2, 'days') };
        vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of({ ...studentParticipation, exercise, testRun: true }));
        vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(undefined));

        comp.ngOnInit();

        expect(comp.repositoryIsLocked()).toBe(ended);
        expect(comp.canSubmitExercise()).toBe(!ended);
    });

    it.each([undefined, { active: false } as SubmissionPolicy])(
        'should not calculate the number of submissions for no or inactive submission policy',
        (submissionPolicy: SubmissionPolicy | undefined) => {
            vi.spyOn(programmingExerciseParticipationService, 'getStudentParticipationWithLatestResult').mockReturnValue(of(studentParticipation));
            vi.spyOn(submissionPolicyService, 'getSubmissionPolicyOfProgrammingExercise').mockReturnValue(of(submissionPolicy));
            const getParticipationSubmissionCountSpy = vi.spyOn(submissionPolicyService, 'getParticipationSubmissionCount');

            comp.ngOnInit();

            expect(getParticipationSubmissionCountSpy).not.toHaveBeenCalled();
        },
    );
});
