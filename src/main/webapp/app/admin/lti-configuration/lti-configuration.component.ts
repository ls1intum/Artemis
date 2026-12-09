import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { faPencil } from '@fortawesome/free-solid-svg-icons/faPencil';
import { faPlus } from '@fortawesome/free-solid-svg-icons/faPlus';
import { faTrash } from '@fortawesome/free-solid-svg-icons/faTrash';
import { LtiPlatformConfiguration } from 'app/lti/shared/entities/lti-configuration.model';
import { LtiConfigurationService } from 'app/admin/lti-configuration/lti-configuration.service';
import { Subject } from 'rxjs';
import { HttpErrorResponse, HttpHeaders, HttpResponse } from '@angular/common/http';
import { AlertService } from 'app/foundation/service/alert.service';
import { LTI_URLS } from 'app/admin/lti-configuration/lti-configuration.urls';
import { ITEMS_PER_PAGE } from 'app/foundation/constants/pagination.constants';
import { combineLatest } from 'rxjs';
import { FormsModule } from '@angular/forms';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiPaginatorComponent } from '@tumaet/ui-angular/paginator';
import { TumAetUiTableDirective, TumAetUiTableSortEvent, TumAetUiTableSortableColumnComponent } from '@tumaet/ui-angular/table-directive';
import { TumAetUiTableEmptyLayoutActionsDirective, TumAetUiTableLayoutComponent } from '@tumaet/ui-angular/table-layout';
import { TumAetUiTabComponent, TumAetUiTabListComponent, TumAetUiTabPanelComponent, TumAetUiTabPanelsComponent, TumAetUiTabsComponent } from '@tumaet/ui-angular/tabs';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { HelpIconComponent } from 'app/shared-ui/components/help-icon/help-icon.component';
import { CopyToClipboardButtonComponent } from 'app/shared-ui/components/buttons/copy-to-clipboard-button/copy-to-clipboard-button.component';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { DeleteButtonDirective } from 'app/shared-ui/delete-dialog/directive/delete-button.directive';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';

/**
 * Admin component for managing LTI platform configurations.
 * Displays LTI URLs and allows CRUD operations on platform configurations.
 */
@Component({
    selector: 'jhi-lti-configuration',
    templateUrl: './lti-configuration.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [
        TumAetUiTableEmptyLayoutActionsDirective,
        TumAetUiTableLayoutComponent,
        FormsModule,
        TranslateDirective,
        ArtemisTranslatePipe,
        TumAetUiTooltipDirective,
        TumAetUiTabsComponent,
        TumAetUiTabListComponent,
        TumAetUiTabComponent,
        TumAetUiTabPanelsComponent,
        TumAetUiTabPanelComponent,
        HelpIconComponent,
        CopyToClipboardButtonComponent,
        RouterLink,
        FaIconComponent,
        DeleteButtonDirective,
        TumAetUiPaginatorComponent,
        TumAetUiTableDirective,
        TumAetUiTableSortableColumnComponent,
        TumAetUiButtonDirective,
        TumAetUiMessageComponent,
        AdminTitleBarTitleDirective,
    ],
})
export class LtiConfigurationComponent implements OnInit {
    private readonly router = inject(Router);
    private readonly ltiConfigurationService = inject(LtiConfigurationService);
    private readonly alertService = inject(AlertService);
    private readonly activatedRoute = inject(ActivatedRoute);

    /** LTI platform configurations */
    readonly platforms = signal<LtiPlatformConfiguration[]>([]);
    /** Sort ascending flag */
    readonly ascending = signal(true);
    /** Active tab index */
    readonly activeTab = signal(1);
    /** Sort predicate */
    readonly predicate = signal('id');

    // page information
    /** Current page number */
    readonly page = signal(1);
    /** Items per page */
    readonly itemsPerPage = ITEMS_PER_PAGE;
    /** Total items count */
    readonly totalItems = signal(0);

    protected readonly faPencil = faPencil;
    protected readonly faTrash = faTrash;
    protected readonly faPlus = faPlus;

    private dialogErrorSource = new Subject<string>();
    dialogError$ = this.dialogErrorSource.asObservable();

