package wire

import (
	"encoding/binary"
	"fmt"
	"math"
	"reflect"
	"slices"
	"time"
	"unicode/utf16"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// This file writes the Kryo format of Redisson. Kryo is a compact format: small
// numbers take one byte, and there are no names of fields.

// kryoEncoder collects the bytes of one message. A problem is recorded in err, so that
// not every call needs its own error check.
type kryoEncoder struct {
	data     []byte
	classIDs map[string]uint64 // the classes that the message has already named
	err      error
}

// Encode returns a value as Redisson stores it in a queue or a map, or uses it as a
// key. A Java node accepts Kryo for map values too, although it writes another format.
func Encode(value any) ([]byte, error) {
	var encoder kryoEncoder
	encoder.writeObject(value)
	return encoder.data, encoder.err
}

// QueueEvent returns the message for the listeners of a queue after an item was added
// or removed. The numbers are the ones of the Java enum in the event.
func QueueEvent(added bool, item any) ([]byte, error) {
	var encoder kryoEncoder
	encoder.writeClass(eventPackage + "QueueItemEvent")
	if added {
		encoder.writeByte(1)
	} else {
		encoder.writeByte(2)
	}
	encoder.writeObject(item)
	return encoder.data, encoder.err
}

// MapEvent returns the message for the listeners of a map. An entry without an old
// value was added (1), one without a next value was removed (3), and any other was
// updated (2).
func MapEvent(key string, old, next any) ([]byte, error) {
	var encoder kryoEncoder
	encoder.writeClass(eventPackage + "MapItemEvent")
	switch {
	case next == nil:
		encoder.writeByte(3)
	case old == nil:
		encoder.writeByte(1)
	default:
		encoder.writeByte(2)
	}
	encoder.writeObject(key)
	encoder.writeObject(old)
	encoder.writeObject(next)
	return encoder.data, encoder.err
}

// writeByte appends one byte. All other methods use it, or append to data themselves.
func (encoder *kryoEncoder) writeByte(value byte) { encoder.data = append(encoder.data, value) }

// writeVarLong writes a number in groups of seven bits, the lowest group first. The
// highest bit of a byte tells that another one follows.
func (encoder *kryoEncoder) writeVarLong(number uint64) {
	// Kryo uses at most nine bytes for a long. Byte nine carries eight bits.
	for i := 0; number >= 128 && i < 8; i++ {
		encoder.writeByte(byte(number) | 128)
		number >>= 7
	}
	encoder.writeByte(byte(number))
}

// writeFlaggedLength writes a length together with a flag, which is always set here.
// The first byte holds the flag, the bit for another byte, and six bits of the length.
func (encoder *kryoEncoder) writeFlaggedLength(length int) {
	if length < 64 {
		encoder.writeByte(0x80 | byte(length))
		return
	}
	encoder.writeByte(0xc0 | byte(length&63))
	encoder.writeVarLong(uint64(length >> 6))
}

// writeClass writes which class follows. A String has the number 3. The other classes
// are written by name (1) with an ID, and only the ID is repeated later in a message.
func (encoder *kryoEncoder) writeClass(name string) {
	switch name {
	case "":
		encoder.err = fmt.Errorf("unsupported wire type")
		return
	case stringClass:
		encoder.writeByte(3)
		return
	}
	encoder.writeByte(1)
	if id, ok := encoder.classIDs[name]; ok {
		encoder.writeVarLong(id)
		return
	}
	if encoder.classIDs == nil {
		encoder.classIDs = make(map[string]uint64)
	}
	id := uint64(len(encoder.classIDs))
	encoder.classIDs[name] = id
	encoder.writeVarLong(id)
	// DefaultClassResolver uses writeAscii for class names of any length.
	encoder.data = append(encoder.data, name...)
	encoder.data[len(encoder.data)-1] |= 0x80
}

// writeString writes a text that is not null.
//
// Kryo writes short ASCII strings with the high bit on the last byte.
// Other strings use a flagged UTF-16 length and encode surrogate pairs as
// two three-byte sequences (the same code units as a Java String).
func (encoder *kryoEncoder) writeString(text string) {
	ascii := true
	for i := 0; i < len(text); i++ {
		if text[i] >= 128 {
			ascii = false
			break
		}
	}
	if ascii {
		if len(text) >= 2 && len(text) <= 32 {
			encoder.data = append(encoder.data, text...)
			encoder.data[len(encoder.data)-1] |= 128
			return
		}
		encoder.writeFlaggedLength(len(text) + 1)
		encoder.data = append(encoder.data, text...)
		return
	}
	units := utf16.Encode([]rune(text))
	encoder.writeFlaggedLength(len(units) + 1)
	for _, unit := range units {
		switch {
		case unit < 128:
			encoder.writeByte(byte(unit))
		case unit < 2048:
			encoder.writeByte(0xc0 | byte(unit>>6))
			encoder.writeByte(0x80 | byte(unit&63))
		default:
			encoder.writeByte(0xe0 | byte(unit>>12))
			encoder.writeByte(0x80 | byte(unit>>6&63))
			encoder.writeByte(0x80 | byte(unit&63))
		}
	}
}

// writeDateTime writes a ZonedDateTime. The parts of the time that are zero at the end
// are left out. In this case all bits of the last written part are inverted, which is
// what ^ does here.
func (encoder *kryoEncoder) writeDateTime(dateTime time.Time) {
	encoder.writeVarLong(uint64(dateTime.Year()))
	encoder.writeByte(byte(dateTime.Month()))
	encoder.writeByte(byte(dateTime.Day()))
	hour, minute, second := byte(dateTime.Hour()), byte(dateTime.Minute()), byte(dateTime.Second())
	switch {
	case dateTime.Nanosecond() != 0:
		encoder.writeByte(hour)
		encoder.writeByte(minute)
		encoder.writeByte(second)
		encoder.writeVarLong(uint64(dateTime.Nanosecond()))
	case second != 0:
		encoder.writeByte(hour)
		encoder.writeByte(minute)
		encoder.writeByte(^second)
	case minute != 0:
		encoder.writeByte(hour)
		encoder.writeByte(^minute)
	default:
		encoder.writeByte(^hour)
	}
	encoder.writeString(dateTime.Location().String())
}

// writeObject writes a value with its class, or 0 for nil. Java does this where the
// declared type does not determine the class.
func (encoder *kryoEncoder) writeObject(item any) {
	value := reflect.ValueOf(item)
	if !value.IsValid() || value.Kind() == reflect.Pointer && value.IsNil() {
		encoder.writeByte(0)
		return
	}
	if value.Kind() == reflect.Pointer {
		value = value.Elem()
	}
	encoder.writeClass(classes[value.Type()])
	encoder.writeValue(value)
}

// writeField writes a component of a record. Its class is known from the record. A pointer
// or a struct starts with a byte that tells whether it is null (0) or not (1). A text needs
// no such byte, because null is a length of its own (0x80). A plain number or boolean is
// never null, only a pointer to one can be. writeValue handles null for enums and lists. An
// exception is written with its class, because the record only declares a Throwable.
func (encoder *kryoEncoder) writeField(value reflect.Value) {
	valueType := value.Type()
	if valueType.Kind() == reflect.Pointer {
		if valueType.Elem() == failureType {
			encoder.writeObject(value.Interface())
			return
		}
		if value.IsNil() {
			if valueType.Elem().Kind() == reflect.String {
				encoder.writeByte(0x80)
			} else {
				encoder.writeByte(0)
			}
			return
		}
		value = value.Elem()
		if value.Kind() != reflect.String {
			encoder.writeByte(1)
		}
	} else if valueType.Kind() == reflect.Struct {
		encoder.writeByte(1)
	}
	encoder.writeValue(value)
}

// writeValue writes a value that is not null without its class. It uses reflection to
// treat all structs of the model alike: Kind is the basic kind of a Go type, for
// example a struct or a slice.
func (encoder *kryoEncoder) writeValue(value reflect.Value) {
	if encoder.err != nil {
		return
	}
	valueType := value.Type()
	switch valueType {
	case timeType:
		encoder.writeDateTime(value.Interface().(time.Time))
		return
	case failureType:
		encoder.writeFailure(value.Interface().(model.Failure))
		return
	case stringArrayType:
		if value.IsNil() {
			encoder.writeByte(0)
			return
		}
		encoder.writeVarLong(uint64(value.Len() + 1))
		for i := 0; i < value.Len(); i++ {
			encoder.writeString(value.Index(i).String())
		}
		return
	}
	switch value.Kind() {
	case reflect.Int, reflect.Int64:
		// Move the sign to the lowest bit, so that small negative numbers stay short.
		number := value.Int()
		encoder.writeVarLong(uint64(number<<1) ^ uint64(number>>63))
	case reflect.Bool:
		if value.Bool() {
			encoder.writeByte(1)
		} else {
			encoder.writeByte(0)
		}
	case reflect.Float64:
		encoder.data = binary.LittleEndian.AppendUint64(encoder.data, math.Float64bits(value.Float()))
	case reflect.String:
		if names, ok := enums[valueType]; ok {
			if value.String() == "" {
				encoder.writeByte(0)
				return
			}
			index := slices.Index(names, value.String())
			if index < 0 {
				encoder.err = fmt.Errorf("unknown %s", valueType)
				return
			}
			encoder.writeVarLong(uint64(index + 1))
		} else {
			encoder.writeString(value.String())
		}
	case reflect.Struct:
		fields, ok := records[valueType]
		if !ok {
			encoder.err = fmt.Errorf("unsupported record %s", valueType)
			return
		}
		for _, field := range fields {
			encoder.writeField(value.Field(field.index))
		}
	case reflect.Slice:
		if value.IsNil() {
			encoder.writeByte(0)
			return
		}
		// All agent lists are homogeneous. ArrayList has one extra byte
		// indicating whether elements can be null.
		if valueType == addressesType {
			encoder.writeClass("java.util.HashSet")
		} else {
			encoder.writeClass(arrayList)
		}
		if value.Len() == 0 {
			encoder.writeByte(1)
			return
		}
		encoder.writeFlaggedLength(value.Len() + 1)
		encoder.writeClass(classes[valueType.Elem()])
		encoder.writeByte(0)
		for i := 0; i < value.Len(); i++ {
			encoder.writeValue(value.Index(i))
		}
	default:
		encoder.err = fmt.Errorf("unsupported field %s", valueType)
	}
}

// IsQueueAdd tells whether a message of the queue reports an added item. It checks only
// the envelope. The job itself must be read from
// the queue under a fresh attempt guard.
func IsQueueAdd(data []byte) bool {
	var expected kryoEncoder
	expected.writeClass(eventPackage + "QueueItemEvent")
	expected.writeByte(1)
	return len(data) >= len(expected.data) && string(data[:len(expected.data)]) == string(expected.data)
}
