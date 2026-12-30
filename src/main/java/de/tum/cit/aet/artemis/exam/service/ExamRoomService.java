package de.tum.cit.aet.artemis.exam.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import jakarta.validation.constraints.NotBlank;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import de.tum.cit.aet.artemis.core.exception.BadRequestAlertException;
import de.tum.cit.aet.artemis.core.exception.EntityNotFoundException;
import de.tum.cit.aet.artemis.exam.config.ExamEnabled;
import de.tum.cit.aet.artemis.exam.domain.room.ExamRoom;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategy;
import de.tum.cit.aet.artemis.exam.domain.room.LayoutStrategyType;
import de.tum.cit.aet.artemis.exam.domain.room.SeatCondition;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDeletionSummaryDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomDetailsDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomFileErrorDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomForDistributionDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomImportPreviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomImportPreviewRoomDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomLayoutStrategyDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomOverviewDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomRowDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomSeatDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomUploadInformationDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamRoomUsageDTO;
import de.tum.cit.aet.artemis.exam.dto.room.ExamSeatDTO;
import de.tum.cit.aet.artemis.exam.repository.ExamRoomRepository;
import de.tum.cit.aet.artemis.exam.service.ExamRoomFileService.ReadExamRoom;
import de.tum.cit.aet.artemis.exam.service.ExamRoomFileService.ReadExamRoomFiles;

/**
 * Service implementation for managing exam rooms.
 * <p>
 * Exam rooms are versioned by their room number: saving a room whose room number exists already adds a newer version, which replaces the older one everywhere rooms are
 * listed or chosen. Older versions stay stored, so that exams that use them keep their seats, until {@link #deleteAllOutdatedAndUnusedExamRooms} deletes those that no exam uses.
 */
@Conditional(ExamEnabled.class)
@Lazy
@Service
public class ExamRoomService {

    private static final String ENTITY_NAME = "examRoom";

    private final ExamRoomRepository examRoomRepository;

    private final ExamRoomFileService examRoomFileService;

    private final JsonMapper objectMapper;

    public ExamRoomService(ExamRoomRepository examRoomRepository, ExamRoomFileService examRoomFileService, JsonMapper objectMapper) {
        this.examRoomRepository = examRoomRepository;
        this.examRoomFileService = examRoomFileService;
        this.objectMapper = objectMapper;
    }

    /**
     * Checks uploaded room files without saving anything.
     *
     * @param files JSON files of single rooms and ZIP files of such JSON files
     * @return the rooms an import of the files would save, and the reasons why files do not follow the format
     */
    public ExamRoomImportPreviewDTO previewImport(List<MultipartFile> files) {
        ReadExamRoomFiles readFiles = examRoomFileService.readRoomFiles(files);
        Set<String> existingRoomNumbers = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        existingRoomNumbers.addAll(examRoomRepository.findAllDistinctRoomNumbers());

        List<ExamRoomImportPreviewRoomDTO> rooms = readFiles.rooms().stream().map(
                readRoom -> new ExamRoomImportPreviewRoomDTO(readRoom.fileName(), toExamRoomDTO(readRoom.room(), 0), existingRoomNumbers.contains(readRoom.room().getRoomNumber())))
                .toList();
        return new ExamRoomImportPreviewDTO(rooms, readFiles.errors());
    }

    /**
     * Saves the rooms of uploaded room files. A room whose room number exists already is saved as a newer version that replaces the existing room; the older versions
     * stay stored until {@link #deleteAllOutdatedAndUnusedExamRooms} deletes those that no exam uses. Nothing is saved if any file does not follow the format.
     *
     * @param files JSON files of single rooms and ZIP files of such JSON files
     * @return a summary of the saved rooms
     * @throws BadRequestAlertException for the first file that does not follow the format
     */
    public ExamRoomUploadInformationDTO importExamRoomFiles(List<MultipartFile> files) {
        ReadExamRoomFiles readFiles = examRoomFileService.readRoomFiles(files);
        if (!readFiles.errors().isEmpty()) {
            ExamRoomFileErrorDTO error = readFiles.errors().getFirst();
            Map<String, Object> params = Map.copyOf(error.params());
            throw new BadRequestAlertException("Invalid exam room file " + error.fileName() + ": " + error.errorKey(), ENTITY_NAME, error.errorKey(), params);
        }

        List<ExamRoom> rooms = readFiles.rooms().stream().map(ReadExamRoom::room).toList();
        int numberOfReplacedRooms = useExistingRoomNumbers(rooms);

        examRoomRepository.saveAll(rooms);

        String uploadedFileNames = String.join(", ", files.stream().map(MultipartFile::getOriginalFilename).toList());
        int numberOfSeats = rooms.stream().mapToInt(room -> room.getSeats().size()).sum();
        return new ExamRoomUploadInformationDTO(uploadedFileNames, rooms.size(), numberOfSeats, rooms.stream().map(ExamRoom::getName).toList(), numberOfReplacedRooms);
    }

