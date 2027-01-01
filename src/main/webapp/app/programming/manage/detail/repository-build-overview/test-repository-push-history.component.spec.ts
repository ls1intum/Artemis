import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockPipe } from 'ng-mocks';
import { Subject, of, throwError } from 'rxjs';
import { TestRepositoryPushHistoryComponent } from './test-repository-push-history.component';
import { ProgrammingExerciseService } from 'app/programming/manage/services/programming-exercise.service';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

describe('TestRepositoryPushHistoryComponent', () => {
    let fixture: ComponentFixture<TestRepositoryPushHistoryComponent>;
    const history = vi.fn();
    const text = () => fixture.nativeElement.textContent as string;
    const entry = { id: 8, acceptedAt: '2026-10-25T10:00:00Z', origin: 'GIT', newSha: 'abcd12345abcd', actorLogin: 'instructor', branch: 'main' };

    async function click(id: string) {
        fixture.nativeElement.querySelector(`[data-testid="${id}"]`).click();
        await fixture.whenStable();
    }

    beforeEach(async () => {
        history.mockReset();
        TestBed.configureTestingModule({
            imports: [TestRepositoryPushHistoryComponent],
            providers: [{ provide: ProgrammingExerciseService, useValue: { getTestRepositoryPushes: history } }],
        }).overrideComponent(TestRepositoryPushHistoryComponent, {
            remove: { imports: [ArtemisTranslatePipe, ArtemisDatePipe] },
            add: { imports: [MockPipe(ArtemisTranslatePipe, (key) => key ?? ''), MockPipe(ArtemisDatePipe, (value) => String(value))] },
        });
        fixture = TestBed.createComponent(TestRepositoryPushHistoryComponent);
        fixture.componentRef.setInput('exerciseId', 12);
        await fixture.whenStable();
    });

    it('shows the verified checkout after the linked job expires', async () => {
        history.mockReturnValueOnce(of({ entries: [{ ...entry, builds: [{ id: 1, target: 'SOLUTION', checkedOutTestsCommitHash: 'fedcba9876' }] }] }));
        await click('toggle-tests-history');
        expect(text()).toContain('status.expired');
        expect(text()).toContain('fedcba98');
        expect(text()).not.toContain('unknown');
    });

    it('shows the verified job checkout even if the result belongs to another submission', async () => {
        const build = { id: 1, target: 'SOLUTION', status: 'SUCCESSFUL', attributionConflict: true, checkedOutTestsCommitHash: 'fedcba9876' };
        history.mockReturnValueOnce(of({ entries: [{ ...entry, builds: [build] }] }));
        await click('toggle-tests-history');
        expect(text()).toContain('conflict');
        expect(text()).toContain('fedcba98');
        expect(text()).not.toContain('failedTests');
    });

    it('shows a newer requested revision even without a result and compares the checkout with the request', async () => {
        history.mockReturnValueOnce(
            of({
                entries: [
                    {
                        ...entry,
                        origin: 'HYPERION',
                        builds: [
                            { id: 1, target: 'SOLUTION', buildJobId: 'build-1', status: 'ERROR', requestedTestsCommitHash: 'bbccdd1122' },
                            { id: 3, target: 'SOLUTION', buildJobId: 'build-2', status: 'ERROR', requestedTestsCommitHash: 'bbccdd1122' },
                            { id: 2, target: 'TEMPLATE', status: 'SUCCESSFUL', requestedTestsCommitHash: 'eeff001122', checkedOutTestsCommitHash: 'eeff001122' },
                        ],
                    },
                ],
            }),
        );
        await click('toggle-tests-history');
        expect(text()).toContain('abcd1234');
        expect(text()).toContain('build-1');
        expect(text()).toContain('build-2');
        expect(text()).toContain('bbccdd11');
        expect(text()).toContain('eeff0011');
        expect(text()).not.toContain('mismatch');
    });

    it('loads on demand and distinguishes historical evidence from checkout and submission conflicts', async () => {
        history
            .mockReturnValueOnce(
                of({
                    entries: [
                        {
                            ...entry,
                            builds: [
                                {
                                    id: 1,
                                    target: 'SOLUTION',
                                    status: 'SUCCESSFUL',
                                    resultSuccessful: false,
                                    requestedTestsCommitHash: entry.newSha,
                                    checkedOutTestsCommitHash: 'other12345',
                                    retryCount: 1,
                                },
                                { id: 2, target: 'TEMPLATE', status: 'BUILDING', attributionConflict: true },
                                { id: 4, target: 'TEMPLATE', dispatch: 'SKIPPED' },
                                { id: 5, target: 'SOLUTION', dispatch: 'REQUESTED', status: 'QUEUED' },
                                { id: 6, target: 'SOLUTION', dispatch: 'FAILED', status: 'QUEUED' },
                                { id: 7, target: 'SOLUTION', dispatch: 'REQUESTED', status: 'SUCCESSFUL' },
                                { id: 3, target: 'TEMPLATE' },
                            ],
                        },
                    ],
                    nextBeforeId: 8,
                }),
            )
            .mockReturnValueOnce(
                of({
                    entries: [
                        { ...entry, id: 7, origin: 'INFERRED' },
                        { ...entry, id: 6, origin: 'HISTORICAL' },
                    ],
                }),
            );
        expect(history).not.toHaveBeenCalled();
        await click('toggle-tests-history');
        expect(history).toHaveBeenCalledWith(12, undefined);
        for (const part of [
            'instructor',
            'main',
            'abcd1234',
            'SOLUTION',
            'TEMPLATE',
            'BUILDING',
            'failedTests',
            'other123',
            'retry',
            'mismatch',
            'conflict',
            'expired',
            'dispatch.SKIPPED',
            'dispatch.REQUESTED',
            'dispatch.FAILED',
            'status.SUCCESSFUL',
        ]) {
            expect(text()).toContain(part);
        }
        expect(text()).not.toContain('status.QUEUED');
        await click('older-tests-history');
        expect(history).toHaveBeenLastCalledWith(12, 8);
        expect(text()).toContain('INFERRED');
        expect(text()).toContain('HISTORICAL');
        expect(text()).toContain('historicalHint');
        expect(text()).toContain('noBuild');
        expect(text()).toContain('BUILDING');
        await click('toggle-tests-history');
        expect(text()).not.toContain('instructor');
    });

    it('recovers from errors and displays an empty response', async () => {
        history.mockReturnValueOnce(throwError(() => new Error())).mockReturnValueOnce(of({}));
        await click('toggle-tests-history');
        const status = fixture.nativeElement.querySelector('output') as HTMLOutputElement;
        expect(status?.textContent).toContain('error');
        await click('refresh-tests-history');
        expect(status?.textContent).toContain('empty');
        expect(text()).not.toContain('error');
    });

    it('discards delayed responses and closes the history when navigating to another exercise', async () => {
        const response = new Subject();
        history.mockReturnValueOnce(response).mockReturnValueOnce(of({}));
        await click('toggle-tests-history');
        expect(text()).toContain('loading');
        fixture.componentRef.setInput('exerciseId', 13);
        await fixture.whenStable();
        response.next({ entries: [entry] });
        expect(text()).not.toContain('instructor');
        await click('toggle-tests-history');
        expect(history).toHaveBeenLastCalledWith(13, undefined);
        expect(text()).toContain('empty');
    });
});
