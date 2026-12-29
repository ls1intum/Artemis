package wire

import (
	"encoding/binary"
	"fmt"
	"math"
	"reflect"
	"strings"
	"time"
	"unicode/utf16"
)

// This file reads the Kryo format of Redisson. See encoding.go for the format itself.

// kryoDecoder reads one message from the front to the back.
//
// Decoding is type-directed. Untrusted class names never select a Go type.
// Abort the entire operation on a malformed field, before the queue is touched.
type kryoDecoder struct {
	data       []byte
	position   int      // the index of the next byte
	classNames []string // the classes that the message has already named
}

// invalidPayload marks the panics of fail, so that Decode can tell them from a bug.
type invalidPayload struct{ error }

// fail stops the decoding at once. A panic works like an unchecked exception in Java,
// and Decode catches it. This spares an error check after every byte.
func (decoder *kryoDecoder) fail(reason string) {
	panic(invalidPayload{fmt.Errorf("invalid Artemis payload at byte %d: %s", decoder.position, reason)})
}

// Decode reads a message into the variable that target points to. It accepts Kryo and
// Java serialization, which starts with its own magic number. If it returns an error,
// the variable is unchanged.
func Decode(data []byte, target any) (err error) {
	// This function runs when Decode ends, also after a panic. It turns a panic of fail
	// into the returned error and passes on every other panic.
	defer func() {
		if recovered := recover(); recovered != nil {
			if failure, ok := recovered.(invalidPayload); ok {
				err = failure.error
				return
			}
			panic(recovered)
		}
	}()
	destination := reflect.ValueOf(target)
	if destination.Kind() != reflect.Pointer || destination.IsNil() {
		return fmt.Errorf("wire target must be a non-nil pointer")
	}
	destination = destination.Elem()
	decoded := reflect.New(destination.Type()).Elem()
	decoder := kryoDecoder{data: data}
	if len(data) >= 4 && string(data[:4]) == "\xac\xed\x00\x05" {
		decoder.position = 4
		reader := javaReader{kryoDecoder: &decoder}
		reader.readObject(decoded)
	} else {
		decoder.expectClass(decoded.Type())
		decoder.readValue(decoded)
	}
	if decoder.position != len(decoder.data) {
		decoder.fail("trailing bytes")
	}
	destination.Set(decoded)
	return nil
}

// readBytes returns the next bytes and moves behind them.
func (decoder *kryoDecoder) readBytes(size int) []byte {
	if size < 0 || size > len(decoder.data)-decoder.position {
		decoder.fail("truncated field")
	}
	decoder.position += size
	return decoder.data[decoder.position-size : decoder.position]
}

// readByte returns the next byte.
func (decoder *kryoDecoder) readByte() byte { return decoder.readBytes(1)[0] }

// readBoolean reads a byte that is 0 or 1. It also marks a value that is present.
func (decoder *kryoDecoder) readBoolean() bool {
	flag := decoder.readByte()
	if flag > 1 {
		decoder.fail("expected 0 or 1")
	}
	return flag == 1
}

// readVarLong reads the number that writeVarLong writes.
func (decoder *kryoDecoder) readVarLong() uint64 {
	var number uint64
	for shift := 0; shift < 56; shift += 7 {
		next := decoder.readByte()
		number |= uint64(next&127) << shift
		if next < 128 {
			return number
		}
	}
	return number | uint64(decoder.readByte())<<56
}

// readFlaggedLength reads the length that writeFlaggedLength writes. The caller has read
// the first byte to look at its flag.
func (decoder *kryoDecoder) readFlaggedLength(first byte) int {
	length := uint64(first & 63)
	if first&64 != 0 {
		high := decoder.readVarLong()
		if high > math.MaxInt32>>6 {
			decoder.fail("invalid length")
		}
		length |= high << 6
	}
	return int(length)
}

// readClass returns the name of the class that follows, or an empty text for null.
func (decoder *kryoDecoder) readClass() string {
	switch decoder.readByte() {
	case 0:
		return ""
	case 3:
		return stringClass
	case 1:
		id := decoder.readVarLong()
		if id < uint64(len(decoder.classNames)) {
			return decoder.classNames[id]
		}
		if id != uint64(len(decoder.classNames)) || id > 128 {
			decoder.fail("invalid class reference")
		}
		name := decoder.readString()
		if name == "" || len(name) > 512 {
			decoder.fail("invalid class name")
		}
		decoder.classNames = append(decoder.classNames, name)
		return name
	default:
		decoder.fail("unknown Kryo registration")
		return ""
	}
}

