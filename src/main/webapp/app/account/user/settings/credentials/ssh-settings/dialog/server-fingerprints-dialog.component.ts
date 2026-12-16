import { Component, computed, inject, model, resource } from '@angular/core';
import { AccountService } from 'app/core/auth/account.service';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { faCircleNotch } from '@fortawesome/free-solid-svg-icons/faCircleNotch';
import { faGhost } from '@fortawesome/free-solid-svg-icons/faGhost';
import { TumAetUiDialogComponent } from '@tumaet/ui-angular/dialog';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SshService } from '../ssh.service';

const ALGORITHM_LABELS: Readonly<Record<string, string>> = {
    EdDSA: 'Ed25519',
    EC: 'ECDSA',
};

interface ServerSshFingerprint {
    algorithm: string;
    label: string;
    value: string;
}

@Component({
    selector: 'jhi-server-fingerprints-dialog',
    templateUrl: './server-fingerprints-dialog.component.html',
    imports: [TumAetUiDialogComponent, TranslateDirective, ArtemisTranslatePipe, FaIconComponent],
})
export class ServerFingerprintsDialogComponent {
    private readonly accountService = inject(AccountService);
    private readonly sshService = inject(SshService);

    readonly visible = model(false);

    protected readonly gitAuthenticationGuideUrl = computed(() => {
        const guide = this.accountService.isAtLeastTutor() ? 'instructor/integrations' : 'student/tools-reference';
        return `https://docs.artemis.tum.de/${guide}/integrated-code-lifecycle`;
    });

    protected readonly faCircleExclamation = faCircleExclamation;
    protected readonly faCircleNotch = faCircleNotch;
    protected readonly faGhost = faGhost;

    protected readonly fingerprintsResource = resource({
        loader: () => this.loadFingerprints(),
    });

    private async loadFingerprints(): Promise<ServerSshFingerprint[]> {
        const fingerprints = await this.sshService.getServerSshFingerprints();
        return Object.entries(fingerprints).map(([algorithm, value]) => ({ algorithm, label: ALGORITHM_LABELS[algorithm] ?? algorithm, value }));
    }
}
