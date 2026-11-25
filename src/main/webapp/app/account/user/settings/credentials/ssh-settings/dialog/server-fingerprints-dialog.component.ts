import { Component, inject, model, resource } from '@angular/core';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleExclamation, faCircleNotch, faGhost } from '@fortawesome/free-solid-svg-icons';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { DocumentationLinkComponent } from 'app/shared-ui/components/documentation-link/documentation-link.component';
import { SshUserSettingsFingerprintsService } from '../fingerprints/ssh-user-settings-fingerprints.service';

const ALGORITHM_LABELS: Readonly<Record<string, string>> = {
    EdDSA: 'Ed25519',
    EC: 'ECDSA',
};

interface ServerFingerprint {
    algorithm: string;
    label: string;
    value: string;
}

@Component({
    selector: 'jhi-server-fingerprints-dialog',
    templateUrl: './server-fingerprints-dialog.component.html',
    imports: [TumAetUiDialogComponent, TranslateDirective, ArtemisTranslatePipe, DocumentationLinkComponent, FaIconComponent],
})
export class ServerFingerprintsDialogComponent {
    private readonly fingerprintsService = inject(SshUserSettingsFingerprintsService);

    readonly visible = model(false);

    protected readonly faCircleExclamation = faCircleExclamation;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faGhost = faGhost;

    protected readonly fingerprintsResource = resource({
        loader: () => this.loadFingerprints(),
    });

    private async loadFingerprints(): Promise<ServerFingerprint[]> {
        const fingerprints = await this.fingerprintsService.getSshFingerprints();
        return Object.entries(fingerprints).map(([algorithm, value]) => ({ algorithm, label: ALGORITHM_LABELS[algorithm] ?? algorithm, value }));
    }
}
