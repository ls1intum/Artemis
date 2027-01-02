import { Component, effect, inject } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { FontAwesomeModule } from '@fortawesome/angular-fontawesome';
import { faArrowLeft } from '@fortawesome/free-solid-svg-icons/faArrowLeft';
import { faChevronLeft } from '@fortawesome/free-solid-svg-icons/faChevronLeft';
import { faChevronRight } from '@fortawesome/free-solid-svg-icons/faChevronRight';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiToggleSwitchComponent } from '@tumaet/ui-angular/toggle-switch';
import { ArtemisDatePipe } from 'app/foundation/pipes/artemis-date.pipe';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { LecturePlaybackService } from './lecture-playback.service';

@Component({
    selector: 'jhi-lecture-playback-bar',
    imports: [FormsModule, FontAwesomeModule, TumAetUiButtonDirective, TumAetUiToggleSwitchComponent, ArtemisTranslatePipe, ArtemisDatePipe],
    templateUrl: './lecture-playback-bar.component.html',
    host: {
        class: 'flex flex-wrap items-center gap-2 rounded bg-(--module-bg) px-2 py-1 shell-divider-b',
        '(document:visibilitychange)': 'visibilityChanged()',
        '(document:fullscreenchange)': 'fullscreenChanged()',
        '(document:keydown.escape)': 'escape($event)',
        '(document:focusin)': 'onInteraction($event)',
        '(document:pointerdown)': 'onInteraction($event)',
        '(document:keydown)': 'onInteraction($event)',
    },
})
export class LecturePlaybackBarComponent {
    protected readonly playback = inject(LecturePlaybackService);
    protected readonly back = faArrowLeft;
    protected readonly previous = faChevronLeft;
    protected readonly next = faChevronRight;
    protected readonly zone = Intl.DateTimeFormat().resolvedOptions().timeZone;

    constructor() {
        effect((cleanup) => {
            const date = this.playback.releaseDate();
            if (date) {
                const delay = Date.parse(date) - Date.now();
                if (delay + 500 < 2 ** 31) {
                    const timeout = setTimeout(() => void this.playback.advance(), Math.max(0, delay + 500));
                    cleanup(() => clearTimeout(timeout));
                }
            }
        });
    }

    protected onInteraction(event: Event): void {
        if (event.target instanceof Element && !event.target.closest('jhi-lecture-playback-bar')) {
            this.playback.stay();
        }
    }

    protected visibilityChanged(): void {
        if (document.hidden) {
            this.playback.stay();
            this.playback.current()?.history?.flush();
        }
    }

    protected fullscreenChanged(): void {
        if (!document.fullscreenElement) {
            this.playback.stay();
        }
    }

    protected escape(event: Event): void {
        if (!this.playback.current()?.exerciseId && !event.defaultPrevented && !document.fullscreenElement && !document.querySelector('[aria-modal="true"]')) {
            void this.playback.exit();
        }
    }
}
