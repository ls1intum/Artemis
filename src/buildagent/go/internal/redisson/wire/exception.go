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
func (e *encoder) failure(f model.Failure) {
	text := func(s string) {
		// All descriptor strings and generated error messages are ASCII.
		if len(s) > 65535 {
			e.err = fmt.Errorf("exception text too long")
			return
		}
		for i := range len(s) {
			if s[i] == 0 || s[i] > 127 {
				e.err = fmt.Errorf("invalid exception text")
				return
			}
		}
		e.data = binary.BigEndian.AppendUint16(e.data, uint16(len(s)))
		e.data = append(e.data, s...)
	}
	class := func(name string, uid uint64) {
		e.put(tcClassDesc)
		text(name)
		e.data = binary.BigEndian.AppendUint64(e.data, uid)
		if name != "java.lang.Throwable" {
			e.data = append(e.data, 2, 0, 0, tcEnd)
		}
	}
	ref := func(id byte) { e.data = append(e.data, tcReference, 0, 0x7e, 0, id) }
	emptyTrace := func() {
		e.put(tcArray)
		class("[Ljava.lang.StackTraceElement;", 0x02462a3c3cfd2239)
		e.data = append(e.data, tcNull, 0, 0, 0, 0, tcObject)
		class("java.util.Collections$EmptyList", 0x7ab817b43ca79ede)
		e.put(tcNull)
		e.put(tcEnd)
	}

	e.data = append(e.data, 0xac, 0xed, 0, 5, tcObject)
	class("java.lang.RuntimeException", 0x9e5f06470a3483e5)
	class("java.lang.Exception", 0xd0fd1f3e1a3b1cc4)
	class("java.lang.Throwable", 0xd5c635273977b8cb)
	e.data = append(e.data, 3, 0, 4)
	for _, field := range [][2]string{{"cause", "Ljava/lang/Throwable;"}, {"detailMessage", "Ljava/lang/String;"}, {"stackTrace", "[Ljava/lang/StackTraceElement;"}, {"suppressedExceptions", "Ljava/util/List;"}} {
		e.put(field[1][0])
		text(field[0])
		e.put(tcString)
		text(field[1])
	}
	e.put(tcEnd)
	e.put(tcNull)

	var cause byte
	switch f.Status {
	case model.Cancelled:
		e.put(tcObject)
		class("java.util.concurrent.CancellationException", 0x804b5067c84f2819)
		class("java.lang.IllegalStateException", 0xe65755e69a46f248)
		ref(0)
		cause = 10
	case model.Timeout:
		e.put(tcObject)
		class("java.util.concurrent.TimeoutException", 0x1a6172bddbe4f56a)
		ref(1)
		cause = 9
	default:
		e.put(tcNull)
	}
	if cause != 0 {
		ref(cause)
		e.put(tcNull)
		emptyTrace()
	}
	e.put(tcString)
	text(f.Message)
	if cause == 0 {
		emptyTrace()
	} else {
		e.put(tcArray)
		ref(cause + 1)
		e.data = append(e.data, 0, 0, 0, 0)
		ref(cause + 4)
		e.put(tcEnd)
	}
}
