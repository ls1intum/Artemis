package de.tum.cit.aet.artemis.localvc.service;

import static org.eclipse.jgit.transport.GitProtocolConstants.CAPABILITY_ATOMIC;

import java.io.IOException;

import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.ReceivePack;
import org.eclipse.jgit.transport.RefAdvertiser;

/** Advertise the capabilities of the destination that will actually publish the refs, including on HTTPS discovery. */
class LocalVCReceivePackAdvertisement extends ReceivePack {

    LocalVCReceivePackAdvertisement(Repository repository) {
        super(repository);
    }

    @Override
    public void sendAdvertisedRefs(RefAdvertiser advertiser) throws IOException {
        if (RepositoryArchive.isArchived(getRepository())) {
            // A changing push is published by the restored FileRepository, which supports atomic updates.
            advertiser.advertiseCapability(CAPABILITY_ATOMIC);
        }
        super.sendAdvertisedRefs(advertiser);
    }
}
