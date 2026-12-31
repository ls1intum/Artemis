package de.tum.cit.aet.artemis.aiworker.service.sandbox;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.github.dockerjava.api.async.ResultCallback;
import com.github.dockerjava.api.model.Frame;
import com.github.dockerjava.api.model.StreamType;

import de.tum.cit.aet.artemis.aiworker.api.SandboxUnavailableException;

/**
 * One exchange with the long-lived, unprivileged process directly under Docker init. Each request gets a short-lived attachment so an idle generation does not reserve
 * a Docker connection. Paths are NUL-delimited data. A response is a single base64 line with a request-specific acknowledgement, even for an empty or missing file.
 */
final class SandboxFileTransfer extends ResultCallback.Adapter<Frame> {

    static final int MAX_ARCHIVE_BYTES = 40 * 1024 * 1024;

    private static final int MAX_RESPONSE_BYTES = 4 * ((MAX_ARCHIVE_BYTES + 3) / 3) + 64;

    enum Operation {
        READ, WRITE, REPLACE, RESET
    }

    private static final String CONTROLLER = """
            set -uo pipefail
            export LC_ALL=C
            limit=$1
            # Docker init reaps children. Ask the controller to stop other processes. Docker independently checks the result before grading.
            stop_processes() {
                [[ $PPID == 1 && $(< /proc/1/comm) == docker-init ]] || return 1
                local dir pid
                for dir in /proc/[0-9]*; do
                    pid=${dir##*/}
                    if [[ $pid != 1 && $pid != "$$" ]]; then
                        kill -KILL "$pid" 2>/dev/null || true
                    fi
                done
                local end=$((SECONDS + 5))
                local -a remaining
                while :; do
                    remaining=(/proc/[0-9]*)
                    (( ${#remaining[@]} == 2 )) && break
                    (( SECONDS < end )) || return 1
                    sleep 0.01
                done
            }
            while read -r op size tag && IFS= read -r -d '' path; do
                status=0
                case "$op" in
                    READ)
                        parent=${path%/*}
                        [[ $parent != "$path" ]] || parent=.
                        tar -cf - -C "${parent:-/}" -- "${path##*/}" | head -c "$limit" | base64 -w0 || status=1
                        ;;
                    WRITE|REPLACE)
                        if [[ $op == REPLACE ]]; then
                            find /workspace -mindepth 1 -delete || exit 1
                        fi
                        head -c "$size" | tar -xf - -C "$path" || exit 1
                        ;;
                    RESET) stop_processes || exit 1 ;;
                    *) exit 1 ;;
                esac
                printf ':%s:%s\\n' "$tag" "$status"
            done
            """;

    private final String tag = UUID.randomUUID().toString();

    private final ByteArrayOutputStream response = new ByteArrayOutputStream();

    private final CountDownLatch completed = new CountDownLatch(1);

    private Throwable failure;

    static String[] command() {
        return new String[] { "bash", "--noprofile", "--norc", "-c", CONTROLLER, "sandbox-files", Integer.toString(MAX_ARCHIVE_BYTES + 1) };
    }

    // Only Docker init, its controller and this fresh Docker exec may remain. Docker supplies the exit status independently of the transfer stream.
    static String[] resetCommand(Set<String> writableMounts) {
        String cleanup = """
                set -eu
                processes=(/proc/[0-9]*)
                [[ $(< /proc/1/comm) == docker-init && ${#processes[@]} == 3 ]] || exit 1
                exec find "$@" /dev/shm /dev/mqueue -xdev -mindepth 1 -delete
                """;
        List<String> command = new ArrayList<>(List.of("bash", "--noprofile", "--norc", "-c", cleanup, "sandbox-reset"));
        command.addAll(writableMounts);
        return command.toArray(String[]::new);
    }

    InputStream request(Operation operation, String path, byte[] archive) {
        if (path.indexOf('\0') >= 0) {
            throw new SandboxUnavailableException("Invalid sandbox transfer path");
        }
        byte[] header = (operation + " " + archive.length + " " + tag + "\n" + path + "\0").getBytes(StandardCharsets.UTF_8);
        return new SequenceInputStream(new ByteArrayInputStream(header), new ByteArrayInputStream(archive));
    }

    @Override
    public void onNext(Frame frame) {
        if (frame.getStreamType() != StreamType.STDOUT || completed.getCount() == 0) {
            return;
        }
        byte[] data = frame.getPayload();
        if (data.length > MAX_RESPONSE_BYTES - response.size()) {
            onError(new SandboxUnavailableException("Invalid sandbox response length"));
            return;
        }
        response.writeBytes(data);
        if (data.length > 0 && data[data.length - 1] == '\n') {
            completed.countDown();
        }
    }

    @Override
    public void onError(Throwable error) {
        failure = error;
        completed.countDown();
    }

    @Override
    public void onComplete() {
        completed.countDown();
    }

    record Reply(ByteArrayInputStream archive, boolean missing) {
    }

    Reply receive(Operation operation, Duration timeout) throws InterruptedException {
        if (!completed.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
            throw new SandboxUnavailableException("Timed out waiting for sandbox transfer");
        }
        if (failure != null) {
            throw new SandboxUnavailableException("Sandbox transfer failed", failure);
        }
        byte[] bytes = response.toByteArray();
        int length = bytes.length - tag.length() - 4;
        String suffix = length < 0 ? "" : new String(bytes, length, bytes.length - length, StandardCharsets.US_ASCII);
        boolean missing = operation == Operation.READ && suffix.equals(":" + tag + ":1\n");
        if ((!missing && !suffix.equals(":" + tag + ":0\n")) || (operation != Operation.READ && length != 0)) {
            throw new SandboxUnavailableException("Sandbox transfer ended without a valid acknowledgement");
        }
        try {
            byte[] archive = Base64.getDecoder().decode(Arrays.copyOf(bytes, length));
            return new Reply(new ByteArrayInputStream(archive), missing);
        }
        catch (IllegalArgumentException invalid) {
            throw new SandboxUnavailableException("Malformed sandbox transfer response", invalid);
        }
    }
}
