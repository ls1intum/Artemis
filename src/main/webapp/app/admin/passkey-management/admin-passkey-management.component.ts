import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal, viewChild } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { FormsModule } from '@angular/forms';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { firstValueFrom } from 'rxjs';
import { PasskeyApi } from 'app/openapi/api/passkey-api';
import { PasskeyAdmin } from 'app/openapi/model/passkey-admin';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { AdminTitleBarTitleDirective } from 'app/admin/shared/admin-title-bar-title.directive';
import { AlertService } from 'app/foundation/service/alert.service';
import { isErrorAlert, onError } from 'app/foundation/util/global.utils';
import { CellTemplateRef, ColumnDef, TableViewComponent, TableViewOptions } from 'app/shared-ui/table-view/table-view';

@Component({
    selector: 'jhi-admin-passkey-management',
    changeDetection: ChangeDetectionStrategy.OnPush,
    templateUrl: './admin-passkey-management.component.html',
    imports: [ArtemisDatePipe, ArtemisTranslatePipe, TranslateDirective, TableViewComponent, FormsModule, TumAetUiToggleSwitchComponent, AdminTitleBarTitleDirective],
})
export class AdminPasskeyManagementComponent implements OnInit {
    private readonly passkeyApi = inject(PasskeyApi);
    private readonly alertService = inject(AlertService);

    passkeys = signal<PasskeyAdmin[]>([]);
    isLoading = signal<boolean>(false);

    private readonly userNameCellTemplate = viewChild<CellTemplateRef<PasskeyAdmin>>('userNameCellTemplate');
    private readonly labelCellTemplate = viewChild<CellTemplateRef<PasskeyAdmin>>('labelCellTemplate');
    private readonly createdCellTemplate = viewChild<CellTemplateRef<PasskeyAdmin>>('createdCellTemplate');
    private readonly lastUsedCellTemplate = viewChild<CellTemplateRef<PasskeyAdmin>>('lastUsedCellTemplate');
    private readonly approvedCellTemplate = viewChild<CellTemplateRef<PasskeyAdmin>>('approvedCellTemplate');

    readonly tableOptions: TableViewOptions = {
        lazy: false,
        showSearch: false,
        pageSize: 20,
        hidePageSizeOptions: true,
        striped: true,
    };

    readonly columns = computed<ColumnDef<PasskeyAdmin>[]>(() => [
        { field: 'userLogin', headerKey: 'artemisApp.adminPasskeyManagement.userLogin', sort: true },
        { field: 'userName', headerKey: 'artemisApp.adminPasskeyManagement.userName', sort: true, templateRef: this.userNameCellTemplate() },
        { field: 'label', headerKey: 'artemisApp.adminPasskeyManagement.label', sort: true, templateRef: this.labelCellTemplate() },
        { field: 'created', headerKey: 'artemisApp.adminPasskeyManagement.created', sort: true, templateRef: this.createdCellTemplate() },
        { field: 'lastUsed', headerKey: 'artemisApp.adminPasskeyManagement.lastUsed', sort: true, templateRef: this.lastUsedCellTemplate() },
        { field: 'isSuperAdminApproved', headerKey: 'artemisApp.adminPasskeyManagement.approved', templateRef: this.approvedCellTemplate() },
    ]);

    ngOnInit(): void {
        void this.loadPasskeys();
    }

    /**
     * @param showLoading can be set as false to avoid flickering on silent loading in background
     */
    async loadPasskeys(showLoading: boolean = true): Promise<void> {
        if (showLoading) {
            this.isLoading.set(true);
        }

        try {
            const loadedPasskeys = await firstValueFrom(this.passkeyApi.getAllPasskeysForAdmin());
            this.passkeys.set(loadedPasskeys);
        } catch (error) {
            onError(this.alertService, error);
        }

        this.isLoading.set(false);
    }

    async onApprovalToggle(passkey: PasskeyAdmin): Promise<void> {
        const newApprovalStatus = !passkey.isSuperAdminApproved;

        try {
            await firstValueFrom(this.passkeyApi.updatePasskeyApproval(passkey.credentialId, newApprovalStatus));
            passkey.isSuperAdminApproved = newApprovalStatus;
            this.passkeys.update((passkeys) => [...passkeys]);
        } catch (error) {
            if (!isErrorAlert(error)) {
                if (error instanceof HttpErrorResponse && error.status === 404) {
                    this.alertService.error('artemisApp.adminPasskeyManagement.errors.passkeyNotFound');
                    return;
                }

                onError(this.alertService, error);
            }

            await this.loadPasskeys(false);
        }
    }
}
