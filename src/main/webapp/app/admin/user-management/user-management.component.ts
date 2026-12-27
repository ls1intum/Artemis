import { ChangeDetectionStrategy, Component, OnDestroy, OnInit, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse, HttpHeaders, HttpParams, HttpResponse } from '@angular/common/http';
import { CredentialRevocationConfirmationService } from 'app/account/shared/credential-revocation-confirmation.service';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { LocalStorageService } from 'app/foundation/service/local-storage.service';
import { Subject, Subscription, combineLatest, forkJoin } from 'rxjs';
import { isErrorAlert, onError } from 'app/foundation/util/global.utils';
import { User } from 'app/account/user/user.model';
import { AccountService } from 'app/core/auth/account.service';
import { AlertService } from 'app/foundation/service/alert.service';
import { SortingOrder } from 'app/foundation/pagination/pageable-table';
import { finalize, switchMap, tap } from 'rxjs/operators';
import { FormControl, FormGroup, FormsModule, ReactiveFormsModule } from '@angular/forms';
import { EventManager } from 'app/foundation/service/event-manager.service';
import { ASC, DESC, ITEMS_PER_PAGE, SIZE, SORT } from 'app/foundation/constants/pagination.constants';
import { faEye } from '@fortawesome/free-solid-svg-icons/faEye';
import { faFileImport } from '@fortawesome/free-solid-svg-icons/faFileImport';
import { faFilter } from '@fortawesome/free-solid-svg-icons/faFilter';
import { faPencil } from '@fortawesome/free-solid-svg-icons/faPencil';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faSearch } from '@fortawesome/free-solid-svg-icons/faSearch';
import { faSync } from '@fortawesome/free-solid-svg-icons/faSync';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { TumAetUiButtonComponent, TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiCheckboxComponent } from '@tumaet/ui-angular/checkbox';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TumAetUiInputDirective } from '@tumaet/ui-angular/input';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiRadioButtonComponent } from '@tumaet/ui-angular/radio-button';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { SearchHighlightComponent } from 'app/admin/shared/search-highlight.component';
import { ProfileService } from 'app/core/layouts/profiles/shared/profile.service';
import { AdminUserService } from 'app/account/user/shared/admin-user.service';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { UsersImportDialogComponent } from 'app/shared-ui/user-import/dialog/users-import-dialog.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { DeleteUsersButtonComponent } from './delete-users-button/delete-users-button.component';
import { ProfilePictureComponent } from 'app/shared-ui/profile-picture/profile-picture.component';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { MODULE_FEATURE_LDAP, addPublicFilePrefix } from 'app/app.constants';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { AdminTitleBarActionsDirective } from 'app/admin/shared/admin-title-bar-actions.directive';
import { hydrate } from 'app/foundation/util/deep-clone.util';
import { BulkUserDeletionImpact, UserDeletionResult } from 'app/account/user/shared/user-deletion.model';

export class UserFilter {
    authorityFilter: Set<AuthorityFilter> = new Set();
    originFilter: Set<OriginFilter> = new Set();
    statusFilter: Set<StatusFilter> = new Set();
    registrationNumberFilter: Set<RegistrationNumberFilter> = new Set();
    noAuthority = false;

    /**
     * Adds the http param options
     * @param options request options
     */
    adjustOptions(options: HttpParams) {
        if (this.noAuthority) {
            options = options.append('authorities', 'NO_AUTHORITY');
        } else {
            options = options.append('authorities', [...this.authorityFilter].join(','));
        }
        options = options.append('origins', [...this.originFilter].join(','));
        options = options.append('registrationNumbers', [...this.registrationNumberFilter].join(','));
        options = options.append('status', [...this.statusFilter].join(','));
        return options;
    }

    /**
     * Returns the number of applied filters.
     */
    get numberOfAppliedFilters() {
        return this.authorityFilter.size + this.originFilter.size + this.registrationNumberFilter.size + this.statusFilter.size + (this.noAuthority ? 1 : 0);
    }
}

