import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { CdkPortalOutlet, TemplatePortal } from '@angular/cdk/portal';
import { PageFooterDirective } from 'app/shared-ui/page-footer/page-footer.directive';
import { PageFooterService } from 'app/shared-ui/page-footer/page-footer.service';

/** A shell with an outlet next to its scroll region, and a page inside the scroll region. */
@Component({
    imports: [CdkPortalOutlet, PageFooterDirective],
    template: `
        <div data-testid="shell">
            <div data-testid="scroll-region">
                @if (showsFooter()) {
                    <div *jhiPageFooter data-testid="footer">Save</div>
                }
            </div>
            <ng-template [cdkPortalOutlet]="pageFooterService.portal()" />
        </div>
    `,
})
class ShellHostComponent {
    protected readonly pageFooterService = TestBed.inject(PageFooterService);
    readonly showsFooter = signal(true);
}

describe('PageFooterDirective', () => {
    let fixture: ComponentFixture<ShellHostComponent>;
    let service: PageFooterService;

    const query = (selector: string): HTMLElement | null => fixture.nativeElement.querySelector(selector);

    beforeEach(async () => {
        service = TestBed.inject(PageFooterService);
        fixture = TestBed.createComponent(ShellHostComponent);
    });

    it('shows the footer where it is declared when the shell has no outlet', async () => {
        fixture.detectChanges();
        await fixture.whenStable();

        expect(query('[data-testid="scroll-region"] [data-testid="footer"]')).not.toBeNull();
        expect(service.portal()).toBeUndefined();
    });

    it('moves the footer next to the scroll region when the shell has an outlet', async () => {
        service.hasOutlet.set(true);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(query('[data-testid="scroll-region"] [data-testid="footer"]')).toBeNull();
        expect(query('[data-testid="shell"] > [data-testid="footer"]')).not.toBeNull();
        expect(service.portal()).toBeInstanceOf(TemplatePortal);
    });

    it('removes the footer from the outlet when the page goes away', async () => {
        service.hasOutlet.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        expect(query('[data-testid="footer"]')).not.toBeNull();

        fixture.componentInstance.showsFooter.set(false);
        fixture.detectChanges();
        await fixture.whenStable();

        expect(query('[data-testid="footer"]')).toBeNull();
        expect(service.portal()).toBeUndefined();
    });

    it('keeps the footer of the next page when the previous page goes away afterwards', async () => {
        service.hasOutlet.set(true);
        fixture.detectChanges();
        await fixture.whenStable();
        const nextPagesPortal = {} as TemplatePortal;
        service.portal.set(nextPagesPortal);

        fixture.destroy();

        expect(service.portal()).toBe(nextPagesPortal);
    });
});
