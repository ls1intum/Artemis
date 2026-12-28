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

// The Java nodes write map values with ObjectOutputStream. Parse only the
// types reachable from the agent's typed maps. Never instantiate classes
// named by the input, invoke readObject, or accept arbitrary object graphs.
type javaReader struct {
	*decoder
	refs  []any
	depth int
}

type descriptor struct {
	name   string
	fields []javaField
}

type javaField struct {
	code byte
	name string
}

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

func (j *javaReader) expect(b byte) {
	if j.get() != b {
		j.fail("unexpected serialization token")
	}
}
func (j *javaReader) short() int { return int(binary.BigEndian.Uint16(j.take(2))) }
func (j *javaReader) int32() int { return int(int32(binary.BigEndian.Uint32(j.take(4)))) }
func (j *javaReader) text(size int) string {
	str := decoder{data: j.take(size)}
	return str.utf(-1)
}

func (j *javaReader) add(ref any) int {
	if len(j.refs) >= 200000 {
		j.fail("too many stream references")
	}
	j.refs = append(j.refs, ref)
	return len(j.refs) - 1
}

func (j *javaReader) reference() any {
	index := j.int32() - 0x7e0000
	if index < 0 || index >= len(j.refs) || j.refs[index] == nil {
		j.fail("invalid or cyclic stream reference")
	}
	return j.refs[index]
}

func (j *javaReader) descriptor(depth int) *descriptor {
	if depth > 6 {
		j.fail("excessive superclass nesting")
	}
	switch j.get() {
	case tcNull:
		return nil
	case tcReference:
		d, ok := j.reference().(*descriptor)
		if !ok {
			j.fail("expected class descriptor")
		}
		return d
	case tcClassDesc:
	default:
		j.fail("unsupported class descriptor")
	}
	d := &descriptor{name: j.text(j.short())}
	j.take(9) // serialVersionUID and flags
	handle := j.add(nil)
	count := j.short()
	if count > 64 {
		j.fail("too many fields")
	}
	for range count {
		field := javaField{j.get(), j.text(j.short())}
		if field.code == 'L' || field.code == '[' {
			var signature string
			j.object(reflect.ValueOf(&signature).Elem())
		}
		d.fields = append(d.fields, field)
	}
	j.expect(tcEnd)
	if parent := j.descriptor(depth + 1); parent != nil {
		d.fields = append(slices.Clone(parent.fields), d.fields...)
	}
	j.refs[handle] = d
	return d
}

func (j *javaReader) object(v reflect.Value) {
	j.depth++
	if j.depth > 32 {
		j.fail("excessive nesting")
	}
	defer func() { j.depth-- }()
	token := j.get()
	if token == tcNull {
		if v.Kind() != reflect.Pointer && v.Kind() != reflect.Slice && enums[v.Type()] == nil {
			j.fail("null required field")
		}
		return
	}
	if v.Kind() == reflect.Pointer {
		v.Set(reflect.New(v.Type().Elem()))
		v = v.Elem()
	}
	if token == tcReference {
		ref, ok := j.reference().(reflect.Value)
		if !ok || ref.Type() != v.Type() {
			j.fail("reference type mismatch")
		}
		v.Set(ref)
		return
	}
	switch token {
	case tcString, tcLongString:
		if v.Type() != reflect.TypeFor[string]() {
			j.fail("unexpected string")
		}
		var size int
		if token == tcString {
			size = j.short()
		} else {
			size = int(binary.BigEndian.Uint64(j.take(8)))
		}
		v.SetString(j.text(size))
		j.add(v)
		return
	case tcEnum, tcArray, tcObject:
	default:
		j.fail("unexpected object token")
	}
	d := j.descriptor(0)
	if d == nil {
		j.fail("missing class descriptor")
	}
	handle := j.add(nil)
	t := v.Type()
	switch {
	case token == tcEnum:
		var name string
		j.object(reflect.ValueOf(&name).Elem())
		if !strings.HasPrefix(d.name, base) || !slices.Contains(enums[t], name) {
			j.fail("unrecognized enum")
		}
		v.SetString(name)
	case token == tcArray:
		if d.name != "[Ljava.lang.String;" || (t != arrayType && t != reflect.TypeFor[[]string]()) {
			j.fail("unknown array type")
		}
		j.elements(v, j.int32())
	case d.name == "java.time.Ser" && t == timeType:
		v.Set(reflect.ValueOf(j.dateTime()))
	case v.Kind() == reflect.Slice:
		j.collection(v, d)
	case classes[t] != "" && d.name == classes[t] && records[t] != nil:
		fields := records[t]
		if len(fields) != len(d.fields) {
			j.fail("record shape mismatch")
		}
		seen := uint64(0)
		for _, f := range d.fields {
			i, ok := slices.BinarySearchFunc(fields, f.name, func(a component, s string) int { return strings.Compare(a.name, s) })
			if !ok || seen&(1<<i) != 0 {
				j.fail("unexpected record field")
			}
			seen |= 1 << i
			field := v.Field(fields[i].index)
			if f.code == 'L' || f.code == '[' {
				j.object(field)
			} else {
				j.primitive(field, f.code)
			}
		}
	case len(d.fields) == 1 && d.fields[0].name == "value" && (d.name == "java.lang.Long" || d.name == "java.lang.Integer" || d.name == "java.lang.Boolean" || d.name == "java.lang.Double"):
		j.primitive(v, d.fields[0].code)
	default:
		j.fail("unsupported Java class for " + t.String())
	}
	j.refs[handle] = v
}

