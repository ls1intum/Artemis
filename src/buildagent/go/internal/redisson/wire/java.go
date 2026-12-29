package wire

import (
	"encoding/binary"
	"fmt"
	"math"
	"reflect"
	"slices"
	"strings"
	"time"
)

// This file reads the Java serialization format, which is described in the Java Object
// Serialization Specification.

// javaReader reads one object of an ObjectOutputStream.
//
// The Java nodes write map values with ObjectOutputStream. Parse only the
// types reachable from the agent's typed maps. Never instantiate classes
// named by the input, invoke readObject, or accept arbitrary object graphs.
//
// The field *kryoDecoder has no name, so it is embedded: its fields and methods, such as
// readByte and fail, can be used as if they belonged to javaReader. This looks like
// inheritance, but a javaReader is not a kryoDecoder.
type javaReader struct {
	*kryoDecoder
	references []any // the classes and objects by their handle, nil while one is being read
	depth      int   // how many objects contain the current one
}

// classDescriptor is what the stream tells about a class.
type classDescriptor struct {
	name   string
	fields []javaField // also the ones of the superclasses, which come first
}

// javaField is a field of a class. The code tells its type, for example I for an int,
// L for an object and [ for an array.
type javaField struct {
	code byte
	name string
}

// The tokens that start an element of the stream, see java.io.ObjectStreamConstants.
const (
	tcNull       = 0x70
	tcReference  = 0x71
	tcClassDesc  = 0x72
	tcObject     = 0x73
	tcString     = 0x74
	tcArray      = 0x75
	tcBlock      = 0x77
	tcEnd        = 0x78
	tcLongString = 0x7c
	tcEnum       = 0x7e
)

// expect fails unless the next byte is the given one.
func (reader *javaReader) expect(expected byte) {
	if reader.readByte() != expected {
		reader.fail("unexpected serialization token")
	}
}

// readShort reads an unsigned number of two bytes.
func (reader *javaReader) readShort() int { return int(binary.BigEndian.Uint16(reader.readBytes(2))) }

// readInt reads a Java int. The conversion to int32 restores the sign.
func (reader *javaReader) readInt() int {
	return int(int32(binary.BigEndian.Uint32(reader.readBytes(4))))
}

// readText reads a text that takes the given number of bytes.
func (reader *javaReader) readText(size int) string {
	content := kryoDecoder{data: reader.readBytes(size)}
	return content.readUTF(-1)
}

// addReference gives an element the next handle and returns it. An object gets its
// handle before its content is read. It is added as nil until then, so that
// readReference refuses an object that contains itself.
func (reader *javaReader) addReference(reference any) int {
	if len(reader.references) >= 200000 {
		reader.fail("too many stream references")
	}
	reader.references = append(reader.references, reference)
	return len(reader.references) - 1
}

// readReference returns the element that a handle refers to. Handles start at 0x7e0000.
func (reader *javaReader) readReference() any {
	index := reader.readInt() - 0x7e0000
	if index < 0 || index >= len(reader.references) || reader.references[index] == nil {
		reader.fail("invalid or cyclic stream reference")
	}
	return reader.references[index]
}

// readDescriptor reads a class with its superclasses, or returns nil for null. It calls
// itself for the superclass, and depth counts these calls.
func (reader *javaReader) readDescriptor(depth int) *classDescriptor {
	if depth > 6 {
		reader.fail("excessive superclass nesting")
	}
	switch reader.readByte() {
	case tcNull:
		return nil
	case tcReference:
		class, ok := reader.readReference().(*classDescriptor)
		if !ok {
			reader.fail("expected class descriptor")
		}
		return class
	case tcClassDesc:
	default:
		reader.fail("unsupported class descriptor")
	}
	class := &classDescriptor{name: reader.readText(reader.readShort())}
	reader.readBytes(9) // serialVersionUID and flags
	handle := reader.addReference(nil)
	count := reader.readShort()
	if count > 64 {
		reader.fail("too many fields")
	}
	for range count {
		field := javaField{reader.readByte(), reader.readText(reader.readShort())}
		if field.code == 'L' || field.code == '[' {
			var signature string
			reader.readObject(reflect.ValueOf(&signature).Elem())
		}
		class.fields = append(class.fields, field)
	}
	reader.expect(tcEnd)
	if parent := reader.readDescriptor(depth + 1); parent != nil {
		class.fields = append(slices.Clone(parent.fields), class.fields...)
	}
	reader.references[handle] = class
	return class
}