    /**
     * Gives each room that exists already, with its room number in upper or lower case, the room number as it is stored. The versions of a room are found by their equal
     * room number, and whether the database distinguishes case depends on the database.
     *
     * @param rooms the rooms to save
     * @return how many of the rooms exist already
     */
    private int useExistingRoomNumbers(List<ExamRoom> rooms) {
        Set<String> storedRoomNumbers = examRoomRepository.findAllDistinctRoomNumbers();
        Map<String, String> storedRoomNumbersIgnoringCase = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        storedRoomNumbers.forEach(roomNumber -> storedRoomNumbersIgnoringCase.put(roomNumber, roomNumber));

        int numberOfExistingRooms = 0;
        for (ExamRoom room : rooms) {
            String storedRoomNumber = storedRoomNumbersIgnoringCase.get(room.getRoomNumber());
            if (storedRoomNumber != null) {
                numberOfExistingRooms++;
                if (!storedRoomNumbers.contains(room.getRoomNumber())) {
                    room.setRoomNumber(storedRoomNumber);
                }
            }
        }
        return numberOfExistingRooms;
    }

    /**
     * Calculates information about the current state of the exam rooms in the database.
     *
     * @return A DTO that can be sent to the client, containing basic information about the state of the exam room DB.
     */
    public ExamRoomOverviewDTO getExamRoomOverview() {
        final Set<ExamRoom> examRooms = examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies();
        final Map<String, Long> numberOfExamsByRoomNumber = examRoomRepository.countExamsByRoomNumber().stream()
                .collect(Collectors.toMap(ExamRoomUsageDTO::roomNumber, ExamRoomUsageDTO::numberOfExams));

        final Set<ExamRoomDTO> examRoomDTOs = examRooms.stream().map(examRoom -> toExamRoomDTO(examRoom, numberOfExamsByRoomNumber.getOrDefault(examRoom.getRoomNumber(), 0L)))
                .collect(Collectors.toSet());

        return new ExamRoomOverviewDTO(examRoomDTOs, examRoomRepository.findAllIdsOfOutdatedAndUnusedExamRooms().size());
    }

    private static ExamRoomDTO toExamRoomDTO(ExamRoom examRoom, long numberOfExams) {
        return new ExamRoomDTO(examRoom.getRoomNumber(), examRoom.getAlternativeRoomNumber(), examRoom.getName(), examRoom.getAlternativeName(), examRoom.getBuilding(),
                examRoom.getSeats().size(), toLayoutStrategyDTOs(examRoom), numberOfExams);
    }

    private static Set<ExamRoomLayoutStrategyDTO> toLayoutStrategyDTOs(ExamRoom examRoom) {
        return examRoom.getLayoutStrategies().stream().map(ls -> new ExamRoomLayoutStrategyDTO(ls.getName(), ls.getType(), ls.getCapacity())).collect(Collectors.toSet());
    }

    /**
     * Finds the newest version of a room with its layouts.
     *
     * @param roomNumber the room number
     * @return the newest version of the room
     * @throws EntityNotFoundException if there is no room with this room number
     */
    private ExamRoom findNewestVersionElseThrow(String roomNumber) {
        return examRoomRepository.findNewestVersionByRoomNumberWithLayoutStrategies(roomNumber).orElseThrow(() -> new EntityNotFoundException("Exam room", roomNumber));
    }

