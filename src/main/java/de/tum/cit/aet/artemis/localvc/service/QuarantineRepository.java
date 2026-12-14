package de.tum.cit.aet.artemis.localvc.service;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.eclipse.jgit.internal.storage.file.FileRepository;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.PackParser;
import org.eclipse.jgit.util.NB;

/**
 * The repository that a push is received into, see {@link PushQuarantine}. It checks the number of objects that a pack announces in its header before the pack is parsed,
 * because the parser reserves memory for every announced object as soon as it has read the header.
 */
final class QuarantineRepository extends FileRepository {

    QuarantineRepository(FileRepositoryBuilder options) throws IOException {
        super(options);
    }

    @Override
    public ObjectInserter newObjectInserter() {
        return new PackHeaderCheckingInserter(super.newObjectInserter());
    }

    /**
     * Passes everything on to the inserter of the repository, which it owns and closes, and checks the header of every pack before it is parsed.
     */
    private static final class PackHeaderCheckingInserter extends ObjectInserter.Filter {

        private final ObjectInserter inserter;

        private PackHeaderCheckingInserter(ObjectInserter inserter) {
            this.inserter = inserter;
        }

        @Override
        protected ObjectInserter delegate() {
            return inserter;
        }

        @Override
        public PackParser newPackParser(InputStream in) throws IOException {
            return inserter.newPackParser(new PackHeaderCheck(in, LocalVCReceivePackLimits.MAX_PACK_OBJECTS));
        }
    }

    /**
     * Passes a pack on and fails when its header, which is the signature, the version and the number of objects, announces more objects than the limit. The check happens
     * before the last byte of the header is handed to the reader.
     */
    static final class PackHeaderCheck extends FilterInputStream {

        private static final int HEADER_LENGTH = Constants.PACK_SIGNATURE.length + 4 + 4;

        private final long maxObjects;

        private final byte[] header = new byte[HEADER_LENGTH];

        private int seen;

        PackHeaderCheck(InputStream in, long maxObjects) {
            super(in);
            this.maxObjects = maxObjects;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0 && seen < HEADER_LENGTH) {
                header[seen++] = (byte) value;
                checkCompleteHeader();
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0 && seen < HEADER_LENGTH) {
                int taken = Math.min(read, HEADER_LENGTH - seen);
                System.arraycopy(buffer, offset, header, seen, taken);
                seen += taken;
                checkCompleteHeader();
            }
            return read;
        }

        private void checkCompleteHeader() throws IOException {
            if (seen == HEADER_LENGTH) {
                long objects = NB.decodeUInt32(header, Constants.PACK_SIGNATURE.length + 4);
                if (objects > maxObjects) {
                    throw new IOException("The pack announces " + objects + " objects, the limit is " + maxObjects + ".");
                }
            }
        }
    }
}
