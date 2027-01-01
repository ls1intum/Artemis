import { Observable, of, switchMap } from 'rxjs';
import { map } from 'rxjs/operators';
import { DestroyRef, Service, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiDialogService } from '@tumaet/ui-angular/dialog';
import dayjs from 'dayjs/esm';
import { ConfirmAutofocusModalResult, openConfirmAutofocusDialog } from 'app/shared-ui/components/confirm-autofocus-modal/confirm-autofocus-modal.component';
import { convertDateFromClient } from 'app/foundation/util/date.utils';

interface ReopenResult {
    repositories: number;
}

/**
 * Repositories of a finished course or exercise are archived as ZIP files and are read-only. Moving a date into the future makes them writable again, so they must be
 * reopened before the new date is saved. Every method resolves to true when the date may be saved: nothing was archived, or the instructor confirmed and the repositories
 * are live again. It resolves to false when the instructor declined.
 *
 * Every method takes the DestroyRef of the page that saves the date. The prompt belongs to that page: it is not opened once the page is gone and is closed with it, and
 * the method resolves to false as if the instructor had declined, so the date is not saved either. Once the instructor confirmed, the repositories are restored and the
 * method resolves to true even if the page is gone by then, so that restored repositories and the saved date stay consistent.
 */
@Service()
export class RepositoryReopenService {
    private readonly http = inject(HttpClient);
    private readonly dialogService = inject(TumAetUiDialogService);
    private readonly translateService = inject(TranslateService);

    /**
     * Prepares a new end date of a course.
     * @param courseId the course
     * @param newDate the new end date
     * @param owner the page that saves the date
     */
    prepareCourseEnd(courseId: number, newDate: dayjs.Dayjs | undefined, owner: DestroyRef): Observable<boolean> {
        return this.prepare(`api/programming/courses/${courseId}/repository-archive/reopen`, (dryRun) => ({ newDate: convertDateFromClient(newDate), dryRun }), owner);
    }

    /**
     * Prepares a new due date of a programming exercise.
     * @param exerciseId the exercise
     * @param newDate the new due date, undefined if the exercise shall have none
     * @param owner the page that saves the date
     */
    prepareExerciseDueDate(exerciseId: number, newDate: dayjs.Dayjs | undefined, owner: DestroyRef): Observable<boolean> {
        return this.prepare(
            `api/programming/programming-exercises/${exerciseId}/repository-archive/reopen`,
            (dryRun) => ({ newDate: convertDateFromClient(newDate), dryRun }),
            owner,
        );
    }

    /**
     * Prepares a new individual due date of one participation in a programming exercise.
     * @param exerciseId the exercise
     * @param participationId the participation
     * @param dueDate the new individual due date, undefined if the participation shall have none
     * @param owner the page that saves the date
     */
    prepareIndividualDueDate(exerciseId: number, participationId: number, dueDate: dayjs.Dayjs | undefined, owner: DestroyRef): Observable<boolean> {
        return this.prepare(
            `api/programming/programming-exercises/${exerciseId}/repository-archive/reopen-individual`,
            (dryRun) => ({
                changes: [{ participationId, dueDate: convertDateFromClient(dueDate) }],
                dryRun,
            }),
            owner,
        );
    }

    /** Asks the server how many repositories are affected and reopens them if the instructor agrees. */
    private prepare(url: string, body: (dryRun: boolean) => object, owner: DestroyRef): Observable<boolean> {
        return this.http.post<ReopenResult>(url, body(true)).pipe(
            switchMap(({ repositories }) => {
                if (repositories === 0) {
                    return of(true);
                }
                if (owner.destroyed) {
                    // The instructor left the page while the server counted, the prompt would open on another page
                    return of(false);
                }
                return this.confirm(repositories, owner).pipe(
                    switchMap((confirmed) => (confirmed ? this.http.post<ReopenResult>(url, body(false)).pipe(map(() => true)) : of(false))),
                );
            }),
        );
    }

    private confirm(repositories: number, owner: DestroyRef): Observable<boolean> {
        const dialogRef = openConfirmAutofocusDialog(this.dialogService, {
            title: 'artemisApp.repository.reopen.title',
            text: this.translateService.instant(repositories === 1 ? 'artemisApp.repository.reopen.single' : 'artemisApp.repository.reopen.text', { repositories }),
        });
        return new Observable<boolean>((subscriber) => {
            const subscription = dialogRef.onClose.subscribe((result: ConfirmAutofocusModalResult | undefined) => {
                subscriber.next(!!result?.confirmed);
                subscriber.complete();
            });
            // Closing the prompt with the page counts as declining
            const stopClosingWithOwner = owner.onDestroy(() => dialogRef.close());
            return () => {
                stopClosingWithOwner();
                subscription.unsubscribe();
            };
        });
    }
}
