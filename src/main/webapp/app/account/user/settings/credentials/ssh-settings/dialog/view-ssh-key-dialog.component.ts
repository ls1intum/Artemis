import { Component, computed, input, output } from '@angular/core';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import dayjs from 'dayjs/esm';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { GetUserSshPublicKeyDTO } from '../dto/get-user-ssh-public-key.dto';

@Component({
    selector: 'jhi-view-ssh-key-dialog',
    templateUrl: './view-ssh-key-dialog.component.html',
    imports: [TumAetUiDialogComponent, TranslateDirective, ArtemisDatePipe, ArtemisTranslatePipe],
})
export class ViewSshKeyDialogComponent {
    readonly key = input.required<GetUserSshPublicKeyDTO>();
    readonly closed = output<void>();

    protected readonly hasOneOptionalDate = computed(() => this.checkHasOneOptionalDate());
    protected readonly hasExpired = computed(() => this.checkHasExpired());

    private checkHasOneOptionalDate(): boolean {
        const key = this.key();
        return Boolean(key.lastUsedDate) !== Boolean(key.expiryDate);
    }

    private checkHasExpired(): boolean {
        const expiryDate = this.key().expiryDate;
        return expiryDate ? dayjs(expiryDate).isBefore(dayjs()) : false;
    }
}