export enum AuthorityFilter {
    SUPER_ADMIN = 'SUPER_ADMIN',
    ADMIN = 'ADMIN',
    INSTRUCTOR = 'INSTRUCTOR',
    EDITOR = 'EDITOR',
    TA = 'TA',
    USER = 'USER',
}

export enum OriginFilter {
    INTERNAL = 'INTERNAL',
    EXTERNAL = 'EXTERNAL',
}

export enum RegistrationNumberFilter {
    WITH_REG_NO = 'WITH_REG_NO',
    WITHOUT_REG_NO = 'WITHOUT_REG_NO',
}

export enum StatusFilter {
    ACTIVATED = 'ACTIVATED',
    DEACTIVATED = 'DEACTIVATED',
}

export enum UserStorageKey {
    AUTHORITY = 'artemis.userManagement.authority',
    NO_AUTHORITY = 'artemis.userManagement.noAuthority',
    ORIGIN = 'artemis.userManagement.origin',
    STATUS = 'artemis.userManagement.status',
    REGISTRATION_NUMBER = 'artemis.userManagement.registrationNumber',
}

type Filter = typeof AuthorityFilter | typeof OriginFilter | typeof StatusFilter | typeof RegistrationNumberFilter;

/**
 * Component for managing users in the admin area.
 * Provides search, filtering, pagination, and user management capabilities.
 */
/** How many accounts the deletion dialog names before it falls back to a count, so the confirmation stays reachable. */
const MAX_LISTED_DELETION_ACCOUNTS = 10;

@Component({
    selector: 'jhi-user-management',
    templateUrl: './user-management.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TranslateDirective,
        UsersImportDialogComponent,
        RouterLink,
        FaIconComponent,
        FormsModule,
        ReactiveFormsModule,
        DeleteUsersButtonComponent,
        ProfilePictureComponent,
        SearchHighlightComponent,
        TumAetUiPaginatorComponent,
        TumAetUiTableDirective,
        TumAetUiTableLayoutComponent,
        TumAetUiTableSortableColumnComponent,
        TumAetUiButtonComponent,
        TumAetUiButtonDirective,
        TumAetUiTooltipDirective,
        TumAetUiInputDirective,
        TumAetUiCheckboxComponent,
        TumAetUiRadioButtonComponent,
        TumAetUiMessageComponent,
        HelpIconComponent,
        ArtemisDatePipe,
        ArtemisTranslatePipe,
        AdminTitleBarTitleDirective,
        AdminTitleBarActionsDirective,
        TumAetUiDialogComponent,
    ],
})
export class UserManagementComponent implements OnInit, OnDestroy {
    private readonly adminUserService = inject(AdminUserService);
    private readonly alertService = inject(AlertService);
    private readonly accountService = inject(AccountService);
    private readonly activatedRoute = inject(ActivatedRoute);
    private readonly credentialRevocationConfirmationService = inject(CredentialRevocationConfirmationService);
    private readonly router = inject(Router);
    private readonly eventManager = inject(EventManager);
    private readonly localStorageService = inject(LocalStorageService);
    private readonly profileService = inject(ProfileService);

    /** Whether the filter modal dialog is visible */
    readonly filterModalVisible = signal(false);

    /** Subject to trigger search */
    readonly search = new Subject<void>();

    /** Whether a search is in progress */
    readonly loadingSearchResult = signal(false);

    /** Current logged-in user */
    readonly currentAccount = signal<User | undefined>(undefined);

    /** Server-calculated, fingerprinted impact currently awaiting administrator confirmation. */
    readonly deletionImpact = signal<BulkUserDeletionImpact | undefined>(undefined);

    readonly deletionDialogVisible = signal(false);

    readonly deletionLoading = signal(false);

    readonly deletionConfirmation = signal('');

    /** List of users displayed in the table */
    readonly users = signal<User[]>([]);

    /** Selected users for batch operations */
    readonly selectedUsers = signal<User[]>([]);

    /** Subscription for user list modifications */
    private userListSubscription?: Subscription;

    /** Total number of items for pagination */
    readonly totalItems = signal(0);

