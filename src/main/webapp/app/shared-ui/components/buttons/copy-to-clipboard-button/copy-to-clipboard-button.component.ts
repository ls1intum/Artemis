import { Component, input, signal } from '@angular/core';
import { faCopy } from '@fortawesome/free-regular-svg-icons/faCopy';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { CdkCopyToClipboard } from '@angular/cdk/clipboard';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { TumAetUiButtonDirective, type TumAetUiButtonVariant } from '@tumaet/ui-angular/button';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';

@Component({
    selector: 'jhi-copy-to-clipboard-button',
    templateUrl: './copy-to-clipboard-button.component.html',
    imports: [TumAetUiButtonDirective, TumAetUiTooltipDirective, CdkCopyToClipboard, FaIconComponent, ArtemisTranslatePipe],
})
export class CopyToClipboardButtonComponent {
    protected readonly faCopy = faCopy;
    protected readonly faCheck = faCheck;

    copyText = input.required<string>();
    class = input<string>('');
    variant = input<TumAetUiButtonVariant>('text');
    labelKey = input('global.generic.copy');

    wasCopied = signal<boolean>(false);

    private copiedTimer: ReturnType<typeof setTimeout> | undefined;

    /**
     * show the copied state for 2 seconds, but only if the browser accepted the copy; a refused copy clears it
     * @param copied whether the text reached the clipboard, as reported by the CDK
     */
    onCopyFinished = (copied: boolean): void => {
        clearTimeout(this.copiedTimer);
        this.copiedTimer = undefined;
        this.wasCopied.set(copied);
        if (copied) {
            this.copiedTimer = setTimeout(() => this.wasCopied.set(false), 2000);
        }
    };
}
