package de.tum.cit.aet.artemis.exam.service.summary;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExamSummaryModelOutlineTest {

    @Test
    void of_aVersion4Model_listsNodesWithMembersAndEdgesWithNames() {
        String model = """
                {"version":"4.0.0","type":"ClassDiagram",
                 "nodes":[{"id":"a","type":"class","data":{"name":"Book","attributes":[{"name":"title"},{"name":"isbn"}],"methods":[{"name":"borrow()"}]}},
                          {"id":"b","type":"class","data":{"name":"Member"}}],
                 "edges":[{"id":"e","source":"b","target":"a","type":"ClassBidirectional","data":{"label":"borrows"}}]}
                """;

        var outline = ExamSummaryModelOutline.of(model);

        assertThat(outline.lines()).containsExactly("class Book [title; isbn; borrow()]", "class Member", "Member -> Book (ClassBidirectional, borrows)");
        assertThat(outline.truncated()).isFalse();
    }

    @Test
    void of_aVersion3Model_listsClassMembersWithTheirClassAndRelationships() {
        String model = """
                {"version":"3.0.0","type":"ClassDiagram",
                 "elements":{"1":{"id":"1","name":"Book","type":"Class","owner":null},
                             "2":{"id":"2","name":"+ title: String","type":"ClassAttribute","owner":"1"},
                             "3":{"id":"3","name":"Member","type":"Class","owner":null}},
                 "relationships":{"r":{"id":"r","name":"","type":"ClassUnidirectional","source":{"element":"3"},"target":{"element":"1"}}}}
                """;

        var outline = ExamSummaryModelOutline.of(model);

        assertThat(outline.lines()).containsExactly("Class Book [+ title: String]", "Class Member", "Member -> Book (ClassUnidirectional)");
    }

    @Test
    void of_aModelWithoutReadableContentOrNotJson_isEmptyAndNeverFails() {
        assertThat(ExamSummaryModelOutline.of(null).lines()).isEmpty();
        assertThat(ExamSummaryModelOutline.of("  ").lines()).isEmpty();
        assertThat(ExamSummaryModelOutline.of("not json {").lines()).isEmpty();
        assertThat(ExamSummaryModelOutline.of("[1,2,3]").lines()).isEmpty();
        assertThat(ExamSummaryModelOutline.of("{\"nodes\":\"x\",\"edges\":7}").lines()).isEmpty();
    }

    @Test
    void of_aHugeModel_isCutAtTheLimitAndSaysSo() {
        var nodes = new StringBuilder();
        for (int i = 0; i < ExamSummaryModelOutline.MAX_LINES + 30; i++) {
            nodes.append(i == 0 ? "" : ",").append("{\"id\":\"").append(i).append("\",\"type\":\"class\",\"data\":{\"name\":\"C").append(i).append("\"}}");
        }

        var outline = ExamSummaryModelOutline.of("{\"nodes\":[" + nodes + "],\"edges\":[]}");

        assertThat(outline.lines()).hasSize(ExamSummaryModelOutline.MAX_LINES);
        assertThat(outline.truncated()).isTrue();
    }

    @Test
    void of_veryLongNames_areCut() {
        var outline = ExamSummaryModelOutline.of("{\"nodes\":[{\"id\":\"a\",\"type\":\"class\",\"data\":{\"name\":\"" + "x".repeat(5000) + "\"}}],\"edges\":[]}");

        assertThat(outline.lines().getFirst()).hasSizeLessThanOrEqualTo(240).endsWith("…");
    }
}
