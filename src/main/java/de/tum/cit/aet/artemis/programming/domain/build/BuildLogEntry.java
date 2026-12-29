package de.tum.cit.aet.artemis.programming.domain.build;

import java.time.ZonedDateTime;

import de.tum.cit.aet.artemis.programming.domain.ProgrammingSubmission;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.core.domain.DomainObject;
import de.tum.cit.aet.artemis.core.domain.Parent;

/**
 * Created by Josias Montag on 11.11.16.
 */
@Entity
@Table(name = "build_log_entry")
public class BuildLogEntry extends DomainObject {

    @Column(name = "time")
    private ZonedDateTime time;

    @Column(name = "log")
    private String log;

    @ManyToOne
    @JoinColumn(nullable = false)
    @Parent
    private ProgrammingSubmission programmingSubmission;

    public BuildLogEntry(ZonedDateTime time, String log) {
        this.time = time;
        this.log = log;
    }

    public BuildLogEntry(ZonedDateTime time, String log, ProgrammingSubmission programmingSubmission) {
        this.time = time;
        this.log = log;
        this.programmingSubmission = programmingSubmission;
    }

    public BuildLogEntry() {
        // added for Hibernate, because we have custom constructors
    }

    public ZonedDateTime getTime() {
        return time;
    }

    public void setTime(ZonedDateTime time) {
        this.time = time;
    }

    public String getLog() {
        return log;
    }

    public void setLog(String log) {
        this.log = log;
    }

    public void setProgrammingSubmission(ProgrammingSubmission programmingSubmission) {
        this.programmingSubmission = programmingSubmission;
    }

    @Override
    public String toString() {
        return "BuildLogEntry{" + "time=" + time + ", log='" + log + '\'' + '}';
    }
}