    /** Page sizes the user can choose from */
    readonly pageSizeOptions = [10, 20, 50, 100, 200];

    /** Items per page for pagination */
    readonly itemsPerPage = signal(ITEMS_PER_PAGE);

    /** Current page number */
    readonly page = signal(1);

    /** Sort predicate (field name) */
    readonly predicate = signal('id');

    /** Sort order (true = ascending) */
    readonly ascending = signal(true);

    /** Current search term */
    readonly searchTerm = signal('');

    /** Whether search input is invalid (less than 3 characters) */
    readonly searchInvalid = signal(false);

    /** Whether the LDAP module feature is enabled */
    readonly isLdapEnabled = signal(false);

    /** User filters */
    readonly filters = signal(new UserFilter());

    /** Filter storage keys */
    protected readonly faFilter = faFilter;
    protected readonly faSearch = faSearch;
    protected readonly authorityKey = UserStorageKey.AUTHORITY;
    protected readonly statusKey = UserStorageKey.STATUS;
    protected readonly originKey = UserStorageKey.ORIGIN;
    protected readonly registrationKey = UserStorageKey.REGISTRATION_NUMBER;

    /** Subject for dialog error messages */
    private readonly dialogErrorSource = new Subject<string>();
    readonly dialogError = this.dialogErrorSource.asObservable();

    /** Search form */
    userSearchForm!: FormGroup; // initialized in ngOnInit()

    /** Icons */
    protected readonly faPlus = faPlus;
    protected readonly faTrash = faTrash;
    protected readonly faEye = faEye;
    protected readonly faPencil = faPencil;
    protected readonly faFileImport = faFileImport;
    protected readonly faSync = faSync;

    /**
     * Initializes the component, sets up search subscription, and loads user data.
     */
    ngOnInit(): void {
        this.initFilters();
        this.search
            .pipe(
                tap(() => this.loadingSearchResult.set(true)),
                switchMap(() =>
                    this.adminUserService.query(
                        {
                            page: this.page() - 1,
                            pageSize: this.itemsPerPage(),
                            searchTerm: this.searchTerm(),
                            sortingOrder: this.ascending() ? SortingOrder.ASCENDING : SortingOrder.DESCENDING,
                            sortedColumn: this.predicate(),
                            filters: this.filters(),
                        },
                        this.filters(),
                    ),
                ),
            )
            .subscribe({
                next: (res: HttpResponse<User[]>) => {
                    this.loadingSearchResult.set(false);
                    this.onSuccess(res.body || [], res.headers);
                },
                error: (res: HttpErrorResponse) => {
                    this.loadingSearchResult.set(false);
                    onError(this.alertService, res);
                },
            });

        this.userSearchForm = new FormGroup({
            searchControl: new FormControl('', { updateOn: 'change' }),
        });
        void this.accountService.identity().then((user) => {
            this.currentAccount.set(user);
            this.userListSubscription = this.eventManager.subscribe('userListModification', () => this.loadAll());
            this.handleNavigation();
        });
        this.isLdapEnabled.set(this.profileService.isModuleFeatureActive(MODULE_FEATURE_LDAP));
    }

    /**
     * clean up the subscriptions
     */
    ngOnDestroy(): void {
        if (this.userListSubscription) {
            this.eventManager.destroy(this.userListSubscription);
        }
        this.dialogErrorSource.unsubscribe();
    }

    /**
     * Inits the available filter and maps the functions.
     */
    initFilters() {
        const filters = new UserFilter();
        filters.authorityFilter = this.initFilter<AuthorityFilter>(UserStorageKey.AUTHORITY, AuthorityFilter);
        filters.originFilter = this.initFilter<OriginFilter>(UserStorageKey.ORIGIN, OriginFilter);
        filters.registrationNumberFilter = this.initFilter<RegistrationNumberFilter>(UserStorageKey.REGISTRATION_NUMBER, RegistrationNumberFilter);
        filters.statusFilter = this.initFilter<StatusFilter>(UserStorageKey.STATUS, StatusFilter);
        filters.noAuthority = this.localStorageService.retrieve<boolean>(UserStorageKey.NO_AUTHORITY) ?? false;
        this.filters.set(filters);
    }

