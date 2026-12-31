import { HealthMetric } from 'app/openapi/model/health-metric';

export type HealthMetricSeverity = 'secondary' | 'warn' | 'danger';

const BYTE_UNITS = ['B', 'KB', 'MB', 'GB', 'TB', 'PB'];

/** Formats a number of bytes with the largest unit that keeps the number above one, for example `1.5 GB`. */
export function formatBytes(bytes: number, locale = 'en'): string {
    let value = Math.max(0, bytes);
    let unit = 0;
    while (value >= 1024 && unit < BYTE_UNITS.length - 1) {
        value /= 1024;
        unit++;
    }
    const digits = unit === 0 || value >= 100 ? 0 : 1;
    return `${value.toLocaleString(locale, { minimumFractionDigits: digits, maximumFractionDigits: digits })} ${BYTE_UNITS[unit]}`;
}

/** Formats the value of a metric as `used / total` if it has a total, and as a plain number if it has none. */
export function formatMetricValue(metric: HealthMetric, locale = 'en'): string {
    const format = (value: number) => (metric.unit === 'BYTES' ? formatBytes(value, locale) : String(value));
    return metric.max === undefined ? format(metric.value) : `${format(metric.value)} / ${format(metric.max)}`;
}

/**
 * How urgent a metric is. A disk that is nearly full is urgent, and so is a build system without a single agent that could take a job. Everything else is
 * information.
 */
export function metricSeverity(metric: HealthMetric): HealthMetricSeverity {
    if (metric.id === 'diskSpace' && metric.max) {
        const used = metric.value / metric.max;
        if (used >= 0.95) {
            return 'danger';
        }
        return used >= 0.85 ? 'warn' : 'secondary';
    }
    if (metric.id === 'buildAgents' && metric.value === 0) {
        return 'danger';
    }
    return 'secondary';
}