// readObject reads the next object into target. It fails if the class in the stream is
// not the one that belongs to the type of target.
func (reader *javaReader) readObject(target reflect.Value) {
	reader.depth++
	if reader.depth > 32 {
		reader.fail("excessive nesting")
	}
	defer func() { reader.depth-- }()
	token := reader.readByte()
	if token == tcNull {
		if target.Kind() != reflect.Pointer && target.Kind() != reflect.Slice && enums[target.Type()] == nil {
			reader.fail("null required field")
		}
		return
	}
	if target.Kind() == reflect.Pointer {
		target.Set(reflect.New(target.Type().Elem()))
		target = target.Elem()
	}
	if token == tcReference {
		referenced, ok := reader.readReference().(reflect.Value)
		if !ok || referenced.Type() != target.Type() {
			reader.fail("reference type mismatch")
		}
		target.Set(referenced)
		return
	}
	switch token {
	case tcString, tcLongString:
		if target.Type() != reflect.TypeFor[string]() {
			reader.fail("unexpected string")
		}
		var size int
		if token == tcString {
			size = reader.readShort()
		} else {
			size = int(binary.BigEndian.Uint64(reader.readBytes(8)))
		}
		target.SetString(reader.readText(size))
		reader.addReference(target)
		return
	case tcEnum, tcArray, tcObject:
	default:
		reader.fail("unexpected object token")
	}
	class := reader.readDescriptor(0)
	if class == nil {
		reader.fail("missing class descriptor")
	}
	handle := reader.addReference(nil)
	targetType := target.Type()
	switch {
	case token == tcEnum:
		var name string
		reader.readObject(reflect.ValueOf(&name).Elem())
		if !strings.HasPrefix(class.name, artemisPackage) || !slices.Contains(enums[targetType], name) {
			reader.fail("unrecognized enum")
		}
		target.SetString(name)
	case token == tcArray:
		if class.name != "[Ljava.lang.String;" || (targetType != stringArrayType && targetType != reflect.TypeFor[[]string]()) {
			reader.fail("unknown array type")
		}
		reader.readElements(target, reader.readInt())
	case class.name == "java.time.Ser" && targetType == timeType:
		target.Set(reflect.ValueOf(reader.readJavaDateTime()))
	case target.Kind() == reflect.Slice:
		reader.readCollection(target, class)
	case classes[targetType] != "" && class.name == classes[targetType] && records[targetType] != nil:
		fields := records[targetType]
		if len(fields) != len(class.fields) {
			reader.fail("record shape mismatch")
		}
		// Every component must occur once. seen has one bit for each of them.
		seen := uint64(0)
		for _, streamField := range class.fields {
			index, ok := slices.BinarySearchFunc(fields, streamField.name, func(candidate component, name string) int { return strings.Compare(candidate.name, name) })
			if !ok || seen&(1<<index) != 0 {
				reader.fail("unexpected record field")
			}
			seen |= 1 << index
			field := target.Field(fields[index].index)
			if streamField.code == 'L' || streamField.code == '[' {
				reader.readObject(field)
			} else {
				reader.readPrimitive(field, streamField.code)
			}
		}
	case len(class.fields) == 1 && class.fields[0].name == "value" && (class.name == "java.lang.Long" || class.name == "java.lang.Integer" || class.name == "java.lang.Boolean" || class.name == "java.lang.Double"):
		reader.readPrimitive(target, class.fields[0].code)
	default:
		reader.fail("unsupported Java class for " + targetType.String())
	}
	reader.references[handle] = target
}

