import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { MockProfileService } from 'test/helpers/mocks/service/mock-profile.service';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { SubmissionResultStatusComponent } from 'app/course/overview/submission-result-status/submission-result-status.component';

import { provideTranslateService } from '@ngx-translate/core';

import { ExerciseHeadersInformationComponent } from 'app/exercise/exercise-headers/exercise-headers-information/exercise-headers-information.component';
import { MockProvider } from 'ng-mocks';
import { ExerciseService } from 'app/exercise/services/exercise.service';
import { DifficultyLevel, Exercise, ExerciseType } from 'app/exercise/shared/entities/exercise/exercise.model';
import dayjs from 'dayjs/esm';
import { Course } from 'app/course/shared/entities/course.model';
import { AssessmentType } from 'app/assessment/shared/entities/assessment-type.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { StudentParticipation } from 'app/exercise/shared/entities/participation/student-participation.model';
import { ComplaintService } from 'app/assessment/shared/services/complaint.service';
import { LockRepositoryPolicy, SubmissionPolicy } from 'app/exercise/shared/entities/submission/submission-policy.model';
import { ProgrammingSubmission } from 'app/programming/shared/entities/programming-submission.model';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MockActivatedRoute } from 'test/helpers/mocks/activated-route/mock-activated-route';
import { ActivatedRoute } from '@angular/router';

import { MockDialogService } from 'test/helpers/mocks/service/mock-dialog.service';
import { SubmissionType } from 'app/exercise/shared/entities/submission/submission-type.model';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

