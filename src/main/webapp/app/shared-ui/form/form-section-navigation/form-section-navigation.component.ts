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
import { getReadingPosition, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';

/**
 * The bar above a form that lists its sections, shows which of them are complete and scrolls to them. The line below each section fills
 * while the page scrolls through it. Where the titles do not fit side by side, the bar shows the icons only. The layout around it is
 * `form-page` in layout.css.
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
    /** Where the page is scrolled to: the index of the section and, after the decimal point, how much of it has passed. */
    protected readonly position = signal(0);
    /** The clicked section. It stays active although the page may end before the section reaches the top. */
    private readonly pinnedTitle = signal<string | undefined>(undefined);
    protected readonly activeIndex = computed(() => {
        const pinnedIndex = this.sections().findIndex((section) => section.title === this.pinnedTitle());
        return pinnedIndex >= 0 ? pinnedIndex : Math.min(Math.floor(this.position()), this.sections().length - 1);
    });

    /** Changes only when sections appear, disappear or move, not when the status of one changes, which can happen with every key. */
    private readonly titles = computed(() => this.sections().map((section) => section.title), {
        equal: (previous, next) => previous.length === next.length && previous.every((title, index) => title === next[index]),
    });
    protected readonly icons = computed(() => this.titles().map(getFormSectionIcon));

    /** The scroll area of the page. */
    private content?: HTMLElement;
    private scrolling = false;
    /** Whether the next scrolling leaves the clicked section. Until then it stays active, for example while the user fills in its fields. */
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
        this.pinnedTitle.set(section.title);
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
                    this.pinnedTitle.set(undefined);
                }
                this.updatePosition();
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
        if (!titles.includes(this.pinnedTitle() ?? '')) {
            this.pinnedTitle.set(undefined);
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
        this.updatePosition();
    }

    private updatePosition(): void {
        if (this.content) {
            const contentTop = this.content.getBoundingClientRect().top - this.content.scrollTop;
            const sectionTops = this.findSections(this.titles()).map((section) => section.getBoundingClientRect().top - contentTop);
            this.position.set(getReadingPosition(sectionTops, this.content));
        }
    }

    private findSections(titles: string[]): Element[] {
        return titles.flatMap((title) => {
            const heading = document.getElementById(title);
            return heading ? [heading.closest('section') ?? heading] : [];
        });
    }
}
