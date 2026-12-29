package wire

import (
	"encoding/binary"
	"fmt"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// Kryo5Codec delegates Throwable to JavaSerializer. This writer emits just
// the three stackless RuntimeException shapes consumed by
// LocalCIResultProcessingService. The UIDs and handle order are checked
// against the real ObjectOutputStream in testdata/Oracle.java.
func (encoder *kryoEncoder) writeFailure(failure model.Failure) {
	writeText := func(text string) {
		// All descriptor strings and generated error messages are ASCII.
		if len(text) > 65535 {
			encoder.err = fmt.Errorf("exception text too long")
			return
		}
		for i := range len(text) {
			if text[i] == 0 || text[i] > 127 {
				encoder.err = fmt.Errorf("invalid exception text")
				return
			}
		}
		encoder.data = binary.BigEndian.AppendUint16(encoder.data, uint16(len(text)))
		encoder.data = append(encoder.data, text...)
	}
	writeClassDescription := func(name string, serialVersionUID uint64) {
		encoder.writeByte(tcClassDesc)
		writeText(name)
		encoder.data = binary.BigEndian.AppendUint64(encoder.data, serialVersionUID)
		if name != "java.lang.Throwable" {
			encoder.data = append(encoder.data, 2, 0, 0, tcEnd)
		}
	}
	writeReference := func(handle byte) { encoder.data = append(encoder.data, tcReference, 0, 0x7e, 0, handle) }
	writeEmptyTrace := func() {
		encoder.writeByte(tcArray)
		writeClassDescription("[Ljava.lang.StackTraceElement;", 0x02462a3c3cfd2239)
		encoder.data = append(encoder.data, tcNull, 0, 0, 0, 0, tcObject)
		writeClassDescription("java.util.Collections$EmptyList", 0x7ab817b43ca79ede)
		encoder.writeByte(tcNull)
		encoder.writeByte(tcEnd)
	}

	encoder.data = append(encoder.data, 0xac, 0xed, 0, 5, tcObject)
	writeClassDescription("java.lang.RuntimeException", 0x9e5f06470a3483e5)
	writeClassDescription("java.lang.Exception", 0xd0fd1f3e1a3b1cc4)
	writeClassDescription("java.lang.Throwable", 0xd5c635273977b8cb)
	encoder.data = append(encoder.data, 3, 0, 4)
	for _, field := range [][2]string{{"cause", "Ljava/lang/Throwable;"}, {"detailMessage", "Ljava/lang/String;"}, {"stackTrace", "[Ljava/lang/StackTraceElement;"}, {"suppressedExceptions", "Ljava/util/List;"}} {
		encoder.writeByte(field[1][0])
		writeText(field[0])
		encoder.writeByte(tcString)
		writeText(field[1])
	}
	encoder.writeByte(tcEnd)
	encoder.writeByte(tcNull)

	var cause byte
	switch failure.Status {
	case model.Cancelled:
		encoder.writeByte(tcObject)
		writeClassDescription("java.util.concurrent.CancellationException", 0x804b5067c84f2819)
		writeClassDescription("java.lang.IllegalStateException", 0xe65755e69a46f248)
		writeReference(0)
		cause = 10
	case model.Timeout:
		encoder.writeByte(tcObject)
		writeClassDescription("java.util.concurrent.TimeoutException", 0x1a6172bddbe4f56a)
		writeReference(1)
		cause = 9
	default:
		encoder.writeByte(tcNull)
	}
	if cause != 0 {
		writeReference(cause)
		encoder.writeByte(tcNull)
		writeEmptyTrace()
	}
	encoder.writeByte(tcString)
	writeText(failure.Message)
	if cause == 0 {
		writeEmptyTrace()
	} else {
		encoder.writeByte(tcArray)
		writeReference(cause + 1)
		encoder.data = append(encoder.data, 0, 0, 0, 0)
		writeReference(cause + 4)
		encoder.writeByte(tcEnd)
	}
}