    /**
     * Inits a specific filter.
     * @param key of the filter in the local storage
     * @param type of filter
     */
    initFilter<E>(key: UserStorageKey, type: Filter): Set<E> {
        const temp = this.localStorageService.retrieve<string>(key);
        const tempInStorage = temp
            ? temp
                  .split(',')
                  .map((filter: string) => type[filter as keyof Filter] as E) // type assertion
                  .filter(Boolean)
            : [];
        return new Set<E>(tempInStorage);
    }

    /**
     * Method to add or remove a filter and store the selected filters in the local store if required.
     */
    toggleFilter<E>(filter: Set<E>, value: E, key?: UserStorageKey) {
        if (filter.has(value)) {
            filter.delete(value);
        } else {
            filter.add(value);
        }
        if (key) {
            this.localStorageService.store<string>(key, Array.from(filter).join(','));
        }
    }

    /**
     * Method to add or remove an authority filter and store the selected authority filters in the local store if required.
     */
    toggleAuthorityFilter(filter: Set<AuthorityFilter>, value: AuthorityFilter) {
        this.updateNoAuthority(false);
        // updateNoAuthority replaces the filter object with a detached copy, so `filter` is no longer the Set the
        // signal holds. Re-read it instead of mutating the caller's now-orphaned reference.
        this.toggleFilter<AuthorityFilter>(this.filters().authorityFilter, value, this.authorityKey);
    }

    /**
     * Method to add or remove an origin filter and store the selected origin filters in the local store if required.
     */
    toggleOriginFilter(value?: OriginFilter) {
        const filter = this.filters().originFilter;
        this.deselectFilter<OriginFilter>(filter, this.originKey);
        if (value) {
            this.toggleFilter<OriginFilter>(filter, value, this.originKey);
        }
    }

    /**
     * Method to add or remove a status filter and store the selected status filters in the local store if required.
     */
    toggleStatusFilter(value?: StatusFilter) {
        const filter = this.filters().statusFilter;
        this.deselectFilter<StatusFilter>(filter, this.statusKey);
        if (value) {
            this.toggleFilter<StatusFilter>(filter, value, this.statusKey);
        }
    }

    /**
     * Method to add or remove a registration number filter and store the selected filters in the local store if required.
     * @param registrationNumber corresponds to the registration number filter that is added or removed when the user clicks on the checkbox.
     * When the filter is added, the value is set to the filter. Thus, when the value is present, the filter is toggled.
     */
    toggleRegistrationNumberFilter(registrationNumber?: RegistrationNumberFilter) {
        const filter = this.filters().registrationNumberFilter;
        this.deselectFilter<RegistrationNumberFilter>(filter, this.registrationKey);
        if (registrationNumber) {
            this.toggleFilter<RegistrationNumberFilter>(filter, registrationNumber, this.registrationKey);
        }
    }

    /**
     * Deselect filter.
     */
    deselectFilter<E>(filter: Set<E>, key: UserStorageKey) {
        if (filter.size) {
            this.toggleFilter<E>(filter, Array.from(filter).pop()!, key);
        }
    }

    /**
     * Get all filter options for authorities.
     */
    get authorityFilters() {
        return Object.values<AuthorityFilter>(AuthorityFilter);
    }

    /**
     * Get all filter options for origin.
     */
    get originFilters() {
        return Object.values<OriginFilter>(OriginFilter);
    }

    /**
     * Get all filter options for status.
     */
    get statusFilters() {
        return Object.values<StatusFilter>(StatusFilter);
    }

    get registrationNumberFilters() {
        return Object.values<RegistrationNumberFilter>(RegistrationNumberFilter);
    }

    /**
     * Update the no authority selection and the local storage.
     * @param value new value
     */
    updateNoAuthority(value: boolean) {
        this.localStorageService.store<boolean>(UserStorageKey.NO_AUTHORITY, value);
        const filters = hydrate(new UserFilter(), this.filters());
        filters.noAuthority = value;
        this.filters.set(filters);
    }