// readPrimitive reads a boolean (Z), long (J), int (I) or double (D).
func (reader *javaReader) readPrimitive(target reflect.Value, code byte) {
	switch {
	case code == 'Z' && target.Kind() == reflect.Bool:
		target.SetBool(reader.readBoolean())
	case code == 'J' && target.Kind() == reflect.Int64:
		target.SetInt(int64(binary.BigEndian.Uint64(reader.readBytes(8))))
	case code == 'I' && target.Kind() == reflect.Int:
		target.SetInt(int64(reader.readInt()))
	case code == 'D' && target.Kind() == reflect.Float64:
		target.SetFloat(math.Float64frombits(binary.BigEndian.Uint64(reader.readBytes(8))))
	default:
		reader.fail("primitive type mismatch")
	}
}

// readElements reads the given number of objects into a new list.
func (reader *javaReader) readElements(target reflect.Value, size int) {
	reader.allocate(target, size)
	for i := range size {
		reader.readObject(target.Index(i))
	}
}

// readCollection reads a list or set. The Java collections have different formats. Most
// of them write their size in a block of 4 or 12 bytes and then their elements.
func (reader *javaReader) readCollection(target reflect.Value, class *classDescriptor) {
	switch class.name {
	case "java.util.CollSer", arrayList:
		reader.readInt() // collection tag or ArrayList.size
	case "java.util.HashSet", "java.util.LinkedHashSet", "java.util.LinkedList":
	case "java.util.Collections$EmptyList", "java.util.Collections$EmptySet":
		reader.allocate(target, 0)
		return
	case "java.util.Collections$SingletonList", "java.util.Collections$SingletonSet":
		reader.readElements(target, 1)
		return
	case "java.util.Collections$UnmodifiableList", "java.util.Collections$UnmodifiableSet", "java.util.Arrays$ArrayList":
		// These wrap another collection. Some have two fields that hold the same one.
		for range class.fields {
			reader.readObject(target)
		}
		return
	default:
		reader.fail("unsupported Java collection")
	}
	reader.expect(tcBlock)
	size := int(reader.readByte())
	if size == 12 {
		reader.readBytes(8)
	} else if size != 4 {
		reader.fail("bad collection header")
	}
	reader.readElements(target, reader.readInt())
	reader.expect(tcEnd)
}

// readJavaDateTime reads a ZonedDateTime as the class java.time.Ser writes it: the local
// date and time, the offset, and the zone.
func (reader *javaReader) readJavaDateTime() time.Time {
	reader.expect(tcBlock)
	end := int(reader.readByte()) + reader.position
	reader.expect(6) // ZonedDateTime
	year, month, day := reader.readInt(), time.Month(reader.readByte()), int(reader.readByte())
	hour, minute, second, nanosecond := reader.readClock(true)
	// An offset is a number of quarter hours, or 127 followed by the seconds.
	readOffset := func() int {
		quarterHours := int8(reader.readByte())
		if quarterHours == 127 {
			return reader.readInt()
		}
		return int(quarterHours) * 900
	}
	offset := readOffset()
	var location *time.Location
	switch reader.readByte() {
	case 7: // a region such as Europe/Berlin
		name := reader.readText(reader.readShort())
		var err error
		location, err = time.LoadLocation(name)
		if err != nil || name == "" || name == "Local" {
			reader.fail("unknown zone")
		}
	case 8: // a fixed offset, for which Java uses the name +01:00, or Z for zero
		if readOffset() != offset || offset > 18*3600 || offset < -18*3600 {
			reader.fail("unexpected time offset")
		}
		name := "Z"
		if offset != 0 {
			sign := "+"
			absolute := offset
			if absolute < 0 {
				sign = "-"
				absolute = -absolute
			}
			name = fmt.Sprintf("%s%02d:%02d", sign, absolute/3600, absolute/60%60)
			if absolute%60 != 0 {
				name += fmt.Sprintf(":%02d", absolute%60)
			}
		}
		location = time.FixedZone(name, offset)
	default:
		reader.fail("unsupported time zone")
	}
	if reader.position != end {
		reader.fail("invalid date block")
	}
	reader.expect(tcEnd)
	// Preserve the original offset across daylight-saving overlaps.
	return time.Date(year, month, day, hour, minute, second, nanosecond, time.FixedZone("", offset)).In(location)
}
