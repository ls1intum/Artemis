import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { ProgrammingExercise } from 'app/programming/shared/entities/programming-exercise.model';
import { FeedbackGroup } from 'app/exercise/feedback/group/feedback-group';
import { ProgrammingFeedbackItemService } from 'app/exercise/feedback/item/programming-feedback-item.service';
import {
    FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER,
    FEEDBACK_SUGGESTION_IDENTIFIER,
    Feedback,
    FeedbackType,
    NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER,
    STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER,
    SUBMISSION_POLICY_FEEDBACK_IDENTIFIER,
} from 'app/assessment/shared/entities/feedback.model';
import { TranslateService } from '@ngx-translate/core';
import { FeedbackItem } from 'app/exercise/feedback/item/feedback-item';
import { GradingInstruction } from 'app/exercise/structured-grading-criterion/grading-instruction.model';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';

describe('ProgrammingFeedbackItemService', () => {
    let service: ProgrammingFeedbackItemService;
    const exercise = new ProgrammingExercise(undefined, undefined);

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [{ provide: TranslateService, useClass: MockTranslateService }],
        }).compileComponents();

        service = TestBed.inject(ProgrammingFeedbackItemService);
    });

    it('should create submission policy feedback item', () => {
        const feedback = {
            type: FeedbackType.AUTOMATIC,
            text: SUBMISSION_POLICY_FEEDBACK_IDENTIFIER,
            id: 1,
        };

        const expected = {
            color: 'primary',
            type: 'Submission Policy',
            name: 'artemisApp.programmingExercise.submissionPolicy.title',
            positive: false,
            title: '',
            feedbackReference: feedback,
        };

        expect(service.create([feedback], false)).toEqual([expected]);
    });

    it('should create SCA feedback item', () => {
        const feedback = createSCAFeedback();

        const expected = {
            credits: -10,
            name: 'artemisApp.result.detail.codeIssue.name',
            positive: false,
            text: 'message',
            title: 'artemisApp.result.detail.codeIssue.title',
            type: 'Static Code Analysis',
            feedbackReference: feedback,
        };

        expect(service.create([feedback], false)).toEqual([expected]);
    });

    it('should create SCA feedback item with details', () => {
        const feedback = createSCAFeedback();

        const expected = {
            credits: -10,
            name: 'artemisApp.result.detail.codeIssue.name',
            text: 'rule: message',
            positive: false,
            title: 'artemisApp.result.detail.codeIssue.title',
            type: 'Static Code Analysis',
            feedbackReference: feedback,
        };

        expect(service.create([feedback], true)).toEqual([expected]);
    });

    it('should create automatic feedback item', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
        };

        const expected = {
            name: 'artemisApp.result.detail.test.name',
            type: 'Test',
            feedbackReference: feedback,
        };

        expect(service.create([feedback], false)).toEqual([expected]);
    });

    it('should create grading instruction feedback item', () => {
        const gradingInstruction = {
            feedback: 'gradingInstruction.feedback',
            detailText: 'gradingInstruction.detailText',
        } as Partial<GradingInstruction>;

        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            gradingInstruction,
        } as Feedback;

        const expected = {
            type: 'Reviewer',
            name: 'artemisApp.course.reviewer',
            text: 'gradingInstruction.feedback',
            feedbackReference: feedback,
        } as FeedbackItem;

        expect(service.create([feedback], true)).toEqual([expected]);
    });

    it('should show only the detail text of an accepted AI feedback suggestion matched to a criterion', () => {
        // Athena's detail tends to restate the criterion's feedback text, so showing both would repeat it.
        const gradingInstruction = {
            feedback: 'gradingInstruction.feedback',
        } as Partial<GradingInstruction>;

        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}City identification is incorrect`,
            detailText: 'The answer provided does not name the capital of France.',
            gradingInstruction,
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.title).toBe('City identification is incorrect');
        expect(item.text).toBe('The answer provided does not name the capital of France.');
    });

    it("should show only the description of a tutor's feedback that already contains the criterion's text", () => {
        const gradingInstruction = { feedback: 'Bubble Sort is implemented correctly.' } as Partial<GradingInstruction>;
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: 'Sorting',
            detailText: 'Bubble Sort is implemented correctly. Nice handling of empty lists.',
            gradingInstruction,
        } as Feedback;

        expect(service.create([feedback], false)[0].text).toBe('Bubble Sort is implemented correctly. Nice handling of empty lists.');
    });

    it('should fall back to the detail text alone for a feedback suggestion without a matched grading instruction', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: `${FEEDBACK_SUGGESTION_ACCEPTED_IDENTIFIER}Incorrect city`,
            detailText: 'The answer provided does not name the capital of France.',
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.title).toBe('Incorrect city');
        expect(item.text).toBe('The answer provided does not name the capital of France.');
    });

    it('should set automatic feedback item title according to positive', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            positive: undefined,
            testCase: { testName: 'testCaseName' },
        } as Feedback;

        const expected = {
            title: 'artemisApp.result.detail.test.noInfo',
            name: 'artemisApp.result.detail.test.name',
            type: 'Test',
            feedbackReference: feedback,
        } as FeedbackItem;

        expect(service.create([feedback], true)).toEqual([expected]);

        {
            feedback.positive = true;

            expected.positive = true;
            expected.title = 'artemisApp.result.detail.test.passed';

            expect(service.create([feedback], true)).toEqual([expected]);
        }

        {
            feedback.positive = false;

            expected.positive = false;
            expected.title = 'artemisApp.result.detail.test.failed';
            expect(service.create([feedback], true)).toEqual([expected]);
        }
    });

    it('should show a replacement title if automatic feedback is neither positive nor negative', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: 'automaticTestCase1',
            positive: undefined,
            credits: 0.3,
            testCase: { testName: 'testCaseName' },
        };

        const expected = {
            name: 'artemisApp.result.detail.test.name',
            credits: 0.3,
            title: 'artemisApp.result.detail.test.noInfo',
            type: 'Test',
            text: undefined,
            feedbackReference: feedback,
        };

        expect(service.create([feedback], true)).toEqual([expected]);
    });

    it('should create automatic feedback item with details', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            testCase: { testName: 'testCaseName' },
        };

        const expected = {
            type: 'Test',
            name: 'artemisApp.result.detail.test.name',
            title: 'artemisApp.result.detail.test.noInfo',
            feedbackReference: feedback,
        };

        expect(service.create([feedback], true)).toEqual([expected]);
    });

    it('should recover ranged code references from legacy non-graded feedback', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}File src/main/java/Example.java at lines 11-13`,
            detailText: 'The loop condition is incorrect.',
            reference: 'file:src/main/java/Example.java_line:11',
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.title).toBe('File src/main/java/Example.java at lines 11-13');
        // Athena's lines count from 0, the panel's from 1
        expect(item.codeReference).toEqual({
            filePath: 'src/main/java/Example.java',
            line: 12,
            lineEnd: 14,
        });
    });

    it('should show the file and lines of a non-graded feedback titled by Athena', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Extract a helper method`,
            detailText: 'The loop body is repeated.',
            reference: 'file:src/main/java/Example.java_line:11-13',
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.title).toBe('Extract a helper method');
        expect(item.codeReference).toEqual({
            filePath: 'src/main/java/Example.java',
            line: 12,
            lineEnd: 14,
        });
    });

    it('should keep the credits of a non-graded feedback for grouping but hide them', () => {
        // The AI feedback is not graded, so its points are not shown; they still decide whether it is listed as correct or wrong.
        const feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Extract a helper method`,
            detailText: 'The loop body is repeated.',
            credits: 2.5,
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.credits).toBe(2.5);
        expect(item.hideCredits).toBe(true);
    });

    it('should show the credits of a test feedback', () => {
        const feedback = { id: 1, type: FeedbackType.AUTOMATIC, text: 'testBubbleSort()', positive: true, credits: 0.77 } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.hideCredits).toBeFalsy();
    });

    it('should not recover ranged code references from regular feedback suggestion titles', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Review the loop at lines 11-13`,
            detailText: 'The loop condition is incorrect.',
            reference: 'file:src/main/java/Example.java_line:11',
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.codeReference).toEqual({
            filePath: 'src/main/java/Example.java',
            line: 11,
        });
    });

    it('should show the file and line of a manual inline feedback', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: 'File src/main/java/Example.java at line 12',
            detailText: 'This loop never terminates.',
            reference: 'file:src/main/java/Example.java_line:11',
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.type).toBe('Reviewer');
        expect(item.codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 12 });
    });

    it('should show the file and line of a manual inline feedback that uses a grading instruction', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: 'File src/main/java/Example.java at line 12',
            reference: 'file:src/main/java/Example.java_line:11',
            gradingInstruction: { feedback: 'gradingInstruction.feedback' } as GradingInstruction,
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.text).toBe('gradingInstruction.feedback');
        expect(item.codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 12 });
    });

    it('should show a feedback on the first line of a file as line 1', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: 'File src/main/java/Example.java at line 1',
            detailText: 'Missing package declaration.',
            reference: 'file:src/main/java/Example.java_line:0',
        } as Feedback;

        expect(service.create([feedback], false)[0].codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 1 });
    });

    it('should not add a code reference to unreferenced manual feedback', () => {
        const feedback = { id: 1, type: FeedbackType.MANUAL_UNREFERENCED, text: 'General', detailText: 'Well structured.' } as Feedback;

        expect(service.create([feedback], false)[0].codeReference).toBeUndefined();
    });

    it.each([
        [2.5, 'artemisApp.feedback.type.positive'],
        [-1, 'artemisApp.feedback.type.needsRevision'],
        [0, 'artemisApp.feedback.type.feedback'],
    ])('should title a suggestion whose title the assessor cleared by its credits (%s)', (credits, expectedTitle) => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER,
            detailText: 'Good start.',
            credits,
            reference: 'file:src/main/java/Example.java_line:5',
        } as Feedback;

        expect(service.create([feedback], false)[0].title).toBe(expectedTitle);
    });

    it('should show a non-graded suggestion about the first line with its title and as line 1', () => {
        const feedback: Feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Add a package declaration`,
            detailText: 'The file has no package declaration.',
            reference: 'file:src/main/java/Example.java_line:0',
        };

        const item = service.create([feedback], false)[0];

        expect(item.title).toBe('Add a package declaration');
        expect(item.codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 1 });
    });

    it('should show a non-graded suggestion range counted from 1', () => {
        const feedback: Feedback = {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: `${NON_GRADED_FEEDBACK_SUGGESTION_IDENTIFIER}Simplify the loop`,
            reference: 'file:src/main/java/Example.java_line:0-2',
        };

        expect(service.create([feedback], false)[0].codeReference).toEqual({ filePath: 'src/main/java/Example.java', line: 1, lineEnd: 3 });
    });

    it('should not show a code reference for a graded feedback suggestion that refers to line 0', () => {
        const feedback: Feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: `${FEEDBACK_SUGGESTION_IDENTIFIER}Review the class`,
            reference: 'file:src/main/java/Example.java_line:0',
        };

        expect(service.create([feedback], false)[0].codeReference).toBeUndefined();
    });

    it('should strip the adapted-suggestion prefix from a feedback suggestion title', () => {
        const feedback = {
            id: 1,
            type: FeedbackType.MANUAL,
            text: `${FEEDBACK_SUGGESTION_ADAPTED_IDENTIFIER}Missing null check`,
            detailText: 'Add a null check before dereferencing.',
            credits: 1,
        } as Feedback;

        const item = service.create([feedback], false)[0];

        expect(item.title).toBe('Missing null check');
    });

    it('should handle not executed tests', () => {
        const feedbacks: Feedback[] = [{ testCase: { testName: 'test1' }, type: FeedbackType.AUTOMATIC, credits: 0, detailText: 'Test was not executed.' }];

        const items = service.create(feedbacks, false);
        const groups = service.group(items, exercise) as FeedbackGroup[];

        expect(groups).toHaveLength(1);

        const wrongGroup = groups.find((group) => group.name === 'wrong');
        const feedbackInGroup = wrongGroup!.members[0].feedbackReference;
        expect(feedbackInGroup).toEqual(feedbacks[0]);
    });

    it('groups a test with a deduction and no explicit outcome as failed', () => {
        const feedback: Feedback = { testCase: { testName: 'test1' }, type: FeedbackType.AUTOMATIC, credits: -1 };
        const groups = service.group(service.create([feedback], true), exercise);
        expect(groups.map((group) => group.name)).toEqual(['wrong']);
    });

    it('should handle automatic feedback with missing positive attribute', () => {
        const feedbacks: Feedback[] = [{ testCase: { testName: 'test1' }, type: FeedbackType.AUTOMATIC, credits: 2 }];

        const items = service.create(feedbacks, false);
        const groups = service.group(items, exercise) as FeedbackGroup[];

        expect(groups).toHaveLength(1);

        const correctGroup = groups.find((group) => group.name === 'correct');
        const feedbackInGroup = correctGroup!.members[0].feedbackReference;
        expect(feedbackInGroup).toEqual(feedbacks[0]);
    });

    const createSCAFeedback = (): Feedback => {
        const scaIssue = {
            rule: 'rule',
            message: 'message',
            penalty: 10,
        };

        return {
            id: 1,
            type: FeedbackType.AUTOMATIC,
            text: STATIC_CODE_ANALYSIS_FEEDBACK_IDENTIFIER,
            detailText: JSON.stringify(scaIssue),
        };
    };
});
