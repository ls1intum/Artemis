import { describe, expect, it } from 'vitest';
import { PlagiarismOptions } from 'app/plagiarism/shared/entities/PlagiarismOptions';

describe('PlagiarismOptions', () => {
    it('should turn the options into string request parameters', () => {
        const options = new PlagiarismOptions(80, 25, 0);

        expect(options.toParams()).toEqual({ similarityThreshold: '80', minimumScore: '25', minimumSize: '0' });
    });
});
