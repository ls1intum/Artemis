/**
 * Test suite for TextEditorService.
 * Tests language prediction functionality for German and English text.
 */
import { beforeEach, describe, expect, it } from 'vitest';
import { TextEditorService } from 'app/text/overview/service/text-editor.service';

import { provideHttpClient } from '@angular/common/http';
import { Language } from 'app/course/shared/entities/course.model';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

describe('TextEditorService', () => {
    let textEditorService: TextEditorService;

    beforeEach(async () => {
        await TestBed.configureTestingModule({
            providers: [provideHttpClient(), provideHttpClientTesting()],
        });
        textEditorService = TestBed.inject(TextEditorService);
    });

    it('Can detect a short German string', () => {
        const testString = 'Das ist ein kurzer, deutscher Satz';
        expect(textEditorService.predictLanguage(testString)).toBe(Language.GERMAN);
    });
    it.each(['Vielen Dank', 'Danke', 'Viele Grüße', 'Schöne Grüße'])('Can detect a short German courtesy phrase: %s', (testString) => {
        expect(textEditorService.predictLanguage(testString)).toBe(Language.GERMAN);
    });
    it.each(['Thanks', 'Thank you', 'Best regards'])('Can detect a short English courtesy phrase: %s', (testString) => {
        expect(textEditorService.predictLanguage(testString)).toBe(Language.ENGLISH);
    });
    it("Can detect that a French sentence isn't German or English", () => {
        const testString = "Il s'agit d'une courte phrase en français";
        expect(textEditorService.predictLanguage(testString)).toBeUndefined();
    });
    it('Can detect a short English string', () => {
        const testString = 'This is an English String';
        expect(textEditorService.predictLanguage(testString)).toBe(Language.ENGLISH);
    });
    it('Can detect a long German text', () => {
        // copied from https://de.wikipedia.org/wiki/Bernd_Br%C3%BCgge

        const testString =
            'Bernd Brügge ist ein deutscher Informatiker und Ordinarius für Angewandte Softwaretechnik' +
            ' an der Fakultät für Informatik der Technischen Universität München. ' +
            'Er hält zudem eine außerordentliche Professur an der Carnegie Mellon University in Pittsburgh.\n' +
            'Brügge beschäftigt sich insbesondere mit Software-Architekturen dynamischer Systeme, ' +
            'agilen Software-Entwicklungsprozessen und der Lehre vom Software Engineering. ' +
            'Er promovierte an der Carnegie Mellon University (Ph.D.).';
        expect(textEditorService.predictLanguage(testString)).toBe(Language.GERMAN);
    });
    it('Can detect a long English text', () => {
        // copied from https://en.wikipedia.org/wiki/Bernd_Bruegge

        const testString =
            'Bernd Bruegge (German: Bernd Brügge) (born 1951) is a German computer scientist,' +
            ' full professor at the Technische Universität München (TUM)' +
            ' and the head of the Chair for Applied Software Engineering.' +
            '[1] He is also an adjunct associate professor at Carnegie Mellon University (CMU) in Pittsburgh. ' +
            "Born in 1951, Bruegge received a bachelor's degree in computer science at the University of Hamburg" +
            " in 1978, a master's degree in computer science from Carnegie Mellon University in 1982 " +
            'and a PhD degree in computer science from Carnegie Mellon University in 1985.';
        expect(textEditorService.predictLanguage(testString)).toBe(Language.ENGLISH);
    });
});
