package wire

import (
	"encoding/binary"
	"fmt"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// This file writes the exception of a result in the Java serialization format. The names
// that start with tc are the tokens of the format, see java.go.

// writeFailure writes a RuntimeException. Its cause is a CancellationException, a
// TimeoutException or missing, and the core reads the status of the job from it.
//
// Kryo5Codec delegates Throwable to JavaSerializer. This writer emits just
// the three stackless RuntimeException shapes consumed by
// LocalCIResultProcessingService. The UIDs and handle order are checked
// against the real ObjectOutputStream in testdata/Oracle.java.
//
// A Java stream numbers its classes and objects in the order in which they appear. A
// repeated one is only written as a reference to this number, which is called handle.
// All numbers in this function depend on the order of the calls.
func (encoder *kryoEncoder) writeFailure(failure model.Failure) {
	// writeText writes a text with its length in two bytes.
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
	// writeClassDescription writes the name and the version of a class. The bytes 2, 0
	// and 0 mean that the class is serializable and has no fields. Throwable is the
	// only class here with fields, and they are written below.
	writeClassDescription := func(name string, serialVersionUID uint64) {
		encoder.writeByte(tcClassDesc)
		writeText(name)
		encoder.data = binary.BigEndian.AppendUint64(encoder.data, serialVersionUID)
		if name != "java.lang.Throwable" {
			encoder.data = append(encoder.data, 2, 0, 0, tcEnd)
		}
	}
	writeReference := func(handle byte) { encoder.data = append(encoder.data, tcReference, 0, 0x7e, 0, handle) }
	// writeEmptyTrace writes the last two fields of Throwable, an empty stack trace and
	// an empty list of suppressed exceptions.
	writeEmptyTrace := func() {
		encoder.writeByte(tcArray)
		writeClassDescription("[Ljava.lang.StackTraceElement;", 0x02462a3c3cfd2239)
		encoder.data = append(encoder.data, tcNull, 0, 0, 0, 0, tcObject)
		writeClassDescription("java.util.Collections$EmptyList", 0x7ab817b43ca79ede)
		encoder.writeByte(tcNull)
		encoder.writeByte(tcEnd)
	}

	// The stream starts with the magic number 0xaced and the version 5.
	encoder.data = append(encoder.data, 0xac, 0xed, 0, 5, tcObject)
	writeClassDescription("java.lang.RuntimeException", 0x9e5f06470a3483e5)
	writeClassDescription("java.lang.Exception", 0xd0fd1f3e1a3b1cc4)
	writeClassDescription("java.lang.Throwable", 0xd5c635273977b8cb)
	// Throwable has a writeObject method (3) and four fields.
	encoder.data = append(encoder.data, 3, 0, 4)
	for _, field := range [][2]string{{"cause", "Ljava/lang/Throwable;"}, {"detailMessage", "Ljava/lang/String;"}, {"stackTrace", "[Ljava/lang/StackTraceElement;"}, {"suppressedExceptions", "Ljava/util/List;"}} {
		encoder.writeByte(field[1][0])
		writeText(field[0])
		encoder.writeByte(tcString)
		writeText(field[1])
	}
	encoder.writeByte(tcEnd)
	encoder.writeByte(tcNull)

	// The first field is the cause. cause becomes the handle of its object.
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
		// In Java an exception without a cause refers to itself. It has no message.
		writeReference(cause)
		encoder.writeByte(tcNull)
		writeEmptyTrace()
	}
	// The message, the stack trace and the suppressed exceptions of the outer exception.
	encoder.writeByte(tcString)
	writeText(failure.Message)
	if cause == 0 {
		writeEmptyTrace()
	} else {
		// The classes and the empty list were already written for the cause.
		encoder.writeByte(tcArray)
		writeReference(cause + 1)
		encoder.data = append(encoder.data, 0, 0, 0, 0)
		writeReference(cause + 4)
		encoder.writeByte(tcEnd)
	}
}
