package de.tum.cit.aet.artemis.exam.service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

import de.tum.cit.aet.artemis.core.util.FileUtil;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategy;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategyType;
import de.tum.cit.aet.artemis.exam.domain.room.SeatCondition;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomFileErrorDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamSeatDTO;

/**
 * Reads exam rooms from the JSON files administrators upload and writes rooms back into the same format.
 * <p>
 * A room file is a JSON file in the {@link ExamRoomFileFormat}, whose name without {@code .json} is the room number. Rooms are uploaded as single JSON files or as ZIP
 * files of them. Reading is strict: a file with an unknown property, a missing required property or a value of the wrong type is rejected, so that a typo does not silently
 * drop data. Writing produces exactly what reading accepts, so an exported room imports again as the same room.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamRoomFileService {

    private static final String JSON_EXTENSION = ".json";

    private static final String ZIP_EXTENSION = ".zip";

    /** The largest size of one room file inside a ZIP file. The upload limit only covers the compressed size, and a small ZIP file can unpack to many gigabytes. */
    private static final DataSize MAX_UNPACKED_FILE_SIZE = DataSize.ofMegabytes(10);

    /** The largest unpacked size of all ZIP files of one upload together. */
    private static final DataSize MAX_UNPACKED_UPLOAD_SIZE = DataSize.ofMegabytes(100);

    /** The longest text the database stores for the names and numbers of a room and for the name of a layout. */
    private static final int MAX_TEXT_LENGTH = 255;

    /** Seat names are stored as {@code "<row label>, <seat label>"}, or as the seat label alone if the row has no label. */
    private static final String ROW_AND_SEAT_LABEL_SEPARATOR = ", ";

    private static final Map<SeatCondition, String> FLAG_OF_SEAT_CONDITION = Map.of(SeatCondition.USABLE, "", SeatCondition.NO_TABLE, "T", SeatCondition.DEFECT, "D",
            SeatCondition.WHEELCHAIR, "W");

    /**
     * Rejects unknown and repeated properties and values of the wrong type, unlike the application mapper, so that they are reported instead of ignored or converted.
     */
    private final JsonMapper strictMapper;

    private final JsonMapper objectMapper;

    public ExamRoomFileService(JsonMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.strictMapper = objectMapper.rebuild().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT).disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .withCoercionConfig(LogicalType.Textual, config -> config.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                        .setCoercion(CoercionInputShape.Float, CoercionAction.Fail).setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
                .build();
    }

    /**
     * A room read from a file.
     *
     * @param fileName the file the room was read from, inside a ZIP file prefixed by the name of the ZIP file
     * @param room     the room, not yet saved
     */
    public record ReadExamRoom(String fileName, ExamRoom room) {
    }

    /**
     * The result of reading uploaded room files.
     *
     * @param rooms  the rooms of all files that follow the format
     * @param errors one error for each file that does not follow the format, and for problems of the upload as a whole
     */
    public record ReadExamRoomFiles(List<ReadExamRoom> rooms, List<ExamRoomFileErrorDTO> errors) {
    }

    /** A violation of the room file format, found while reading one file. */
    private static final class InvalidRoomFileException extends RuntimeException {

        private final String errorKey;

        private final Map<String, String> params;

        private InvalidRoomFileException(String errorKey, Map<String, String> params) {
            super(errorKey);
            this.errorKey = errorKey;
            this.params = params;
        }
    }

    /** Counts how much the ZIP files of one upload unpack to and stops reading them as soon as they exceed a limit. */
    private static final class UnpackedSizeBudget {

        private long remainingBytes = MAX_UNPACKED_UPLOAD_SIZE.toBytes();

        /** Reads the current entry, but never more than one byte beyond the limits. */
        private byte[] readEntry(ZipInputStream zipInputStream, String displayName) throws IOException {
            long maxFileBytes = MAX_UNPACKED_FILE_SIZE.toBytes();
            byte[] content = zipInputStream.readNBytes(Math.toIntExact(Math.min(maxFileBytes, remainingBytes) + 1));
            if (content.length > maxFileBytes) {
                throw new InvalidRoomFileException("room.unpackedFileTooLarge", Map.of("fileName", displayName, "maxSize", format(MAX_UNPACKED_FILE_SIZE)));
            }
            use(content.length);
            return content;
        }

        /** Skips the current entry. It counts as well, because skipping an entry unpacks it. */
        private void skipEntry(ZipInputStream zipInputStream) throws IOException {
            use(zipInputStream.skip(remainingBytes + 1));
        }

        private void use(long bytes) {
            if (bytes > remainingBytes) {
                throw new InvalidRoomFileException("room.unpackedUploadTooLarge", Map.of("maxSize", format(MAX_UNPACKED_UPLOAD_SIZE)));
            }
            remainingBytes -= bytes;
        }

        private static String format(DataSize size) {
            return size.toMegabytes() + " MB";
        }
    }

    /**
     * Reads the rooms of uploaded files. Each file is a room file ending in {@code .json} or a ZIP file, whose room files are read at any depth and whose other files are
     * ignored. Reading continues after an invalid file, so that all problems are reported at once. Only a ZIP file that
     * unpacks to more than the allowed size is not read any further.
     *
     * @param files the uploaded files
     * @return the rooms that were read and the problems that were found
     */
    public ReadExamRoomFiles readRoomFiles(List<MultipartFile> files) {
        List<ReadExamRoom> rooms = new ArrayList<>();
        List<ExamRoomFileErrorDTO> errors = new ArrayList<>();
        UnpackedSizeBudget unpackedSizeBudget = new UnpackedSizeBudget();

        for (MultipartFile file : files) {
            String fileName = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
            String lowerCaseFileName = fileName.toLowerCase(Locale.ROOT);
            if (file.isEmpty()) {
                errors.add(new ExamRoomFileErrorDTO(fileName, "room.fileEmpty", Map.of()));
            }
            else if (lowerCaseFileName.endsWith(JSON_EXTENSION)) {
                readRoomFile(fileName, fileName, () -> file.getInputStream().readAllBytes(), rooms, errors);
            }
            else if (lowerCaseFileName.endsWith(ZIP_EXTENSION)) {
                readZipFile(file, fileName, unpackedSizeBudget, rooms, errors);
            }
            else {
                errors.add(new ExamRoomFileErrorDTO(fileName, "room.unsupportedFileType", Map.of("fileName", fileName)));
            }
        }

        addDuplicateRoomErrors(rooms, errors);
        if (rooms.isEmpty() && errors.isEmpty()) {
            errors.add(new ExamRoomFileErrorDTO(String.join(", ", files.stream().map(MultipartFile::getOriginalFilename).toList()), "room.noRoomFiles", Map.of()));
        }
        return new ReadExamRoomFiles(rooms, errors);
    }

    private void readZipFile(MultipartFile zipFile, String zipFileName, UnpackedSizeBudget unpackedSizeBudget, List<ReadExamRoom> rooms, List<ExamRoomFileErrorDTO> errors) {
        try (ZipInputStream zipInputStream = new ZipInputStream(zipFile.getInputStream())) {
            ZipEntry entry;
            boolean isZipFile = false;
            while ((entry = zipInputStream.getNextEntry()) != null) {
                isZipFile = true;
                String entryName = entry.getName();
                String baseName = entryName.substring(entryName.lastIndexOf('/') + 1);
                // Skip folders, other files, and hidden files such as the ones macOS adds when it creates an archive
                if (!entry.isDirectory() && entryName.toLowerCase(Locale.ROOT).endsWith(JSON_EXTENSION) && !baseName.startsWith(".")) {
                    String displayName = zipFileName + "/" + entryName;
                    byte[] content = unpackedSizeBudget.readEntry(zipInputStream, displayName);
                    readRoomFile(displayName, entryName, () -> content, rooms, errors);
                }
                else {
                    unpackedSizeBudget.skipEntry(zipInputStream);
                }
                zipInputStream.closeEntry();
            }
            if (!isZipFile) {
                errors.add(new ExamRoomFileErrorDTO(zipFileName, "room.invalidZipFile", Map.of("fileName", zipFileName)));
            }
        }
        catch (InvalidRoomFileException e) {
            errors.add(new ExamRoomFileErrorDTO(zipFileName, e.errorKey, e.params));
        }
        catch (IOException | IllegalArgumentException e) {
            errors.add(new ExamRoomFileErrorDTO(zipFileName, "room.invalidZipFile", Map.of("fileName", zipFileName)));
        }
    }

    @FunctionalInterface
    private interface ContentSupplier {

        byte[] get() throws IOException;
    }

    private void readRoomFile(String displayName, String path, ContentSupplier content, List<ReadExamRoom> rooms, List<ExamRoomFileErrorDTO> errors) {
        String roomNumber = roomNumberOfFile(path);
        try {
            if (roomNumber.isBlank()) {
                throw new InvalidRoomFileException("room.missingRoomNumber", Map.of());
            }
            ExamRoomFileFormat roomFile;
            try {
                roomFile = strictMapper.readValue(content.get(), ExamRoomFileFormat.class);
            }
            catch (JacksonException e) {
                throw new InvalidRoomFileException("room.invalidJson", Map.of("roomNumber", roomNumber, "details", String.valueOf(e.getOriginalMessage())));
            }
            rooms.add(new ReadExamRoom(displayName, toExamRoom(roomNumber, roomFile)));
        }
        catch (InvalidRoomFileException e) {
            errors.add(new ExamRoomFileErrorDTO(displayName, e.errorKey, e.params));
        }
        catch (IOException e) {
            errors.add(new ExamRoomFileErrorDTO(displayName, "room.parseIoException", Map.of()));
        }
    }

    /**
     * The room number of a room file is its name without folders and without {@code .json}.
     */
    private static String roomNumberOfFile(String path) {
        String baseName = path.substring(path.lastIndexOf('/') + 1);
        return FileUtil.sanitizeFilename(baseName.substring(0, baseName.length() - JSON_EXTENSION.length())).strip();
    }

    private static void addDuplicateRoomErrors(List<ReadExamRoom> rooms, List<ExamRoomFileErrorDTO> errors) {
        Map<String, List<ReadExamRoom>> roomsByRoomNumber = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        rooms.forEach(room -> roomsByRoomNumber.computeIfAbsent(room.room().getRoomNumber(), roomNumber -> new ArrayList<>()).add(room));
        roomsByRoomNumber.forEach((roomNumber, roomsWithNumber) -> {
            if (roomsWithNumber.size() > 1) {
                String fileNames = String.join(", ", roomsWithNumber.stream().map(ReadExamRoom::fileName).toList());
                errors.add(new ExamRoomFileErrorDTO(fileNames, "room.duplicateRooms", Map.of("roomNumber", roomNumber)));
                rooms.removeIf(room -> roomsWithNumber.stream().anyMatch(duplicate -> duplicate == room));
            }
        });
    }

    /**
     * Checks a room file against the format and converts it into a room with its seats and layouts.
     */
    private ExamRoom toExamRoom(String roomNumber, @Nullable ExamRoomFileFormat roomFile) {
        if (roomFile == null) {
            throw new InvalidRoomFileException("room.malformedJson", Map.of("roomNumber", roomNumber));
        }
        if (isBlank(roomFile.name()) || isBlank(roomFile.building())) {
            throw new InvalidRoomFileException("room.missingNameOrBuilding", Map.of("roomNumber", roomNumber));
        }
        checkLength(roomNumber, roomNumber);
        checkLength(roomNumber, roomFile.number());
        checkLength(roomNumber, roomFile.name());
        checkLength(roomNumber, roomFile.shortname());
        checkLength(roomNumber, roomFile.building());

        ExamRoom room = new ExamRoom();
        room.setRoomNumber(roomNumber);
        room.setAlternativeRoomNumber(roomNumber.equals(roomFile.number()) ? null : roomFile.number());
        room.setName(roomFile.name());
        room.setAlternativeName(roomFile.name().equals(roomFile.shortname()) ? null : roomFile.shortname());
        room.setBuilding(roomFile.building());
        // The seats come first: the capacity of a layout is computed from them
        room.setSeats(toSeats(roomNumber, roomFile.rows()));
        room.setLayoutStrategies(toLayoutStrategies(room, roomFile.layouts()));
        return room;
    }

    private static void checkLength(String roomNumber, @Nullable String value) {
        if (value != null && value.length() > MAX_TEXT_LENGTH) {
            throw new InvalidRoomFileException("room.textTooLong", Map.of("roomNumber", roomNumber, "maxLength", String.valueOf(MAX_TEXT_LENGTH)));
        }
    }

    private static boolean isFinite(@Nullable Double value) {
        return value != null && Double.isFinite(value);
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.isBlank();
    }

    private static List<ExamSeatDTO> toSeats(String roomNumber, @Nullable List<ExamRoomFileFormat.Row> rows) {
        if (rows == null) {
            throw new InvalidRoomFileException("room.missingSeats", Map.of("roomNumber", roomNumber));
        }

        List<ExamSeatDTO> seats = new ArrayList<>();
        for (ExamRoomFileFormat.Row row : rows) {
            if (row == null || row.seats() == null) {
                throw new InvalidRoomFileException("room.malformedRow", Map.of("roomNumber", roomNumber));
            }
            String rowLabel = row.label() == null ? "" : row.label();
            for (ExamRoomFileFormat.Seat seat : row.seats()) {
                if (seat == null || seat.position() == null || !isFinite(seat.position().x()) || !isFinite(seat.position().y())) {
                    throw new InvalidRoomFileException("room.malformedSeat", Map.of("roomNumber", roomNumber));
                }
                if (seat.position().x() < 0 || seat.position().y() < 0) {
                    throw new InvalidRoomFileException("room.negativeSeatPosition", Map.of("roomNumber", roomNumber));
                }
                String flag = seat.flag() == null ? "" : seat.flag();
                SeatCondition condition;
                try {
                    condition = SeatCondition.seatConditionFromFlag(flag);
                }
                catch (IllegalArgumentException e) {
                    throw new InvalidRoomFileException("room.invalidSeatCondition", Map.of("roomNumber", roomNumber, "seatCondition", flag));
                }
                String seatLabel = seat.label() == null ? "" : seat.label();
                String seatName = rowLabel.isEmpty() ? seatLabel : rowLabel + ROW_AND_SEAT_LABEL_SEPARATOR + seatLabel;
                seats.add(new ExamSeatDTO(seatName, condition, seat.position().x(), seat.position().y()));
            }
        }
        return seats;
    }

    private List<LayoutStrategy> toLayoutStrategies(ExamRoom room, @Nullable Map<String, ExamRoomFileFormat.Layout> layouts) {
        String roomNumber = room.getRoomNumber();
        List<LayoutStrategy> layoutStrategies = new ArrayList<>();
        if (layouts == null) {
            // Export leaves out an empty map of layouts, so a room without layouts has no "layouts" property.
            return layoutStrategies;
        }
        layouts.forEach((layoutName, layout) -> {
            Map<String, String> params = Map.of("roomNumber", roomNumber, "layoutName", layoutName);
            if (layout == null || (layout.autoLayout() != null && layout.useableSeats() != null)) {
                throw new InvalidRoomFileException("room.malformedLayout", params);
            }

            checkLength(roomNumber, layoutName);

            LayoutStrategy layoutStrategy = new LayoutStrategy();
            layoutStrategy.setName(layoutName);
            layoutStrategy.setExamRoom(room);
            if (layout.autoLayout() != null) {
                ExamRoomFileFormat.RelativeDistance parameters = layout.autoLayout();
                if (parameters.firstRow() == null || !isFinite(parameters.xspace()) || !isFinite(parameters.yspace())) {
                    throw new InvalidRoomFileException("room.malformedLayout", params);
                }
                layoutStrategy.setType(LayoutStrategyType.RELATIVE_DISTANCE);
                layoutStrategy.setParametersJson(objectMapper.writeValueAsString(parameters));
                layoutStrategy.setCapacity(ExamRoomService.getSortedSeatsWithRelativeDistanceFilters(room, parameters.firstRow(), parameters.xspace(), parameters.yspace()).size());
            }
            else {
                // Export leaves out an empty list of selected seats, so a layout without either property selects no seats.
                List<ExamRoomFileFormat.FixedSeat> selectedSeats = layout.useableSeats() == null ? List.of() : layout.useableSeats();
                List<List<ExamSeatDTO>> sortedRows = ExamRoomService.getSortedRowsWithSortedSeats(room, false);
                Set<List<Integer>> indicesOfSelectedSeats = new HashSet<>();
                for (ExamRoomFileFormat.FixedSeat selectedSeat : selectedSeats) {
                    if (selectedSeat == null || selectedSeat.rowIndex() == null || selectedSeat.seatIndex() == null) {
                        throw new InvalidRoomFileException("room.malformedLayout", params);
                    }
                    int rowIndex = selectedSeat.rowIndex();
                    int seatIndex = selectedSeat.seatIndex();
                    if (rowIndex < 0 || rowIndex >= sortedRows.size() || seatIndex < 0 || seatIndex >= sortedRows.get(rowIndex).size()) {
                        throw new InvalidRoomFileException("room.seatNotFoundFixedSelection",
                                Map.of("roomNumber", roomNumber, "rowIndex", String.valueOf(rowIndex), "seatIndex", String.valueOf(seatIndex)));
                    }
                    // Two students would get the same seat
                    if (!indicesOfSelectedSeats.add(List.of(rowIndex, seatIndex))) {
                        throw new InvalidRoomFileException("room.duplicateSeatFixedSelection",
                                Map.of("roomNumber", roomNumber, "layoutName", layoutName, "rowIndex", String.valueOf(rowIndex), "seatIndex", String.valueOf(seatIndex)));
                    }
                }
                layoutStrategy.setType(LayoutStrategyType.FIXED_SELECTION);
                layoutStrategy.setParametersJson(objectMapper.writeValueAsString(selectedSeats));
                layoutStrategy.setCapacity(selectedSeats.size());
            }
            layoutStrategies.add(layoutStrategy);
        });
        return layoutStrategies;
    }

    /**
     * Groups the seats of a room into rows as the room file lists them: one row for each y coordinate, from the front, with its seats from left to right.
     * <p>
     * The stored seat name joins row label and seat label. A row gets a label if all of its seats share the part of their name before the first {@code ", "}; otherwise the
     * row has no label and each seat keeps its whole name as its label. Either way, importing the rows again gives exactly the stored seat names.
     *
     * @param room the room
     * @return the rows of the room
     */
    public static List<ExamRoomFileFormat.Row> toRows(ExamRoom room) {
        List<ExamRoomFileFormat.Row> rows = new ArrayList<>();
        for (List<ExamSeatDTO> seatsOfRow : ExamRoomService.getSortedRowsWithSortedSeats(room, false)) {
            String rowLabel = commonRowLabel(seatsOfRow);
            List<ExamRoomFileFormat.Seat> seats = seatsOfRow.stream().map(seat -> {
                String seatLabel = rowLabel.isEmpty() ? seat.name() : seat.name().substring(rowLabel.length() + ROW_AND_SEAT_LABEL_SEPARATOR.length());
                var position = new ExamRoomFileFormat.Position(seat.xCoordinate(), seat.yCoordinate());
                return new ExamRoomFileFormat.Seat(seatLabel, FLAG_OF_SEAT_CONDITION.get(seat.seatCondition()), position);
            }).toList();
            rows.add(new ExamRoomFileFormat.Row(rowLabel, seats));
        }
        return rows;
    }

    private static String commonRowLabel(List<ExamSeatDTO> seatsOfRow) {
        String rowLabel = null;
        for (ExamSeatDTO seat : seatsOfRow) {
            int separatorIndex = seat.name().indexOf(ROW_AND_SEAT_LABEL_SEPARATOR);
            if (separatorIndex <= 0) {
                return "";
            }
            String labelOfSeat = seat.name().substring(0, separatorIndex);
            if (rowLabel == null) {
                rowLabel = labelOfSeat;
            }
            else if (!rowLabel.equals(labelOfSeat)) {
                return "";
            }
        }
        return rowLabel == null ? "" : rowLabel;
    }

    /**
     * Converts a room with its layouts into its room file.
     *
     * @param room the room, with its layout strategies loaded
     * @return the room file, which imports again as the same room
     */
    public ExamRoomFileFormat toRoomFile(ExamRoom room) {
        Map<String, ExamRoomFileFormat.Layout> layouts = new LinkedHashMap<>();
        room.getLayoutStrategies().forEach(layoutStrategy -> {
            ExamRoomFileFormat.Layout layout = switch (layoutStrategy.getType()) {
                case RELATIVE_DISTANCE ->
                    new ExamRoomFileFormat.Layout(objectMapper.readValue(layoutStrategy.getParametersJson(), ExamRoomFileFormat.RelativeDistance.class), null);
                case FIXED_SELECTION ->
                    new ExamRoomFileFormat.Layout(null, objectMapper.readValue(layoutStrategy.getParametersJson(), new TypeReference<List<ExamRoomFileFormat.FixedSeat>>() {
                    }));
            };
            layouts.put(layoutStrategy.getName(), layout);
        });

        String number = room.getAlternativeRoomNumber() == null ? room.getRoomNumber() : room.getAlternativeRoomNumber();
        String shortname = room.getAlternativeName() == null ? room.getName() : room.getAlternativeName();
        return new ExamRoomFileFormat(number, room.getName(), shortname, room.getBuilding(), toRows(room), layouts);
    }

    /**
     * Writes the room file of a room.
     *
     * @param room the room, with its layout strategies loaded
     * @return the JSON file, indented for reading
     */
    public byte[] writeRoomFile(ExamRoom room) {
        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(toRoomFile(room));
    }

    /**
     * Writes a ZIP file with one room file for each room, named after its room number.
     *
     * @param rooms the rooms, with their layout strategies loaded
     * @return the ZIP file
     */
    public byte[] writeRoomArchive(Collection<ExamRoom> rooms) {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        try (ZipOutputStream zipOutputStream = new ZipOutputStream(outputStream)) {
            for (ExamRoom room : rooms.stream().sorted(Comparator.comparing(ExamRoom::getRoomNumber)).toList()) {
                zipOutputStream.putNextEntry(new ZipEntry(fileNameOfRoom(room) + JSON_EXTENSION));
                zipOutputStream.write(writeRoomFile(room));
                zipOutputStream.closeEntry();
            }
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return outputStream.toByteArray();
    }

    /**
     * @param room the room
     * @return the name of the room file of the room without {@code .json}, which is the room number
     */
    public static String fileNameOfRoom(ExamRoom room) {
        return FileUtil.sanitizeFilename(room.getRoomNumber());
    }
}
