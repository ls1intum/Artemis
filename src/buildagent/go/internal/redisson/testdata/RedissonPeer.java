import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

import org.redisson.Redisson;
import org.redisson.RedissonPriorityQueue;
import org.redisson.api.RLock;
import org.redisson.config.Config;

import de.tum.cit.aet.artemis.buildagent.dto.BuildAgentAddressInfo;
import de.tum.cit.aet.artemis.buildagent.dto.BuildDownloadsDTO;
import de.tum.cit.aet.artemis.buildagent.dto.BuildJobQueueItem;
import de.tum.cit.aet.artemis.buildagent.dto.ResultQueueItem;
import de.tum.cit.aet.artemis.core.service.distributed.redisson.BackwardCompatibleSerializationCodec;
import io.netty.buffer.Unpooled;

// A real Java peer holds each lock while the Go test tries to claim the job.
class RedissonPeer {
    static void barrier(String phase) throws Exception {
        System.out.println("ready-" + phase);
        if (System.in.read() < 0) {
            throw new IllegalStateException("test ended");
        }
    }

    public static void main(String[] args) throws Exception {
        var config = new Config();
        var codec = new BackwardCompatibleSerializationCodec();
        config.setCodec(codec);
        config.useSingleServer().setAddress("redis://" + args[0]).setClientName("artemis-integration-test");
        var client = Redisson.create(config);
        try {
            var queue = client.<BuildJobQueueItem>getPriorityQueue("artemis:v3:{buildJobQueue}");
            var processing = client.<String, BuildJobQueueItem>getMap("artemis:v3:{processingJobs}");
            var result = client.<ResultQueueItem>getQueue("artemis:v3:{buildResultQueue}");
            var buf = Unpooled.wrappedBuffer(HexFormat.of().parseHex(args[1]));
            var job = (BuildJobQueueItem) codec.getValueDecoder().decode(buf, null);
            buf.release();
            queue.add(job);
            var field = RedissonPriorityQueue.class.getDeclaredField("lock");
            field.setAccessible(true);
            var queueLock = (RLock) field.get(queue);
            var mapLock = processing.getLock(job.id());
            if (!mapLock.getName().equals(args[2])) {
                throw new AssertionError("Go and Redisson use different map locks");
            }
            queueLock.lock(30, TimeUnit.SECONDS);
            barrier("queue");
            mapLock.lock(30, TimeUnit.SECONDS);
            queueLock.unlock();
            barrier("map");
            mapLock.unlock();
            barrier("claim");
            var active = processing.get(job.id());
            if (!queue.isEmpty() || !job.cloneToken().equals(active.cloneToken()) || !"go-agent".equals(active.buildAgent().name())) {
                throw new AssertionError("incorrect processing attempt");
            }
            var report = client.<String, BuildAgentAddressInfo>getMapCache("artemis:v3:{buildAgentReportedAddresses}");
            if (!report.get("go-agent").addresses().contains("127.0.0.1") || report.remainTimeToLive("go-agent") <= 0) {
                throw new AssertionError("missing address or expiry");
            }
            var downloads = client.<String, BuildDownloadsDTO>getMapCache("artemis:v3:{buildDownloads}");
            var key = job.id() + ":" + job.retryCount();
            var expiry = downloads.remainTimeToLive(key);
            if (downloads.get(key).receivedBytes() != 42 || expiry <= 7_100_000 || expiry > 7_200_000 || downloads.remove(key) == null || !downloads.isEmpty()) {
                throw new AssertionError("missing downloads or wrong expiry " + expiry);
            }
            barrier("finish");
            var item = result.poll();
            if (processing.get(job.id()) != null || !BuildJobQueueItem.sameAttempt(item.buildJobQueueItem(), active) || item.buildJobQueueItem().cloneToken() != null) {
                throw new AssertionError("incorrect completed attempt");
            }
            item.exception().printStackTrace(new java.io.PrintWriter(java.io.Writer.nullWriter()));
        }
        finally {
            client.shutdown();
        }
    }
}
