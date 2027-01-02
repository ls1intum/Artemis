package de.tum.cit.aet.artemis.quiz.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The "correct answer" content of a {@link DragAndDropQuestion}: its drop locations, drag items and correct mappings. Stored inside the {@code quiz_question.content} JSON column.
 * <p>
 * This is a plain POJO (not a JPA entity). It is an internal storage representation and is never serialized directly to the client: {@link DragAndDropQuestion} keeps its existing
 * getters ({@code getDropLocations()} / {@code getDragItems()} / {@code getCorrectMappings()}) which delegate here, preserving the REST/websocket wire format.
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public final class DragAndDropQuestionContent implements QuizQuestionContent {

    @JsonProperty("dropLocations")
    private List<DropLocation> dropLocations = new ArrayList<>();

    @JsonProperty("dragItems")
    private List<DragItem> dragItems = new ArrayList<>();

    @JsonProperty("correctMappings")
    private List<DragAndDropCorrectMapping> correctMappings = new ArrayList<>();

    public List<DropLocation> getDropLocations() {
        return dropLocations;
    }

    public void setDropLocations(List<DropLocation> dropLocations) {
        this.dropLocations = dropLocations != null ? dropLocations : new ArrayList<>();
    }

    public List<DragItem> getDragItems() {
        return dragItems;
    }

    public void setDragItems(List<DragItem> dragItems) {
        this.dragItems = dragItems != null ? dragItems : new ArrayList<>();
    }

    public List<DragAndDropCorrectMapping> getCorrectMappings() {
        return correctMappings;
    }

    public void setCorrectMappings(List<DragAndDropCorrectMapping> correctMappings) {
        this.correctMappings = correctMappings != null ? correctMappings : new ArrayList<>();
    }

    /**
     * The stored id-based correct mappings resolved to the drag items and drop locations they refer to. The result is built on every call.
     *
     * @return the resolved correct mappings
     */
    public Set<DragAndDropMapping> resolveCorrectMappings() {
        Set<DragAndDropMapping> result = new HashSet<>();
        for (DragAndDropCorrectMapping entry : correctMappings) {
            DragItem dragItem = findDragItemById(entry.getDragItemId());
            DropLocation dropLocation = findDropLocationById(entry.getDropLocationId());
            // skip stale mappings whose drag item or drop location no longer exists (e.g. removed during re-evaluation)
            if (dragItem == null || dropLocation == null) {
                continue;
            }
            DragAndDropMapping mapping = new DragAndDropMapping();
            mapping.setId(entry.getId());
            mapping.setInvalid(entry.isInvalid());
            mapping.setDragItem(dragItem);
            mapping.setDropLocation(dropLocation);
            int dragItemIndex = dragItems.indexOf(dragItem);
            mapping.setDragItemIndex(dragItemIndex >= 0 ? dragItemIndex : null);
            int dropLocationIndex = dropLocations.indexOf(dropLocation);
            mapping.setDropLocationIndex(dropLocationIndex >= 0 ? dropLocationIndex : null);
            result.add(mapping);
        }
        return result;
    }

    @Nullable
    DragItem findDragItemById(Long dragItemId) {
        if (dragItemId != null) {
            for (DragItem dragItem : dragItems) {
                if (dragItemId.equals(dragItem.getId())) {
                    return dragItem;
                }
            }
        }
        return null;
    }

    @Nullable
    DropLocation findDropLocationById(Long dropLocationId) {
        if (dropLocationId != null) {
            for (DropLocation dropLocation : dropLocations) {
                if (dropLocationId.equals(dropLocation.getId())) {
                    return dropLocation;
                }
            }
        }
        return null;
    }

    @Override
    public Set<Long> componentIds() {
        Set<Long> ids = new HashSet<>();
        for (DropLocation dropLocation : dropLocations) {
            if (dropLocation.getId() != null) {
                ids.add(dropLocation.getId());
            }
        }
        for (DragItem dragItem : dragItems) {
            if (dragItem.getId() != null) {
                ids.add(dragItem.getId());
            }
        }
        for (DragAndDropCorrectMapping mapping : correctMappings) {
            if (mapping.getId() != null) {
                ids.add(mapping.getId());
            }
        }
        return ids;
    }

    /**
     * Value equality by persisted JSON. See {@link QuizQuestionContent#haveEqualPersistedForm} for why this is needed
     * and why it is not delegated to the nested components.
     *
     * @param other the object to compare with
     * @return true if both would be persisted as the same JSON
     */
    @Override
    public boolean equals(Object other) {
        return other instanceof DragAndDropQuestionContent && QuizQuestionContent.haveEqualPersistedForm(this, (DragAndDropQuestionContent) other);
    }

    @Override
    public int hashCode() {
        return QuizQuestionContent.persistedFormHashCode(this);
    }
}