    /**
     * Gets the configuration for the course encoded in the route and fetches the exercises
     */
    ngOnInit(): void {
        combineLatest({ data: this.activatedRoute.data, params: this.activatedRoute.queryParamMap }).subscribe(({ data, params }) => {
            const page = params.get('page');
            this.page.set(page !== null ? +page : 1);
            const sort = (params.get('sort') ?? data['defaultSort']).split(',');
            this.predicate.set(sort[0]);
            this.ascending.set(sort[1] === 'asc');
            this.loadData();
        });
    }

    loadData(): void {
        this.ltiConfigurationService
            .query({
                page: this.page() - 1,
                size: this.itemsPerPage,
                sort: this.sort(),
            })
            .subscribe((res: HttpResponse<LtiPlatformConfiguration[]>) => this.onSuccess(res.body, res.headers));
    }

    transition(): void {
        void this.router.navigate(['/admin/lti-configuration'], {
            queryParams: {
                page: this.page(),
                sort: this.predicate() + ',' + (this.ascending() ? 'asc' : 'desc'),
            },
        });
    }

    /** Handles a paginator page change by converting the 0-indexed emitted page to the 1-indexed page and navigating. */
    onPageChange(page: number): void {
        this.page.set(page + 1);
        this.transition();
    }

    /** Sets the active tab, coercing the tabs model value (string | number | undefined) to a number; ignores non-numeric values so the active tab is never set to NaN. */
    setActiveTab(value: string | number | undefined): void {
        const tab = Number(value);
        if (!Number.isNaN(tab)) {
            this.activeTab.set(tab);
        }
    }

    /**
     * Gets the dynamic registration url
     */
    getDynamicRegistrationUrl(): string {
        return LTI_URLS.LTI13_DYNAMIC_REGISTRATION_URL; // Needs to match url in lti.route
    }

    /**
     * Gets the deep linking url
     */
    getDeepLinkingUrl(): string {
        return LTI_URLS.LTI13_DEEPLINK_REDIRECT_PATH; // Needs to match url in CustomLti13Configurer
    }

    /**
     * Gets the tool url
     */
    getToolUrl(): string {
        return LTI_URLS.TOOL_URL; // Needs to match url in CustomLti13Configurer
    }

    /**
     * Gets the keyset url
     */
    getKeysetUrl(): string {
        return LTI_URLS.KEYSET_URI; // Needs to match url in CustomLti13Configurer
    }

    /**
     * Gets the initiate login url
     */
    getInitiateLoginUrl(): string {
        return LTI_URLS.LTI13_LOGIN_INITIATION_PATH; // Needs to match uri in CustomLti13Configurer
    }

    /**
     * Gets the redirect uri
     */
    getRedirectUri(): string {
        return LTI_URLS.LTI13_LOGIN_REDIRECT_PROXY_PATH; // Needs to match uri in CustomLti13Configurer
    }

    /** Applies the sort event; server-side sorting is triggered via the resulting route transition. */
    onTableSort(event: TumAetUiTableSortEvent): void {
        if (!event.field) {
            return;
        }
        this.predicate.set(event.field);
        this.ascending.set((event.order ?? 1) === 1);
        this.transition();
    }

    /**
     * Initiates the deletion of an LTI platform configuration.
     * Upon successful deletion, navigates to the LTI configuration admin page.
     * If an error occurs, emits the error message to `dialogErrorSource`.
     *
     * @param platformId The unique identifier of the LTI platform to be deleted.
     */
    deleteLtiPlatform(platformId: number): void {
        this.ltiConfigurationService.deleteLtiPlatform(platformId).subscribe({
            next: () => {
                this.dialogErrorSource.next('');
                this.platforms.update((platforms) => platforms.filter((platform) => platform.id !== platformId));
            },
            error: (error: HttpErrorResponse) => {
                this.dialogErrorSource.next(error.message);
                this.alertService.error('artemisApp.lti13.deletePlatformError');
            },
        });
    }

    private sort(): string[] {
        const result = [this.predicate() + ',' + (this.ascending() ? 'asc' : 'desc')];
        if (this.predicate() !== 'id') {
            result.push('id');
        }
        return result;
    }

    private onSuccess(platforms: LtiPlatformConfiguration[] | null, headers: HttpHeaders): void {
        this.totalItems.set(Number(headers.get('X-Total-Count')));
        this.platforms.set(platforms || []);
    }
}