    /**
     * Gets the seating plan and the layouts of the newest version of a room.
     *
     * @param roomNumber the room number
     * @return the room with its rows of seats, from the front row to the back row
     */
    public ExamRoomDetailsDTO getExamRoomDetails(String roomNumber) {
        ExamRoom room = findNewestVersionElseThrow(roomNumber);
        List<ExamRoomRowDTO> rows = ExamRoomFileService.toRows(room).stream()
                .map(row -> new ExamRoomRowDTO(row.label(), row.seats().getFirst().position().y(),
                        row.seats().stream().map(seat -> new ExamRoomSeatDTO(seat.label(), SeatCondition.seatConditionFromFlag(seat.flag()), seat.position().x())).toList()))
                .toList();
        return new ExamRoomDetailsDTO(room.getRoomNumber(), room.getAlternativeRoomNumber(), room.getName(), room.getAlternativeName(), room.getBuilding(), rows,
                toLayoutStrategyDTOs(room));
    }

    /**
     * An exported room file or archive.
     *
     * @param fileName the name to save the file under
     * @param content  the content of the file
     */
    public record ExportedFile(String fileName, byte[] content) {
    }

    /**
     * Exports the newest version of a room as its room file, which can be imported again.
     *
     * @param roomNumber the room number
     * @return the JSON file of the room
     */
    public ExportedFile exportExamRoom(String roomNumber) {
        ExamRoom room = findNewestVersionElseThrow(roomNumber);
        return new ExportedFile(ExamRoomFileService.fileNameOfRoom(room) + ".json", examRoomFileService.writeRoomFile(room));
    }

    /**
     * Exports the newest version of every room as a ZIP file of room files, which can be imported again.
     *
     * @return the ZIP file
     */
    public ExportedFile exportAllExamRooms() {
        return new ExportedFile("exam-rooms.zip", examRoomFileService.writeRoomArchive(examRoomRepository.findAllNewestExamRoomVersionsWithEagerLayoutStrategies()));
    }

    /**
     * Deletes a room with all its versions. A room that an exam uses cannot be deleted, because the exam still refers to its seats.
     *
     * @param roomNumber the room number
     * @return the number of deleted room versions
     * @throws EntityNotFoundException  if there is no room with this room number
     * @throws BadRequestAlertException if an exam uses a version of the room
     */
    public ExamRoomDeletionSummaryDTO deleteExamRoom(String roomNumber) {
        Set<Long> ids = examRoomRepository.findAllIdsByRoomNumber(roomNumber);
        if (ids.isEmpty()) {
            throw new EntityNotFoundException("Exam room", roomNumber);
        }
        long numberOfExams = examRoomRepository.countExamsUsingRoomNumber(roomNumber);
        if (numberOfExams > 0) {
            throw new BadRequestAlertException("The exam room is used by an exam", ENTITY_NAME, "room.inUse",
                    Map.of("roomNumber", roomNumber, "numberOfExams", String.valueOf(numberOfExams)));
        }
        examRoomRepository.deleteAllById(ids);
        return new ExamRoomDeletionSummaryDTO(ids.size());
    }

    /**
     * Deletes all outdated and unused exam rooms.
     * <p/>
     * An exam room is outdated if another exam room with the same room-number exists, and that exam
     * room's creation date is before the other's. An exam room is unused if there is no existing mapping to an exam.
     *
     * @return A summary containing some information about the deletion process.
     */
    public ExamRoomDeletionSummaryDTO deleteAllOutdatedAndUnusedExamRooms() {
        return new ExamRoomDeletionSummaryDTO(examRoomRepository.deleteOutdatedUnusedRooms());
    }

    /**
     * Finds the default layout strategy, if it exists, and returns it.
     *
     * @param examRoom The exam room containing the default layout strategy
     * @return The default layout strategy
     * @throws BadRequestAlertException if the room doesn't have a default layout strategy
     */
    public LayoutStrategy getDefaultLayoutStrategyOrElseThrow(ExamRoom examRoom) {
        return examRoom.getLayoutStrategies().stream().filter(layoutStrategy -> "default".equalsIgnoreCase(layoutStrategy.getName())).findAny().orElseThrow(
                () -> new BadRequestAlertException("Missing 'default' layout strategy", ENTITY_NAME, "room.missingDefaultLayout", Map.of("roomNumber", examRoom.getRoomNumber())));
    }

