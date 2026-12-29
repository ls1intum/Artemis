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

type kryoEncoder struct {
	data     []byte
	classIDs map[string]uint64
	err      error
}

func Encode(value any) ([]byte, error) {
	var encoder kryoEncoder
	encoder.writeObject(value)
	return encoder.data, encoder.err
}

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

func (encoder *kryoEncoder) writeByte(value byte) { encoder.data = append(encoder.data, value) }

func (encoder *kryoEncoder) writeVarLong(number uint64) {
	// Kryo uses at most nine bytes for a long. Byte nine carries eight bits.
	for i := 0; number >= 128 && i < 8; i++ {
		encoder.writeByte(byte(number) | 128)
		number >>= 7
	}
	encoder.writeByte(byte(number))
}

func (encoder *kryoEncoder) writeFlaggedLength(length int) {
	if length < 64 {
		encoder.writeByte(0x80 | byte(length))
		return
	}
	encoder.writeByte(0xc0 | byte(length&63))
	encoder.writeVarLong(uint64(length >> 6))
}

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

// IsQueueAdd checks only the envelope. The job itself must be read from
// the queue under a fresh attempt guard.
func IsQueueAdd(data []byte) bool {
	var expected kryoEncoder
	expected.writeClass(eventPackage + "QueueItemEvent")
	expected.writeByte(1)
	return len(data) >= len(expected.data) && string(data[:len(expected.data)]) == string(expected.data)
}
