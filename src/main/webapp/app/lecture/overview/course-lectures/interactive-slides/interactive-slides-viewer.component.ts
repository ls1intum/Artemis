import { ChangeDetectionStrategy, Component, DestroyRef, effect, inject, input, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';
import { TumAetUiButtonDirective } from '@tumaet/ui-angular/button';
import { TumAetUiMessageComponent } from '@tumaet/ui-angular/message';
import { TumAetUiProgressSpinnerComponent } from '@tumaet/ui-angular/progress-spinner';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { SafeResourceUrlPipe } from 'app/foundation/pipes/safe-resource-url.pipe';
import { InteractiveSlidesApi } from 'app/openapi/api/interactive-slides-api';
import { InteractiveSlides } from 'app/openapi/model/interactive-slides';

/**
 * Shows the interactive slides of an attachment video unit, if the lecturer uploaded any: an HTML presentation that runs in the browser.
 * <p>
 * The slides are lecturer-supplied code. They run in a frame without the identity of the student: the server answers every file of the slides with a
 * content security policy that sandboxes it without {@code allow-same-origin}, so the frame has an opaque origin, no access to the cookies and storage of
 * Artemis and no way to call its API as the student. The sandbox attribute below repeats this for the embedded case. The address that is loaded carries
 * a token that the server issued for this student and this version of the slides, which is the only proof of access the frame has.
 */
@Component({
    selector: 'jhi-interactive-slides-viewer',
    templateUrl: './interactive-slides-viewer.component.html',
    changeDetection: ChangeDetectionStrategy.OnPush,
    imports: [SafeResourceUrlPipe, ArtemisTranslatePipe, TumAetUiButtonDirective, TumAetUiMessageComponent, TumAetUiProgressSpinnerComponent],
})
export class InteractiveSlidesViewerComponent {
    private readonly interactiveSlidesApi = inject(InteractiveSlidesApi);
    private readonly destroyRef = inject(DestroyRef);

    readonly lectureId = input.required<number>();
    readonly unitId = input.required<number>();
    /** The slides are requested only once the unit is open, so a collapsed unit does not cost a request. */
    readonly active = input(true);
    /** The title of the unit, used as the accessible name of the frame. */
    readonly title = input<string>();

    protected readonly slides = signal<InteractiveSlides | undefined>(undefined);
    protected readonly isLoading = signal(false);
    protected readonly loadFailed = signal(false);
    /** The unit that was requested last. The viewer can stay while the student moves on to another unit, for example in a learning path, and then has to load that unit. */
    private requestedUnit: string | undefined;
    private request: Subscription | undefined;

    constructor() {
        this.destroyRef.onDestroy(() => this.request?.unsubscribe());
        effect(() => {
            const lectureId = this.lectureId();
            const unitId = this.unitId();
            if (this.active() && untracked(() => this.requestedUnit) !== `${lectureId}/${unitId}`) {
                untracked(() => {
                    // The deck of the previous unit must not stay visible under the title of this one
                    this.slides.set(undefined);
                    this.load(lectureId, unitId);
                });
            }
        });
    }

    /** Asks for a new address, which carries a new token. The slides restart on their first page. */
    protected reload(): void {
        this.load(this.lectureId(), this.unitId());
    }

    private load(lectureId: number, unitId: number): void {
        this.requestedUnit = `${lectureId}/${unitId}`;
        // The answer to a request for another unit, or an earlier request for this one, must not replace the slides
        this.request?.unsubscribe();
        this.isLoading.set(true);
        this.loadFailed.set(false);
        this.request = this.interactiveSlidesApi.getInteractiveSlides(lectureId, unitId).subscribe({
            // The server answers 204 without a body when the unit has no interactive slides.
            next: (slides) => {
                this.slides.set(slides?.url ? slides : undefined);
                this.isLoading.set(false);
            },
            error: () => {
                this.loadFailed.set(true);
                this.isLoading.set(false);
            },
        });
    }
}
