package de.tum.cit.aet.artemis.atlas.service.learningpath;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.tum.cit.aet.artemis.atlas.domain.competency.RelationType;
import de.tum.cit.aet.artemis.atlas.dto.CompetencyRelationDTO;

/**
 * Transitively matching competencies share a set of prerequisites. The recommendation weights count every
 * outgoing EXTENDS and ASSUMES edge, even when several edges point to the same prerequisite.
 */
record CompetencyCluster(Set<Long> matches, Set<Long> priors, long extendsCount, long assumesCount, Map<Long, Set<Long>> directPriors) {

    /** Rendering uses only the competency's own prerequisites, while simulation uses the union for the cluster. */
    Set<Long> directPriorsOf(long competencyId) {
        return directPriors.getOrDefault(competencyId, Set.of());
    }

    static Map<Long, CompetencyCluster> groupByCompetency(Set<Long> ids, Set<CompetencyRelationDTO> relations) {
        Map<Long, List<Long>> neighbours = new HashMap<>();
        Map<Long, List<CompetencyRelationDTO>> outgoing = new HashMap<>();
        for (var relation : relations) {
            if (relation.relationType() == RelationType.MATCHES) {
                neighbours.computeIfAbsent(relation.tailCompetencyId(), unused -> new ArrayList<>()).add(relation.headCompetencyId());
                neighbours.computeIfAbsent(relation.headCompetencyId(), unused -> new ArrayList<>()).add(relation.tailCompetencyId());
            }
            else {
                outgoing.computeIfAbsent(relation.tailCompetencyId(), unused -> new ArrayList<>()).add(relation);
            }
        }

        Map<Long, CompetencyCluster> clusters = new HashMap<>();
        for (long id : ids) {
            if (clusters.containsKey(id)) {
                continue;
            }
            var cluster = collectCluster(id, neighbours, outgoing);
            cluster.matches().forEach(member -> clusters.put(member, cluster));
        }
        return clusters;
    }

    private static CompetencyCluster collectCluster(long start, Map<Long, List<Long>> neighbours, Map<Long, List<CompetencyRelationDTO>> outgoing) {
        Set<Long> matches = new HashSet<>();
        Set<Long> priors = new HashSet<>();
        Map<Long, Set<Long>> directPriors = new HashMap<>();
        long extendsCount = 0;
        long assumesCount = 0;
        var pending = new ArrayDeque<Long>();
        pending.add(start);
        while (!pending.isEmpty()) {
            long id = pending.remove();
            if (!matches.add(id)) {
                continue;
            }
            pending.addAll(neighbours.getOrDefault(id, List.of()));
            for (var edge : outgoing.getOrDefault(id, List.of())) {
                priors.add(edge.headCompetencyId());
                directPriors.computeIfAbsent(id, unused -> new HashSet<>()).add(edge.headCompetencyId());
                if (edge.relationType() == RelationType.EXTENDS) {
                    extendsCount++;
                }
                else if (edge.relationType() == RelationType.ASSUMES) {
                    assumesCount++;
                }
            }
        }
        directPriors.replaceAll((id, prerequisites) -> Set.copyOf(prerequisites));
        return new CompetencyCluster(Set.copyOf(matches), Set.copyOf(priors), extendsCount, assumesCount, Map.copyOf(directPriors));
    }
}
