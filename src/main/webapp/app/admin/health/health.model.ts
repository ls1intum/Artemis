export type HealthStatus = 'UP' | 'DOWN' | 'DEGRADED' | 'UNKNOWN' | 'OUT_OF_SERVICE';

export type HealthKey = 'diskSpace' | 'mail' | 'ping' | 'livenessState' | 'readinessState' | 'db' | 'plantuml';

export interface Health {
    status: HealthStatus;
    components: {
        [key in HealthKey]?: HealthDetails;
    };
}

export interface HealthDetails {
    status: HealthStatus;
    details?: { url?: string; [key: string]: unknown };
}
