import { describe, expect, it } from 'vitest';
import { formatBytes, formatMetricValue, metricSeverity } from 'app/admin/health/health-metric.util';

describe('health metric util', () => {
    it.each([
        [0, '0 B'],
        [512, '512 B'],
        [1536, '1.5 KB'],
        [5 * 1024 ** 3, '5.0 GB'],
        [250 * 1024 ** 3, '250 GB'],
        [3 * 1024 ** 4, '3.0 TB'],
    ])('formats %d bytes as %s', (bytes, expected) => {
        expect(formatBytes(bytes)).toBe(expected);
    });

    it('uses the decimal separator of the language', () => {
        expect(formatBytes(1536, 'de')).toBe('1,5 KB');
        expect(formatBytes(1536, 'en')).toBe('1.5 KB');
        expect(formatMetricValue({ id: 'diskSpace', unit: 'BYTES', value: 1024, max: 2048 }, 'de')).toBe('1,0 KB / 2,0 KB');
    });

    it('formats a count with a total as used / total and a lone count as a number', () => {
        expect(formatMetricValue({ id: 'buildAgents', unit: 'COUNT', value: 3, max: 4 })).toBe('3 / 4');
        expect(formatMetricValue({ id: 'queuedJobs', unit: 'COUNT', value: 7 })).toBe('7');
        expect(formatMetricValue({ id: 'diskSpace', unit: 'BYTES', value: 1024, max: 2048 })).toBe('1.0 KB / 2.0 KB');
    });

    it('warns about a disk that is nearly full', () => {
        expect(metricSeverity({ id: 'diskSpace', unit: 'BYTES', value: 50, max: 100 })).toBe('secondary');
        expect(metricSeverity({ id: 'diskSpace', unit: 'BYTES', value: 90, max: 100 })).toBe('warn');
        expect(metricSeverity({ id: 'diskSpace', unit: 'BYTES', value: 96, max: 100 })).toBe('danger');
    });

    it('treats a build system without an available agent as urgent', () => {
        expect(metricSeverity({ id: 'buildAgents', unit: 'COUNT', value: 0, max: 2 })).toBe('danger');
        expect(metricSeverity({ id: 'buildAgents', unit: 'COUNT', value: 1, max: 2 })).toBe('secondary');
        expect(metricSeverity({ id: 'queuedJobs', unit: 'COUNT', value: 0 })).toBe('secondary');
    });
});