    /**
     * Calculates the exam seats that are usable for an exam, according to the default layout
     *
     * @param examRoom      The exam room, containing seats and default layout
     * @param reserveFactor Percentage of seats that should not be included. Defaults to 0%
     * @return All seats that can be used for the exam, in ascending order
     */
    public List<ExamSeatDTO> getDefaultUsableSeats(ExamRoom examRoom, double reserveFactor) {
        LayoutStrategy defaultLayoutStrategy = getDefaultLayoutStrategyOrElseThrow(examRoom);
        return getUsableSeatsForLayout(examRoom, defaultLayoutStrategy, reserveFactor);
    }

    /**
     * Calculates the exam seats that are usable for an exam, according to given layout
     *
     * @param examRoom       The exam room, containing seats and default layout
     * @param layoutStrategy The layout strategy we want to apply. Must be a layout strategy of the given exam room
     * @param reserveFactor  Percentage of seats that should not be included
     * @return All seats that can be used for the exam, in ascending order
     */
    public List<ExamSeatDTO> getUsableSeatsForLayout(ExamRoom examRoom, LayoutStrategy layoutStrategy, double reserveFactor) {
        if (!examRoom.getLayoutStrategies().contains(layoutStrategy)) {
            throw new BadRequestAlertException("Could not find specified layout", ENTITY_NAME, "room.missingSpecifiedLayout",
                    Map.of("roomNumber", examRoom.getRoomNumber(), "layoutName", layoutStrategy.getName()));
        }

        List<ExamSeatDTO> pickedSeats = switch (layoutStrategy.getType()) {
            case FIXED_SELECTION -> getUsableSeatsFixedSelection(examRoom, layoutStrategy);
            case RELATIVE_DISTANCE -> getUsableSeatsRelativeDistance(examRoom, layoutStrategy);
        };

        return applyReserveFactorToList(pickedSeats, reserveFactor);
    }

    /**
     * Calculates the size after applying a reserve factor
     *
     * @param originalSize  The original size
     * @param reserveFactor The reserve factor in range [0,1]
     * @return The size after applying the reserve factor
     */
    public int getSizeAfterApplyingReserveFactor(int originalSize, double reserveFactor) {
        if (originalSize < 0) {
            throw new IllegalArgumentException("originalSize must be non-negative");
        }
        if (!Double.isFinite(reserveFactor) || reserveFactor < 0.0 || reserveFactor > 1.0) {
            throw new IllegalArgumentException("reserveFactor must be in [0,1]");
        }

        int result = (int) Math.floor(originalSize * (1.0 - reserveFactor));
        return Math.max(0, result);
    }

    private <T> List<T> applyReserveFactorToList(List<T> list, double reserveFactor) {
        int numberOfIncludedElements = getSizeAfterApplyingReserveFactor(list.size(), reserveFactor);
        return list.subList(0, numberOfIncludedElements);
    }

    /**
     * Calculates the seats that can be used for a given {@link ExamRoom} and {@link LayoutStrategyType#FIXED_SELECTION} {@link LayoutStrategy}
     *
     * @param examRoom       The exam room
     * @param layoutStrategy The JSON parameter string of the fixed-selection layout strategy
     * @return All seats that can be used given the layout, in ascending order
     */
    private List<ExamSeatDTO> getUsableSeatsFixedSelection(ExamRoom examRoom, LayoutStrategy layoutStrategy) {
        List<ExamRoomFileFormat.FixedSeat> seatInputs;
        try {
            seatInputs = objectMapper.readValue(layoutStrategy.getParametersJson(), new TypeReference<List<ExamRoomFileFormat.FixedSeat>>() {
            });
        }
        catch (JacksonException e) {
            throw new BadRequestAlertException("Invalid fixed-selection layout parameters", ENTITY_NAME, "room.invalidLayout",
                    Map.of("layoutName", layoutStrategy.getName(), "roomNumber", examRoom.getRoomNumber()));
        }

        List<List<ExamSeatDTO>> sortedRows = getSortedRowsWithSortedSeats(examRoom, false);

        return pickFixedSelectionSelectedSeats(seatInputs, sortedRows, examRoom.getRoomNumber());
    }