// expectClass fails unless the class that follows is the one of the given type.
func (decoder *kryoDecoder) expectClass(expected reflect.Type) {
	if name := decoder.readClass(); name == "" || name != classes[expected] {
		decoder.fail("expected " + expected.String())
	}
}

// readString reads a text that is not null. A first byte below 128 starts a short ASCII
// text, whose last byte has the highest bit set.
func (decoder *kryoDecoder) readString() string {
	next := decoder.readByte()
	if next < 128 {
		start := decoder.position - 1
		for next < 128 {
			next = decoder.readByte()
		}
		return string(decoder.data[start:decoder.position-1]) + string(rune(next&127))
	}
	length := decoder.readFlaggedLength(next) - 1
	if length < 0 {
		decoder.fail("unexpected null string")
	}
	return decoder.readUTF(length)
}

// readUTF reads the characters of a text. Java writes a character beyond the basic plane,
// for example an emoji, as two surrogates of three bytes each. Go refuses this encoding.
//
// The length is the number of UTF-16 code units, or a negative count for a byte-limited
// ObjectOutputStream string. Decode locally so surrogate pairs survive.
func (decoder *kryoDecoder) readUTF(length int) string {
	if length > len(decoder.data)-decoder.position {
		decoder.fail("invalid string length")
	}
	if length >= 0 {
		ascii := true
		for _, next := range decoder.data[decoder.position : decoder.position+length] {
			if next >= 128 {
				ascii = false
				break
			}
		}
		if ascii {
			return string(decoder.readBytes(length))
		}
	}
	var text strings.Builder
	var highSurrogate rune
	continuation := func() rune {
		next := decoder.readByte()
		if next&0xc0 != 0x80 {
			decoder.fail("bad UTF continuation")
		}
		return rune(next & 63)
	}
	for i := 0; i < length || length < 0 && decoder.position < len(decoder.data); i++ {
		next := decoder.readByte()
		var unit rune
		switch {
		case next < 128:
			unit = rune(next)
		case next&0xe0 == 0xc0:
			unit = rune(next&31)<<6 | continuation()
		case next&0xf0 == 0xe0:
			unit = rune(next&15)<<12 | continuation()<<6 | continuation()
		default:
			decoder.fail("bad UTF character")
		}
		if highSurrogate != 0 {
			if unit < 0xdc00 || unit > 0xdfff {
				decoder.fail("bad surrogate pair")
			}
			unit = utf16.DecodeRune(highSurrogate, unit)
			highSurrogate = 0
		} else if unit >= 0xd800 && unit <= 0xdbff {
			highSurrogate = unit
			continue
		} else if utf16.IsSurrogate(unit) {
			decoder.fail("bad low surrogate")
		}
		text.WriteRune(unit)
	}
	if highSurrogate != 0 {
		decoder.fail("unpaired surrogate")
	}
	return text.String()
}

// readClock returns the hour, minute, second and nanosecond of a time. An inverted part
// means that the rest is zero. Kryo and the JDK differ only in the format of the
// nanoseconds.
func (decoder *kryoDecoder) readClock(jdk bool) (int, int, int, int) {
	hour := decoder.readByte()
	if hour >= 128 {
		return int(^hour), 0, 0, 0
	}
	minute := decoder.readByte()
	if minute >= 128 {
		return int(hour), int(^minute), 0, 0
	}
	second := decoder.readByte()
	if second >= 128 {
		return int(hour), int(minute), int(^second), 0
	}
	if jdk {
		return int(hour), int(minute), int(second), int(binary.BigEndian.Uint32(decoder.readBytes(4)))
	}
	return int(hour), int(minute), int(second), int(decoder.readVarLong())
}

// readDateTime reads a ZonedDateTime. Its zone is Z, an offset or a name.
func (decoder *kryoDecoder) readDateTime() time.Time {
	year, month, day := int(decoder.readVarLong()), time.Month(decoder.readByte()), int(decoder.readByte())
	hour, minute, second, nanosecond := decoder.readClock(false)
	zone := decoder.readString()
	var location *time.Location
	switch {
	case zone == "Z":
		location = time.FixedZone("Z", 0)
	case strings.HasPrefix(zone, "+") || strings.HasPrefix(zone, "-"):
		parsed, err := time.Parse("-07:00", zone)
		if err != nil {
			decoder.fail("invalid offset")
		}
		_, offset := parsed.Zone()
		location = time.FixedZone(zone, offset)
	default:
		var err error
		location, err = time.LoadLocation(zone)
		if zone == "" || zone == "Local" || err != nil {
			decoder.fail("unknown time zone")
		}
	}
	// time.Date accepts February 30 and returns March 2, so compare the result.
	dateTime := time.Date(year, month, day, hour, minute, second, nanosecond, location)
	if year < 1 || year > 9999 || dateTime.Month() != month || dateTime.Day() != day || hour > 23 || minute > 59 || second > 59 || nanosecond < 0 || nanosecond >= 1e9 {
		decoder.fail("invalid time")
	}
	return dateTime
}

