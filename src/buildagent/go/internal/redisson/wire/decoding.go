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

// Decoding is type-directed. Untrusted class names never select a Go type.
// Abort the entire operation on a malformed field, before the queue is touched.
type decoder struct {
	data  []byte
	pos   int
	names []string
}

type invalid struct{ error }

func (d *decoder) fail(reason string) {
	panic(invalid{fmt.Errorf("invalid Artemis payload at byte %d: %s", d.pos, reason)})
}

func Decode(data []byte, target any) (err error) {
	defer func() {
		if r := recover(); r != nil {
			if failure, ok := r.(invalid); ok {
				err = failure.error
				return
			}
			panic(r)
		}
	}()
	v := reflect.ValueOf(target)
	if v.Kind() != reflect.Pointer || v.IsNil() {
		return fmt.Errorf("wire target must be a non-nil pointer")
	}
	v = v.Elem()
	out := reflect.New(v.Type()).Elem()
	d := decoder{data: data}
	if len(data) >= 4 && string(data[:4]) == "\xac\xed\x00\x05" {
		d.pos = 4
		j := javaReader{decoder: &d}
		j.object(out)
	} else {
		d.expectClass(out.Type())
		d.value(out)
	}
	if d.pos != len(d.data) {
		d.fail("trailing bytes")
	}
	v.Set(out)
	return nil
}

func (d *decoder) take(n int) []byte {
	if n < 0 || n > len(d.data)-d.pos {
		d.fail("truncated field")
	}
	d.pos += n
	return d.data[d.pos-n : d.pos]
}

func (d *decoder) get() byte { return d.take(1)[0] }

func (d *decoder) present() bool {
	b := d.get()
	if b > 1 {
		d.fail("expected 0 or 1")
	}
	return b == 1
}

func (d *decoder) uint() uint64 {
	var n uint64
	for shift := 0; shift < 56; shift += 7 {
		b := d.get()
		n |= uint64(b&127) << shift
		if b < 128 {
			return n
		}
	}
	return n | uint64(d.get())<<56
}

func (d *decoder) flagged(first byte) int {
	n := uint64(first & 63)
	if first&64 != 0 {
		hi := d.uint()
		if hi > math.MaxInt32>>6 {
			d.fail("invalid length")
		}
		n |= hi << 6
	}
	return int(n)
}

func (d *decoder) class() string {
	switch d.get() {
	case 0:
		return ""
	case 3:
		return stringClass
	case 1:
		id := d.uint()
		if id < uint64(len(d.names)) {
			return d.names[id]
		}
		if id != uint64(len(d.names)) || id > 128 {
			d.fail("invalid class reference")
		}
		name := d.str()
		if name == "" || len(name) > 512 {
			d.fail("invalid class name")
		}
		d.names = append(d.names, name)
		return name
	default:
		d.fail("unknown Kryo registration")
		return ""
	}
}

func (d *decoder) expectClass(t reflect.Type) {
	if name := d.class(); name == "" || name != classes[t] {
		d.fail("expected " + t.String())
	}
}

func (d *decoder) str() string {
	b := d.get()
	if b < 128 {
		start := d.pos - 1
		for b < 128 {
			b = d.get()
		}
		return string(d.data[start:d.pos-1]) + string(rune(b&127))
	}
	n := d.flagged(b) - 1
	if n < 0 {
		d.fail("unexpected null string")
	}
	return d.utf(n)
}

// Number of UTF-16 code units, or a negative count for a byte-limited
// ObjectOutputStream string. Decode locally so surrogate pairs survive.
func (d *decoder) utf(n int) string {
	if n > len(d.data)-d.pos {
		d.fail("invalid string length")
	}
	if n >= 0 {
		ascii := true
		for _, b := range d.data[d.pos : d.pos+n] {
			if b >= 128 {
				ascii = false
				break
			}
		}
		if ascii {
			return string(d.take(n))
		}
	}
	var text strings.Builder
	var high rune
	continuation := func() rune {
		b := d.get()
		if b&0xc0 != 0x80 {
			d.fail("bad UTF continuation")
		}
		return rune(b & 63)
	}
	for i := 0; i < n || n < 0 && d.pos < len(d.data); i++ {
		b := d.get()
		var r rune
		switch {
		case b < 128:
			r = rune(b)
		case b&0xe0 == 0xc0:
			r = rune(b&31)<<6 | continuation()
		case b&0xf0 == 0xe0:
			r = rune(b&15)<<12 | continuation()<<6 | continuation()
		default:
			d.fail("bad UTF character")
		}
		if high != 0 {
			if r < 0xdc00 || r > 0xdfff {
				d.fail("bad surrogate pair")
			}
			r = utf16.DecodeRune(high, r)
			high = 0
		} else if r >= 0xd800 && r <= 0xdbff {
			high = r
			continue
		} else if utf16.IsSurrogate(r) {
			d.fail("bad low surrogate")
		}
		text.WriteRune(r)
	}
	if high != 0 {
		d.fail("unpaired surrogate")
	}
	return text.String()
}

