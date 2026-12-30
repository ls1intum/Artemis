package de.tum.cit.aet.artemis.exam.service;

import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The JSON file of one exam room, as administrators import it and as Artemis exports it. The file name without {@code .json} is the room number.
 * <p>
 * Import and export both read and write this record, so a file that Artemis exported can be imported again and gives the same room. The format is
 * described for administrators in {@code documentation/docs/admin/exam-rooms.mdx}; keep that page in step with this record.
 *
 * @param number    another number of the room, e.g. {@code 00.02.001}; optional
 * @param name      the name of the room; required
 * @param shortname a short or alternative name of the room, e.g. {@code HS1}; optional
 * @param building  the building the room is in; required
 * @param rows      the rows of seats; required
 * @param layouts   the layouts by name; optional, absent or empty means the room has no layouts. A layout named {@code default} is needed to distribute students
 *                      across the room
 */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ExamRoomFileFormat(@Nullable String number, @Nullable String name, @Nullable String shortname, @Nullable String building, @Nullable List<Row> rows,
        @Nullable Map<String, Layout> layouts) {

    /**
     * A row of seats.
     *
     * @param label the label of the row, which prefixes the names of its seats as {@code "<row label>, <seat label>"}; optional
     * @param seats the seats of the row; required
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Row(@Nullable String label, @Nullable List<Seat> seats) {
    }

    /**
     * A seat.
     *
     * @param label    the label of the seat; optional
     * @param flag     the condition of the seat: empty or {@code USABLE}, {@code T} or {@code NO_TABLE}, {@code D} or {@code DEFECT}, {@code W} or {@code WHEELCHAIR};
     *                     optional, absent means usable
     * @param position the position of the seat; required
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Seat(@Nullable String label, @Nullable String flag, @Nullable Position position) {
    }

    /**
     * The position of a seat. Seats with the same y coordinate form a row; a greater y is further from the front.
     *
     * @param x the horizontal coordinate, at least 0; required
     * @param y the vertical coordinate, at least 0; required
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Position(@Nullable Double x, @Nullable Double y) {
    }

    /**
     * A layout, which selects the seats students sit on. At most one of the two properties is present; a layout without either selects no seats.
     *
     * @param autoLayout   selects seats by their distance to each other
     * @param useableSeats lists the selected seats
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record Layout(@JsonProperty("auto_layout") @Nullable RelativeDistance autoLayout, @JsonProperty("useable_seats") @Nullable List<FixedSeat> useableSeats) {
    }

    /**
     * Parameters of a layout that selects seats by their distance. Seats are picked front to back and left to right, skipping each seat that is not usable or too close to an
     * already picked one.
     *
     * @param firstRow the first row to use, counted from 1 at the front; required
     * @param xspace   a picked seat needs a horizontal distance greater than this to the other picked seats of its row; required
     * @param yspace   a picked seat needs a vertical distance greater than this to the picked seats of other rows; required
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record RelativeDistance(@JsonProperty("first_row") @Nullable Integer firstRow, @JsonProperty("xspace") @Nullable Double xspace,
            @JsonProperty("yspace") @Nullable Double yspace) {
    }

    /**
     * A seat of a layout that lists its seats.
     *
     * @param rowIndex      the index of the row, counted from 0 at the front, among the rows ordered by their y coordinate; required
     * @param seatIndex     the index of the seat, counted from 0 at the left, among the seats of the row ordered by their x coordinate; required
     * @param aisleAdjacent whether the seat is next to an aisle; optional, kept for reference
     */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record FixedSeat(@JsonProperty("row_index") @Nullable Integer rowIndex, @JsonProperty("seat_index") @Nullable Integer seatIndex,
            @JsonProperty("aisle_adjacent") @Nullable Boolean aisleAdjacent) {
    }
}