func (j *javaReader) primitive(v reflect.Value, code byte) {
	switch {
	case code == 'Z' && v.Kind() == reflect.Bool:
		v.SetBool(j.present())
	case code == 'J' && v.Kind() == reflect.Int64:
		v.SetInt(int64(binary.BigEndian.Uint64(j.take(8))))
	case code == 'I' && v.Kind() == reflect.Int:
		v.SetInt(int64(j.int32()))
	case code == 'D' && v.Kind() == reflect.Float64:
		v.SetFloat(math.Float64frombits(binary.BigEndian.Uint64(j.take(8))))
	default:
		j.fail("primitive type mismatch")
	}
}

func (j *javaReader) elements(v reflect.Value, size int) {
	j.allocate(v, size)
	for i := range size {
		j.object(v.Index(i))
	}
}

func (j *javaReader) collection(v reflect.Value, d *descriptor) {
	switch d.name {
	case "java.util.CollSer", arrayList:
		j.int32() // collection tag or ArrayList.size
	case "java.util.HashSet", "java.util.LinkedHashSet", "java.util.LinkedList":
	case "java.util.Collections$EmptyList", "java.util.Collections$EmptySet":
		j.allocate(v, 0)
		return
	case "java.util.Collections$SingletonList", "java.util.Collections$SingletonSet":
		j.elements(v, 1)
		return
	case "java.util.Collections$UnmodifiableList", "java.util.Collections$UnmodifiableSet", "java.util.Arrays$ArrayList":
		for range d.fields {
			j.object(v)
		}
		return
	default:
		j.fail("unsupported Java collection")
	}
	j.expect(tcBlock)
	size := int(j.get())
	if size == 12 {
		j.take(8)
	} else if size != 4 {
		j.fail("bad collection header")
	}
	j.elements(v, j.int32())
	j.expect(tcEnd)
}

func (j *javaReader) dateTime() time.Time {
	j.expect(tcBlock)
	end := int(j.get()) + j.pos
	j.expect(6) // ZonedDateTime
	y, m, d := j.int32(), time.Month(j.get()), int(j.get())
	h, min, s, n := j.clock(true)
	readOffset := func() int {
		b := int8(j.get())
		if b == 127 {
			return j.int32()
		}
		return int(b) * 900
	}
	offset := readOffset()
	var loc *time.Location
	switch j.get() {
	case 7:
		name := j.text(j.short())
		var err error
		loc, err = time.LoadLocation(name)
		if err != nil || name == "" || name == "Local" {
			j.fail("unknown zone")
		}
	case 8:
		if readOffset() != offset || offset > 18*3600 || offset < -18*3600 {
			j.fail("unexpected time offset")
		}
		name := "Z"
		if offset != 0 {
			sign := "+"
			abs := offset
			if abs < 0 {
				sign = "-"
				abs = -abs
			}
			name = fmt.Sprintf("%s%02d:%02d", sign, abs/3600, abs/60%60)
			if abs%60 != 0 {
				name += fmt.Sprintf(":%02d", abs%60)
			}
		}
		loc = time.FixedZone(name, offset)
	default:
		j.fail("unsupported time zone")
	}
	if j.pos != end {
		j.fail("invalid date block")
	}
	j.expect(tcEnd)
	// Preserve the original offset across daylight-saving overlaps.
	return time.Date(y, m, d, h, min, s, n, time.FixedZone("", offset)).In(loc)
}