    /**
     * Deselect all roles
     */
    deselectAllRoles() {
        const filters = hydrate(new UserFilter(), this.filters());
        filters.authorityFilter = new Set();
        this.filters.set(filters);
        this.localStorageService.remove(UserStorageKey.AUTHORITY);
        this.updateNoAuthority(false);
    }

    /**
     * Select empty roles
     */
    selectEmptyRoles() {
        const filters = hydrate(new UserFilter(), this.filters());
        filters.authorityFilter = new Set();
        this.filters.set(filters);
        this.updateNoAuthority(true);
    }

    /**
     * Select all roles
     */
    selectAllRoles() {
        const filters = hydrate(new UserFilter(), this.filters());
        filters.authorityFilter = new Set(this.authorityFilters);
        this.filters.set(filters);
        this.updateNoAuthority(false);
    }

    /**
     * Opens the filter modal.
     */
    openFilterModal() {
        this.filterModalVisible.set(true);
    }

    /**
     * Apply the filter and close the modal.
     */
    applyFilter() {
        this.filterModalVisible.set(false);
        // The current page may not exist for the new filters
        if (this.page() === 1) {
            this.loadAll();
        } else {
            this.goToFirstPage();
        }
    }

    /**
     * Update the user's activation status
     * @param user whose activation status should be changed
     * @param isActivated true if user should be activated, otherwise false
     */
    async setActive(user: User, isActivated: boolean): Promise<void> {
        // Deactivating revokes every credential of the account, so it is confirmed like any other deletion. Activating
        // deletes nothing and is not interrupted.
        if (!isActivated) {
            const confirmed = await this.credentialRevocationConfirmationService.confirm({ passkeys: true, sshKeys: true, gitTokens: true });
            if (!confirmed) {
                return;
            }
        }
        const action = isActivated ? this.adminUserService.activate : this.adminUserService.deactivate;
        action.call(this.adminUserService, user.id!).subscribe({
            next: () => {
                user.activated = isActivated;
                this.loadAll();
            },
            error: (err: HttpErrorResponse) => {
                if (isErrorAlert(err)) {
                    return;
                }
                onError(this.alertService, err);
            },
        });
    }

    protected areAllUsersSelected(): boolean {
        const users = this.usersWithoutCurrentUser;
        return users.length > 0 && users.every((user) => this.selectedUsers().includes(user));
    }

    /**
     * Selects/Unselects all (filtered) users.
     */
    toggleAllUserSelection() {
        if (this.areAllUsersSelected()) {
            // Clear all users
            this.selectedUsers.set([]);
        } else {
            // Add all users
            this.selectedUsers.set([...this.usersWithoutCurrentUser]);
        }
    }

    /**
     * Gets the users without the current user.
     */
    get usersWithoutCurrentUser(): User[] {
        const account = this.currentAccount();
        return this.users().filter((user) => account && account.login !== user.login);
    }

    /**
     * Selects/Unselects a user.
     */
    toggleUser(user: User) {
        const currentSelected = this.selectedUsers();
        const index = currentSelected.indexOf(user);
        if (index > -1) {
            this.selectedUsers.set(currentSelected.filter((u) => u !== user));
        } else {
            this.selectedUsers.set([...currentSelected, user]);
        }
    }

    /**
     * Delete all selected users.
     */
    deleteAllSelectedUsers() {
        const logins = this.selectedUsers().map((user) => user.login!);
        this.openPermanentDeletionDialog(logins);
    }

    /**
     * Actions after the deletion of not enrolled users is completed.
     */
    deleteNotEnrolledUsersComplete() {
        this.eventManager.broadcast({
            name: 'userListModification',
            content: 'Deleted users',
        });
    }