    /**
     * Gets a list of all the rows of a given {@link ExamRoom}.
     * The rows are ordered (first to last), and the seats in each row are also ordered (left to right).
     *
     * @param examRoom        The exam room
     * @param onlyUsableSeats If true, then this function will only return those seats that are marked as
     *                            {@link SeatCondition#USABLE}, if false no filtering is performed
     * @return List of rows (sorted) of seats (sorted)
     */
    public static List<List<ExamSeatDTO>> getSortedRowsWithSortedSeats(ExamRoom examRoom, boolean onlyUsableSeats) {
        List<ExamSeatDTO> examSeats = examRoom.getSeats();
        if (onlyUsableSeats) {
            examSeats = examSeats.stream().filter(examSeatDTO -> examSeatDTO.seatCondition() == SeatCondition.USABLE).toList();
        }
        Map<Double, List<ExamSeatDTO>> rowsByRowHeight = examSeats.stream().collect(Collectors.groupingBy(ExamSeatDTO::yCoordinate));

        // Sort rows by y ascending, and seats within row by x ascending
        return rowsByRowHeight.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getValue().stream().sorted(Comparator.comparingDouble(ExamSeatDTO::xCoordinate)).toList()).toList();
    }

    private static List<ExamSeatDTO> pickFixedSelectionSelectedSeats(List<ExamRoomFileFormat.FixedSeat> seatInputs, List<List<ExamSeatDTO>> sortedRows, String roomNumber) {
        List<ExamSeatDTO> selectedSeats = new ArrayList<>();
        for (ExamRoomFileFormat.FixedSeat seatInput : seatInputs) {
            final int rowIndex = seatInput.rowIndex();
            final int seatIndex = seatInput.seatIndex();

            if (rowIndex < 0 || sortedRows.size() <= rowIndex || seatIndex < 0 || sortedRows.get(rowIndex).size() <= seatIndex) {
                throw new BadRequestAlertException("The selected seat " + seatInput + " does not exist in room " + roomNumber, ENTITY_NAME, "room.seatNotFoundFixedSelection",
                        Map.of("rowIndex", rowIndex, "seatIndex", seatIndex, "roomNumber", roomNumber));
            }

            selectedSeats.add(sortedRows.get(rowIndex).get(seatIndex));
        }

        return selectedSeats;
    }

    /**
     * Calculates the seats that can be used for a given {@link ExamRoom} and {@link LayoutStrategyType#RELATIVE_DISTANCE} {@link LayoutStrategy}
     *
     * @param examRoom       The exam room
     * @param layoutStrategy The relative-distance layout strategy
     * @return All seats that can be used given the layout, in ascending order
     */
    private List<ExamSeatDTO> getUsableSeatsRelativeDistance(ExamRoom examRoom, LayoutStrategy layoutStrategy) {
        ExamRoomFileFormat.RelativeDistance relativeDistanceInput;
        try {
            relativeDistanceInput = objectMapper.readValue(layoutStrategy.getParametersJson(), ExamRoomFileFormat.RelativeDistance.class);
        }
        catch (JacksonException e) {
            throw new BadRequestAlertException("Invalid relative-distance layout parameters", ENTITY_NAME, "room.invalidLayout",
                    Map.of("layoutName", layoutStrategy.getName(), "roomNumber", examRoom.getRoomNumber()));
        }

        final int firstRow = relativeDistanceInput.firstRow();
        final double xSpace = relativeDistanceInput.xspace();
        final double ySpace = relativeDistanceInput.yspace();

        return getSortedSeatsWithRelativeDistanceFilters(examRoom, firstRow, xSpace, ySpace);
    }

    /**
     * Calculates the seats of the exam room that can be used given the respective filters and sorts them.
     * <p>
     * Useful for applying a {@link LayoutStrategyType#RELATIVE_DISTANCE} layout
     *
     * @param examRoom The exam room
     * @param firstRow Number of the first row (starts at 1, lower values default to 1)
     * @param xSpace   Required spacing between seats (exclusive minimum - distances equal to this value are rejected)
     * @param ySpace   Required spacing between rows (exclusive minimum - distances equal to this value are rejected)
     * @return Sorted list of this room's seats, respecting the given filters
     */
    public static List<ExamSeatDTO> getSortedSeatsWithRelativeDistanceFilters(ExamRoom examRoom, int firstRow, double xSpace, double ySpace) {
        List<List<ExamSeatDTO>> sortedRowsWithSortedSeats = getSortedRowsWithSortedSeats(examRoom, true);

        List<ExamSeatDTO> sortedSeatsAfterFirstRowFilter = applyFirstRowFilter(sortedRowsWithSortedSeats, firstRow);

        return applyXSpaceAndYSpaceFilter(sortedSeatsAfterFirstRowFilter, xSpace, ySpace);
    }

    /**
     * Applies the first row filter, and returns a flattened list of all exam seats
     *
     * @param sortedRows Rows of seats, sorted from first to last
     * @param firstRow   The row in which we first want to seat students
     * @return All seats from all rows that are not before the {@code firstRow}
     */
    private static List<ExamSeatDTO> applyFirstRowFilter(List<List<ExamSeatDTO>> sortedRows, int firstRow) {
        if (firstRow < 1) {
            firstRow = 1;
        }

        if (firstRow > sortedRows.size()) {
            return List.of();
        }

        List<List<ExamSeatDTO>> sortedRowsAfterFirstRowFilter = sortedRows.subList(firstRow - 1, sortedRows.size());

        return sortedRowsAfterFirstRowFilter.stream().flatMap(List::stream).toList();
    }

    private static List<ExamSeatDTO> applyXSpaceAndYSpaceFilter(List<ExamSeatDTO> sortedSeatsAfterFirstRowFilter, double xSpace, double ySpace) {
        List<ExamSeatDTO> usableSeats = new ArrayList<>();
        for (ExamSeatDTO examSeatDTO : sortedSeatsAfterFirstRowFilter) {
            boolean isFarEnough = usableSeats.stream().noneMatch(existing -> {
                double yDifference = Math.abs(existing.yCoordinate() - examSeatDTO.yCoordinate());
                double xDifference = Math.abs(existing.xCoordinate() - examSeatDTO.xCoordinate());

                boolean isDifferentRowWithoutEnoughSpaceBetweenRows = 0 < yDifference && yDifference <= ySpace;
                boolean isSameRowWithoutEnoughSpaceBetweenColumns = yDifference == 0 && xDifference <= xSpace;

                return isDifferentRowWithoutEnoughSpaceBetweenRows || isSameRowWithoutEnoughSpaceBetweenColumns;
            });

            if (isFarEnough) {
                usableSeats.add(examSeatDTO);
            }
        }

        return usableSeats;
    }

    /**
     * Checks whether all given exam room ids exist and refer to the newest version of a room
     *
     * @param examRoomIds list of room ids
     * @return {@code true} iff the {@link #examRoomRepository} contains all the given ids
     */
    public boolean allRoomsExistAndAreNewestVersions(Set<Long> examRoomIds) {
        return examRoomRepository.findAllIdsOfNewestExamRoomVersions().containsAll(examRoomIds);
    }

    /**
     * Check whether the given room is persisted and connected to the given exam
     *
     * @param roomNumber The room number
     * @param examId     The exam id
     * @return {@code true} iff the room is persisted and connected to the exam
     */
    public boolean isRoomPersistedAndConnectedToExam(@NotBlank String roomNumber, long examId) {
        return examRoomRepository.existsByRoomNumberAndIsConnectedToExam(roomNumber, examId);
    }

    /**
     * Formats the metadata of an exam room into a human-readable format
     *
     * @param room the assigned room
     * @return the room name, number, alternative labels and building for the student export
     */
    protected String humanReadableFormat(ExamRoomForDistributionDTO room) {
        String namePart = room.name();
        if (room.alternativeName() != null) {
            namePart += " (" + room.alternativeName() + ")";
        }

        String numberPart = room.roomNumber();
        if (room.alternativeRoomNumber() != null) {
            numberPart += " (" + room.alternativeRoomNumber() + ")";
        }

        return namePart + " - " + numberPart + " - [" + room.building() + "]";
    }
}
