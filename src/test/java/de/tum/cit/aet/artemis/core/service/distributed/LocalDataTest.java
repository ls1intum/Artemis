package de.tum.cit.aet.artemis.core.service.distributed;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.concurrent.ExecutorService;

import org.junit.jupiter.api.Test;

import de.tum.cit.aet.artemis.core.service.distributed.api.DistributedDataProvider;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalDataProviderService;
import de.tum.cit.aet.artemis.core.service.distributed.local.LocalMap;

class LocalDataTest extends AbstractDistributedDataTest {

    private final LocalDataProviderService distributedDataProvider;

    public LocalDataTest() {
        this.distributedDataProvider = new LocalDataProviderService();
    }

    @Override
    protected DistributedDataProvider getDistributedDataProvider() {
        return distributedDataProvider;
    }

    @Test
    void skipsNotificationTasksWithoutListeners() {
        ExecutorService executor = mock();
        var map = new LocalMap<String, Integer>(executor);
        map.put("job", 1);
        map.put("job", 2);
        map.remove("job");

        var listenerId = map.addListener(mock());
        map.removeListener(listenerId);
        map.put("job", 3);
        verifyNoInteractions(executor);
    }
}
