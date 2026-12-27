import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ProblemStatementRenderService } from 'app/exercise/services/problem-statement-render.service';
import { Subject } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ProblemStatementDirective } from './problem-statement.directive';

@Component({ template: '<div [jhiProblemStatement]="markdown()"></div>', imports: [ProblemStatementDirective] })
class HostComponent {
    readonly markdown = signal<string | undefined>('**first**');
}

describe('ProblemStatementDirective', () => {
    const theme = signal('light');
    let responses: Subject<string | undefined>[];
    let fixture: ComponentFixture<HostComponent>;
    const html = () => {
        fixture.detectChanges();
        return fixture.nativeElement.querySelector('div').innerHTML;
    };

    beforeEach(() => {
        responses = [];
        const render = () => {
            theme();
            const response = new Subject<string | undefined>();
            responses.push(response);
            return response;
        };
        TestBed.configureTestingModule({ providers: [{ provide: ProblemStatementRenderService, useValue: { enabled: () => true, render } }] });
        fixture = TestBed.createComponent(HostComponent);
    });

    it('marks the source while the server renders and keeps the formatted text for a new theme', () => {
        expect(html()).toBe('<span class="statement-source">**first**</span>');
        responses[0].next('<b>first</b>');
        expect(html()).toBe('<b>first</b>');

        theme.set('dark');
        expect(html()).toBe('<b>first</b>');
        responses[1].next('<b class="dark">first</b>');
        expect(html()).toBe('<b class="dark">first</b>');

        fixture.componentInstance.markdown.set('second');
        expect(html()).toBe('<span class="statement-source">second</span>');
    });

    it('renders in the browser when the server cannot, and again after the text was removed', async () => {
        html();
        responses[0].next(undefined);
        await vi.waitFor(() => expect(html()).toContain('<strong>first</strong>'), 5000);
        fixture.componentInstance.markdown.set(undefined);
        expect(html()).not.toContain('first');
        fixture.componentInstance.markdown.set('**first**');
        expect(html()).toContain('**first**');
    });
});
