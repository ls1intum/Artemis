package de.tum.cit.aet.artemis.atlas.domain.competency;

import java.util.HashSet;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import de.tum.cit.aet.artemis.core.domain.Parent;

@Entity
@Table(name = "standardized_competency")
public class StandardizedCompetency extends BaseCompetency {

    public static final int MAX_TITLE_LENGTH = 255;

    public static final int MAX_DESCRIPTION_LENGTH = 2000;

    public static final int MAX_VERSION_LENGTH = 30;

    public static final String FIRST_VERSION = "1.0.0";

    @Column(name = "version", nullable = false)
    private String version;

    @ManyToOne
    @JoinColumn(name = "knowledge_area_id", nullable = false)
    @Parent
    private KnowledgeArea knowledgeArea;

    @ManyToOne
    @JoinColumn(name = "source_id")
    private Source source;

    @ManyToOne
    @JoinColumn(name = "first_version_id")
    private StandardizedCompetency firstVersion;

    @OneToMany(mappedBy = "firstVersion", cascade = CascadeType.REMOVE, orphanRemoval = true, fetch = FetchType.LAZY)
    private Set<StandardizedCompetency> childVersions = new HashSet<>();

    @OneToMany(mappedBy = "linkedStandardizedCompetency", fetch = FetchType.LAZY)
    private Set<CourseCompetency> linkedCompetencies = new HashSet<>();

    public StandardizedCompetency(String title, String description, CompetencyTaxonomy taxonomy, String version) {
        super(title, description, taxonomy);
        this.version = version;
    }

    public StandardizedCompetency() {

    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public KnowledgeArea getKnowledgeArea() {
        return knowledgeArea;
    }

    public void setKnowledgeArea(KnowledgeArea knowledgeArea) {
        this.knowledgeArea = knowledgeArea;
    }

    public Source getSource() {
        return source;
    }

    public void setSource(Source source) {
        this.source = source;
    }

    public StandardizedCompetency getFirstVersion() {
        return firstVersion;
    }

    public void setFirstVersion(StandardizedCompetency firstVersion) {
        this.firstVersion = firstVersion;
    }

    public Set<StandardizedCompetency> getChildVersions() {
        return childVersions;
    }

    public void setChildVersions(Set<StandardizedCompetency> childVersions) {
        this.childVersions = childVersions;
    }

    public Set<CourseCompetency> getLinkedCompetencies() {
        return linkedCompetencies;
    }

    public void setLinkedCompetencies(Set<CourseCompetency> linkedCompetencies) {
        this.linkedCompetencies = linkedCompetencies;
    }
}
