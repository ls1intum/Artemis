import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { tap } from 'rxjs/operators';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { ProgrammingExerciseGradingService } from 'app/programming/manage/services/programming-exercise-grading.service';
import { MockHttpService } from 'test/helpers/mocks/service/mock-http.service';
import { ProgrammingExerciseTestCase } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { Result } from 'app/exercise/shared/entities/result/result.model';
import { HttpClient } from '@angular/common/http';

describe('ProgrammingExerciseGradingService', () => {
    let websocketService: WebsocketService;
    let httpService: HttpClient;
    let exercise1TestCaseSubject: Subject<Result>;
    let exercise2TestCaseSubject: Subject<Result>;
    let subscribeStub: ReturnType<typeof vi.spyOn>;
    let getStub: ReturnType<typeof vi.spyOn>;

    let gradingService: ProgrammingExerciseGradingService;

    const exercise1 = { id: 1 };
    const exercise2 = { id: 2 };

    const testCases1 = [
        { testName: 'testBubbleSort', active: true },
        { testName: 'testMergeSort', active: true },
        { testName: 'otherTest', active: false },
    ] as ProgrammingExerciseTestCase[];
    const testCases2 = [
        { testName: 'testBubbleSort', active: false },
        { testName: 'testMergeSort', active: true },
        { testName: 'otherTest', active: true },
    ] as ProgrammingExerciseTestCase[];

    const exercise1Topic = `/topic/programming-exercises/${exercise1.id}/test-cases`;
    const exercise2Topic = `/topic/programming-exercises/${exercise2.id}/test-cases`;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [
                { provide: HttpClient, useClass: MockHttpService },
                { provide: WebsocketService, useClass: MockWebsocketService },
            ],
        }).compileComponents();

        websocketService = TestBed.inject(WebsocketService);
        httpService = TestBed.inject(HttpClient);
        gradingService = TestBed.inject(ProgrammingExerciseGradingService);

        subscribeStub = vi.spyOn(websocketService, 'subscribe');
        getStub = vi.spyOn(httpService, 'get');

        exercise1TestCaseSubject = new Subject();
        exercise2TestCaseSubject = new Subject();
        subscribeStub.mockImplementation((arg1: string) => {
            switch (arg1) {
                case exercise1Topic:
                    return exercise1TestCaseSubject.asObservable();
                case exercise2Topic:
                    return exercise2TestCaseSubject.asObservable();
            }
            return new Subject().asObservable();
        });
        getStub.mockImplementation((arg1: string) => {
            switch (arg1) {
                case `${gradingService.resourceUrl}/${exercise1.id}/test-cases`:
                    return of(testCases1);
                case `${gradingService.resourceUrl}/${exercise2.id}/test-cases`:
                    return of(testCases2);
            }
            return undefined;
        });
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('does not seed a later grading session with a snapshot from exercise review', () => {
        gradingService.loadTestCases(exercise1.id).subscribe();
        expect(subscribeStub).not.toHaveBeenCalled();
        const subscription = gradingService.subscribeForTestCases(exercise1.id).subscribe();
        expect(getStub).toHaveBeenCalledTimes(2);
        subscription.unsubscribe();
    });

    it('should fetch the test cases via REST call if there is nothing stored yet for a given exercise', () => {
        let testCasesExercise1;
        let testCasesExercise2;

        gradingService
            .subscribeForTestCases(exercise1.id)
            .pipe(tap((newTestCases) => (testCasesExercise1 = newTestCases)))
            .subscribe();

        expect(getStub).toHaveBeenCalledOnce();
        expect(testCasesExercise1).toEqual(testCases1);
        expect(testCasesExercise2).toBeUndefined();

        gradingService
            .subscribeForTestCases(exercise2.id)
            .pipe(tap((newTestCases) => (testCasesExercise2 = newTestCases)))
            .subscribe();

        expect(getStub).toHaveBeenCalledTimes(2);
        expect(testCasesExercise1).toEqual(testCases1);
        expect(testCasesExercise2).toEqual(testCases2);
    });

    it('should reuse the same subject when there already is a connection established and not call the REST endpoint', () => {
        let testCasesExercise1;
        // Subscriber 1.
        gradingService
            .subscribeForTestCases(exercise1.id)
            .pipe(tap((newTestCases) => (testCasesExercise1 = newTestCases)))
            .subscribe();
        // Subscriber 2.
        gradingService
            .subscribeForTestCases(exercise1.id)
            .pipe(tap((newTestCases) => (testCasesExercise1 = newTestCases)))
            .subscribe();

        expect(getStub).toHaveBeenCalledOnce();
        expect(testCasesExercise1).toEqual(testCases1);
    });

    it('should notify subscribers on new test case value', () => {
        const newTestCasesOracle = testCases1.map((testCase) => ({ ...testCase, weight: 30 }));
        let testCasesExercise1Subscriber1;
        let testCasesExercise1Subscriber2;
        // Subscriber 1.
        gradingService
            .subscribeForTestCases(exercise1.id)
            .pipe(tap((newTestCases) => (testCasesExercise1Subscriber1 = newTestCases)))
            .subscribe();
        // Subscriber 2.
        gradingService
            .subscribeForTestCases(exercise1.id)
            .pipe(tap((newTestCases) => (testCasesExercise1Subscriber2 = newTestCases)))
            .subscribe();

        expect(testCasesExercise1Subscriber1).toEqual(testCases1);
        expect(testCasesExercise1Subscriber2).toEqual(testCases1);

        gradingService.notifyTestCases(exercise1.id, newTestCasesOracle);

        expect(testCasesExercise1Subscriber1).toEqual(newTestCasesOracle);
        expect(testCasesExercise1Subscriber2).toEqual(newTestCasesOracle);
    });

    it('should bypass the cache and publish freshly reloaded test cases', () => {
        let currentTestCases: ProgrammingExerciseTestCase[] | undefined;
        gradingService.subscribeForTestCases(exercise1.id).subscribe((testCases) => (currentTestCases = testCases));
        const generatedTestCases = [{ testName: 'generatedTest', active: true }] as ProgrammingExerciseTestCase[];
        getStub.mockReturnValueOnce(of(generatedTestCases));

        gradingService.refreshTestCases(exercise1.id).subscribe();

        expect(getStub).toHaveBeenCalledTimes(2);
        expect(currentTestCases).toEqual(generatedTestCases);
        gradingService.getTestCases(exercise1.id).subscribe((testCases) => expect(testCases).toEqual(generatedTestCases));
        expect(getStub).toHaveBeenCalledTimes(2);
    });

    it('should reuse locally saved test cases if they exist and not send two rest requests', () => {
        gradingService.getTestCases(exercise1.id).subscribe();
        gradingService.getTestCases(exercise1.id).subscribe();

        expect(getStub).toHaveBeenCalledOnce();
    });

    it('should not subscribe to the test cases of an exercise whose test cases cannot be loaded', () => {
        getStub.mockReturnValue(throwError(() => new Error('403')));
        let testCases: ProgrammingExerciseTestCase[] | undefined = testCases1;

        gradingService.subscribeForTestCases(exercise1.id).subscribe((value) => (testCases = value));

        expect(testCases).toBeUndefined();
        expect(subscribeStub).not.toHaveBeenCalled();
    });

    it('should close the connection when the last observer of the test cases leaves', () => {
        const first = gradingService.subscribeForTestCases(exercise1.id).subscribe();
        const second = gradingService.subscribeForTestCases(exercise1.id).subscribe();

        first.unsubscribe();
        // the other observer still needs the test cases
        expect(exercise1TestCaseSubject.observed).toBe(true);

        second.unsubscribe();
        expect(exercise1TestCaseSubject.observed).toBe(false);

        // a later observer loads the test cases again, as nothing kept them up to date in between
        gradingService.subscribeForTestCases(exercise1.id).subscribe();
        expect(getStub).toHaveBeenCalledTimes(2);
        expect(exercise1TestCaseSubject.observed).toBe(true);
    });
});