func (d *decoder) clock(jdk bool) (int, int, int, int) {
	h := d.get()
	if h >= 128 {
		return int(^h), 0, 0, 0
	}
	m := d.get()
	if m >= 128 {
		return int(h), int(^m), 0, 0
	}
	s := d.get()
	if s >= 128 {
		return int(h), int(m), int(^s), 0
	}
	if jdk {
		return int(h), int(m), int(s), int(binary.BigEndian.Uint32(d.take(4)))
	}
	return int(h), int(m), int(s), int(d.uint())
}

func (d *decoder) date() time.Time {
	y, month, day := int(d.uint()), time.Month(d.get()), int(d.get())
	h, m, s, n := d.clock(false)
	name := d.str()
	var loc *time.Location
	switch {
	case name == "Z":
		loc = time.FixedZone("Z", 0)
	case strings.HasPrefix(name, "+") || strings.HasPrefix(name, "-"):
		t, err := time.Parse("-07:00", name)
		if err != nil {
			d.fail("invalid offset")
		}
		_, offset := t.Zone()
		loc = time.FixedZone(name, offset)
	default:
		var err error
		loc, err = time.LoadLocation(name)
		if name == "" || name == "Local" || err != nil {
			d.fail("unknown time zone")
		}
	}
	t := time.Date(y, month, day, h, m, s, n, loc)
	if y < 1 || y > 9999 || t.Month() != month || t.Day() != day || h > 23 || m > 59 || s > 59 || n < 0 || n >= 1e9 {
		d.fail("invalid time")
	}
	return t
}

func (d *decoder) field(v reflect.Value) {
	if v.Kind() == reflect.Pointer {
		if v.Type().Elem().Kind() == reflect.String {
			if d.dataByte() == 0x80 {
				d.pos++
				return
			}
		} else if !d.present() {
			return
		}
		v.Set(reflect.New(v.Type().Elem()))
		v = v.Elem()
	} else if v.Kind() == reflect.Struct && !d.present() {
		d.fail("missing record")
	}
	d.value(v)
}

func (d *decoder) dataByte() byte {
	if d.pos >= len(d.data) {
		d.fail("unexpected end")
	}
	return d.data[d.pos]
}

func (d *decoder) allocate(v reflect.Value, n int) {
	if n < 0 || n > 100000 || n > len(d.data)-d.pos {
		d.fail("invalid collection size")
	}
	v.Set(reflect.MakeSlice(v.Type(), n, n))
}

func (d *decoder) value(v reflect.Value) {
	t := v.Type()
	switch t {
	case timeType:
		v.Set(reflect.ValueOf(d.date()))
		return
	case arrayType:
		size := d.uint()
		if size == 0 {
			return
		}
		d.allocate(v, int(size)-1)
		for i := 0; i < v.Len(); i++ {
			v.Index(i).SetString(d.str())
		}
		return
	}
	switch v.Kind() {
	case reflect.Int, reflect.Int64:
		n := d.uint()
		if v.Kind() == reflect.Int && n > math.MaxUint32 {
			d.fail("integer out of range")
		}
		v.SetInt(int64(n>>1) ^ -int64(n&1))
	case reflect.Bool:
		v.SetBool(d.present())
	case reflect.Float64:
		v.SetFloat(math.Float64frombits(binary.LittleEndian.Uint64(d.take(8))))
	case reflect.String:
		if names, ok := enums[t]; ok {
			idx := d.uint()
			if idx > uint64(len(names)) {
				d.fail("unknown enum value")
			}
			if idx != 0 {
				v.SetString(names[idx-1])
			}
		} else {
			v.SetString(d.str())
		}
	case reflect.Struct:
		fields, ok := records[t]
		if !ok {
			d.fail("unsupported record")
		}
		for _, f := range fields {
			d.field(v.Field(f.index))
		}
	case reflect.Slice:
		name := d.class()
		if name == "" {
			return
		}
		readNullFlag := true
		switch name {
		case arrayList, "java.util.Arrays$ArrayList", "java.util.LinkedList", "java.util.HashSet", "java.util.LinkedHashSet":
		case immutable + "ListN", immutable + "List12", immutable + "SetN", immutable + "Set12":
			readNullFlag = false
		default:
			d.fail("unsupported collection type")
		}
		b := d.get()
		d.allocate(v, d.flagged(b)-1)
		if v.Len() == 0 {
			return
		}
		if b&128 == 0 {
			d.fail("heterogeneous list")
		}
		d.expectClass(t.Elem())
		if readNullFlag && d.present() {
			d.fail("null list element")
		}
		for i := 0; i < v.Len(); i++ {
			d.value(v.Index(i))
		}
	default:
		d.fail("unsupported field")
	}
}
