import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Router, provideRouter } from '@angular/router';
import { TranslateService } from '@ngx-translate/core';
import { MockTranslateService } from 'test/helpers/mocks/service/mock-translate.service';
import { IrisCitationTextComponent } from './iris-citation-text.component';
import { MarkdownRenderService } from 'app/foundation/service/markdown-render.service';
import { IrisCitationMetaDTO } from 'app/iris/shared/entities/iris-citation-meta-dto.model';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { Subject, of, throwError } from 'rxjs';
import { AlertService } from 'app/foundation/service/alert.service';
import { IrisMaterialVersionService } from 'app/iris/overview/services/iris-material-version.service';
import { escapeHtml, formatCitationLabel, parseCitation, removeCitationBlocks, replaceCitationBlocks, resolveCitationTypeClass } from './iris-citation-text.util';
import { LECTURE_DEEP_LINK_NAVIGATION_STATE } from 'app/lecture/overview/course-lectures/lecture-deep-link.model';

describe('IrisCitationTextComponent', async () => {
    let fixture: ComponentFixture<IrisCitationTextComponent>;

    const renderIn = async (target: ComponentFixture<IrisCitationTextComponent>, text: string, citationInfo: IrisCitationMetaDTO[] = []) => {
        const renderer = vi.spyOn(TestBed.inject(MarkdownRenderService), 'render');
        target.componentRef.setInput('text', text);
        target.componentRef.setInput('citationInfo', citationInfo);
        target.detectChanges();
        await renderer.mock.results.at(-1)?.value;
        target.detectChanges();
        return target.nativeElement as HTMLElement;
    };
    const render = (text: string, citationInfo: IrisCitationMetaDTO[] = []) => renderIn(fixture, text, citationInfo);

    const rect = (left: number, right: number): DOMRect =>
        ({
            left,
            right,
            top: 0,
            bottom: 50,
            width: right - left,
            height: 50,
            x: left,
            y: 0,
            toJSON: () => ({}),
        }) as DOMRect;

    const rectWithVertical = (left: number, right: number, top: number, bottom: number): DOMRect =>
        ({
            left,
            right,
            top,
            bottom,
            width: right - left,
            height: bottom - top,
            x: left,
            y: top,
            toJSON: () => ({}),
        }) as DOMRect;

    const setupTooltip = async () => {
        const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: 'L', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];
        const el = await render('[cite:L:7::::Key:Summary]', citationInfo);
        const citation = el.querySelector('.iris-citation--has-summary') as HTMLElement;
        const summary = citation.querySelector('.iris-citation__summary') as HTMLElement;

        expect(citation).toBeTruthy();
        return { el, citation, summary };
    };

    const mockClosestBoundaries = (citation: HTMLElement, el: HTMLElement) => {
        const originalClosest = citation.closest.bind(citation);
        vi.spyOn(citation, 'closest').mockImplementation((selector: string) => {
            if (selector === '.bubble-left') return el;
            if (selector === 'div.messages') return el;
            if (selector === 'jhi-iris-citation-text') return el;
            return originalClosest(selector);
        });
    };

    afterEach(() => {
        vi.restoreAllMocks();
    });

    beforeEach(() => {
        TestBed.configureTestingModule({
            imports: [IrisCitationTextComponent],
            providers: [provideHttpClient(), provideRouter([]), { provide: TranslateService, useClass: MockTranslateService }],
        });

        fixture = TestBed.createComponent(IrisCitationTextComponent);
    });

    it('renders text without citations', async () => {
        const el = await render('Hello world');
        expect(el.textContent).toContain('Hello world');
    });

    it('reveals a text that is still being written without rendering it again', async () => {
        const renderer = vi.spyOn(TestBed.inject(MarkdownRenderService), 'render').mockResolvedValue('<p>Hello <strong>world</strong></p>');
        fixture.componentRef.setInput('shownLength', 0);
        await render('Hello **world**');
        const host = fixture.nativeElement as HTMLElement;
        expect(host.textContent).toBe('');

        for (const [shown, text] of [
            [11, 'Hello wo'],
            [15, 'Hello world'],
        ] as const) {
            fixture.componentRef.setInput('shownLength', shown);
            fixture.detectChanges();
            expect(host.textContent).toBe(text);
            expect(host.querySelector('strong')).not.toBeNull();
        }
        expect(renderer).toHaveBeenCalledOnce();
    });

    it('shows an earlier version of a growing text although a newer one is already requested', async () => {
        const first = Promise.withResolvers<string>();
        vi.spyOn(TestBed.inject(MarkdownRenderService), 'render')
            .mockReturnValueOnce(first.promise)
            .mockReturnValueOnce(new Promise(() => {}));
        fixture.componentRef.setInput('text', 'one');
        fixture.componentRef.setInput('shownLength', 3);
        fixture.detectChanges();
        fixture.componentRef.setInput('text', 'one two');
        fixture.detectChanges();
        first.resolve('<p>one</p>');

        await vi.waitFor(() => {
            fixture.detectChanges();
            expect((fixture.nativeElement as HTMLElement).textContent).toBe('one');
        }, 5000);
    });

    it('shows the initial HTML until the text is rendered', async () => {
        const rendered = Promise.withResolvers<string>();
        vi.spyOn(TestBed.inject(MarkdownRenderService), 'render').mockReturnValue(rendered.promise);
        fixture.componentRef.setInput('initialHtml', '<p>last draft</p>');
        fixture.componentRef.setInput('text', 'final');
        fixture.detectChanges();
        expect((fixture.nativeElement as HTMLElement).textContent).toBe('last draft');

        rendered.resolve('<p>final</p>');
        await vi.waitFor(() => {
            fixture.detectChanges();
            expect((fixture.nativeElement as HTMLElement).textContent).toBe('final');
        }, 5000);
    });

    it('keeps the position of a formula that the server has drawn', async () => {
        const style = 'font-size:1.21em;display:inline-block;max-width:100%;overflow-x:auto;line-height:0;vertical-align:-0.2em';
        const formula = `<span class="artemis-math" style="${style}"><img alt="x" src="data:image/svg+xml;base64,PHN2Zy8+" style="width:1em;height:auto;max-width:none;vertical-align:bottom"></span>`;
        vi.spyOn(TestBed.inject(MarkdownRenderService), 'render').mockResolvedValue(
            `<p>${formula} <span class="artemis-math" style="position:fixed">y</span> [cite:L:7::::Key:Summary]</p>`,
        );
        const el = await render('$x$ [cite:L:7::::Key:Summary]');

        expect(el.querySelector('.artemis-math')?.getAttribute('style')).toBe(style);
        expect(el.querySelector('.artemis-math > img')?.hasAttribute('style')).toBe(true);
        expect(el.innerHTML).not.toContain('position');
        expect(el.querySelector('.iris-citation')).not.toBeNull();
    });

    it('does not let a citation marker inside an attribute add attributes to the element', async () => {
        const el = await render('![x [cite:L:7::::Key:a onerror=alert(1) b]](https://example.org/a.png)');

        const image = el.querySelector('img');
        expect(image).toBeTruthy();
        expect(Array.from(image!.attributes).map((attribute) => attribute.name)).not.toContain('onerror');
        expect(el.querySelectorAll('[onerror]')).toHaveLength(0);
    });

    it('requests images without a referrer after the citations are inserted', async () => {
        const el = await render('![chart](https://example.org/a.png) [cite:L:7::::Key:Summary]');

        expect(el.querySelector('img')?.getAttribute('referrerpolicy')).toBe('no-referrer');
    });

    it('keeps the styles of formulas next to a citation and removes other inline styles', async () => {
        const el = await render('The ratio is $\\frac{1}{2}$ [cite:L:7::::Key:Summary] <span style="color:red">x</span>');

        expect(el.querySelector('.katex')).toBeTruthy();
        expect(el.querySelectorAll('.katex [style]').length).toBeGreaterThan(0);
        expect(el.querySelector('span[style*="color"]')).toBeNull();
    });

    it('keeps the citation bubble markup that the sanitizer must not remove', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: 'L', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];
        const el = await render('[cite:L:7:3:::Key:Summary]', citationInfo);

        expect(el.querySelector('.iris-citation__icon svg path')).toBeTruthy();
        expect(el.querySelector('.iris-citation[data-course-id="1"][data-lecture-id="1"]')).toBeTruthy();
    });

    it('renders single citation with summary and lecture info', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: 'My Lecture', lectureUnitTitle: 'My Unit', lectureId: 1, courseId: 1 }];
        const el = await render('Hello [cite:L:7::::Keyword:Summary] world', citationInfo);

        expect(el.querySelector('.iris-citation')).toBeTruthy();
        expect(el.querySelector('.iris-citation__summary-text')?.textContent?.trim()).toBe('Summary');
        expect(el.querySelector('.iris-citation__summary-row--unit .iris-citation__summary-value')?.textContent?.trim()).toBe('My Unit');
        expect(el.querySelector('.iris-citation__summary-row--lecture .iris-citation__summary-value')?.textContent?.trim()).toBe('My Lecture');
    });

    it('hides unit row when lectureUnitTitle is empty but still shows lecture', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: 'Lecture', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];
        const el = await render('[cite:L:7::::MyKeyword:Summary]', citationInfo);

        expect(el.querySelector('.iris-citation__summary-row--unit')).toBeFalsy();
        expect(el.querySelector('.iris-citation__summary-row--lecture .iris-citation__summary-value')?.textContent?.trim()).toBe('Lecture');
    });

    it('hides lecture metadata when no unit or lecture title is available', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: '', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];
        const el = await render('[cite:L:7:::::Summary]', citationInfo);

        expect(el.querySelector('.iris-citation__summary-divider')).toBeFalsy();
        expect(el.querySelector('.iris-citation__summary-meta')).toBeFalsy();
    });

    it('renders group without summary section', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [
            { entityId: 1, lectureTitle: 'L1', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
            { entityId: 2, lectureTitle: 'L2', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
        ];
        const el = await render('[cite:L:1:::::] [cite:L:2:::::]', citationInfo);

        expect(el.querySelector('.iris-citation-group')).toBeTruthy();
        expect(el.querySelector('.iris-citation-group--has-summary')).toBeFalsy();
        expect(el.querySelector('.iris-citation__summary')).toBeFalsy();
    });

    it('does not render navigation controls when group has only one summary', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [
            { entityId: 1, lectureTitle: 'L1', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
            { entityId: 2, lectureTitle: 'L2', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
        ];
        const el = await render('[cite:L:1::::One:Summary] [cite:L:2:::::]', citationInfo);

        expect(el.querySelector('.iris-citation-group--has-summary')).toBeTruthy();
        expect(el.querySelector('.iris-citation__summary-item')).toBeTruthy();
        expect(el.querySelector('.iris-citation__nav')).toBeFalsy();
    });

    it('keeps citation bubble text unchanged when navigating grouped summaries', async () => {
        const citationInfo: IrisCitationMetaDTO[] = [
            { entityId: 1, lectureTitle: 'L1', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
            { entityId: 2, lectureTitle: 'L2', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
        ];
        const el = await render('[cite:L:1:5:::FirstKeyword:S1] [cite:F:2::::SecondKeyword:S2]', citationInfo);

        const group = el.querySelector('.iris-citation-group--has-summary') as HTMLElement;
        const bubbleText = group.querySelector('.iris-citation__text') as HTMLElement;
        const navButtons = group.querySelectorAll('.iris-citation__nav button') as NodeListOf<HTMLElement>;

        const initialText = bubbleText.textContent?.trim();

        navButtons[1].click();
        expect(bubbleText.textContent?.trim()).toBe(initialText);

        navButtons[0].click();
        expect(bubbleText.textContent?.trim()).toBe(initialText);
    });

    it('ignores an HTML navigation slot that has no generated citation summaries', async () => {
        await expect(render('<span data-iris-citation-navigation></span>')).resolves.toBeDefined();
        expect(fixture.nativeElement.querySelector('jhi-iris-citation-navigation')).toBeNull();
    });

    it('mounts named TUM controls, preserves focus and changes the active summary without navigating', async () => {
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        const citationInfo: IrisCitationMetaDTO[] = [
            { entityId: 1, lectureTitle: 'L1', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
            { entityId: 2, lectureTitle: 'L2', lectureUnitTitle: '', lectureId: 1, courseId: 1 },
        ];
        const el = await render('[cite:L:1::::First:S1] [cite:L:2::::Second:S2]', citationInfo);
        const next = el.querySelector('button[aria-label="artemisApp.iris.citation.next"]') as HTMLButtonElement;
        expect(next).not.toBeNull();
        next.focus();
        next.click();
        fixture.detectChanges();
        expect(document.activeElement).toBe(next);
        expect(el.querySelector('.iris-citation__summary-item.is-active')?.textContent).toContain('S2');
        expect(navigate).not.toHaveBeenCalled();

        await render('A replacement response without citations');
        expect(el.querySelector('jhi-iris-citation-navigation')).toBeNull();
        expect(next.isConnected).toBe(false);
    });

    describe('navigating to a citation', () => {
        const clickCitation = async (marker = '[cite:L:7:3:::Key:]') => {
            const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: 'L', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];
            const el = await render(marker, citationInfo);
            const citation = el.querySelector('.iris-citation--clickable') as HTMLElement;
            expect(citation).toBeTruthy();
            citation.click();
        };

        it('navigates to the citation target with lecture query parameters', async () => {
            const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

            await clickCitation();

            expect(navigate).toHaveBeenCalledWith(['/courses', '1', 'lectures', '1'], { queryParams: { unit: 7, page: 3 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
        });

        it('opens the lecture without query parameters when the cited unit id cannot be used', async () => {
            const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
            const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 0, lectureTitle: 'L', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];

            ((await render('[cite:L:0:3:::Key:]', citationInfo)).querySelector('.iris-citation--clickable') as HTMLElement).click();

            expect(navigate).toHaveBeenCalledExactlyOnceWith(['/courses', '1', 'lectures', '1']);
        });

        it('drops a page a citation cannot be honoured with, as a URL carrying the same value would be', async () => {
            const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

            await clickCitation('[cite:L:7:0:::Key:]');

            expect(navigate).toHaveBeenCalledWith(
                ['/courses', '1', 'lectures', '1'],
                expect.objectContaining({
                    queryParams: { unit: 7 },
                }),
            );
        });

        it.each(['', ' ', '\t'])('ignores a blank citation timestamp (%j)', async (timestamp) => {
            const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
            const citationInfo: IrisCitationMetaDTO[] = [{ entityId: 7, lectureTitle: 'L', lectureUnitTitle: '', lectureId: 1, courseId: 1 }];
            const el = await render('[cite:L:7:3:::Key:]', citationInfo);
            const citation = el.querySelector('.iris-citation--clickable') as HTMLElement;
            citation.setAttribute('data-timestamp', timestamp);
            citation.click();

            expect(navigate).toHaveBeenCalledWith(['/courses', '1', 'lectures', '1'], {
                queryParams: { unit: 7, page: 3 },
                state: LECTURE_DEEP_LINK_NAVIGATION_STATE,
            });
        });

        it('preserves a citation timestamp of zero', async () => {
            const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

            await clickCitation('[cite:L:7::0::Key:]');

            expect(navigate).toHaveBeenCalledWith(['/courses', '1', 'lectures', '1'], {
                queryParams: { unit: 7, timestamp: 0 },
                state: LECTURE_DEEP_LINK_NAVIGATION_STATE,
            });
        });
    });

    it('adjusts tooltip shift based on overflow', async () => {
        const { el, citation, summary } = await setupTooltip();

        mockClosestBoundaries(citation, el);

        const boundarySpy = vi.spyOn(el, 'getBoundingClientRect');
        const summarySpy = vi.spyOn(summary, 'getBoundingClientRect');

        const cases = [
            { boundary: rect(0, 200), summary: rect(50, 300), expected: '-100px' },
            { boundary: rect(100, 500), summary: rect(80, 200), expected: '20px' },
            { boundary: rect(0, 400), summary: rect(50, 200), expected: '0px' },
        ];

        cases.forEach(({ boundary, summary: summaryRect, expected }) => {
            boundarySpy.mockReturnValue(boundary);
            summarySpy.mockReturnValue(summaryRect);

            citation.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));

            expect(citation.style.getPropertyValue('--iris-citation-shift')).toBe(expected);
        });
    });

    describe('Vertical collision detection', () => {
        it('positions tooltip above when there is sufficient space', async () => {
            const { el, citation, summary } = await setupTooltip();

            mockClosestBoundaries(citation, el);

            // Vertical boundary top at y=0, summary top at y=82 → summary.top >= boundary.top → fits
            const boundarySpy = vi.spyOn(el, 'getBoundingClientRect').mockReturnValue(rectWithVertical(0, 400, 0, 600));
            const summarySpy = vi.spyOn(summary, 'getBoundingClientRect').mockReturnValue(rectWithVertical(50, 200, 82, 182));

            citation.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));

            expect(citation.style.getPropertyValue('--iris-citation-vertical-offset')).toBe('calc(-100% - 18px)');

            boundarySpy.mockRestore();
            summarySpy.mockRestore();
        });

        it('positions tooltip below when it overflows boundary top', async () => {
            const { el, citation, summary } = await setupTooltip();

            mockClosestBoundaries(citation, el);

            // Vertical boundary top at y=0, summary top at y=-10 → summary.top < boundary.top → overflow
            const boundarySpy = vi.spyOn(el, 'getBoundingClientRect').mockReturnValue(rectWithVertical(0, 400, 0, 600));
            const summarySpy = vi.spyOn(summary, 'getBoundingClientRect').mockReturnValue(rectWithVertical(50, 200, -10, 90));

            citation.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));

            expect(citation.style.getPropertyValue('--iris-citation-vertical-offset')).toBe('0px');

            boundarySpy.mockRestore();
            summarySpy.mockRestore();
        });

        it('works correctly with both horizontal and vertical collision', async () => {
            const { el, citation, summary } = await setupTooltip();

            mockClosestBoundaries(citation, el);

            // Summary overflows both boundaries (left and top)
            const boundarySpy = vi.spyOn(el, 'getBoundingClientRect').mockReturnValue(rectWithVertical(0, 400, 0, 600));
            const citationSpy = vi.spyOn(citation, 'getBoundingClientRect').mockReturnValue(rectWithVertical(10, 60, 40, 60));
            const summarySpy = vi.spyOn(summary, 'getBoundingClientRect').mockReturnValue(rectWithVertical(-105, 45, -78, 22));

            citation.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));

            expect(citation.style.getPropertyValue('--iris-citation-vertical-offset')).toBe('0px');
            expect(citation.style.getPropertyValue('--iris-citation-shift')).toBe('105px');

            boundarySpy.mockRestore();
            citationSpy.mockRestore();
            summarySpy.mockRestore();
        });

        it('adds flipped class when positioned below', async () => {
            const { el, citation, summary } = await setupTooltip();

            mockClosestBoundaries(citation, el);

            const boundarySpy = vi.spyOn(el, 'getBoundingClientRect').mockReturnValue(rectWithVertical(0, 400, 0, 600));
            const summarySpy = vi.spyOn(summary, 'getBoundingClientRect').mockReturnValue(rectWithVertical(50, 200, -10, 90));

            citation.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));

            expect(summary.classList.contains('iris-citation__summary--flipped')).toBe(true);

            boundarySpy.mockRestore();
            summarySpy.mockRestore();
        });

        it('removes flipped class when positioned above', async () => {
            const { el, citation, summary } = await setupTooltip();

            // First add flipped class
            summary.classList.add('iris-citation__summary--flipped');

            mockClosestBoundaries(citation, el);

            const boundarySpy = vi.spyOn(el, 'getBoundingClientRect').mockReturnValue(rectWithVertical(0, 400, 0, 600));
            const summarySpy = vi.spyOn(summary, 'getBoundingClientRect').mockReturnValue(rectWithVertical(50, 200, 82, 182));

            citation.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));

            expect(summary.classList.contains('iris-citation__summary--flipped')).toBe(false);

            boundarySpy.mockRestore();
            summarySpy.mockRestore();
        });

        it('removes flipped class on mouseout', async () => {
            const { citation, summary } = await setupTooltip();
            summary.classList.add('iris-citation__summary--flipped');

            citation.dispatchEvent(new MouseEvent('mouseout', { bubbles: true, relatedTarget: document.body }));

            expect(summary.classList.contains('iris-citation__summary--flipped')).toBe(false);
        });
    });

    describe('Citation click', () => {
        const meta = (): IrisCitationMetaDTO => ({
            entityId: 42,
            lectureTitle: 'Lecture',
            lectureUnitTitle: 'Unit',
            lectureId: 5,
            courseId: 9,
        });

        let navigate: ReturnType<typeof vi.spyOn>;
        let warning: ReturnType<typeof vi.spyOn>;
        let error: ReturnType<typeof vi.spyOn>;
        let getMaterialVersions: ReturnType<typeof vi.spyOn>;

        beforeEach(() => {
            navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
            warning = vi.spyOn(TestBed.inject(AlertService), 'warning').mockImplementation(() => undefined as any);
            error = vi.spyOn(TestBed.inject(AlertService), 'error').mockImplementation(() => undefined as any);
            getMaterialVersions = vi.spyOn(TestBed.inject(IrisMaterialVersionService), 'getMaterialVersions');
        });

        /** Every citation navigation carries this, so the lecture page knows a specific unit was asked for and can say so when it cannot find it. */
        const unitOnly = { unit: 42 };

        const clickCitation = async (text: string, citationInfo: IrisCitationMetaDTO[]) => {
            const el = await render(text, citationInfo);
            const citation = el.querySelector('.iris-citation') as HTMLElement;
            expect(citation).toBeTruthy();
            citation.dispatchEvent(new MouseEvent('click', { bubbles: true }));
            return citation;
        };

        it('treats an unknown launch revision as unverified without using its coordinates', async () => {
            await clickCitation('[cite:L:42:7:::Key:Summary:va0]', [meta()]);
            expect(getMaterialVersions).not.toHaveBeenCalled();
            expect(warning).toHaveBeenCalledWith('artemisApp.iris.citation.outdated.unverified');
            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
        });

        it('cancels an earlier citation check when another citation is clicked', async () => {
            const first = new Subject<{ attachmentVersion: number }>();
            getMaterialVersions.mockReturnValueOnce(first).mockReturnValueOnce(of({ attachmentVersion: 3 }));
            // Click twice on the same component so the second target supersedes its pending first request.
            const el = await render('[cite:L:42:7:::One:Summary:va3] separate text [cite:L:42:8:::Two:Summary:va3]', [meta()]);
            const citations = el.querySelectorAll('.iris-citation');
            citations[0].dispatchEvent(new MouseEvent('click', { bubbles: true }));
            citations[1].dispatchEvent(new MouseEvent('click', { bubbles: true }));
            first.next({ attachmentVersion: 3 });
            expect(navigate).toHaveBeenCalledTimes(1);
            expect(navigate).toHaveBeenLastCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: { unit: 42, page: 8 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
        });

        it('does not let a delayed citation in another message replace the latest navigation', async () => {
            const pending = new Subject<{ attachmentVersion: number }>();
            getMaterialVersions.mockReturnValueOnce(pending).mockReturnValueOnce(of({ attachmentVersion: 3 }));
            await clickCitation('[cite:L:42:7:::First:Summary:va3]', [meta()]);
            const second = TestBed.createComponent(IrisCitationTextComponent);
            await renderIn(second, '[cite:L:42:8:::Second:Summary:va3]', [meta()]);
            second.nativeElement.querySelector('.iris-citation').dispatchEvent(new MouseEvent('click', { bubbles: true }));
            pending.next({ attachmentVersion: 3 });
            expect(navigate).toHaveBeenCalledExactlyOnceWith(['/courses', '9', 'lectures', '5'], { queryParams: { unit: 42, page: 8 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            second.destroy();
        });

        it('jumps to the exact page when the slides still have the pinned version', async () => {
            getMaterialVersions.mockReturnValue(of({ attachmentVersion: 3 }));

            await clickCitation('[cite:L:42:7:::Key:Summary:va3]', [meta()]);

            expect(getMaterialVersions).toHaveBeenCalledWith(42);
            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: { ...unitOnly, page: 7 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).not.toHaveBeenCalled();
        });

        it('opens the unit only and warns when the slides changed', async () => {
            getMaterialVersions.mockReturnValue(of({ attachmentVersion: 4 }));

            await clickCitation('[cite:L:42:7:::Key:Summary:va3]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).toHaveBeenCalledWith('artemisApp.iris.citation.outdated.stale');
        });

        it('jumps to the timestamp when the transcription still has the pinned version', async () => {
            getMaterialVersions.mockReturnValue(of({ videoVersion: 2, hasVideo: true }));

            await clickCitation('[cite:L:42::120:180:Key:Summary:vt2]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: { ...unitOnly, timestamp: 120 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).not.toHaveBeenCalled();
        });

        // A transcript segment carries the slide it was spoken over, but only the transcription was checked: the PDF may have changed on its own, so that page would be
        // an unverified slide presented as the cited one.
        it('leaves out the companion slide of a video citation', async () => {
            getMaterialVersions.mockReturnValue(of({ videoVersion: 2, hasVideo: true, attachmentVersion: 5 }));

            await clickCitation('[cite:L:42:7:120:180:Key:Summary:vt2]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: { ...unitOnly, timestamp: 120 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).not.toHaveBeenCalled();
        });

        it('compares a video citation against the transcription, not against the slides', async () => {
            // The slides happen to sit at exactly the pinned number, which must not make the citation look unchanged
            getMaterialVersions.mockReturnValue(of({ attachmentVersion: 2 }));

            await clickCitation('[cite:L:42:7:120:180:Key:Summary:vt2]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(error).toHaveBeenCalledWith('artemisApp.iris.citation.outdated.gone');
        });

        // A citation with only an end time is linked to the page, so it must also be compared against the slides. The marker says so,
        // which is what keeps this in step with the server rather than depending on both sides reading the timestamps alike.
        it('compares a citation carrying only an end time against the slides', async () => {
            getMaterialVersions.mockReturnValue(of({ attachmentVersion: 3, videoVersion: 9 }));

            await clickCitation('[cite:L:42:7::180:Key:Summary:va3]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: { ...unitOnly, page: 7 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).not.toHaveBeenCalled();
        });

        it('opens the unit only and reports an error when the material is gone', async () => {
            getMaterialVersions.mockReturnValue(of({}));

            await clickCitation('[cite:L:42:7:::Key:Summary:va3]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(error).toHaveBeenCalledWith('artemisApp.iris.citation.outdated.gone');
        });

        // While a video is being re-transcribed its transcription row is gone but the video plays as always, so calling it gone would be plainly false to anyone looking
        // at the page. There is simply nothing left to compare the cited timestamp against.
        it('reports an unverifiable citation rather than a gone one when the video outlived its transcription', async () => {
            getMaterialVersions.mockReturnValue(of({ hasVideo: true }));

            await clickCitation('[cite:L:42::120:180:Key:Summary:vt2]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).toHaveBeenCalledWith('artemisApp.iris.citation.outdated.unverified');
            expect(error).not.toHaveBeenCalled();
        });

        it('does not ask the server for a citation written before versions existed', async () => {
            await clickCitation('[cite:L:42:7:::Key:Summary]', [meta()]);

            expect(getMaterialVersions).not.toHaveBeenCalled();
            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: { ...unitOnly, page: 7 }, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).not.toHaveBeenCalled();
        });

        it('withholds the exact position when the check could not be made', async () => {
            getMaterialVersions.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 500 })));

            await clickCitation('[cite:L:42:7:::Key:Summary:va3]', [meta()]);

            // An unverified page number may well be the wrong one, so the link is kept while the jump is not
            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).toHaveBeenCalledWith('artemisApp.iris.citation.outdated.unverified');
        });

        // An unreachable unit is an answer, not a failed check: the lecture page words it better once it knows which units it has, so the click stays quiet.
        it.each([403, 404])('says nothing itself when the unit is unreachable (%i)', async (status) => {
            getMaterialVersions.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));

            await clickCitation('[cite:L:42:7:::Key:Summary:va3]', [meta()]);

            expect(navigate).toHaveBeenCalledWith(['/courses', '9', 'lectures', '5'], { queryParams: unitOnly, state: LECTURE_DEEP_LINK_NAVIGATION_STATE });
            expect(warning).not.toHaveBeenCalled();
            expect(error).not.toHaveBeenCalled();
        });

        it('does not navigate when the lecture unit is gone', async () => {
            await clickCitation('[cite:L:42:7:::Key:Summary:va3]', []);

            expect(navigate).not.toHaveBeenCalled();
        });

        it('does not navigate for FAQ citations', async () => {
            await clickCitation('[cite:F:9::::Key:Summary]', []);

            expect(navigate).not.toHaveBeenCalled();
        });
    });
});

describe('Iris citation util', () => {
    it('parses a citation with a summary containing colons', () => {
        const raw = '[cite:L:42:5:10:20:Key:Summary:with:colon]';
        const parsed = parseCitation(raw);

        expect(parsed).toEqual({
            type: 'L',
            entityId: '42',
            page: '5',
            start: '10',
            end: '20',
            keyword: 'Key',
            summary: 'Summary:with:colon',
        });
    });

    it('resolves citation type classes', () => {
        const cases = [
            [{ type: 'F', entityId: '1', page: '', start: '', end: '', keyword: '', summary: '' }, 'iris-citation--faq'],
            [{ type: 'L', entityId: '1', page: '', start: '00:01', end: '', keyword: '', summary: '' }, 'iris-citation--video'],
            [{ type: 'L', entityId: '1', page: '3', start: '', end: '', keyword: '', summary: '' }, 'iris-citation--slide'],
            [{ type: 'L', entityId: '1', page: '', start: '', end: '', keyword: '', summary: '' }, 'iris-citation--source'],
        ] as const;

        cases.forEach(([input, expected]) => {
            expect(resolveCitationTypeClass(input)).toBe(expected);
        });
    });

    it('formats citation labels with escaping and fallbacks', () => {
        const cases = [
            [{ type: 'L', entityId: '1', page: '', start: '', end: '', keyword: '<b>Key</b>', summary: '' }, '&lt;b&gt;Key&lt;/b&gt;'],
            [{ type: 'L', entityId: '1', page: '', start: '', end: '', keyword: '', summary: '' }, 'Source'],
            [{ type: 'F', entityId: '1', page: '', start: '', end: '', keyword: '', summary: '' }, 'FAQ'],
        ] as const;

        cases.forEach(([input, expected]) => {
            expect(formatCitationLabel(input)).toBe(expected);
        });
    });

    it('replaces citations with custom renderers', () => {
        const citationInfo: IrisCitationMetaDTO[] = [
            { entityId: 1, lectureTitle: 'Lecture 1', lectureUnitTitle: 'Unit 1', lectureId: 1, courseId: 1 },
            { entityId: 7, lectureTitle: 'Lecture 7', lectureUnitTitle: 'Unit 7', lectureId: 1, courseId: 1 },
        ];
        const renderSingle = vi.fn().mockReturnValue('<single />');
        const renderGroup = vi.fn().mockReturnValue('<group />');

        const singleText = 'Hello [cite:L:7::::Keyword:Summary] world';
        const groupText = '[cite:L:1::::One:Summary] [cite:L:1::::Two:Summary]';

        const singleResult = replaceCitationBlocks(singleText, citationInfo, { renderSingle, renderGroup });
        const groupResult = replaceCitationBlocks(groupText, citationInfo, { renderSingle, renderGroup });

        expect(singleResult).toContain('<single />');
        expect(groupResult).toContain('<group />');
        expect(renderSingle).toHaveBeenCalled();
        expect(renderGroup).toHaveBeenCalled();
    });

    it('ignores texts without citation markers', () => {
        const renderSingle = vi.fn().mockReturnValue('<single />');
        const renderGroup = vi.fn().mockReturnValue('<group />');
        const text = 'No citations here';

        const result = replaceCitationBlocks(text, [], { renderSingle, renderGroup });

        expect(result).toBe(text);
        expect(renderSingle).not.toHaveBeenCalled();
        expect(renderGroup).not.toHaveBeenCalled();
    });

    it('removes citation blocks from text', () => {
        const text = 'Hello [cite:L:7::::Keyword:Summary] world [cite:F:1::::FAQ:Summary]';
        const result = removeCitationBlocks(text);

        expect(result).toBe('Hello  world');
        expect(result).not.toContain('[cite:');
    });

    it('escapes HTML in raw text', () => {
        expect(escapeHtml('<span>"&"</span>')).toBe('&lt;span&gt;&quot;&amp;&quot;&lt;/span&gt;');
    });

    describe('Citation revisions', () => {
        it('parses the pinned attachment version of a slide citation', () => {
            expect(parseCitation('[cite:L:42:7:::Key:Summary:va3]')).toEqual({
                type: 'L',
                entityId: '42',
                page: '7',
                start: '',
                end: '',
                keyword: 'Key',
                summary: 'Summary',
                pinnedVersion: { kind: 'attachment', version: '3' },
            });
        });

        it('parses the pinned transcription version of a video citation', () => {
            expect(parseCitation('[cite:L:42:7:120:180:Key:Summary:vt2]')?.pinnedVersion).toEqual({ kind: 'video', version: '2' });
        });

        it('keeps a summary containing colons intact in front of the version field', () => {
            const parsed = parseCitation('[cite:L:42:7:::Key:Summary:with:colon:va3]');

            expect(parsed?.keyword).toBe('Key');
            expect(parsed?.summary).toBe('Summary:with:colon');
            expect(parsed?.pinnedVersion).toEqual({ kind: 'attachment', version: '3' });
        });

        it('treats a trailing untagged field as part of the summary', () => {
            const parsed = parseCitation('[cite:L:42:7:::Key:Summary:with:colon]');

            expect(parsed?.pinnedVersion).toBeUndefined();
            expect(parsed?.summary).toBe('Summary:with:colon');
        });

        it('does not read empty trailing fields as a version field', () => {
            const parsed = parseCitation('[cite:L:42:7:::Key:Summary:with:colon::]');

            expect(parsed?.pinnedVersion).toBeUndefined();
            expect(parsed?.summary).toBe('Summary:with:colon::');
        });

        // The tag is what a summary cannot accidentally produce. A trailing number alone used to be read as a version, which let a
        // citation of changed slides pass as current whenever the unrelated number happened to match.
        it.each(['[cite:L:42:7:::Key:Ratios:3:1]', '[cite:L:42:7:::Key:Chapter 3:1]'])('leaves a colon-numeric summary entirely in the summary (%s)', (raw) => {
            const parsed = parseCitation(raw);

            expect(parsed?.pinnedVersion).toBeUndefined();
            expect(parsed?.summary).toBe(raw.slice('[cite:L:42:7:::Key:'.length, -1));
        });

        // A stamped citation whose summary happens to contain colons is still read correctly: only the tagged last field is taken off.
        it('reads the version off a stamped citation whose summary contains colons and numbers', () => {
            const parsed = parseCitation('[cite:L:42:7:::Key:Ratios:3:vt1]');

            expect(parsed?.pinnedVersion).toEqual({ kind: 'video', version: '1' });
            expect(parsed?.summary).toBe('Ratios:3');
        });
    });
});