    /**
     * Retrieve the list of users from the user service for a single page in the user management based on the page, size and sort configuration
     */
    loadAll() {
        const searchTermChanged = this.searchControl.value !== this.searchTerm();
        this.searchTerm.set(this.searchControl.value);
        if (this.searchTerm().length >= 3 || this.searchTerm().length === 0) {
            this.searchInvalid.set(false);
            // The current page may not exist for the new search term; the navigation reloads the users
            if (searchTermChanged && this.page() !== 1) {
                this.goToFirstPage();
            } else {
                this.search.next();
            }
        } else {
            this.searchInvalid.set(true);
        }
    }

    /**
     * Returns the unique identifier for items in the collection
     * @param _index of a user in the collection
     * @param item current user
     */
    trackIdentity(_index: number, item: User) {
        return item.id ?? -1;
    }

    /**
     * Transitions to another page and/or sorting order
     */
    transition(): void {
        void this.router.navigate(['/admin/user-management'], {
            relativeTo: this.activatedRoute.parent,
            queryParams: {
                page: this.page(),
                size: this.itemsPerPage(),
                sort: `${this.predicate()},${this.ascending() ? ASC : DESC}`,
            },
        });
    }

    /** Handles a tumaet-ui paginator page change by converting the 0-indexed page to the 1-indexed page and navigating. */
    onPageChange(page: number): void {
        this.page.set(page + 1);
        this.transition();
    }

    /** Handles a tumaet-ui paginator page size change by applying the new size and returning to the first page. */
    onPageSizeChange(pageSize: number): void {
        this.itemsPerPage.set(pageSize);
        this.goToFirstPage();
    }

    /** Navigates to the first page; the resulting route change reloads the users. */
    private goToFirstPage(): void {
        this.page.set(1);
        this.transition();
    }

    /** Applies the sort event; server-side sorting is triggered via the resulting route transition. */
    onTableSort(event: TumAetUiTableSortEvent): void {
        if (!event.field) {
            return;
        }
        this.predicate.set(event.field);
        this.ascending.set(event.order === 1);
        this.transition();
    }

    private handleNavigation(): void {
        combineLatest({
            data: this.activatedRoute.data,
            params: this.activatedRoute.queryParamMap,
        }).subscribe(({ data, params }) => {
            const pageParam = params.get('page');
            this.page.set(pageParam != undefined ? +pageParam : 1);
            const sizeParam = Number(params.get(SIZE));
            this.itemsPerPage.set(this.pageSizeOptions.includes(sizeParam) ? sizeParam : ITEMS_PER_PAGE);
            const sort = (params.get(SORT) ?? data['defaultSort']).split(',');
            this.predicate.set(sort[0]);
            this.ascending.set(sort[1] === ASC);
            this.loadAll();
        });
    }

    /**
     * Deletes a user
     * @param login of the user that should be deleted
     */
    deleteUser(login: string) {
        this.openPermanentDeletionDialog([login]);
    }

    openPermanentDeletionDialog(logins: string[]) {
        if (!logins.length) {
            return;
        }
        this.deletionLoading.set(true);
        this.adminUserService
            .getBulkDeletionImpact(logins)
            .pipe(finalize(() => this.deletionLoading.set(false)))
            .subscribe({
                next: (response) => {
                    this.deletionImpact.set(response.body ?? undefined);
                    this.deletionConfirmation.set('');
                    this.deletionDialogVisible.set(true);
                },
                error: (error: HttpErrorResponse) => onError(this.alertService, error),
            });
    }

    /**
     * The accounts named in the deletion dialog. A very long selection is cut off so that the confirmation stays
     * reachable; the remainder is reported as a count.
     */
    readonly listedDeletionAccounts = computed(() => this.deletionImpact()?.users.slice(0, MAX_LISTED_DELETION_ACCOUNTS) ?? []);

    readonly unlistedDeletionAccountCount = computed(() => Math.max(0, (this.deletionImpact()?.users.length ?? 0) - MAX_LISTED_DELETION_ACCOUNTS));

    permanentDeletionConfirmationExpected(): string {
        const impact = this.deletionImpact();
        if (!impact) {
            return '';
        }
        return impact.users.length === 1 ? impact.users[0].login : impact.users.length.toString();
    }