describe('ExerciseHeadersInformationComponent', () => {
    let component: ExerciseHeadersInformationComponent;
    let fixture: ComponentFixture<ExerciseHeadersInformationComponent>;

    const baseExercise = {
        id: 42,
        type: ExerciseType.TEXT,
        studentParticipations: [],
        course: {},
        dueDate: dayjs().subtract(1, 'weeks'),
        assessmentDueDate: dayjs().add(1, 'weeks'),
    } as unknown as Exercise;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            imports: [ExerciseHeadersInformationComponent, TumAetUiTooltipDirective],
            providers: [
                MockProvider(ExerciseService),
                { provide: ProfileService, useClass: MockProfileService },
                MockProvider(ComplaintService),
                { provide: ActivatedRoute, useValue: new MockActivatedRoute() },
                { provide: TumAetUiDialogService, useClass: MockDialogService },
                // A programming exercise creates the programming submission service, which reads the profile info
                { provide: ProfileService, useClass: MockProfileService },
                provideHttpClient(),
                provideHttpClientTesting(),
                provideTranslateService(),
            ],
        }).compileComponents();

        fixture = TestBed.createComponent(ExerciseHeadersInformationComponent);
        component = fixture.componentInstance;
        fixture.componentRef.setInput('exercise', { ...baseExercise });
        fixture.detectChanges();
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should create', () => {
        expect(component).toBeTruthy();
    });

    describe('handing the status and due date to the title bar', () => {
        const STATUS = 'artemisApp.courseOverview.exerciseDetails.status';
        const SUBMISSION_DUE_OVER = 'artemisApp.courseOverview.exerciseDetails.submissionDueOver';
        const ASSESSMENT_DUE = 'artemisApp.courseOverview.exerciseDetails.assessmentDue';

        function titles(): string[] {
            return component.informationBoxItems().map((item) => item.title);
        }

        it('shows the two boxes in the panel while the title bar has no room for them', () => {
            expect(titles()).toContain(STATUS);
            expect(titles()).toContain(SUBMISSION_DUE_OVER);
        });

        it('drops exactly those two from the panel once the title bar shows them, so neither is stated twice', () => {
            const beforeHandover = titles();

            fixture.componentRef.setInput('titleBarShowsPills', true);
            fixture.detectChanges();

            const afterHandover = titles();
            expect(beforeHandover.filter((title) => !afterHandover.includes(title))).toEqual([SUBMISSION_DUE_OVER, STATUS]);
            // The panel keeps everything else, including the due dates that come after the submission deadline.
            expect(afterHandover).toContain(ASSESSMENT_DUE);
        });

        it('shows only those two in the title bar, laid out on one line', () => {
            fixture.componentRef.setInput('placement', 'titleBar');
            fixture.detectChanges();

            expect(titles()).toEqual([SUBMISSION_DUE_OVER, STATUS]);
            const box: HTMLElement = fixture.nativeElement.querySelector('#test-information-box');
            expect(box.classList).toContain('information-box-inline');
        });

        it('shows the status alone in the title bar when the exercise has no due date', () => {
            fixture.componentRef.setInput('exercise', { ...baseExercise, dueDate: undefined, assessmentDueDate: undefined });
            fixture.componentRef.setInput('placement', 'titleBar');
            fixture.detectChanges();

            expect(titles()).toEqual([STATUS]);
        });

        it('gives each placement its own row hook, since both are mounted while the bar shows the pills', () => {
            const rowTestId = (): string | null => fixture.nativeElement.querySelector('[data-testid$="information"]').getAttribute('data-testid');

            expect(rowTestId()).toBe('exercise-headers-information');

            fixture.componentRef.setInput('placement', 'titleBar');
            fixture.detectChanges();

            // A shared hook would match twice on the page and every Playwright assertion using it would fail strict mode.
            expect(rowTestId()).toBe('exercise-title-bar-information');
        });

        it('carries the status hook in whichever placement is currently rendering the status', () => {
            const statusHooks = (): number => fixture.nativeElement.querySelectorAll('[data-testid="exercise-status"]').length;

            expect(statusHooks()).toBe(1);

            fixture.componentRef.setInput('placement', 'titleBar');
            fixture.detectChanges();
            expect(statusHooks()).toBe(1);

            // Handed to the title bar, the panel stops rendering it - so across the page there is still exactly one.
            fixture.componentRef.setInput('placement', 'panel');
            fixture.componentRef.setInput('titleBarShowsPills', true);
            fixture.detectChanges();

            expect(statusHooks()).toBe(0);
        });

        it('leaves the build progress bar to the panel, since it is two rows tall and a pill is one line', () => {
            const showsProgressBar = (): boolean => fixture.debugElement.query(By.directive(SubmissionResultStatusComponent)).componentInstance.showProgressBar();

            expect(showsProgressBar()).toBe(true);

            fixture.componentRef.setInput('placement', 'titleBar');
            fixture.detectChanges();

            expect(showsProgressBar()).toBe(false);
        });

        it('leaves the due date to the running quiz clock, which already holds that slot in the bar', () => {
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.QUIZ, dueDate: dayjs().add(1, 'hours') });
            fixture.componentRef.setInput('quizLiveHeaderInfo', { showRemainingTime: true, showResultsAvailable: false });
            fixture.componentRef.setInput('placement', 'titleBar');
            fixture.detectChanges();

            expect(titles()).toEqual([STATUS]);
        });
    });

    it('should map the color of a relative date to a state color class', () => {
        const colorClass = (color: string | undefined) => component['timeAgoColorClass'](color);

        expect(colorClass('danger')).toBe('text-state-danger');
        expect(colorClass('warning')).toBe('text-state-warning');
        expect(colorClass('success')).toBe('text-state-success');
        expect(colorClass('info')).toBe('text-state-info');
        // the inherited color for everything else, and for no color
        expect(colorClass('body-color')).toBe('');
        expect(colorClass(undefined)).toBe('');
    });

    it('should render one information box per computed item', () => {
        const compiled = fixture.nativeElement as HTMLElement;
        const informationBoxes = compiled.querySelectorAll('jhi-information-box');
        expect(informationBoxes).toHaveLength(component.informationBoxItems().length);
        expect(component.informationBoxItems().length).toBeGreaterThan(0);
    });

    it('should display difficulty level component when the exercise has a difficulty', () => {
        fixture.componentRef.setInput('exercise', { ...baseExercise, difficulty: DifficultyLevel.EASY });
        fixture.detectChanges();

        expect(component.informationBoxItems().some((item) => item.content.type === 'difficultyLevel')).toBe(true);
        const difficultyLevelComponent = (fixture.nativeElement as HTMLElement).querySelector('jhi-difficulty-level');
        expect(difficultyLevelComponent).toBeTruthy();
    });

    it('should compute individualComplaintDueDate when course.maxComplaintTimeDays is defined', () => {
        const course = { id: 1, maxComplaintTimeDays: 7 } as Course;
        const result = { id: 1, completionDate: dayjs().subtract(2, 'day') } as Result;
        const studentParticipation = { id: 1, submissions: [{ results: [result] }] } as StudentParticipation;
        const expectedDueDate = dayjs().add(7, 'days');
        vi.spyOn(ComplaintService, 'getIndividualComplaintDueDate').mockReturnValue(expectedDueDate);

        fixture.componentRef.setInput('course', course);
        fixture.componentRef.setInput('studentParticipation', studentParticipation);
        fixture.detectChanges();

        expect(component.individualComplaintDueDate()).toBe(expectedDueDate);
    });

    it('should not compute individualComplaintDueDate when course has no maxComplaintTimeDays', () => {
        const spy = vi.spyOn(ComplaintService, 'getIndividualComplaintDueDate');
        fixture.componentRef.setInput('course', { id: 1 } as Course);
        fixture.detectChanges();

        expect(component.individualComplaintDueDate()).toBeUndefined();
        expect(spy).not.toHaveBeenCalled();
    });

    it('should build a points item with the achieved and max points', () => {
        const pointsItem = component.getPointsItem('points', 10, 5);
        expect(pointsItem.title).toBe('artemisApp.courseOverview.exerciseDetails.points');
        expect(pointsItem.content).toEqual({ type: 'string', value: '5 / 10' });
    });

    it('should add points and bonus items when the exercise has maxPoints and bonusPoints', () => {
        fixture.componentRef.setInput('exercise', { ...baseExercise, maxPoints: 10, bonusPoints: 5 });
        fixture.detectChanges();

        const pointsTitles = component.informationBoxItems().map((item) => item.title);
        expect(pointsTitles).toContain('artemisApp.courseOverview.exerciseDetails.points');
        expect(pointsTitles).toContain('artemisApp.courseOverview.exerciseDetails.bonus');
    });

    it('should add a start date item when the start date is in the future', () => {
        fixture.componentRef.setInput('exercise', { ...baseExercise, startDate: dayjs().add(2, 'weeks') });
        fixture.detectChanges();

        expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.startDate')).toBe(true);
    });

    it('should add an assessment due date item when the due date is past and the assessment due date is in the future', () => {
        expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.assessmentDue')).toBe(true);
    });

    it('should return correct submission color based on submissions left', () => {
        // limit 3
        expect(component.getSubmissionColor(1, 3)).toBe('body-color');
        expect(component.getSubmissionColor(2, 3)).toBe('warning');
        expect(component.getSubmissionColor(3, 3)).toBe('danger');
        expect(component.getSubmissionColor(4, 3)).toBe('danger');
        // unlimited (no limit)
        expect(component.getSubmissionColor(0, undefined)).toBe('body-color');
        expect(component.getSubmissionColor(1, undefined)).toBe('body-color');
        expect(component.getSubmissionColor(2, undefined)).toBe('body-color');
    });

    it('should include a submission policy item when the policy is active and has a limit', () => {
        const submissionPolicy = new LockRepositoryPolicy();
        submissionPolicy.active = true;
        submissionPolicy.submissionLimit = 5;
        fixture.componentRef.setInput('submissionPolicy', submissionPolicy);
        fixture.detectChanges();

        const policyItem = component.informationBoxItems().find((item) => item.title === 'artemisApp.programmingExercise.submissionPolicy.submissionLimitTitle');
        expect(policyItem).toBeTruthy();
        expect((policyItem!.content as { value: string }).value).toBe('0 /  5');
    });

    it('should not include a submission policy item when the policy is inactive', () => {
        const submissionPolicy = { active: false, submissionLimit: 5 } as SubmissionPolicy;
        fixture.componentRef.setInput('submissionPolicy', submissionPolicy);
        fixture.detectChanges();

        expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.programmingExercise.submissionPolicy.submissionLimitTitle')).toBe(false);
    });

    it('should count unique manual submissions', () => {
        const mockSubmissions: ProgrammingSubmission[] = [
            { type: SubmissionType.MANUAL, commitHash: 'hash1' },
            { type: SubmissionType.MANUAL, commitHash: 'hash2' },
            { type: SubmissionType.MANUAL, commitHash: 'hash1' }, // Duplicate commit hash
            { type: SubmissionType.INSTRUCTOR, commitHash: 'hash3' }, // Different submission type
        ];
        fixture.componentRef.setInput('studentParticipation', { submissions: mockSubmissions } as StudentParticipation);
        fixture.detectChanges();

        expect(component.numberOfSubmissions()).toBe(2);
    });

    it('should default sortedHistoryResults to an empty array when there is no participation', () => {
        expect(component.sortedHistoryResults()).toEqual([]);
    });

    it('should derive sortedHistoryResults from the participation, sorted by id descending', () => {
        const studentParticipation = {
            submissions: [{ results: [{ id: 1, score: 80 } as Result] }, { results: [{ id: 2, score: 90 } as Result] }],
        } as StudentParticipation;
        fixture.componentRef.setInput('studentParticipation', studentParticipation);
        fixture.detectChanges();

        expect(component.sortedHistoryResults().map((result) => result.id)).toEqual([2, 1]);
    });

    it('should count an unrated result towards achievedPoints only in practice mode', () => {
        fixture.componentRef.setInput('exercise', { ...baseExercise, maxPoints: 10 });
        fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [{ id: 1, score: 80, rated: false } as Result] }] } as StudentParticipation);

        // Graded mode ignores the unrated result.
        fixture.componentRef.setInput('isPractice', false);
        fixture.detectChanges();
        expect(component.achievedPoints()).toBe(0);

        // Practice results are unrated, so practice mode still uses the latest result.
        fixture.componentRef.setInput('isPractice', true);
        fixture.detectChanges();
        expect(component.achievedPoints()).toBe(8);
    });

    describe('AI feedback in achievedPoints', () => {
        const testResult = { id: 1, score: 80, rated: true, assessmentType: AssessmentType.AUTOMATIC } as Result;
        const aiFeedback = { id: 2, score: 0, rated: true, assessmentType: AssessmentType.AUTOMATIC_ATHENA, successful: true } as Result;

        it('should take the points of a programming exercise from the latest test result, not from newer AI feedback', () => {
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.PROGRAMMING, maxPoints: 10 });
            fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [testResult, aiFeedback] }] } as StudentParticipation);
            fixture.detectChanges();

            expect(component.relevantResult()).toEqual(testResult);
            expect(component.achievedPoints()).toBe(8);
        });

        it('should show no points for a programming exercise whose only result is AI feedback', () => {
            // Feedback requested before the first build finished: there is no test result yet, and the AI feedback has none to show.
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.PROGRAMMING, maxPoints: 10 });
            fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [{ ...aiFeedback, score: 80 }] }] } as StudentParticipation);
            fixture.detectChanges();

            expect(component.relevantResult()).toBeUndefined();
            expect(component.achievedPoints()).toBe(0);
        });

        it('should take the points of a selected programming AI feedback from the test result of its submission', () => {
            // Feedback requested before the first build scores 0, while the tests of that submission later report 60%.
            const earlyAiFeedback = { ...aiFeedback, id: 3, score: 0 };
            const laterTestResult = { ...testResult, id: 4, score: 60 };
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.PROGRAMMING, maxPoints: 10 });
            fixture.componentRef.setInput('studentParticipation', {
                submissions: [{ results: [testResult] }, { results: [earlyAiFeedback, laterTestResult] }],
            } as StudentParticipation);
            fixture.detectChanges();

            component.displayedResult.set(earlyAiFeedback);

            expect(component.relevantResult()).toEqual(earlyAiFeedback);
            expect(component.achievedPoints()).toBe(6);
        });

        it('should still take the points of a text exercise from its latest AI feedback', () => {
            fixture.componentRef.setInput('exercise', { ...baseExercise, maxPoints: 10 });
            fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [testResult, aiFeedback] }] } as StudentParticipation);
            fixture.detectChanges();

            expect(component.relevantResult()).toEqual(aiFeedback);
            expect(component.achievedPoints()).toBe(0);
        });
    });

    it.each([undefined, true, false])('keeps official points while AI feedback has successful=%s and remains selectable', (successful) => {
        const official: Result = { id: 1, rated: true, score: 80 };
        const ai: Result = { id: 2, rated: true, score: successful ? 20 : undefined, successful, assessmentType: AssessmentType.AUTOMATIC_ATHENA };
        fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.PROGRAMMING, maxPoints: 10 });
        fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [official, ai] }] } as StudentParticipation);
        fixture.detectChanges();

        expect(component.relevantResult()).toEqual(official);
        expect(component.achievedPoints()).toBe(8);
        expect(component.sortedHistoryResults()).toContainEqual(ai);

        component.displayedResult.set(ai);
        expect(component.relevantResult()).toEqual(ai);
        expect(component.achievedPoints()).toBe(8);

        fixture.componentRef.setInput('isPractice', true);
        fixture.detectChanges();
        expect(component.achievedPoints()).toBe(8);
    });

    it('keeps a successful text Athena assessment in the official points', () => {
        const ai: Result = { id: 2, rated: true, score: 60, successful: true, assessmentType: AssessmentType.AUTOMATIC_ATHENA };
        fixture.componentRef.setInput('exercise', { ...baseExercise, maxPoints: 10 });
        fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [ai] }] });
        fixture.detectChanges();
        expect(component.relevantResult()).toEqual(ai);
        expect(component.achievedPoints()).toBe(6);
    });

    describe('selected history result', () => {
        const latestResult = { id: 2, score: 80, rated: true } as Result;
        const previousResult = { id: 1, score: 30, rated: true } as Result;

        beforeEach(() => {
            fixture.componentRef.setInput('exercise', { ...baseExercise, maxPoints: 10 });
            fixture.componentRef.setInput('studentParticipation', { submissions: [{ results: [previousResult, latestResult] }] } as StudentParticipation);
            fixture.detectChanges();
        });

        it('should reflect the latest result when no result is selected', () => {
            expect(component.relevantResult()).toEqual(latestResult);
            expect(component.achievedPoints()).toBe(8);
        });

        it('should reflect the result selected in the history dropdown', () => {
            component.displayedResult.set(previousResult);

            expect(component.relevantResult()).toEqual(previousResult);
            expect(component.achievedPoints()).toBe(3);
        });

        it('should reflect a result selected in the dropdown of the other placement', () => {
            fixture.componentRef.setInput('displayedResult', previousResult);

            expect(component.relevantResult()).toEqual(previousResult);
            expect(component.achievedPoints()).toBe(3);
        });

        it('should show no achieved points for a selected result without a score', () => {
            component.displayedResult.set({ id: 3, rated: true } as Result);

            expect(component.achievedPoints()).toBe(0);
        });

        it('should show no achieved points while a fresh quiz practice attempt is in progress', () => {
            fixture.componentRef.setInput('isPractice', true);
            fixture.componentRef.setInput('quizPracticeInProgress', true);
            fixture.detectChanges();

            expect(component.achievedPoints()).toBe(0);
        });
    });

    it('should not make the status clickable when there are no history results', () => {
        const compiled = fixture.nativeElement as HTMLElement;
        expect(compiled.querySelector('[role="button"]')).toBeNull();
    });

    it('should make the status clickable when there are history results', () => {
        const studentParticipation = {
            submissions: [{ results: [{ id: 1, score: 50 } as Result] }],
        } as StudentParticipation;
        fixture.componentRef.setInput('studentParticipation', studentParticipation);
        fixture.detectChanges();

        const compiled = fixture.nativeElement as HTMLElement;
        expect(compiled.querySelector('[role="button"]')).toBeTruthy();
    });

    it('should leave the remaining time to the title bar and keep results-available last', () => {
        fixture.componentRef.setInput('quizLiveHeaderInfo', {
            showRemainingTime: true,
            remainingTimeText: '5 min',
            remainingTimeColor: 'warning',
            showResultsAvailable: true,
            resultsAvailableDate: dayjs(),
        });
        fixture.detectChanges();

        const items = component.informationBoxItems();
        const titles = items.map((item) => item.title);

        // The remaining time belongs to the title bar's countdown; repeating it here would say the same thing twice.
        expect(titles).not.toContain('artemisApp.quizExercise.remainingTime');

        // Results available stays last.
        const lastItem = items[items.length - 1];
        expect(lastItem.title).toBe('artemisApp.quizExercise.resultsAvailable');
        expect(lastItem.content.type).toBe('dateTime');
    });

    it('should not add quiz live-info boxes when quizLiveHeaderInfo is undefined', () => {
        const titles = component.informationBoxItems().map((item) => item.title);
        expect(titles).not.toContain('artemisApp.quizExercise.remainingTime');
        expect(titles).not.toContain('artemisApp.quizExercise.resultsAvailable');
    });

    it('should suppress the generic submission-due box only while the live quiz countdown is shown', () => {
        // Without quiz info, the (past) due date renders the submission-due-over box.
        expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.submissionDueOver')).toBe(true);

        // Countdown active in the title bar: no due-date box here, and no duplicate of the clock either.
        fixture.componentRef.setInput('quizLiveHeaderInfo', { showRemainingTime: true, remainingTimeText: '5 min', showResultsAvailable: false });
        fixture.detectChanges();

        let titles = component.informationBoxItems().map((item) => item.title);
        expect(titles).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDueOver');
        expect(titles).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDue');
        // Nor is the time repeated here: the title bar's countdown has that slot for as long as it runs.
        expect(titles).not.toContain('artemisApp.quizExercise.remainingTime');

        // Quiz info present but countdown not shown (e.g. before start / results / preview): the due date is shown again.
        fixture.componentRef.setInput('quizLiveHeaderInfo', { showRemainingTime: false, showResultsAvailable: false });
        fixture.detectChanges();

        titles = component.informationBoxItems().map((item) => item.title);
        expect(titles).toContain('artemisApp.courseOverview.exerciseDetails.submissionDueOver');
    });

    describe('showSharedTimelineDates', () => {
        // A variant group overwrites its members' start, due and assessment-due dates with its own, so the group
        // header states them once and the cards must not repeat them. The complaint due date is per student.
        it('should drop the start, submission-due and assessment-due boxes while keeping the complaint due date', () => {
            const assessmentDueDate = dayjs().subtract(1, 'day');
            const lastResult = { id: 1, completionDate: assessmentDueDate, rated: true };
            fixture.componentRef.setInput(
                'exercise',
                cloneWith(baseExercise, {
                    startDate: dayjs().add(2, 'days'),
                    assessmentDueDate,
                    course: { maxComplaintTimeDays: 7 },
                }),
            );
            // The complaint due date is derived from the participation's own last result, not from the exercise.
            fixture.componentRef.setInput('studentParticipation', { id: 1, submissions: [{ id: 1, results: [lastResult] }] });
            fixture.detectChanges();

            const shown = component.informationBoxItems().map((item) => item.title);
            expect(shown).toContain('artemisApp.courseOverview.exerciseDetails.complaintDue');

            fixture.componentRef.setInput('showSharedTimelineDates', false);
            fixture.detectChanges();

            const hidden = component.informationBoxItems().map((item) => item.title);
            expect(hidden).not.toContain('artemisApp.courseOverview.exerciseDetails.startDate');
            expect(hidden).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDue');
            expect(hidden).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDueOver');
            expect(hidden).not.toContain('artemisApp.courseOverview.exerciseDetails.assessmentDue');
            // Derived per student from that student's own last result, so it is not the group's to state.
            expect(hidden).toContain('artemisApp.courseOverview.exerciseDetails.complaintDue');
        });

        it('should keep the per-variant boxes', () => {
            fixture.componentRef.setInput('exercise', cloneWith(baseExercise, { difficulty: DifficultyLevel.EASY, maxPoints: 10 }));
            fixture.componentRef.setInput('showSharedTimelineDates', false);
            fixture.detectChanges();

            const titles = component.informationBoxItems().map((item) => item.title);
            expect(titles).toContain('artemisApp.courseOverview.exerciseDetails.points');
            expect(titles).toContain('artemisApp.courseOverview.exerciseDetails.difficulty');
        });

        it('should keep a participation-specific individual due date', () => {
            // An extension is granted per student, so the group header cannot state it and the card has to.
            const individualDueDate = dayjs().add(3, 'days');
            fixture.componentRef.setInput('studentParticipation', { id: 1, individualDueDate });
            fixture.componentRef.setInput('showSharedTimelineDates', false);
            fixture.detectChanges();

            const dueDateItem = component.informationBoxItems().find((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.submissionDue');
            expect(dueDateItem?.content.value).toBe(individualDueDate);
        });

        it('should not show an individual due date for an exercise without a due date', () => {
            // getExerciseDueDate ignores the individual date in that case, so there is nothing to state.
            fixture.componentRef.setInput('exercise', cloneWith(baseExercise, { dueDate: undefined }));
            fixture.componentRef.setInput('studentParticipation', { id: 1, individualDueDate: dayjs().add(3, 'days') });
            fixture.componentRef.setInput('showSharedTimelineDates', false);
            fixture.detectChanges();

            const titles = component.informationBoxItems().map((item) => item.title);
            expect(titles).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDue');
            expect(titles).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDueOver');
        });

        it('should drop the due date of a quiz card, the slot a running countdown takes over', () => {
            // This arrived asserting that the panel's quiz-time box is dropped. That box no longer exists here - the
            // countdown moved to the title bar - so the assertion could not fail. What the group timeline suppresses
            // on a quiz card is the same due date slot it suppresses everywhere else, which is what is checked now.
            fixture.componentRef.setInput('exercise', cloneWith(baseExercise, { type: ExerciseType.QUIZ }));
            // Resolved with no clock running, so the due date is what the card would otherwise state.
            fixture.componentRef.setInput('quizLiveHeaderInfo', { showRemainingTime: false, showResultsAvailable: false });
            fixture.detectChanges();
            expect(component.informationBoxItems().map((item) => item.title)).toContain('artemisApp.courseOverview.exerciseDetails.submissionDueOver');

            fixture.componentRef.setInput('showSharedTimelineDates', false);
            fixture.detectChanges();

            expect(component.informationBoxItems().map((item) => item.title)).not.toContain('artemisApp.courseOverview.exerciseDetails.submissionDueOver');
        });
    });

    describe('AI feedback quota box', () => {
        const athenaCourse = { athenaFormativeFeedbackEnabled: true } as Course;

        it('should show the AI feedback item for a text exercise when Athena and the course flag are enabled', () => {
            fixture.componentRef.setInput('athenaEnabled', true);
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.TEXT });
            fixture.componentRef.setInput('course', athenaCourse);
            fixture.detectChanges();

            expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.aiFeedbackRequests')).toBe(true);
        });

        it.each([AssessmentType.SEMI_AUTOMATIC, AssessmentType.AUTOMATIC])(
            'should show the AI feedback item for a programming exercise whatever its assessment type (%s)',
            (assessmentType: AssessmentType) => {
                fixture.componentRef.setInput('athenaEnabled', true);
                fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.PROGRAMMING, assessmentType });
                fixture.componentRef.setInput('course', athenaCourse);
                fixture.detectChanges();

                expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.aiFeedbackRequests')).toBe(true);
            },
        );

        it('should not show the AI feedback item for a file-upload exercise even when Athena is enabled course-wide', () => {
            fixture.componentRef.setInput('athenaEnabled', true);
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.FILE_UPLOAD });
            fixture.componentRef.setInput('course', athenaCourse);
            fixture.detectChanges();

            expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.aiFeedbackRequests')).toBe(false);
        });

        it('should not show the AI feedback item for a quiz exercise even when Athena is enabled course-wide', () => {
            fixture.componentRef.setInput('athenaEnabled', true);
            fixture.componentRef.setInput('exercise', { ...baseExercise, type: ExerciseType.QUIZ });
            fixture.componentRef.setInput('course', athenaCourse);
            fixture.detectChanges();

            expect(component.informationBoxItems().some((item) => item.title === 'artemisApp.courseOverview.exerciseDetails.aiFeedbackRequests')).toBe(false);
        });
    });
});
