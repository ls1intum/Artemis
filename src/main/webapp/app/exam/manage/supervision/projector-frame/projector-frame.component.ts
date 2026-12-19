import { Component } from '@angular/core';

/**
 * The full-window shell of the projector routes.
 *
 * It fills the viewport, so the display inside uses the whole window of whatever projector it runs on instead of
 * being scaled onto a fixed 16:9 stage: on a 16:10, ultrawide or 4:3 projector the header and the footer span the
 * full width and no letterbox bars appear. Everything inside sizes itself in viewport units, so the layout keeps its
 * proportions at any window size. The shell also carries the viewport and stage test ids of the E2E layout contract.
 */
@Component({
    selector: 'jhi-projector-frame',
    templateUrl: './projector-frame.component.html',
    styleUrl: './projector-frame.component.css',
})
export class ProjectorFrameComponent {}