    permanentDeletionConfirmed(): boolean {
        return this.deletionConfirmation() === this.permanentDeletionConfirmationExpected();
    }

    deletionOverridesRetention(): boolean {
        return this.deletionImpact()?.users.some((user) => user.retentionOverrideRequired) ?? false;
    }

    confirmPermanentDeletion() {
        const impact = this.deletionImpact();
        if (!impact || !this.permanentDeletionConfirmed()) {
            return;
        }
        this.deletionLoading.set(true);
        this.adminUserService
            .deleteUsers({
                users: impact.users.map((user) => ({ login: user.login, impactFingerprint: user.impactFingerprint })),
            })
            .pipe(finalize(() => this.deletionLoading.set(false)))
            .subscribe({
                next: (response) => {
                    const results = response.body ?? [];
                    if (results.some((result) => result.status === 'PLAN_CHANGED')) {
                        // Successful entries were already committed independently. Only a changed plan can be safely
                        // re-previewed; forbidden or failed entries need separate administrator review.
                        const changedLogins = results.filter((result) => result.status === 'PLAN_CHANGED').map((result) => result.login);
                        this.selectedUsers.set(this.selectedUsers().filter((user) => user.login && changedLogins.includes(user.login)));
                        if (results.some((result) => result.status === 'DELETED')) {
                            this.eventManager.broadcast({ name: 'userListModification', content: 'Deleted users' });
                        }
                        if (results.some((result) => result.status !== 'DELETED' && result.status !== 'PLAN_CHANGED')) {
                            this.alertService.warning('artemisApp.userManagement.permanentDeletion.partialFailure');
                        }
                        this.alertService.warning('artemisApp.userManagement.permanentDeletion.planChanged');
                        this.openPermanentDeletionDialog(changedLogins);
                        return;
                    }
                    if (results.some((result) => result.status !== 'DELETED')) {
                        this.alertService.warning('artemisApp.userManagement.permanentDeletion.partialFailure');
                    }
                    this.finishAccountLifecycleChange(results);
                },
                error: (error: HttpErrorResponse) => onError(this.alertService, error),
            });
    }

    deactivateInstead() {
        const impact = this.deletionImpact();
        if (!impact?.users.length) {
            return;
        }
        this.deletionLoading.set(true);
        forkJoin(impact.users.map((user) => this.adminUserService.deactivate(user.userId)))
            .pipe(finalize(() => this.deletionLoading.set(false)))
            .subscribe({
                next: () => this.finishAccountLifecycleChange([]),
                error: (error: HttpErrorResponse) => onError(this.alertService, error),
            });
    }

    closePermanentDeletionDialog() {
        this.deletionDialogVisible.set(false);
        this.deletionImpact.set(undefined);
        this.deletionConfirmation.set('');
    }

    private finishAccountLifecycleChange(results: UserDeletionResult[]) {
        this.closePermanentDeletionDialog();
        this.selectedUsers.set([]);
        this.eventManager.broadcast({
            name: 'userListModification',
            content: results.length ? 'Permanently deleted users' : 'Deactivated users',
        });
    }

    ldapSync(userId: number) {
        this.adminUserService.syncLdap(userId).subscribe(() => {
            this.loadAll();
        });
    }

    /**
     * Handles successful user load response.
     * @param users - The loaded users
     * @param headers - Response headers containing pagination info
     */
    private onSuccess(users: User[], headers: HttpHeaders): void {
        this.totalItems.set(Number(headers.get('X-Total-Count')));
        this.users.set(users);
        // The table shows new objects after each load, so the selection has to point to them.
        this.selectedUsers.update((selected) => selected.map((user) => users.find((loaded) => loaded.id === user.id) ?? user));
    }

    get searchControl() {
        return this.userSearchForm.get('searchControl')!;
    }

    onKeydown(event: KeyboardEvent) {
        if (event.key === 'Enter') {
            event.preventDefault(); // Prevent the default form submission behavior
            this.loadAll(); // Trigger the search logic
        }
    }

    protected readonly addPublicFilePrefix = addPublicFilePrefix;
}
