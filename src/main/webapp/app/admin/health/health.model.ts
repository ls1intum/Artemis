/** The statuses of a service. `DEGRADED` is an optional external system that does not work, the core of Artemis is not affected. */
export type HealthStatus = 'UP' | 'DEGRADED' | 'DOWN' | 'UNKNOWN';

/** What a service looked like in one minute of the history. `NO_DATA` is a minute in which nothing was recorded. */
export type HealthHistoryStatus = HealthStatus | 'NO_DATA';

export type HealthMetricUnit = 'COUNT' | 'BYTES';

/** One number that is shown next to a service, for example the build agents that are online. */
export interface HealthMetric {
    /** What is measured, translated with `health.metric.<id>`. */
    id: string;
    unit: HealthMetricUnit;
    /** The current value, or the used part if `max` is set. */
    value: number;
    max?: number;
}

export interface ServiceHealth {
    /** The name of the health indicator, for example `db` or `athena`. */
    key: string;
    group: string;
    status: HealthStatus;
    /** The exact name of the product behind the service, if it is known. */
    product?: string;
    version?: string;
    url?: string;
    responseTimeMs: number;
    metrics?: HealthMetric[];
    /** Everything else the indicator reports. */
    details?: Record<string, unknown>;
    /** The status in each minute of the last 30 minutes, oldest first. */
    /** Absent for a service that describes only the node that answers, because another node recorded the history. */
    history?: HealthHistoryStatus[];
}

export interface HealthGroup {
    id: string;
    status: HealthStatus;
    services: ServiceHealth[];
}

export interface SystemHealthOverview {
    status: Exclude<HealthStatus, 'UNKNOWN'>;
    serviceCount: number;
    degradedCount?: number;
    downCount?: number;
    unknownCount?: number;
    checkedAt: string;
    historyIntervalSeconds: number;
    /** How old the result for the services of the cluster is, in seconds. The server leaves out a zero, so an absent value is a check that was just made. */
    ageSeconds?: number;
    groups: HealthGroup[];
}
