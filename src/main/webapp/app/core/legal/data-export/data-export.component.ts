import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActionType } from 'app/shared-ui/delete-dialog/delete-dialog.model';
import { Subject } from 'rxjs';
import { ButtonSize, ButtonType } from 'app/shared-ui/components/buttons/button/button.component';
import { DataExportService, OwnDataExport } from 'app/core/legal/data-export/data-export.service';
import { AccountService } from 'app/core/auth/account.service';
import { HttpErrorResponse } from '@angular/common/http';
import { AlertService } from 'app/foundation/service/alert.service';
import { DataExportApi } from 'app/openapi/api/data-export-api';
import { DataExportState } from 'app/openapi/model/data-export-state';
import { ActivatedRoute } from '@angular/router';
import { DataExportRequestButtonComponent } from './confirmation/data-export-request-button.component';
import { ButtonComponent } from 'app/shared-ui/components/buttons/button/button.component';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { cloneWith } from 'app/foundation/util/deep-clone.util';

@Component({
    selector: 'jhi-data-export',
    templateUrl: './data-export.component.html',
    imports: [DataExportRequestButtonComponent, ButtonComponent, TranslateDirective, ArtemisDatePipe, ArtemisTranslatePipe],
})
export class DataExportComponent implements OnInit {
    private readonly dataExportService = inject(DataExportService);
    private readonly dataExportApi = inject(DataExportApi);
    private readonly accountService = inject(AccountService);
    private readonly alertService = inject(AlertService);
    private readonly route = inject(ActivatedRoute);
    private readonly destroyRef = inject(DestroyRef);

    protected readonly ActionType = ActionType;
    protected readonly ButtonSize = ButtonSize;
    protected readonly ButtonType = ButtonType;
    protected readonly DataExportState = DataExportState;

    private readonly dialogErrorSource = new Subject<string>();
    readonly dialogError$ = this.dialogErrorSource.asObservable();

    readonly canDownload = signal(false);
    readonly canRequestDataExport = signal(false);
    readonly currentLogin = signal<string | undefined>(undefined);
    readonly dataExportId = signal<number | undefined>(undefined);
    readonly downloadMode = signal(false);
    readonly titleKey = signal('');
    readonly description = signal('');
    readonly state = signal<DataExportState | undefined>(undefined);
    readonly dataExport = signal<OwnDataExport>({});
    readonly isAdmin = signal(false);

    ngOnInit(): void {
        this.currentLogin.set(this.accountService.userIdentity()?.login);
        this.isAdmin.set(this.accountService.isAdmin());

        this.route.params.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
            if (params['id']) {
                const exportId = Number(params['id']);
                this.downloadMode.set(true);
                this.dataExportId.set(exportId);
                this.titleKey.set('artemisApp.dataExport.titleDownload');
                this.description.set('artemisApp.dataExport.descriptionDownload');
                this.dataExportApi.canDownloadSpecificExport(exportId).subscribe((canDownloadDataExport) => {
                    this.canDownload.set(canDownloadDataExport);
                });
            } else {
                this.titleKey.set('artemisApp.dataExport.title');
                this.description.set('artemisApp.dataExport.description');
                this.dataExportApi.canRequestExport().subscribe((canRequestDataExport) => {
                    this.canRequestDataExport.set(canRequestDataExport);
                });
                this.dataExportService.canDownloadAnyDataExport().subscribe((dataExport) => {
                    this.dataExport.set(dataExport);
                    this.canDownload.set(!!dataExport.id);
                    if (dataExport.id) {
                        this.dataExportId.set(dataExport.id);
                    }
                    this.state.set(dataExport.dataExportState);
                });
            }
        });
    }

    requestExport(): void {
        this.dataExportService.requestDataExport().subscribe({
            next: (response) => {
                this.dialogErrorSource.next('');
                this.alertService.success('artemisApp.dataExport.requestSuccess');
                this.dataExportId.set(response.id);
                this.canRequestDataExport.set(false);
                this.state.set(response.dataExportState);
                this.dataExport.update((current) => cloneWith(current, { createdDate: response.createdDate }));
            },
            error: (error: HttpErrorResponse) => {
                this.dialogErrorSource.next(error.message);
                this.alertService.error('artemisApp.dataExport.requestError');
            },
        });
    }

    downloadDataExport(): void {
        const exportId = this.dataExportId();
        if (exportId) {
            this.dataExportService.downloadDataExport(exportId);
        }
    }

    requestExportForAnotherUser(login: string): void {
        this.dataExportService.requestDataExportForAnotherUser(login).subscribe({
            next: () => {
                this.dialogErrorSource.next('');
                this.alertService.success('artemisApp.dataExport.requestForUserSuccess', { login });
            },
            error: (error: HttpErrorResponse) => {
                this.dialogErrorSource.next(error.message);
                this.alertService.error('artemisApp.dataExport.requestForUserError', { login });
            },
        });
    }
}
