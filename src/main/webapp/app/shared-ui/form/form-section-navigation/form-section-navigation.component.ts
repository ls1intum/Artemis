import { Component, DestroyRef, ElementRef, afterNextRender, afterRenderEffect, computed, inject, input, signal, viewChild } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FaIconComponent } from '@fortawesome/angular-fontawesome';
import { faCheck } from '@fortawesome/free-solid-svg-icons/faCheck';
import { faChevronDown } from '@fortawesome/free-solid-svg-icons/faChevronDown';
import { faCircleExclamation } from '@fortawesome/free-solid-svg-icons/faCircleExclamation';
import { fromEvent, merge } from 'rxjs';
import { TranslateDirective } from 'app/foundation/language/translate.directive';
import { ArtemisTranslatePipe } from 'app/foundation/pipes/artemis-translate.pipe';
import { findActiveSection, scrollToFormSection } from 'app/shared-ui/form/form-section/form-section-scroll';
import { FormSectionStatus } from 'app/shared-ui/form/form-section/form-section-status';

/**
 * Lists the sections of a form, shows which of them are complete and scrolls to them. It is a panel beside the form, or, where the
 * form is narrow, a button with the current section that opens the list. The layout around it is `form-page` in layout.css.
 */
@Component({
    selector: 'jhi-form-section-navigation',
    templateUrl: './form-section-navigation.component.html',
    styleUrl: './form-section-navigation.component.css',
    imports: [FaIconComponent, TranslateDirective, ArtemisTranslatePipe],
    host: {
        '(document:click)': 'closeOnOutsideClick($event)',
        '(keydown.escape)': 'closeWithEscape()',
    },
})
export class FormSectionNavigationComponent {
    private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
    private readonly destroyRef = inject(DestroyRef);

    /** The sections in the order of the page. The title of each is the id of its heading. */
    readonly sections = input.required<FormSectionStatus[]>();

    private readonly menuButton = viewChild.required<ElementRef<HTMLButtonElement>>('menuButton');

    protected readonly faCheck = faCheck;
    protected readonly faChevronDown = faChevronDown;
    protected readonly faCircleExclamation = faCircleExclamation;

    protected readonly open = signal(false);
    private readonly activeTitle = signal<string | undefined>(undefined);
    protected readonly activeIndex = computed(() =>
        Math.max(
            0,
            this.sections().findIndex((section) => section.title === this.activeTitle()),
        ),
    );
    protected readonly activeSection = computed<FormSectionStatus | undefined>(() => this.sections()[this.activeIndex()]);
    protected readonly invalidCount = computed(() => this.sections().filter((section) => !section.valid).length);

    /** Changes only when sections appear, disappear or move, not when the status of one changes, which can happen with every key. */
    private readonly titles = computed(() => this.sections().map((section) => section.title), {
        equal: (previous, next) => previous.length === next.length && previous.every((title, index) => title === next[index]),
    });

    /** The scroll area of the page. */
    private content?: HTMLElement;
    /** The clicked section. It stays active although the page may end before the section reaches the top. */
    private pinnedTitle?: string;
    private scrolling = false;

    constructor() {
        afterNextRender(() => this.observeContent());
        // The headings of a changed list are in the page only after it is rendered.
        afterRenderEffect({ read: () => this.updateActiveSection(this.titles()) });
    }

    protected goTo(section: FormSectionStatus): void {
        this.open.set(false);
        this.pinnedTitle = section.title;
        this.scrolling = false;
        this.activeTitle.set(section.title);
        scrollToFormSection(section.title);
    }

    protected closeOnOutsideClick(event: Event): void {
        if (!this.host.nativeElement.contains(event.target as Node)) {
            this.open.set(false);
        }
    }

    protected closeWithEscape(): void {
        if (this.open()) {
            this.open.set(false);
            this.menuButton().nativeElement.focus();
        }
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
                this.updateActiveSection(this.titles());
            });
        fromEvent(content, 'scrollend', passive)
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(() => (this.scrolling = false));
        // A pointer can drag the scrollbar, which causes no other input event.
        merge(...['wheel', 'touchmove', 'keydown', 'pointerdown'].map((type) => fromEvent(content, type, passive)))
            .pipe(takeUntilDestroyed(this.destroyRef))
            .subscribe(() => this.unpin());
        this.updateActiveSection(this.titles());
    }

    /** Input of the user releases the clicked section, but not while the page is still scrolling to it. */
    private unpin(): void {
        // Without "scrollend" (Safari before 26.2) the end of scrolling is unknown, so any input releases the section.
        if (!this.scrolling || !('onscrollend' in window)) {
            this.pinnedTitle = undefined;
        }
    }

    private updateActiveSection(titles: string[]): void {
        if (!this.content || (this.pinnedTitle !== undefined && titles.includes(this.pinnedTitle))) {
            return;
        }
        this.pinnedTitle = undefined;
        const headings = titles.flatMap((title) => {
            const heading = document.getElementById(title);
            return heading ? [{ title, top: heading.getBoundingClientRect().top }] : [];
        });
        const { scrollTop, clientHeight, scrollHeight } = this.content;
        // A page that is too short to scroll is at its start. The position can be a fraction of a pixel short of the end.
        const atEnd = scrollTop > 0 && scrollTop + clientHeight >= scrollHeight - 1;
        this.activeTitle.set(findActiveSection(headings, this.content.getBoundingClientRect().top, atEnd));
    }
}
