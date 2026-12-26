import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MockPipe } from 'ng-mocks';
import { of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { InteractiveSlidesApi } from 'app/openapi/api/interactive-slides-api';
import { InteractiveSlides } from 'app/openapi/model/interactive-slides';
import { InteractiveSlidesViewerComponent } from './interactive-slides-viewer.component';

const SLIDES: InteractiveSlides = {
    entryPath: 's/deck',
    sizeBytes: 1000,
    fileCount: 3,
    uploadedDate: '2026-12-08T10:00:00Z',
    url: '/api/lecture/public/interactive-slides/token/s/deck',
};

describe('InteractiveSlidesViewerComponent', () => {
    let fixture: ComponentFixture<InteractiveSlidesViewerComponent>;
    let getInteractiveSlides: ReturnType<typeof vi.fn>;

    function create(active: boolean): void {
        TestBed.configureTestingModule({
            imports: [InteractiveSlidesViewerComponent],
            providers: [{ provide: InteractiveSlidesApi, useValue: { getInteractiveSlides } }],
        }).overrideComponent(InteractiveSlidesViewerComponent, {
            remove: { imports: [ArtemisTranslatePipe] },
            add: { imports: [MockPipe(ArtemisTranslatePipe, (value) => value ?? '')] },
        });
        fixture = TestBed.createComponent(InteractiveSlidesViewerComponent);
        fixture.componentRef.setInput('lectureId', 7);
        fixture.componentRef.setInput('unitId', 11);
        fixture.componentRef.setInput('active', active);
        fixture.detectChanges();
    }

    function frame(): HTMLIFrameElement | null {
        return fixture.nativeElement.querySelector('[data-testid=interactive-slides-frame]');
    }

    beforeEach(() => {
        getInteractiveSlides = vi.fn().mockReturnValue(of(SLIDES));
    });

    it('does not ask the server while the unit is collapsed', () => {
        create(false);

        expect(getInteractiveSlides).not.toHaveBeenCalled();
        expect(frame()).toBeNull();
    });

    it('loads the slides once the unit is opened, and only once', () => {
        create(false);

        fixture.componentRef.setInput('active', true);
        fixture.detectChanges();
        fixture.componentRef.setInput('active', false);
        fixture.detectChanges();
        fixture.componentRef.setInput('active', true);
        fixture.detectChanges();

        expect(getInteractiveSlides).toHaveBeenCalledOnce();
        expect(getInteractiveSlides).toHaveBeenCalledWith(7, 11);
    });

    it('loads the slides of the next unit when the unit changes while the viewer stays', () => {
        const next: InteractiveSlides = { ...SLIDES, url: '/api/lecture/public/interactive-slides/other-token/' };
        create(true);
        expect(frame()!.getAttribute('src')).toBe(SLIDES.url);
        getInteractiveSlides.mockReturnValue(of(next));

        fixture.componentRef.setInput('unitId', 12);
        fixture.detectChanges();

        expect(getInteractiveSlides).toHaveBeenCalledTimes(2);
        expect(getInteractiveSlides).toHaveBeenLastCalledWith(7, 12);
        expect(frame()!.getAttribute('src')).toBe(next.url);
    });

    it('does not show the slides of the previous unit under a unit that has none', () => {
        create(true);
        getInteractiveSlides.mockReturnValue(of(null));

        fixture.componentRef.setInput('unitId', 12);
        fixture.detectChanges();

        expect(frame()).toBeNull();
    });

    it('runs the slides in a frame without the origin of Artemis', () => {
        create(true);

        const element = frame()!;
        expect(element).not.toBeNull();
        expect(element.getAttribute('src')).toBe(SLIDES.url);
        expect(element.hasAttribute('credentialless')).toBe(true);
        const sandbox = element.getAttribute('sandbox')!.split(' ');
        expect(sandbox).toContain('allow-scripts');
        // allow-same-origin would give the lecturer's code the session of the student.
        expect(sandbox).not.toContain('allow-same-origin');
        expect(element.getAttribute('referrerpolicy')).toBe('no-referrer');
        expect(element.getAttribute('allow')).toBe('fullscreen');
    });

    it('offers the slides in a new tab that cannot reach the opener', () => {
        create(true);

        const link: HTMLAnchorElement = fixture.nativeElement.querySelector('[data-testid=interactive-slides-open]');
        expect(link.getAttribute('href')).toBe(SLIDES.url);
        expect(link.target).toBe('_blank');
        expect(link.rel).toContain('noopener');
    });

    it('shows nothing when the unit has no interactive slides', () => {
        // The server answers 204, which the HTTP client turns into a null body.
        getInteractiveSlides.mockReturnValue(of(null));
        create(true);

        expect(frame()).toBeNull();
        expect(fixture.nativeElement.querySelector('[data-testid=interactive-slides-error]')).toBeNull();
        expect(fixture.nativeElement.textContent.trim()).toBe('');
    });

    it('shows an error with a retry that asks for a new address', () => {
        getInteractiveSlides.mockReturnValueOnce(throwError(() => new Error('failed')));
        create(true);
        expect(fixture.nativeElement.querySelector('[data-testid=interactive-slides-error]')).not.toBeNull();

        fixture.nativeElement.querySelector('[data-testid=interactive-slides-retry]').click();
        fixture.detectChanges();

        expect(getInteractiveSlides).toHaveBeenCalledTimes(2);
        expect(frame()).not.toBeNull();
    });

    it('reloads with a new token on request', () => {
        create(true);
        getInteractiveSlides.mockReturnValue(of({ ...SLIDES, url: '/api/lecture/public/interactive-slides/token2/s/deck' }));

        fixture.nativeElement.querySelector('[data-testid=interactive-slides-reload]').click();
        fixture.detectChanges();

        expect(frame()!.getAttribute('src')).toBe('/api/lecture/public/interactive-slides/token2/s/deck');
    });
});
