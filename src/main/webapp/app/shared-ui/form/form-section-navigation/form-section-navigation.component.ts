import { Component, DestroyRef, ElementRef, afterNextRender, afterRenderEffect, computed, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { TumAetUiTooltipDirective } from '@tumaet/ui-angular/tooltip';
import { fromEvent, merge } from 'rxjs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { getFormSectionIcon } from 'app/shared-ui/form/form-section-navigation/form-section-icons';
import { VisibleRange, getVisibleRange, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';

/**
 * The bar above a form that lists its sections, shows which of them are complete and scrolls to them. The line below each section shows
 * which part of it is visible, or that it is complete. Where the titles do not fit side by side, the bar shows the icons only. The layout
 * around it is `form-page` in layout.css.
 */
@Component({
    selector: 'jhi-form-section-navigation',
    templateUrl: './form-section-navigation.component.html',
    styleUrl: './form-section-navigation.component.css',
    imports: [FaIconComponent, TranslateDirective, ArtemisTranslatePipe, TumAetUiTooltipDirective],
})
export class FormSectionNavigationComponent {
    private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly destroyRef = inject(DestroyRef);

    /** The sections in the order of the page. The title of each is the id of its heading. */
    readonly sections = input.required<FormSectionStatus[]>();

    private readonly list = viewChild.required<ElementRef<HTMLElement>>('list');

    protected readonly faCheck = faCheck;
    protected readonly faCircleExclamation = faCircleExclamation;

    protected readonly iconsOnly = signal(false);
    protected readonly visibleRange = signal<VisibleRange>({ start: 0, end: 0 });
    /** Whether each section is visible. Less than a hundredth of it does not count, because the browser can stop a fraction of a pixel beside it. */
    protected readonly inView = computed(() => {
        const { start, end } = this.visibleRange();
        return this.sections().map((_, index) => Math.min(end, index + 1) - Math.max(start, index) > 0.01);
    });
    /** The clicked section. It stays marked until the user scrolls on, because the page may end before the section reaches the top. */
    protected readonly clickedTitle = signal<string | undefined>(undefined);

    /** Changes only when sections appear, disappear or move, not when the status of one changes, which can happen with every key. */
    private readonly titles = computed(() => this.sections().map((section) => section.title), {
        equal: (previous, next) => previous.length === next.length && previous.every((title, index) => title === next[index]),
    });
    protected readonly icons = computed(() => this.titles().map(getFormSectionIcon));

    /** The scroll area of the page. */
    private content?: HTMLElement;
    private scrolling = false;
    /** Whether the next scrolling leaves the clicked section. Until then it stays marked, for example while the user fills in its fields. */
    private released = false;
    /** Watches everything that decides about the layout: the bar, its titles, which change with the language, and the height of the sections. */
    private readonly resizeObserver = new ResizeObserver(() => this.updateLayout());

    constructor() {
        afterNextRender({ earlyRead: () => this.observeContent() });
        // The headings of a changed list are in the page only after it is rendered.
        afterRenderEffect({ read: () => this.observeSections(this.titles()) });
        this.destroyRef.onDestroy(() => this.resizeObserver.disconnect());
    }

    protected goTo(section: FormSectionStatus): void {
        this.clickedTitle.set(section.title);
        this.released = false;
        this.scrolling = false;
        scrollToFormSection(section.title);
    }

    private observeContent(): void {
        const content = this.host.nativeElement.closest('.form-page')?.querySelector<HTMLElement>('.page-scroll-layout__content');
        if (!content) {
            return;
        }
        this.content = content;
        const passive = { passive: true };
        fromEvent(content, 'scroll', passive)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(() => {
                this.scrolling = true;
                if (this.released) {
                    this.clickedTitle.set(undefined);
                }
                this.updateVisibleRange();
            });
        fromEvent(content, 'scrollend', passive)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(() => (this.scrolling = false));
        // A pointer can drag the scrollbar, which causes no other input event. The footer, which is not part of the content, scrolls to a field.
        merge(...['wheel', 'touchmove', 'keydown', 'pointerdown'].map((type) => fromEvent(document, type, passive)))
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(() => this.release());
    }

    private observeSections(titles: string[]): void {
        if (!titles.includes(this.clickedTitle() ?? '')) {
            this.clickedTitle.set(undefined);
        }
        const list = this.list().nativeElement;
        this.resizeObserver.disconnect();
        [list, ...list.querySelectorAll('.form-section-link-title'), ...(this.content ? [this.content] : []), ...this.findSections(titles)].forEach((element) =>
            this.resizeObserver.observe(element),
        );
        this.updateLayout();
    }

    /** Input of the user releases the clicked section, but not while the page is still scrolling to it. */
    private release(): void {
        // Without "scrollend" (Safari before 26.2) the end of scrolling is unknown, so any input releases the section.
        if (!this.scrolling || !('onscrollend' in window)) {
            this.released = true;
        }
    }

    private updateLayout(): void {
        const list = this.list().nativeElement;
        // Not a binding, because the titles have to be side by side to find out whether they fit.
        list.classList.remove('icons-only');
        this.iconsOnly.set(list.scrollWidth > list.clientWidth);
        list.classList.toggle('icons-only', this.iconsOnly());
        this.updateVisibleRange();
    }

    private updateVisibleRange(): void {
        if (this.content) {
            const contentTop = this.content.getBoundingClientRect().top - this.content.scrollTop;
            const sectionTops = this.findSections(this.titles()).map((section) => section.getBoundingClientRect().top - contentTop);
            this.visibleRange.set(getVisibleRange(sectionTops, this.content));
        }
    }

    private findSections(titles: string[]): Element[] {
        return titles.flatMap((title) => {
            const heading = document.getElementById(title);
            return heading ? [heading.closest('section') ?? heading] : [];
        });
    }
}
