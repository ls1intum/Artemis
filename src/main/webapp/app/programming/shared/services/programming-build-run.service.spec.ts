import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { TestBed } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { BuildRunState, ProgrammingBuildRunService } from 'app/programming/shared/services/programming-build-run.service';
import { WebsocketService } from 'app/foundation/service/websocket.service';
import { MockWebsocketService } from 'test/helpers/mocks/service/mock-websocket.service';

describe('ProgrammingBuildRunService', () => {
    const exerciseId = 7;
    const buildRunTopic = `/topic/programming-exercises/${exerciseId}/all-builds-triggered`;

    let buildRunService: ProgrammingBuildRunService;
    let buildRunSubject: Subject<BuildRunState>;
    let subscribeSpy: ReturnType<typeof vi.spyOn>;

    beforeEach(() => {
        TestBed.configureTestingModule({ providers: [{ provide: WebsocketService, useClass: MockWebsocketService }] });
        buildRunService = TestBed.inject(ProgrammingBuildRunService);
        buildRunSubject = new Subject<BuildRunState>();
        subscribeSpy = vi.spyOn(TestBed.inject(WebsocketService), 'subscribe').mockImplementation((topic: string) => (topic === buildRunTopic ? buildRunSubject : new Subject()));
    });

    afterEach(() => {
        vi.restoreAllMocks();
    });

    it('should share one subscription of the topic between the observers of an exercise', () => {
        const states: BuildRunState[] = [];
        const first = buildRunService.getBuildRunUpdates(exerciseId).subscribe((state) => states.push(state));
        const second = buildRunService.getBuildRunUpdates(exerciseId).subscribe((state) => states.push(state));

        buildRunSubject.next(BuildRunState.COMPLETED);

        expect(subscribeSpy).toHaveBeenCalledOnce();
        expect(states).toEqual([BuildRunState.COMPLETED, BuildRunState.COMPLETED]);
        first.unsubscribe();
        second.unsubscribe();
    });

    it('should close the topic when the last observer of an exercise leaves', () => {
        const first = buildRunService.getBuildRunUpdates(exerciseId).subscribe();
        const second = buildRunService.getBuildRunUpdates(exerciseId).subscribe();

        first.unsubscribe();
        // the other observer still needs the topic
        expect(buildRunSubject.observed).toBe(true);

        second.unsubscribe();
        expect(buildRunSubject.observed).toBe(false);

        // a later observer opens the topic again
        buildRunService.getBuildRunUpdates(exerciseId).subscribe();
        expect(subscribeSpy).toHaveBeenCalledTimes(2);
        expect(buildRunSubject.observed).toBe(true);
    });
});
