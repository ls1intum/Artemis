import { ChangeDetectionStrategy, Component, OnInit, TrackByFunction, computed, inject, signal, viewChild } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { HttpErrorResponse } from '@angular/common/http';
import { Subject } from 'rxjs';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { TranslateService } from '@ngx-translate/core';
import { TumAetUiButtonComponent } from '@tumaet/ui-angular/button';
import { CellTemplateRef, ColumnDef, TumAetUiTableComponent, TumAetUiTableQueryEvent } from '@tumaet/ui-angular/table';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { AlertService } from 'app/foundation/service/alert.service';
import { onError } from 'app/foundation/util/global.utils';
import { ActionType, DeleteDialogData } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { DeleteDialogService } from 'app/shared-ui/delete-dialog/service/delete-dialog.service';
import { ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { RouterLink } from '@angular/router';
import { RepositoryType } from 'app/programming/shared/code-editor/model/code-editor.model';
import { GitTokenOverviewService } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.service';
import { GitTokenOverview, GitTokenType } from 'app/account/user/settings/credentials/git-token-overview/git-token-overview.model';

const TYPE_LABEL_KEY_PREFIX = 'artemisApp.userSettings.gitTokenOverview.type.';

/**
 * User-settings page listing the git tokens the current user owns (student and staff git tokens) and letting them revoke individual tokens.
 * The token secret is never shown here — only display metadata (course, exercise, a short repository type and the repository URI). Revoking a token simply lets the next
 * clone-dialog visit re-mint a fresh one. The list is small, so it is loaded in full and the tumaet-ui table paginates, sorts, and filters it client-side.
 */
@Component({
    selector: 'jhi-git-token-overview',
    templateUrl: './git-token-overview.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [TumAetUiTableComponent, TumAetUiButtonComponent, TranslateDirective, ArtemisTranslatePipe, RouterLink],
})
export class GitTokenOverviewComponent implements OnInit {
    private readonly accountService = inject(AccountService);
    private readonly service = inject(GitTokenOverviewService);
    private readonly alertService = inject(AlertService);
    private readonly deleteDialogService = inject(DeleteDialogService);
    private readonly translateService = inject(TranslateService);

    private readonly allTokens = signal<GitTokenOverview[]>([]);
    protected readonly gitAuthenticationGuideUrl = computed(() => {
        const guide = this.accountService.isAtLeastTutor() ? 'instructor/integrations' : 'student/tools-reference';
        return `https://docs.artemis.tum.de/${guide}/integrated-code-lifecycle`;
    });

    protected readonly rows = signal<GitTokenOverview[]>([]);
    protected readonly totalCount = signal(0);
    protected readonly isLoading = signal(false);

    protected readonly courseColumnTemplate = viewChild<CellTemplateRef<GitTokenOverview>>('courseColumn');
    protected readonly exerciseColumnTemplate = viewChild<CellTemplateRef<GitTokenOverview>>('exerciseColumn');
    protected readonly typeColumnTemplate = viewChild<CellTemplateRef<GitTokenOverview>>('typeColumn');
    protected readonly repositoryColumnTemplate = viewChild<CellTemplateRef<GitTokenOverview>>('repositoryColumn');

    // Columns drop out as the screen narrows so the table always fits and the revoke action stays on-screen (no horizontal scrolling needed): the wide repository URI only shows on
    // very wide screens (2xl) where there is room for all columns, the course hides below md, and the exercise and type — enough to identify and revoke a token — are always shown.
    // The repository column gets a width floor so, when shown, the URI claims space and renders in ~2 lines instead of being starved by the other columns.
    protected readonly columns = computed<ColumnDef<GitTokenOverview>[]>(() => [
        { field: 'courseTitle', headerKey: 'artemisApp.userSettings.gitTokenOverview.table.course', sort: true, hideBelow: 'md', templateRef: this.courseColumnTemplate() },
        { field: 'exerciseTitle', headerKey: 'artemisApp.userSettings.gitTokenOverview.table.exercise', sort: true, templateRef: this.exerciseColumnTemplate() },
        { headerKey: 'artemisApp.userSettings.gitTokenOverview.table.type', templateRef: this.typeColumnTemplate() },
        { headerKey: 'artemisApp.userSettings.gitTokenOverview.table.repository', hideBelow: '2xl', width: '20rem', templateRef: this.repositoryColumnTemplate() },
    ]);

    // Row identity (type + id, since ids are only unique within a token table) so the table reuses row DOM across reloads.
    protected readonly trackByToken: TrackByFunction<GitTokenOverview> = (_, token) => `${token.tokenType}-${token.id}`;

    private readonly dialogErrorSource = new Subject<string>();
    protected readonly dialogError$ = this.dialogErrorSource.asObservable();

    protected readonly faTrash = faTrash;
    protected readonly GitTokenType = GitTokenType;
    protected readonly RepositoryType = RepositoryType;

    private lastQuery: TumAetUiTableQueryEvent = { pageIndex: 0, pageSize: 20 };

    ngOnInit(): void {
        this.loadTokens();
    }

    /**
     * Loads the current user's git tokens from the server and applies the current query (page, sort, search) to them.
     */
    loadTokens(): void {
        this.isLoading.set(true);
        this.service.getTokens().subscribe({
            next: (tokens) => {
                this.allTokens.set(tokens);
                this.applyQuery(this.lastQuery);
                this.isLoading.set(false);
            },
            error: (error: HttpErrorResponse) => {
                this.allTokens.set([]);
                this.applyQuery(this.lastQuery);
                this.isLoading.set(false);
                onError(this.alertService, error);
            },
        });
    }

    /**
     * The tumaet-ui table emits this whenever its page, sort, or search term changes (and once after first render). Because the full token list is held in memory, the query is
     * applied client-side.
     */
    onDataRequest(event: TumAetUiTableQueryEvent): void {
        this.lastQuery = event;
        this.applyQuery(event);
    }

    /**
     * Filters (by search term), sorts, and paginates the full in-memory token list according to the given table query, updating the displayed rows and the total count.
     *
     * @param event the current table query (page, page size, optional sort and search term)
     */
    private applyQuery(event: TumAetUiTableQueryEvent): void {
        let filtered = this.allTokens();
        const term = event.searchTerm?.toLowerCase();
        if (term) {
            filtered = filtered.filter((token) => this.searchHaystack(token).includes(term));
        }
        const sorted = [...filtered];
        const sortField = event.sort?.field;
        if (sortField === 'courseTitle' || sortField === 'exerciseTitle') {
            const direction = event.sort!.direction === 'asc' ? 1 : -1;
            sorted.sort((a, b) => (a[sortField] ?? '').localeCompare(b[sortField] ?? '') * direction);
        }
        this.totalCount.set(sorted.length);
        const from = event.pageIndex * event.pageSize;
        this.rows.set(sorted.slice(from, from + event.pageSize));
    }

    /**
     * The lowercased, searchable text of a token: its course, exercise, student login, repository URI and (translated) short repository-type label. Used for the client-side
     * global search so the user can filter by any of the columns, including the repository type and URI.
     *
     * @param token the token to build the search text for
     */
    private searchHaystack(token: GitTokenOverview): string {
        return [token.courseTitle, token.exerciseTitle, token.studentLogin, token.repositoryUri, this.translateService.instant(this.tokenTypeLabelKey(token))]
            .filter(Boolean)
            .join(' ')
            .toLowerCase();
    }

    /**
     * The i18n key of the short label describing a staff git token's repository type (e.g. "Template", "Assignment") or a student git token.
     *
     * @param token the token to label
     */
    protected tokenTypeLabelKey(token: GitTokenOverview): string {
        if (token.tokenType === GitTokenType.STUDENT) {
            return `${TYPE_LABEL_KEY_PREFIX}student`;
        }
        switch (token.repositoryType) {
            case RepositoryType.TEMPLATE:
                return `${TYPE_LABEL_KEY_PREFIX}template`;
            case RepositoryType.SOLUTION:
                return `${TYPE_LABEL_KEY_PREFIX}solution`;
            case RepositoryType.TESTS:
                return `${TYPE_LABEL_KEY_PREFIX}tests`;
            case RepositoryType.AUXILIARY:
                return `${TYPE_LABEL_KEY_PREFIX}auxiliary`;
            case RepositoryType.USER:
                return `${TYPE_LABEL_KEY_PREFIX}assignment`;
            default:
                return `${TYPE_LABEL_KEY_PREFIX}repository`;
        }
    }

    /**
     * The router link to the token's course, or {@code undefined} if the course is unknown. Student git tokens belong to the current user (who may be a student without
     * course-management access), so they link to the student-facing course page; staff git tokens link to course management.
     *
     * @param token the token whose course to link to
     */
    protected courseLink(token: GitTokenOverview): (string | number)[] | undefined {
        if (!token.courseId) {
            return undefined;
        }
        return token.tokenType === GitTokenType.STUDENT ? ['/courses', token.courseId] : ['/course-management', token.courseId];
    }

    /**
     * The router link to the token's exercise, or {@code undefined} if it cannot be built. The target depends on the token kind so it never points a user at a page they cannot open:
     * student git tokens use the student-facing routes, while staff git tokens use the course-management routes.
     * Exam exercises are routed through their exam (and, for staff, exercise group).
     *
     * @param token the token whose exercise to link to
     */
    protected exerciseLink(token: GitTokenOverview): (string | number)[] | undefined {
        if (!token.courseId || !token.exerciseId) {
            return undefined;
        }
        if (token.tokenType === GitTokenType.STUDENT) {
            // Student-facing routes: exam exercises are reached through the exam, regular exercises through the exercise page.
            return token.examId ? ['/courses', token.courseId, 'exams', token.examId] : ['/courses', token.courseId, 'exercises', token.exerciseId];
        }
        // Staff git token: course-management routes (staff have access there).
        return token.examId && token.exerciseGroupId
            ? ['/course-management', token.courseId, 'exams', token.examId, 'exercise-groups', token.exerciseGroupId, 'programming-exercises', token.exerciseId]
            : ['/course-management', token.courseId, 'programming-exercises', token.exerciseId];
    }

    /**
     * Opens the confirmation dialog for revoking the given token. Confirming triggers {@link revokeToken}; the shared delete dialog surfaces any server error via {@link dialogError$}.
     *
     * @param token the token the user wants to revoke
     */
    protected openRevokeDialog(token: GitTokenOverview): void {
        const deleteDialogData: DeleteDialogData = {
            requireConfirmationOnlyForAdditionalChecks: false,
            deleteQuestion: 'artemisApp.userSettings.gitTokenOverview.revoke.question',
            translateValues: {},
            actionType: ActionType.Delete,
            buttonType: ButtonType.ERROR,
            delete: () => this.revokeToken(token),
            dialogError: this.dialogError$,
        };
        this.deleteDialogService.openDeleteDialog(deleteDialogData, true);
    }

    /**
     * Revokes the given token, removes it from the list on success, and reports the outcome. The next clone-dialog visit re-mints a fresh token for that repository.
     *
     * @param token the token to revoke
     */
    revokeToken(token: GitTokenOverview): void {
        this.service.revokeToken(token.tokenType, token.id).subscribe({
            next: () => {
                this.dialogErrorSource.next('');
                this.allTokens.set(this.allTokens().filter((candidate) => !(candidate.id === token.id && candidate.tokenType === token.tokenType)));
                this.applyQuery(this.lastQuery);
                this.alertService.success('artemisApp.userSettings.gitTokenOverview.revoke.success');
            },
            error: (error: HttpErrorResponse) => {
                this.dialogErrorSource.next(error.message);
            },
        });
    }
}
