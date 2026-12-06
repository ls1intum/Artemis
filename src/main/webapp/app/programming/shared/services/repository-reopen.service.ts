import { Observable, of, switchMap } from 'rxjs';
import { map } from 'rxjs/operators';
import { Service, inject } from '@angular/core';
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
     */
    prepareCourseEnd(courseId: number, newDate: dayjs.Dayjs | undefined): Observable<boolean> {
        return this.prepare(`api/programming/courses/${courseId}/repository-archive/reopen`, (dryRun) => ({ newDate: convertDateFromClient(newDate), dryRun }));
    }

    /**
     * Prepares a new due date of a programming exercise.
     * @param exerciseId the exercise
     * @param newDate the new due date, undefined if the exercise shall have none
     */
    prepareExerciseDueDate(exerciseId: number, newDate: dayjs.Dayjs | undefined): Observable<boolean> {
        return this.prepare(`api/programming/programming-exercises/${exerciseId}/repository-archive/reopen`, (dryRun) => ({ newDate: convertDateFromClient(newDate), dryRun }));
    }

    /**
     * Prepares a new individual due date of one participation in a programming exercise.
     * @param exerciseId the exercise
     * @param participationId the participation
     * @param dueDate the new individual due date, undefined if the participation shall have none
     */
    prepareIndividualDueDate(exerciseId: number, participationId: number, dueDate: dayjs.Dayjs | undefined): Observable<boolean> {
        return this.prepare(`api/programming/programming-exercises/${exerciseId}/repository-archive/reopen-individual`, (dryRun) => ({
            changes: [{ participationId, dueDate: convertDateFromClient(dueDate) }],
            dryRun,
        }));
    }

    /** Asks the server how many repositories are affected and reopens them if the instructor agrees. */
    private prepare(url: string, body: (dryRun: boolean) => object): Observable<boolean> {
        return this.http.post<ReopenResult>(url, body(true)).pipe(
            switchMap(({ repositories }) => {
                if (repositories === 0) {
                    return of(true);
                }
                return this.confirm(repositories).pipe(switchMap((confirmed) => (confirmed ? this.http.post<ReopenResult>(url, body(false)).pipe(map(() => true)) : of(false))));
            }),
        );
    }

    private confirm(repositories: number): Observable<boolean> {
        const dialogRef = openConfirmAutofocusDialog(this.dialogService, {
            title: 'artemisApp.repository.reopen.title',
            text: this.translateService.instant('artemisApp.repository.reopen.text', { repositories }),
        });
        return new Observable<boolean>((subscriber) => {
            const subscription = dialogRef.onClose.subscribe((result: ConfirmAutofocusModalResult | undefined) => {
                subscriber.next(!!result?.confirmed);
                subscriber.complete();
            });
            return () => subscription.unsubscribe();
        });
    }
}
