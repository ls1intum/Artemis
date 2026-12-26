package de.tum.cit.aet.artemis.atlas.api;

import java.util.List;

import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Controller;

import de.tum.cit.aet.artemis.atlas.config.AtlasEnabled;
import de.tum.cit.aet.artemis.atlas.dto.export.ScienceEventExportDTO;
import de.tum.cit.aet.artemis.atlas.repository.ScienceEventRepository;

@Controller
@Conditional(AtlasEnabled.class)
@Lazy
public class ScienceEventApi extends AbstractAtlasApi {

    private final ScienceEventRepository scienceEventRepository;

    public ScienceEventApi(ScienceEventRepository scienceEventRepository) {
        this.scienceEventRepository = scienceEventRepository;
    }

    /**
     * Returns the requesting user's recorded events for their personal data export.
     *
     * @param login login of the user requesting the export
     * @return one export row per event recorded for this login
     */
    public List<ScienceEventExportDTO> findAllForExportByIdentity(String login) {
        return scienceEventRepository.findAllForExportByIdentity(login);
    }

    public void renameIdentity(String oldIdentity, String newIdentity) {
        scienceEventRepository.renameIdentity(oldIdentity, newIdentity);
    }
}
