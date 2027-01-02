import { OnDestroy, Service, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { BehaviorSubject, Observable, Subscription, of } from 'rxjs';
import { catchError, finalize, map, switchMap, tap } from 'rxjs/operators';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { ProgrammingExerciseTestCase, Visibility } from 'app/programming/shared/entities/programming-exercise-test-case.model';
import { StaticCodeAnalysisCategory } from 'app/programming/shared/entities/static-code-analysis-category.model';
import { ProgrammingExerciseGradingStatistics } from 'app/programming/shared/entities/programming-exercise-test-case-statistics.model';

export class ProgrammingExerciseTestCaseUpdate {
    constructor(
        public id?: number,
        public weight?: number,
        public bonusPoints?: number,
        public bonusMultiplier?: number,
        public visibility?: Visibility,
    ) {}

    static from(testCase: ProgrammingExerciseTestCase) {
        return new ProgrammingExerciseTestCaseUpdate(testCase.id, testCase.weight, testCase.bonusPoints, testCase.bonusMultiplier, testCase.visibility);
    }
}
export class StaticCodeAnalysisCategoryUpdate {
    constructor(
        public id?: number,
        public penalty?: number,
        public maxPenalty?: number,
        public state?: string,
    ) {}

    static from(category: StaticCodeAnalysisCategory) {
        return new StaticCodeAnalysisCategoryUpdate(category.id, category.penalty, category.maxPenalty, category.state);
    }
}

export interface IProgrammingExerciseGradingService {
    subscribeForTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[] | undefined>;
    refreshTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[] | undefined>;
    notifyTestCases(exerciseId: number, testCases: ProgrammingExerciseTestCase[]): void;
    updateTestCase(exerciseId: number, testCaseUpdates: ProgrammingExerciseTestCaseUpdate[]): Observable<ProgrammingExerciseTestCase[]>;
    resetTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[]>;
    getCodeAnalysisCategories(exerciseId: number): Observable<StaticCodeAnalysisCategory[]>;
    updateCodeAnalysisCategories(exerciseId: number, updates: StaticCodeAnalysisCategoryUpdate[]): Observable<StaticCodeAnalysisCategoryUpdate[]>;
    resetCategories(exerciseId: number): Observable<StaticCodeAnalysisCategory[]>;
    getGradingStatistics(exerciseId: number): Observable<ProgrammingExerciseGradingStatistics>;
    importCategoriesFromExercise(targetExerciseId: number, sourceExerciseId: number): Observable<StaticCodeAnalysisCategory[]>;
}

@Service()
export class ProgrammingExerciseGradingService implements IProgrammingExerciseGradingService, OnDestroy {
    private websocketService = inject(WebsocketService);
    private http = inject(HttpClient);

    public resourceUrl = 'api/programming/programming-exercises';

    private connections: { [exerciseId: string]: Subscription } = {};
    private subjects: { [exerciseId: string]: BehaviorSubject<ProgrammingExerciseTestCase[] | undefined> } = {};
    private testCases: Map<number, ProgrammingExerciseTestCase[]> = new Map();

    /**
     * On destroy unsubscribe all connections.
     */
    ngOnDestroy(): void {
        Object.values(this.connections).forEach((connection) => connection.unsubscribe());
    }

    /**
     * Subscribe to test case changes on the server.
     * Executes a REST request initially to get the current value, so that ideally no null value is emitted to the subscriber.
     *
     * If the result is an empty array, this will be translated into a null value.
     * This is done on purpose most likely this is an error as most programming exercises have at least one test case.
     *
     * If the test cases cannot be loaded, e.g. because the user may not see them, this emits undefined and does not subscribe to their topic.
     * The subscription of the topic is shared by the observers of the exercise and ends when the last of them unsubscribes.
     *
     * @param exerciseId
     */
    subscribeForTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[] | undefined> {
        const subject = this.subjects[exerciseId];
        if (subject) {
            return subject.pipe(finalize(() => this.releaseIfUnobserved(exerciseId)));
        }
        return this.getTestCases(exerciseId).pipe(
            map((testCases) => (testCases.length ? testCases : undefined)),
            switchMap((testCases: ProgrammingExerciseTestCase[] | undefined) => {
                if (testCases) {
                    this.testCases.set(exerciseId, testCases);
                }
                return this.initTestCaseSubscription(exerciseId, testCases);
            }),
            catchError(() => of(undefined)),
            finalize(() => this.releaseIfUnobserved(exerciseId)),
        );
    }

    /**
     * Ends the subscription of the test case topic of an exercise once nobody observes its test cases anymore. A page that is left must not keep the topic open:
     * the client repeats every open subscription on each reconnect. The loaded test cases are dropped as well, as nothing keeps them up to date anymore.
     *
     * @param exerciseId
     */
    private releaseIfUnobserved(exerciseId: number) {
        if (this.subjects[exerciseId]?.observed) {
            return;
        }
        this.connections[exerciseId]?.unsubscribe();
        delete this.connections[exerciseId];
        delete this.subjects[exerciseId];
        this.testCases.delete(exerciseId);
    }

    /** Read a single snapshot for review without seeding or notifying the live grading editor. */
    loadTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[]> {
        return this.http.get<ProgrammingExerciseTestCase[]>(`${this.resourceUrl}/${exerciseId}/test-cases`);
    }

    /** Reloads test cases from the server and updates the existing shared subscription. */
    refreshTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[] | undefined> {
        return this.loadTestCases(exerciseId).pipe(
            map((testCases) => (testCases.length ? testCases : undefined)),
            tap((testCases) => {
                if (testCases) {
                    this.testCases.set(exerciseId, testCases);
                } else {
                    this.testCases.delete(exerciseId);
                }
                this.subjects[exerciseId]?.next(testCases);
            }),
        );
    }

    /**
     * Send new values for the test cases of an exercise to all subscribers.
     * @param exerciseId
     * @param testCases
     */
    public notifyTestCases(exerciseId: number, testCases: ProgrammingExerciseTestCase[]): void {
        if (this.subjects[exerciseId]) {
            this.subjects[exerciseId].next(testCases);
        }
    }

    /**
     * Executes a REST request to the test case endpoint.
     * @param exerciseId
     */
    public getTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[]> {
        if (this.testCases.has(exerciseId)) {
            return of(this.testCases.get(exerciseId)!);
        }
        return this.loadTestCases(exerciseId).pipe(
            tap((testCases) => {
                this.testCases.set(exerciseId, testCases);
            }),
        );
    }

    /**
     * Update the weights with the provided values of the test cases.
     * Needs the exercise to verify permissions on the server.
     *
     * @param exerciseId
     * @param updates dto for updating test cases to avoid setting automatic parameters (e.g. active or testName)
     */
    public updateTestCase(exerciseId: number, updates: ProgrammingExerciseTestCaseUpdate[]): Observable<ProgrammingExerciseTestCase[]> {
        return this.http.patch<ProgrammingExerciseTestCase[]>(`${this.resourceUrl}/${exerciseId}/update-test-cases`, updates);
    }

    public getGradingStatistics(exerciseId: number): Observable<ProgrammingExerciseGradingStatistics> {
        return this.http.get<ProgrammingExerciseGradingStatistics>(`${this.resourceUrl}/${exerciseId}/grading/statistics`);
    }

    /**
     * Use with care: Resets all test cases of an exercise to their initial configuration
     * Set all test case weights to 1, all bonus multipliers to 1, all bonus points to 0 and visibility to always.
     *
     * @param exerciseId the id of the exercise to reset the test case weights of.
     */
    public resetTestCases(exerciseId: number): Observable<ProgrammingExerciseTestCase[]> {
        return this.http.patch<ProgrammingExerciseTestCase[]>(`${this.resourceUrl}/${exerciseId}/test-cases/reset`, {});
    }

    /**
     * Use with care: Re-evaluate the latest automatic results of all student participations.
     *
     * @param exerciseId
     */
    public reEvaluate(exerciseId: number): Observable<number> {
        return this.http.put<number>(`${this.resourceUrl}/${exerciseId}/grading/re-evaluate`, {});
    }

    /**
     * Set up the infrastructure for handling and reusing a new test case subscription.
     * @param exerciseId
     * @param initialValue
     */
    private initTestCaseSubscription(exerciseId: number, initialValue: ProgrammingExerciseTestCase[] | undefined) {
        const existingSubject = this.subjects[exerciseId];
        if (existingSubject) {
            // Another observer set up the subscription while the test cases were loading.
            return existingSubject;
        }
        const testCaseTopic = `/topic/programming-exercises/${exerciseId}/test-cases`;
        this.subjects[exerciseId] = new BehaviorSubject(initialValue);
        this.connections[exerciseId] = this.websocketService
            .subscribe<ProgrammingExerciseTestCase[]>(testCaseTopic)
            .pipe(
                map((testCases) => (testCases.length ? testCases : undefined)),
                tap((testCases) => {
                    if (testCases) {
                        this.testCases.set(exerciseId, testCases);
                    }
                    this.notifySubscribers(exerciseId, testCases);
                }),
            )
            .subscribe();
        return this.subjects[exerciseId];
    }

    /**
     * Notify the subscribers of the exercise specific test cases.
     * @param exerciseId
     * @param testCases
     */
    private notifySubscribers(exerciseId: number, testCases: ProgrammingExerciseTestCase[] | undefined) {
        this.subjects[exerciseId].next(testCases);
    }

    /**
     * Executes a REST request to the static code analysis endpoint.
     * @param exerciseId
     */
    public getCodeAnalysisCategories(exerciseId: number): Observable<StaticCodeAnalysisCategory[]> {
        return this.http.get<StaticCodeAnalysisCategory[]>(`${this.resourceUrl}/${exerciseId}/static-code-analysis-categories`);
    }

    /**
     * Update the fields with the provided values of the sca categories.
     * Needs the exercise to verify permissions on the server.
     *
     * @param exerciseId
     * @param updates dto for updating sca categories to avoid setting automatic parameters
     */
    public updateCodeAnalysisCategories(exerciseId: number, updates: StaticCodeAnalysisCategoryUpdate[]): Observable<StaticCodeAnalysisCategory[]> {
        return this.http.patch<StaticCodeAnalysisCategory[]>(`${this.resourceUrl}/${exerciseId}/static-code-analysis-categories`, updates);
    }

    /**
     * Restores the default static code analysis configuration for the given exercise.
     *
     * @param exerciseId
     */
    public resetCategories(exerciseId: number): Observable<StaticCodeAnalysisCategory[]> {
        return this.http.patch<StaticCodeAnalysisCategory[]>(`${this.resourceUrl}/${exerciseId}/static-code-analysis-categories/reset`, {});
    }

    /**
     * Imports an existing SCA configuration (defined in the sourceExercise) into the targetExercise
     * by comping all categories.
     * @param targetExerciseId The exercise to copy the categories in
     * @param sourceExerciseId The exercise from where to copy the categories
     * @return The new categories
     */
    public importCategoriesFromExercise(targetExerciseId: number, sourceExerciseId: number): Observable<StaticCodeAnalysisCategory[]> {
        const params = new HttpParams().set('sourceExerciseId', sourceExerciseId);
        return this.http.patch<StaticCodeAnalysisCategory[]>(`${this.resourceUrl}/${targetExerciseId}/static-code-analysis-categories/import`, {}, { params });
    }
}