// readField reads a component of a record. A component that is null stays nil.
func (decoder *kryoDecoder) readField(target reflect.Value) {
	if target.Kind() == reflect.Pointer {
		if target.Type().Elem().Kind() == reflect.String {
			if decoder.peekByte() == 0x80 {
				decoder.position++
				return
			}
		} else if !decoder.readBoolean() {
			return
		}
		target.Set(reflect.New(target.Type().Elem()))
		target = target.Elem()
	} else if target.Kind() == reflect.Struct && !decoder.readBoolean() {
		decoder.fail("missing record")
	}
	decoder.readValue(target)
}

// peekByte returns the next byte without moving behind it.
func (decoder *kryoDecoder) peekByte() byte {
	if decoder.position >= len(decoder.data) {
		decoder.fail("unexpected end")
	}
	return decoder.data[decoder.position]
}

// allocate creates a list of the given size. Every element takes at least one byte, so a
// size above the rest of the message is wrong and must not reserve memory.
func (decoder *kryoDecoder) allocate(target reflect.Value, size int) {
	if size < 0 || size > 100000 || size > len(decoder.data)-decoder.position {
		decoder.fail("invalid collection size")
	}
	target.Set(reflect.MakeSlice(target.Type(), size, size))
}

// readValue reads a value that is not null into target, whose type determines what is
// expected. It is the counterpart of writeValue.
func (decoder *kryoDecoder) readValue(target reflect.Value) {
	targetType := target.Type()
	switch targetType {
	case timeType:
		target.Set(reflect.ValueOf(decoder.readDateTime()))
		return
	case stringArrayType:
		size := decoder.readVarLong()
		if size == 0 {
			return
		}
		decoder.allocate(target, int(size)-1)
		for i := 0; i < target.Len(); i++ {
			target.Index(i).SetString(decoder.readString())
		}
		return
	}
	switch target.Kind() {
	case reflect.Int, reflect.Int64:
		number := decoder.readVarLong()
		if target.Kind() == reflect.Int && number > math.MaxUint32 {
			decoder.fail("integer out of range")
		}
		target.SetInt(int64(number>>1) ^ -int64(number&1))
	case reflect.Bool:
		target.SetBool(decoder.readBoolean())
	case reflect.Float64:
		target.SetFloat(math.Float64frombits(binary.LittleEndian.Uint64(decoder.readBytes(8))))
	case reflect.String:
		if names, ok := enums[targetType]; ok {
			index := decoder.readVarLong()
			if index > uint64(len(names)) {
				decoder.fail("unknown enum value")
			}
			if index != 0 {
				target.SetString(names[index-1])
			}
		} else {
			target.SetString(decoder.readString())
		}
	case reflect.Struct:
		fields, ok := records[targetType]
		if !ok {
			decoder.fail("unsupported record")
		}
		for _, field := range fields {
			decoder.readField(target.Field(field.index))
		}
	case reflect.Slice:
		name := decoder.readClass()
		if name == "" {
			return
		}
		// The immutable lists and sets of the JDK have their own serializer in Kryo. It
		// writes no flag for null elements, because they cannot contain any.
		readNullFlag := true
		switch name {
		case arrayList, "java.util.Arrays$ArrayList", "java.util.LinkedList", "java.util.HashSet", "java.util.LinkedHashSet":
		case immutableCollections + "ListN", immutableCollections + "List12", immutableCollections + "SetN", immutableCollections + "Set12":
			readNullFlag = false
		default:
			decoder.fail("unsupported collection type")
		}
		first := decoder.readByte()
		decoder.allocate(target, decoder.readFlaggedLength(first)-1)
		if target.Len() == 0 {
			return
		}
		if first&128 == 0 {
			decoder.fail("heterogeneous list")
		}
		decoder.expectClass(targetType.Elem())
		if readNullFlag && decoder.readBoolean() {
			decoder.fail("null list element")
		}
		for i := 0; i < target.Len(); i++ {
			decoder.readValue(target.Index(i))
		}
	default:
		decoder.fail("unsupported field")
	}
}
