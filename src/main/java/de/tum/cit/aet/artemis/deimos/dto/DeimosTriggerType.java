package de.tum.cit.aet.artemis.deimos.dto;

/** Records the origin of a batch so future automated runs can be distinguished from instructor requests. */
public enum DeimosTriggerType {
    /** An instructor started the run from the course or exercise dashboard. */
    MANUAL
}
