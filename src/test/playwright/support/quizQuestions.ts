import fs from 'fs';
import path from 'path';

/** The background image of {@link dragAndDropQuestion}, to be sent along with the quiz. */
export const dragAndDropBackground = {
    name: 'background.jpg',
    mimeType: 'image/jpeg',
    buffer: fs.readFileSync(path.resolve(__dirname, '../fixtures/exercise/quiz/drag_and_drop/background.jpg')),
};

/**
 * A drag and drop question for the quiz API. The first item belongs to the first drop location, the second item to the second one, and so on;
 * items beyond the number of drop locations belong nowhere.
 */
export function dragAndDropQuestion(itemTexts: string[], numberOfDropLocations: number, points: number) {
    const dropLocations = Array.from({ length: numberOfDropLocations }, (_, index) => ({ tempID: 1 + index, posX: 10 + 110 * index, posY: 10, width: 60, height: 60 }));
    const dragItems = itemTexts.map((text, index) => ({ tempID: 101 + index, text }));
    return {
        type: 'drag-and-drop',
        title: 'Where do the items belong?',
        text: 'Put each item where it belongs.',
        points,
        scoringType: 'PROPORTIONAL_WITHOUT_PENALTY',
        randomizeOrder: false,
        backgroundFilePath: dragAndDropBackground.name,
        dropLocations,
        dragItems,
        correctMappings: dropLocations.map((dropLocation, index) => ({ dragItem: { tempID: dragItems[index].tempID }, dropLocation: { tempID: dropLocation.tempID } })),
    };
}
