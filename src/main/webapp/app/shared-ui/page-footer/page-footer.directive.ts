import { DestroyRef, Directive, EmbeddedViewRef, OnInit, TemplateRef, ViewContainerRef, inject } from '@angular/core';
import { TemplatePortal } from '@angular/cdk/portal';
import { PageFooterService } from 'app/shared-ui/page-footer/page-footer.service';

/**
 * Puts the element it is used on at the bottom of the page, below the scroll region of the shell.
 *
 * Use it as `<jhi-form-footer *jhiPageFooter />`. A page without such a shell, for example a component in a test, shows the
 * element where it is declared. The shell announces its outlet before the pages inside it are created, so the place is
 * decided once, when the page is created.
 */
@Directive({
    selector: '[jhiPageFooter]',
})
export class PageFooterDirective implements OnInit {
    private readonly templateRef = inject<TemplateRef<unknown>>(TemplateRef);
    private readonly viewContainerRef = inject(ViewContainerRef);
    private readonly pageFooterService = inject(PageFooterService);

    private inlineView?: EmbeddedViewRef<unknown>;
    private portal?: TemplatePortal;

    constructor() {
        inject(DestroyRef).onDestroy(() => this.release());
    }

    ngOnInit(): void {
        if (this.pageFooterService.hasOutlet()) {
            this.portal = new TemplatePortal(this.templateRef, this.viewContainerRef);
            this.pageFooterService.portal.set(this.portal);
        } else {
            this.inlineView = this.viewContainerRef.createEmbeddedView(this.templateRef);
        }
    }

    private release(): void {
        // A page that replaces another one may already have set its own footer, which stays.
        if (this.portal && this.pageFooterService.portal() === this.portal) {
            this.pageFooterService.portal.set(undefined);
        }
        this.portal = undefined;
        this.inlineView?.destroy();
        this.inlineView = undefined;
    }
}
