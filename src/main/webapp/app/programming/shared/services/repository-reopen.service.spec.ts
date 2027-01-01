import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DestroyRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Subject } from 'rxjs';
import dayjs from 'dayjs/esm';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import { RepositoryReopenService } from 'app/programming/shared/services/repository-reopen.service';

describe('RepositoryReopenService', () => {
    const url = 'api/programming/programming-exercises/7/repository-archive/reopen';
    const newDate = dayjs('2030-01-01T10:00:00Z');

    let service: RepositoryReopenService;
    let http: HttpTestingController;
    let dialogClosed: Subject<{ confirmed: boolean } | undefined>;
    let openDialog: ReturnType<typeof vi.fn>;
    let closeDialog: ReturnType<typeof vi.fn>;
    let owner: DestroyRef;
    let destroyOwner: () => void;

    beforeEach(() => {
        dialogClosed = new Subject();
        closeDialog = vi.fn(() => dialogClosed.next(undefined));
        openDialog = vi.fn().mockReturnValue({ onClose: dialogClosed, close: closeDialog });
        // The page that saves the date, with the two members of a DestroyRef that the service uses
        let destroyed = false;
        const callbacks = new Set<() => void>();
        owner = {
            get destroyed() {
                return destroyed;
            },
            onDestroy: (callback: () => void) => {
                callbacks.add(callback);
                return () => callbacks.delete(callback);
            },
        } as DestroyRef;
        destroyOwner = () => {
            destroyed = true;
            callbacks.forEach((callback) => callback());
        };
        TestBed.configureTestingModule({
            providers: [
                provideHttpClient(),
                provideHttpClientTesting(),
                { provide: TumAetUiDialogService, useValue: { open: openDialog } },
                { provide: TranslateService, useValue: { instant: (key: string) => key } },
            ],
        });
        service = TestBed.inject(RepositoryReopenService);
        http = TestBed.inject(HttpTestingController);
    });

    afterEach(() => {
        http.verify();
    });

    it('should allow saving without a dialog when no repository is archived', () => {
        let ready: boolean | undefined;
        service.prepareExerciseDueDate(7, newDate, owner).subscribe((value) => (ready = value));

        const dryRun = http.expectOne(url);
        expect(dryRun.request.body).toEqual({ newDate: newDate.toJSON(), dryRun: true });
        dryRun.flush({ repositories: 0 });

        expect(ready).toBe(true);
        expect(openDialog).not.toHaveBeenCalled();
    });

    it.each([
        [1, 'artemisApp.repository.reopen.single'],
        [2, 'artemisApp.repository.reopen.text'],
    ] as const)('uses the correct prompt for %i archived repositories', (repositories, text) => {
        service.prepareExerciseDueDate(7, newDate, owner).subscribe();
        http.expectOne(url).flush({ repositories });
        expect(openDialog.mock.calls[0][1].data.text).toBe(text);
        dialogClosed.next({ confirmed: false });
    });

    it('should restore the repositories after the instructor confirmed', () => {
        let ready: boolean | undefined;
        service.prepareExerciseDueDate(7, newDate, owner).subscribe((value) => (ready = value));
        http.expectOne(url).flush({ repositories: 3 });

        expect(openDialog).toHaveBeenCalledOnce();
        expect(ready).toBeUndefined();
        dialogClosed.next({ confirmed: true });

        const reopen = http.expectOne(url);
        expect(reopen.request.body).toEqual({ newDate: newDate.toJSON(), dryRun: false });
        reopen.flush({ repositories: 3 });
        expect(ready).toBe(true);
    });

    it('should not restore anything when the instructor declined', () => {
        let ready: boolean | undefined;
        service.prepareExerciseDueDate(7, newDate, owner).subscribe((value) => (ready = value));
        http.expectOne(url).flush({ repositories: 3 });

        dialogClosed.next(undefined);

        expect(ready).toBe(false);
    });

    it('should not open the prompt when the page is gone before the server answered', () => {
        let ready: boolean | undefined;
        service.prepareExerciseDueDate(7, newDate, owner).subscribe((value) => (ready = value));
        destroyOwner();
        http.expectOne(url).flush({ repositories: 3 });

        expect(openDialog).not.toHaveBeenCalled();
        expect(ready).toBe(false);
    });

    it('should close the prompt with the page and restore nothing', () => {
        let ready: boolean | undefined;
        service.prepareExerciseDueDate(7, newDate, owner).subscribe((value) => (ready = value));
        http.expectOne(url).flush({ repositories: 3 });

        destroyOwner();

        expect(closeDialog).toHaveBeenCalledOnce();
        expect(ready).toBe(false);
    });

    it('should finish restoring the repositories when the page is gone after the instructor confirmed', () => {
        let ready: boolean | undefined;
        service.prepareExerciseDueDate(7, newDate, owner).subscribe((value) => (ready = value));
        http.expectOne(url).flush({ repositories: 3 });
        dialogClosed.next({ confirmed: true });

        destroyOwner();
        http.expectOne(url).flush({ repositories: 3 });

        expect(closeDialog).not.toHaveBeenCalled();
        expect(ready).toBe(true);
    });

    it('should send the end date of a course to the course endpoint', () => {
        service.prepareCourseEnd(5, newDate, owner).subscribe();

        const request = http.expectOne('api/programming/courses/5/repository-archive/reopen');
        expect(request.request.body).toEqual({ newDate: newDate.toJSON(), dryRun: true });
        request.flush({ repositories: 0 });
    });

    it('should send an individual due date as a change of one participation', () => {
        service.prepareIndividualDueDate(7, 42, newDate, owner).subscribe();

        const request = http.expectOne('api/programming/programming-exercises/7/repository-archive/reopen-individual');
        expect(request.request.body).toEqual({ changes: [{ participationId: 42, dueDate: newDate.toJSON() }], dryRun: true });
        request.flush({ repositories: 0 });
    });
});
