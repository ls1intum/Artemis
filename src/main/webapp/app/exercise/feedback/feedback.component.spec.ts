import { By } from '@angular/platform-browser';
import { TumAetUiBarChartComponent } from '@tumaet/ui-angular/chart';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Course } from 'app/course/shared/entities/course.model';
import { Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import { FEEDBACK_SUGGESTION_IDENTIFIER, Feedback, FeedbackType, STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER } from 'app/assessment/shared/entities/feedback.model';
import { ModelingSubmission } from 'app/modeling/shared/entities/modeling-submission.model';
import { ParticipationType } from 'app/exercise/shared/entities/participation/participation.model';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { BuildLogService } from 'app/programming/shared/services/build-log.service';
import { BuildLogEntryArray } from 'app/localci/shared/entities/build-log.model';
import { FeedbackComponent } from 'app/exercise/feedback/feedback.component';
import { FeedbackItem } from 'app/exercise/feedback/item/feedback-item';
import { ProgrammingFeedbackItemService } from 'app/exercise/feedback/item/programming-feedback-item.service';
import { FeedbackNode } from 'app/exercise/feedback/node/feedback-node';
import { ResultApi } from 'app/openapi/api/result-api';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { Subject, of, throwError } from 'rxjs';
import { FeedbackGroup } from 'app/exercise/feedback/group/feedback-group';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { TranslateService } from '@ngx-translate/core';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { ProfileInfo } from 'app/core/layouts/profiles/profile-info.model';
import { ProgrammingExerciseStudentParticipation } from 'app/exercise/shared/entities/participation/programming-exercise-student-participation.model';
import { ProgrammingExerciseParticipationService } from 'app/programming/manage/services/programming-exercise-participation.service';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import dayjs from 'dayjs/esm';

describe('FeedbackComponent', () => {
    let comp: FeedbackComponent;
    let fixture: ComponentFixture<FeedbackComponent>;

    let exercise: ProgrammingExercise;
    let buildLogService: BuildLogService;
    let resultApi: ResultApi;
    let profileService: ProfileService;
    let feedbackItemService: ProgrammingFeedbackItemService;
    let programmingExerciseParticipationService: ProgrammingExerciseParticipationService;

    let buildlogsStub: ReturnType<typeof vi.spyOn>;
    let getFeedbackDetailsForResultStub: ReturnType<typeof vi.spyOn>;

    const feedbackReference = {
        id: 1,
        result: { id: 2 } as Result,
        hasLongFeedback: false,
    } as Feedback;

    const makeFeedback = (fb: Feedback) => {
        return Object.assign({ type: FeedbackType.AUTOMATIC, text: '', detailText: '', credits: 0 } as Feedback, fb);
    };

    const makeFeedbackItem = (item: FeedbackItem) => {
        return Object.assign(
            {
                type: 'Reviewer',
                credits: 0,
                title: undefined,
                positive: undefined,
            } as FeedbackItem,
            item,
        );
    };

    const generateSCAFeedbackPair = (
        showDetails: boolean,
        category: string,
        credits: number,
        penalty: number,
        { line = 1, column = undefined }: { line?: number; column?: number } = {},
    ) => {
        return {
            fb: makeFeedback({
                text: STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER + category,
                detailText: JSON.stringify({
                    filePath: 'www/packet/File.java',
                    startLine: line,
                    startColumn: column,
                    rule: 'Rule',
                    message: 'This is a code issue',
                    penalty,
                }),
                credits,
                positive: false,
            }),
            item: makeFeedbackItem({
                type: 'Static Code Analysis',
                name: 'artemisApp.result.detail.codeIssue.name',
                title: 'artemisApp.result.detail.codeIssue.title',
                text: showDetails ? 'Rule: This is a code issue' : 'This is a code issue',
                credits,
                positive: false,
                feedbackReference,
            }),
        };
    };

    const generateTestCaseFeedbackPair = (showDetails: boolean, name: string, message: string | undefined, credits: number) => {
        return {
            fb: makeFeedback({
                testCase: { testName: name },
                detailText: message,
                credits,
                positive: credits > 0,
            }),
            item: makeFeedbackItem({
                type: 'Test',
                name: showDetails ? 'artemisApp.result.detail.test.name' : 'artemisApp.result.detail.feedback',
                text: message,
                credits,
                positive: credits > 0,
                title: showDetails ? (credits > 0 ? 'artemisApp.result.detail.test.passed' : 'artemisApp.result.detail.test.failed') : undefined,
                feedbackReference,
            }),
        };
    };

    const generateManualFeedbackPair = (showDetails: boolean, title: string, text: string, credits = 0) => {
        return {
            fb: makeFeedback({
                type: FeedbackType.MANUAL,
                text: title,
                detailText: text,
                credits,
                positive: credits > 0,
            }),
            item: makeFeedbackItem({
                type: 'Reviewer',
                name: showDetails ? 'artemisApp.course.tutor' : 'artemisApp.result.detail.feedback',
                title,
                text,
                credits,
                positive: credits > 0,
                feedbackReference,
            }),
        };
    };

    const generateFeedbacksAndExpectedItems = (showTestDetails = false) => {
        const feedbacks: Feedback[] = [];
        const expectedItems: FeedbackNode[] = [];
        const addPair = (pair: { fb: Feedback; item: FeedbackItem }) => {
            feedbacks.push(pair.fb);
            expectedItems.push(pair.item);
        };
        addPair(generateSCAFeedbackPair(showTestDetails, 'Bad Practice', -2, 2));
        addPair(generateSCAFeedbackPair(showTestDetails, 'Styling', -0.5, 1, { column: 10 }));
        addPair(generateSCAFeedbackPair(showTestDetails, 'Styling', -0.5, 1, { line: 2, column: 1 }));
        addPair(generateManualFeedbackPair(showTestDetails, 'Positive', 'This is good', 4));
        addPair(generateManualFeedbackPair(showTestDetails, 'Negative', 'This is bad', -2));
        addPair(generateManualFeedbackPair(showTestDetails, 'Neutral', 'This is neutral', 0));
        addPair(generateTestCaseFeedbackPair(showTestDetails, 'TestCase1', 'This failed.', 0));
        addPair(generateTestCaseFeedbackPair(showTestDetails, 'TestCase2', 'This passed.', 3));
        addPair(generateTestCaseFeedbackPair(showTestDetails, 'TestCase3', undefined, 3));

        if (!showTestDetails) {
            expectedItems.pop();
            expectedItems.unshift(
                makeFeedbackItem({
                    type: 'Test',
                    name: 'artemisApp.result.detail.feedback',
                    title: 'artemisApp.result.detail.test.passedTest',
                    positive: true,
                    credits: 3,
                    feedbackReference,
                }),
            );
        }

        return { feedbacks, expectedItems };
    };

    const generateProgrammingSubmission = (buildFailed: boolean) => {
        const programmingSubmission = new ProgrammingSubmission();
        programmingSubmission.buildFailed = buildFailed;
        return programmingSubmission;
    };

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: TranslateService, useClass: MockTranslateService },
                { provide: ProfileService, useClass: MockProfileService },

                provideHttpClient(),
                provideHttpClientTesting(),
            ],
        }).compileComponents();
        fixture = TestBed.createComponent(FeedbackComponent);
        comp = fixture.componentInstance;
        exercise = {
            id: 42,
            maxPoints: 100,
            bonusPoints: 0,
            type: ExerciseType.PROGRAMMING,
            staticCodeAnalysisEnabled: true,
            maxStaticCodeAnalysisPenalty: 20,
            projectKey: 'somekey',
        } as ProgrammingExercise;
        const course = new Course();
        course.id = 3;
        course.title = 'Testcourse';
        exercise.course = course;
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('participation', {
            id: 55,
            type: ParticipationType.PROGRAMMING,
            participantIdentifier: 'student42',
            repositoryUri: 'https://artemis.tum.de/projects/somekey/repos/somekey-student42',
        } as ProgrammingExerciseStudentParticipation);
        fixture.componentRef.setInput('result', {
            id: 89,
            submission: {
                participation: {
                    id: 55,
                    type: ParticipationType.PROGRAMMING,
                    participantIdentifier: 'student42',
                    repositoryUri: 'https://artemis.tum.de/projects/somekey/repos/somekey-student42',
                },
                buildFailed: true,
                commitHash: 'assessed-commit-hash',
            },
        } as Result);
        buildLogService = TestBed.inject(BuildLogService);
        resultApi = TestBed.inject(ResultApi);
        profileService = TestBed.inject(ProfileService);
        feedbackItemService = TestBed.inject(ProgrammingFeedbackItemService);
        programmingExerciseParticipationService = TestBed.inject(ProgrammingExerciseParticipationService);
        buildlogsStub = vi.spyOn(buildLogService, 'getBuildLogs').mockReturnValue(of([]));
        getFeedbackDetailsForResultStub = vi.spyOn(resultApi, 'getResultDetails').mockReturnValue(of([]));
        // Set profile info
        const profileInfo = new ProfileInfo();
        vi.spyOn(profileService, 'getProfileInfo').mockReturnValue(profileInfo);
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should set the exercise from the participation if available', () => {
        fixture.componentRef.setInput('exercise', undefined);
        // Provide the exercise via the participation input (new object reference so the computed re-evaluates).
        fixture.componentRef.setInput('participation', { ...comp.participation(), exercise });

        comp.ngOnInit();

        expect(comp.resolvedExercise()).toEqual(exercise);
        expect(comp.course()).toEqual(exercise.course);
    });

    it('should set the exercise type from the exercise if not available otherwise', () => {
        exercise.type = ExerciseType.MODELING;
        fixture.componentRef.setInput('exercise', exercise);

        comp.ngOnInit();

        expect(comp.exerciseType()).toBe(ExerciseType.MODELING);
    });

    it('should set the exercise type from a programming participation if not available otherwise', () => {
        fixture.componentRef.setInput('exercise', undefined);
        // exerciseType() reads the participation input directly, so set a programming participation (without an
        // exercise) to exercise the fallback branch.
        fixture.componentRef.setInput('participation', { id: 55, type: ParticipationType.PROGRAMMING } as ProgrammingExerciseStudentParticipation);

        comp.ngOnInit();

        expect(comp.exerciseType()).toBe(ExerciseType.PROGRAMMING);
    });

    it('should generate commit link for programming exercise result with submission, participation and exercise', () => {
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        comp.result().feedbacks = feedbacks;
        comp.result().submission = {
            ...comp.result().submission,
            type: SubmissionType.MANUAL,
            commitHash: '123456789ab',
        } as ProgrammingSubmission;

        comp.ngOnInit();

        expect(comp.getCommitHash()).toBe('123456789ab');
    });

    it('should not try to retrieve the feedbacks from the server if provided result has feedbacks', () => {
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        comp.result().feedbacks = feedbacks;

        comp.ngOnInit();

        expect(getFeedbackDetailsForResultStub).not.toHaveBeenCalled();
        expect(comp.isLoading()).toBe(false);
    });

    it('should build the score chart when showScoreChart is set and feedback items exist', () => {
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        fixture.componentRef.setInput('showScoreChart', true);
        comp.result().feedbacks = feedbacks;

        comp.ngOnInit();

        expect(comp.scoreChartVisible()).toBe(true);
        expect(comp.feedbackItemNodes()?.length).toBeGreaterThan(0);
        expect(comp.scoreChartData()).toBeDefined();
        expect(comp.scoreChartConfig()).toBeDefined();

        // the list endpoints do not ship `submission.participation.exercise`, so the chart is gated on the exercise the popup resolved
        expect(comp.result().submission!.participation!.exercise).toBeUndefined();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[data-testid="feedback-chart"]')).not.toBeNull();
    });

    describe.each([ExerciseType.PROGRAMMING, ExerciseType.TEXT, ExerciseType.MODELING])('%s AI score display', (type) => {
        it.each([-20, 0, 60, 100, 120])('shows the stored score of %s even without visible feedback', (score) => {
            fixture.componentRef.setInput('exercise', { ...exercise, type });
            fixture.componentRef.setInput('result', { id: 89, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, score });
            fixture.componentRef.setInput('showScoreChart', true);

            fixture.detectChanges();

            const bar = fixture.nativeElement.querySelector('[data-testid="feedback-chart"]');
            expect(bar?.querySelector('tumaet-ui-bar-chart')).not.toBeNull();
            expect(comp.scoreChartData().series.map((series) => series.data)).toEqual([[score]]);
            const chart: TumAetUiBarChartComponent = fixture.debugElement.query(By.directive(TumAetUiBarChartComponent)).componentInstance;
            expect(chart['valueDomain']()[0]).toBeLessThanOrEqual(Math.min(0, score));
            expect(chart['valueDomain']()[1]).toBe(Math.max(100, score));
            expect(fixture.nativeElement.querySelector('h4 [jhiTranslate="artemisApp.result.scoreWithPoints"]')).not.toBeNull();
            expect(fixture.nativeElement.textContent).toContain('artemisApp.result.resultString.automaticAIFeedbackSuccessfulTooltip');
        });
    });

    it.each([
        { successful: undefined, score: 60 },
        { successful: false, score: 60 },
        { successful: true, score: undefined },
        { successful: true, score: NaN },
    ])('hides the AI score bar for unavailable scores: %j', ({ successful, score }) => {
        fixture.componentRef.setInput('result', {
            id: 89,
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            successful,
            score,
            feedbacks: generateFeedbacksAndExpectedItems().feedbacks,
        });
        fixture.componentRef.setInput('showScoreChart', true);

        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="feedback-chart"]')).toBeNull();
        expect(fixture.nativeElement.querySelector('h4 [jhiTranslate="artemisApp.result.scoreWithPoints"]')).toBeNull();
    });

    it('keeps the available AI score visible when feedback details fail to load', () => {
        getFeedbackDetailsForResultStub.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        fixture.componentRef.setInput('result', { id: 89, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true, rated: true, score: 0 });
        fixture.componentRef.setInput('showScoreChart', true);

        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('[data-testid="retry-feedback-details"]')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="feedback-chart"]')).not.toBeNull();
        expect(comp.scoreChartData().series.map((series) => series.data)).toEqual([[0]]);
    });

    it('uses the stored AI score rather than credits on visible severity cards', () => {
        fixture.componentRef.setInput('result', {
            id: 89,
            assessmentType: AssessmentType.AUTOMATIC_ATHENA,
            successful: true,
            score: 60,
            feedbacks: [makeFeedback({ detailText: 'Visible hint', credits: 3, severity: 'high' })],
        });
        fixture.componentRef.setInput('showScoreChart', true);

        fixture.detectChanges();

        expect(comp.feedbackItemNodes()?.[0].credits).toBeUndefined();
        expect(fixture.nativeElement.querySelector('[data-testid="feedback-chart"] tumaet-ui-bar-chart')).not.toBeNull();
        expect(comp.scoreChartData().series.map((series) => series.data)).toEqual([[60]]);
    });

    it('marks a preliminary result as preliminary when the participation carries no exercise', () => {
        // the list endpoints do not ship `participation.exercise`, so the tag has to read the exercise the popup resolved
        exercise.assessmentType = AssessmentType.SEMI_AUTOMATIC;
        fixture.componentRef.setInput('exercise', exercise);
        fixture.componentRef.setInput('result', {
            id: 89,
            score: 50,
            rated: true,
            completionDate: dayjs().subtract(1, 'minute'),
            assessmentType: AssessmentType.AUTOMATIC,
            submission: { id: 90, participation: { id: 55, type: ParticipationType.PROGRAMMING } },
        } as Result);
        comp.result().feedbacks = generateFeedbacksAndExpectedItems().feedbacks;

        comp.ngOnInit();
        fixture.detectChanges();

        expect(comp.participation()!.exercise).toBeUndefined();
        const tagTexts = [...fixture.nativeElement.querySelectorAll('tumaet-ui-tag')].map((tag: Element) => tag.textContent?.trim());
        expect(tagTexts).toContain('ARTEMISAPP.RESULT.PRELIMINARY');
    });

    it('should load historical source code from the assessed commit without blocking feedback', () => {
        const repositoryFiles = new Subject<Map<string, string>>();
        const getFilesSpy = vi.spyOn(programmingExerciseParticipationService, 'getSelectedParticipationRepositoryFilesAtCommit').mockReturnValue(repositoryFiles);
        comp.result().feedbacks = [
            makeFeedback({
                text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Check this implementation`,
                detailText: 'The returned value is wrong.',
                reference: 'file:src/main/java/Example.java_line:3',
            }),
        ];

        comp.ngOnInit();

        expect(getFilesSpy).toHaveBeenCalledOnce();
        expect(getFilesSpy).toHaveBeenCalledWith(42, 55, 'assessed-commit-hash', ['src/main/java/Example.java']);
        expect(comp.feedbackItemNodes()).toBeDefined();
        expect(comp.isLoading()).toBe(false);

        repositoryFiles.next(new Map([['src/main/java/Example.java', ['1', '2', 'historical answer', '4', '5'].join('\n')]]));

        const feedbackItem = (comp.feedbackItemNodes()?.[0] as FeedbackGroup).members[0];
        expect(feedbackItem.codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 3 });
        expect(comp.snippetLines().get(feedbackItem.codeReference!)).toEqual([
            { line: 1, code: '1', referenced: false },
            { line: 2, code: '2', referenced: false },
            { line: 3, code: 'historical answer', referenced: true },
            { line: 4, code: '4', referenced: false },
            { line: 5, code: '5', referenced: false },
        ]);
    });

    it.each([false, true])('should render asynchronously loaded code without recreating the card (expanded: %s)', async (expanded) => {
        const repositoryFiles = new Subject<Map<string, string>>();
        vi.spyOn(programmingExerciseParticipationService, 'getSelectedParticipationRepositoryFilesAtCommit').mockReturnValue(repositoryFiles);
        comp.result().assessmentType = AssessmentType.AUTOMATIC_ATHENA;
        comp.result().feedbacks = [
            makeFeedback({
                text: 'Check this implementation',
                detailText: 'Long feedback explanation. '.repeat(30),
                reference: 'file:src/main/java/Example.java_line:2-4',
            }),
        ];
        fixture.detectChanges();
        await fixture.whenStable();
        const element: HTMLElement = fixture.nativeElement;
        expect(element.querySelector('jhi-feedback-collapse')?.textContent).toContain('artemisApp.result.seeMore');
        expect(element.querySelectorAll('code')).toHaveLength(0);
        const collapse = element.querySelector('jhi-feedback-collapse');
        const toggle = collapse!.querySelector<HTMLElement>('[role="button"]')!;
        toggle.focus();
        if (expanded) {
            toggle.click();
            await fixture.whenStable();
        }

        repositoryFiles.next(new Map([['src/main/java/Example.java', 'before\nfirst referenced line\nsecond referenced line\nthird referenced line\nafter']]));
        await fixture.whenStable();

        const referencedCode = element.querySelectorAll('.feedback-item__code-reference-line--referenced code');
        expect(Array.from(referencedCode, (code) => code.textContent)).toEqual(['first referenced line', 'second referenced line', 'third referenced line']);
        expect(element.querySelector('jhi-feedback-collapse')).toBe(collapse);
        if (expanded) {
            expect(collapse?.querySelector('jhi-feedback-text')).toBeTruthy();
        } else {
            expect(document.activeElement).toBe(toggle);
        }
    });

    it('should request each referenced file only once', () => {
        const getFilesSpy = vi.spyOn(programmingExerciseParticipationService, 'getSelectedParticipationRepositoryFilesAtCommit').mockReturnValue(of(new Map()));
        comp.result().feedbacks = [
            makeFeedback({ text: `${FEEDBACK_SUGGESTION_IDENTIFIER}First issue`, reference: 'file:src/main/java/Example.java_line:2' }),
            makeFeedback({ text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Second issue`, reference: 'file:src/main/java/Example.java_line:4' }),
            makeFeedback({ text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Third issue`, reference: 'file:src/main/java/Other.java_line:1' }),
        ];

        comp.ngOnInit();

        expect(getFilesSpy).toHaveBeenCalledOnce();
        expect(getFilesSpy).toHaveBeenCalledWith(42, 55, 'assessed-commit-hash', ['src/main/java/Example.java', 'src/main/java/Other.java']);
    });

    it('should load surrounding source code for ranged programming AI feedback', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getSelectedParticipationRepositoryFilesAtCommit').mockReturnValue(
            of(new Map([['src/main/java/Example.java', ['1', '2', '3', '4', '5', '6', '7'].join('\n')]])),
        );
        comp.result().feedbacks = [
            makeFeedback({
                text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Check this implementation`,
                detailText: 'The returned value is wrong.',
                reference: 'file:src/main/java/Example.java_line:3-5',
            }),
        ];

        comp.ngOnInit();

        const feedbackItem = (comp.feedbackItemNodes()?.[0] as FeedbackGroup).members[0];
        expect(comp.snippetLines().get(feedbackItem.codeReference!)).toEqual([
            { line: 1, code: '1', referenced: false },
            { line: 2, code: '2', referenced: false },
            { line: 3, code: '3', referenced: true },
            { line: 4, code: '4', referenced: true },
            { line: 5, code: '5', referenced: true },
            { line: 6, code: '6', referenced: false },
            { line: 7, code: '7', referenced: false },
        ]);
    });

    it('should truncate oversized programming AI feedback line ranges', () => {
        const fileContent = Array.from({ length: 100 }, (_, index) => String(index + 1)).join('\n');
        vi.spyOn(programmingExerciseParticipationService, 'getSelectedParticipationRepositoryFilesAtCommit').mockReturnValue(
            of(new Map([['src/main/java/Example.java', fileContent]])),
        );
        comp.result().feedbacks = [
            makeFeedback({
                text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Check this implementation`,
                detailText: 'The returned value is wrong.',
                reference: 'file:src/main/java/Example.java_line:3-1000000',
            }),
        ];

        comp.ngOnInit();

        const feedbackItem = (comp.feedbackItemNodes()?.[0] as FeedbackGroup).members[0];
        const lines = comp.snippetLines().get(feedbackItem.codeReference!);
        expect(lines).toHaveLength(50);
        expect(lines?.at(0)?.line).toBe(1);
        expect(lines?.at(-1)?.line).toBe(50);
    });

    it('should still show feedback when loading the assessed repository fails', () => {
        vi.spyOn(programmingExerciseParticipationService, 'getSelectedParticipationRepositoryFilesAtCommit').mockReturnValue(throwError(() => new Error('repository unavailable')));
        comp.result().feedbacks = [
            makeFeedback({
                text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Check this implementation`,
                detailText: 'The returned value is wrong.',
                reference: 'file:src/main/java/Example.java_line:2',
            }),
        ];

        comp.ngOnInit();

        const feedbackItem = (comp.feedbackItemNodes()?.[0] as FeedbackGroup).members[0];
        expect(feedbackItem.codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 2 });
        expect(comp.isLoading()).toBe(false);
        expect(comp.loadingFailed()).toBe(false);
    });

    it('preserves and sorts severity when AI feedback details are fetched', () => {
        fixture.componentRef.setInput('result', { id: 89, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true });
        getFeedbackDetailsForResultStub.mockReturnValue(
            of([
                { id: 1, detailText: 'Low severity hint', severity: 'low' },
                { id: 2, detailText: 'High severity hint', severity: 'high' },
            ]),
        );

        fixture.detectChanges();

        const tags = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('[data-testid="feedback-severity"]');
        expect(Array.from(tags, (tag) => tag.textContent?.trim())).toEqual(['artemisApp.feedback.severity.high', 'artemisApp.feedback.severity.low']);
    });

    it('should hide the score chart when there is no chart data', () => {
        fixture.componentRef.setInput('showScoreChart', true);
        comp.feedbackItemNodes.set([]);

        expect(comp.scoreChartVisible()).toBe(false);
    });

    it('should try to retrieve the feedbacks from the server if provided result does not have feedbacks', () => {
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        getFeedbackDetailsForResultStub.mockReturnValue(of(feedbacks));

        comp.ngOnInit();

        expect(getFeedbackDetailsForResultStub).toHaveBeenCalledOnce();
        expect(getFeedbackDetailsForResultStub).toHaveBeenCalledWith(55, comp.result().id);
        expect(comp.isLoading()).toBe(false);
    });

    it('should try to retrieve build logs if the exercise type is PROGRAMMING and a submission was provided which was marked with build failed.', () => {
        comp.ngOnInit();

        expect(buildlogsStub).toHaveBeenCalledOnce();
        expect(buildlogsStub).toHaveBeenCalledWith(55, 89);
        expect(comp.buildLogs()).toHaveLength(0);
        expect(comp.isLoading()).toBe(false);
    });

    it('should not try to retrieve build logs if the exercise type is not PROGRAMMING', () => {
        fixture.componentRef.setInput('exercise', { type: ExerciseType.MODELING } as Exercise);
        comp.result().submission = new ModelingSubmission();

        comp.ngOnInit();

        expect(buildlogsStub).not.toHaveBeenCalled();
        expect(comp.feedbackItemNodes()).toBeUndefined();
        expect(comp.isLoading()).toBe(false);
    });

    it('should not try to retrieve build logs if submission was not marked with build failed', () => {
        comp.result().submission = generateProgrammingSubmission(false);

        comp.ngOnInit();

        expect(buildlogsStub).not.toHaveBeenCalled();
        expect(comp.buildLogs()).toBeUndefined();
        expect(comp.isLoading()).toBe(false);
    });

    it('fetchBuildLogs should suppress 403 error', () => {
        const response = new HttpErrorResponse({ status: 403 });
        buildlogsStub.mockReturnValue(throwError(() => response));

        comp.ngOnInit();

        expect(buildlogsStub).toHaveBeenCalledOnce();
        expect(buildlogsStub).toHaveBeenCalledWith(55, 89);
        expect(comp.loadingFailed()).toBe(false);
        expect(comp.isLoading()).toBe(false);
    });

    it('fetchBuildLogs should not suppress errors with status other than 403', () => {
        const response = new HttpErrorResponse({ status: 500 });
        buildlogsStub.mockReturnValue(throwError(() => response));
        comp.ngOnInit();

        expect(buildlogsStub).toHaveBeenCalledOnce();
        expect(buildlogsStub).toHaveBeenCalledWith(55, 89);
        expect(comp.loadingFailed()).toBe(false);
        expect(comp.buildLogsFailed()).toBe(true);
        expect(comp.isLoading()).toBe(false);
    });

    it('shows available build logs even while feedback details are still loading', () => {
        getFeedbackDetailsForResultStub.mockReturnValue(new Subject<Feedback[]>());
        buildlogsStub.mockReturnValue(of([{ time: '2026-01-01T10:00:00Z', log: 'Available compiler diagnostic' }]));

        fixture.detectChanges();

        expect(fixture.nativeElement.textContent).toContain('Available compiler diagnostic');
        expect(fixture.nativeElement.querySelector('[data-testid="result-detail-spinner"]')).not.toBeNull();
        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.result.noResultDetails');
    });

    it('keeps feedback visible while failed-build logs are still loading', () => {
        const logs = new Subject<never[]>();
        buildlogsStub.mockReturnValue(logs);
        comp.result().feedbacks = [makeFeedback({ detailText: 'Retain this test feedback' })];

        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.feedback-list')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="build-log-spinner"]')).not.toBeNull();
        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.result.noResultDetails');
    });

    it('keeps feedback visible when logs fail and retries only the logs on request', () => {
        buildlogsStub.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));
        comp.result().feedbacks = [makeFeedback({ detailText: 'Retain this test feedback' })];
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.feedback-list')).not.toBeNull();
        const retry = fixture.nativeElement.querySelector('[data-testid="retry-build-logs"]') as HTMLButtonElement;
        expect(retry).not.toBeNull();
        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.result.noResultDetails');
        buildlogsStub.mockReturnValue(of([{ time: '2026-01-01T10:00:00Z', log: 'Compiler diagnostic' }]));
        retry.click();
        fixture.detectChanges();

        expect(fixture.nativeElement.textContent).toContain('Compiler diagnostic');
        expect(fixture.nativeElement.querySelector('[data-testid="retry-build-logs"]')).toBeNull();
        expect(getFeedbackDetailsForResultStub).not.toHaveBeenCalled();
    });

    it('shows a details error instead of the empty state and allows retry', () => {
        comp.result().submission = generateProgrammingSubmission(false);
        getFeedbackDetailsForResultStub.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
        fixture.detectChanges();

        expect(fixture.nativeElement.textContent).not.toContain('artemisApp.result.noResultDetails');
        const retry = fixture.nativeElement.querySelector('[data-testid="retry-feedback-details"]') as HTMLButtonElement;
        expect(retry).not.toBeNull();
        getFeedbackDetailsForResultStub.mockReturnValue(of([makeFeedback({ detailText: 'Recovered feedback' })]));
        retry.click();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.feedback-list')).not.toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid="retry-feedback-details"]')).toBeNull();
    });

    it('loads logs for the selected historical result even when its submission was rebuilt successfully', () => {
        comp.result().submission = generateProgrammingSubmission(false);
        comp.result().successful = false;
        buildlogsStub.mockReturnValue(of([{ time: '2026-01-01T10:00:00Z', log: 'Historical compiler diagnostic' }]));

        fixture.detectChanges();

        expect(buildlogsStub).toHaveBeenCalledWith(55, 89);
        expect(fixture.nativeElement.textContent).toContain('Historical compiler diagnostic');
    });

    it('should leave a margin below the last build log entry of a timestamp', () => {
        buildlogsStub.mockReturnValue(
            of(
                BuildLogEntryArray.fromBuildLogs([
                    { time: '2024-01-01T10:00:00Z', log: 'first' },
                    { time: '2024-01-01T10:00:00Z', log: 'second' },
                    { time: '2024-01-01T10:00:05Z', log: 'third' },
                ]),
            ),
        );

        comp.ngOnInit();
        fixture.detectChanges();

        const entries: HTMLElement[] = Array.from(fixture.nativeElement.querySelectorAll('dl.buildoutput dd'));
        expect(entries.map((entry) => entry.classList.contains('mb-4!'))).toEqual([false, true, false]);
    });

    it('should not show test details to students', () => {
        const createSpy = vi.spyOn(feedbackItemService, 'create');
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        comp.result().feedbacks = feedbacks;

        comp.ngOnInit();

        expect(createSpy).toHaveBeenCalledWith(feedbacks, false);
    });

    it('should show test details to tutors', () => {
        const createSpy = vi.spyOn(feedbackItemService, 'create');
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        comp.result().feedbacks = feedbacks;

        exercise.isAtLeastTutor = true;
        fixture.componentRef.setInput('exercise', exercise);

        comp.ngOnInit();

        expect(createSpy).toHaveBeenCalledWith(feedbacks, true);
    });

    it('should show test details to students for programming exercises with show test names on', () => {
        const createSpy = vi.spyOn(feedbackItemService, 'create');
        const { feedbacks } = generateFeedbacksAndExpectedItems();
        comp.result().feedbacks = feedbacks;

        exercise.showTestNamesToStudents = true;
        fixture.componentRef.setInput('exercise', exercise);

        comp.ngOnInit();

        expect(createSpy).toHaveBeenCalledWith(feedbacks, true);
    });

    describe('when opened via TumAetUiDialogService (inputValues forwarded via setInput)', () => {
        it('reads the inputs forwarded by the dialog before initializing feedback', () => {
            // The standalone-feedback page binds inputs via the template; PrimeNG's TumAetUiDialogService forwards `inputValues`
            // by calling componentRef.setInput on the same signal inputs. This verifies that dialog-forwarded path.
            TestBed.resetTestingModule();

            const dialogExercise = { id: 7, type: ExerciseType.PROGRAMMING, maxPoints: 100, bonusPoints: 0, course: exercise.course } as ProgrammingExercise;
            const dialogParticipation = { id: 99, type: ParticipationType.PROGRAMMING } as ProgrammingExerciseStudentParticipation;
            const dialogResult = { id: 123, submission: { participation: dialogParticipation } } as Result;

            TestBed.configureTestingModule({
                providers: [
                    { provide: TranslateService, useClass: MockTranslateService },
                    { provide: ProfileService, useClass: MockProfileService },
                    provideHttpClient(),
                    provideHttpClientTesting(),
                ],
            });

            const dialogFixture = TestBed.createComponent(FeedbackComponent);
            const dialogComp = dialogFixture.componentInstance;
            vi.spyOn(TestBed.inject(BuildLogService), 'getBuildLogs').mockReturnValue(of([]));
            vi.spyOn(TestBed.inject(ResultApi), 'getResultDetails').mockReturnValue(of([]));
            vi.spyOn(TestBed.inject(ProfileService), 'getProfileInfo').mockReturnValue(new ProfileInfo());

            dialogFixture.componentRef.setInput('exercise', dialogExercise);
            dialogFixture.componentRef.setInput('result', dialogResult);
            dialogFixture.componentRef.setInput('participation', dialogParticipation);
            dialogFixture.componentRef.setInput('showScoreChart', true);
            dialogFixture.componentRef.setInput('taskName', 'Task 1');
            dialogFixture.componentRef.setInput('numberOfNotExecutedTests', 4);

            dialogComp.ngOnInit();

            expect(dialogComp.exercise()).toBe(dialogExercise);
            expect(dialogComp.result()).toBe(dialogResult);
            expect(dialogComp.participation()).toBe(dialogParticipation);
            expect(dialogComp.exerciseType()).toBe(ExerciseType.PROGRAMMING);
            expect(dialogComp.showScoreChart()).toBe(true);
            expect(dialogComp.taskName()).toBe('Task 1');
            expect(dialogComp.numberOfNotExecutedTests()).toBe(4);
        });
    });
});
