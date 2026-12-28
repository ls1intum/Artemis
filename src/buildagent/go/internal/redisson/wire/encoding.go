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

type encoder struct {
	data  []byte
	names map[string]uint64
	err   error
}

func Encode(value any) ([]byte, error) {
	var e encoder
	e.object(value)
	return e.data, e.err
}

func QueueEvent(added bool, item any) ([]byte, error) {
	var e encoder
	e.class(events + "QueueItemEvent")
	if added {
		e.put(1)
	} else {
		e.put(2)
	}
	e.object(item)
	return e.data, e.err
}

func MapEvent(key string, old, next any) ([]byte, error) {
	var e encoder
	e.class(events + "MapItemEvent")
	switch {
	case next == nil:
		e.put(3)
	case old == nil:
		e.put(1)
	default:
		e.put(2)
	}
	e.object(key)
	e.object(old)
	e.object(next)
	return e.data, e.err
}

func (e *encoder) put(b byte) { e.data = append(e.data, b) }

func (e *encoder) uint(n uint64) {
	// Kryo uses at most nine bytes for a long. Byte nine carries eight bits.
	for i := 0; n >= 128 && i < 8; i++ {
		e.put(byte(n) | 128)
		n >>= 7
	}
	e.put(byte(n))
}

func (e *encoder) flagged(n int) {
	if n < 64 {
		e.put(0x80 | byte(n))
		return
	}
	e.put(0xc0 | byte(n&63))
	e.uint(uint64(n >> 6))
}

func (e *encoder) class(name string) {
	switch name {
	case "":
		e.err = fmt.Errorf("unsupported wire type")
		return
	case stringClass:
		e.put(3)
		return
	}
	e.put(1)
	if id, ok := e.names[name]; ok {
		e.uint(id)
		return
	}
	if e.names == nil {
		e.names = make(map[string]uint64)
	}
	id := uint64(len(e.names))
	e.names[name] = id
	e.uint(id)
	// DefaultClassResolver uses writeAscii for class names of any length.
	e.data = append(e.data, name...)
	e.data[len(e.data)-1] |= 0x80
}

// Kryo writes short ASCII strings with the high bit on the last byte.
// Other strings use a flagged UTF-16 length and encode surrogate pairs as
// two three-byte sequences (the same code units as a Java String).
func (e *encoder) str(s string) {
	ascii := true
	for i := 0; i < len(s); i++ {
		if s[i] >= 128 {
			ascii = false
			break
		}
	}
	if ascii {
		if len(s) >= 2 && len(s) <= 32 {
			e.data = append(e.data, s...)
			e.data[len(e.data)-1] |= 128
			return
		}
		e.flagged(len(s) + 1)
		e.data = append(e.data, s...)
		return
	}
	units := utf16.Encode([]rune(s))
	e.flagged(len(units) + 1)
	for _, c := range units {
		switch {
		case c < 128:
			e.put(byte(c))
		case c < 2048:
			e.put(0xc0 | byte(c>>6))
			e.put(0x80 | byte(c&63))
		default:
			e.put(0xe0 | byte(c>>12))
			e.put(0x80 | byte(c>>6&63))
			e.put(0x80 | byte(c&63))
		}
	}
}

func (e *encoder) date(t time.Time) {
	e.uint(uint64(t.Year()))
	e.put(byte(t.Month()))
	e.put(byte(t.Day()))
	h, m, s := byte(t.Hour()), byte(t.Minute()), byte(t.Second())
	switch {
	case t.Nanosecond() != 0:
		e.put(h)
		e.put(m)
		e.put(s)
		e.uint(uint64(t.Nanosecond()))
	case s != 0:
		e.put(h)
		e.put(m)
		e.put(^s)
	case m != 0:
		e.put(h)
		e.put(^m)
	default:
		e.put(^h)
	}
	e.str(t.Location().String())
}

func (e *encoder) object(item any) {
	v := reflect.ValueOf(item)
	if !v.IsValid() || v.Kind() == reflect.Pointer && v.IsNil() {
		e.put(0)
		return
	}
	if v.Kind() == reflect.Pointer {
		v = v.Elem()
	}
	e.class(classes[v.Type()])
	e.value(v)
}

func (e *encoder) field(v reflect.Value) {
	t := v.Type()
	if t.Kind() == reflect.Pointer {
		if t.Elem() == failureType {
			e.object(v.Interface())
			return
		}
		if v.IsNil() {
			if t.Elem().Kind() == reflect.String {
				e.put(0x80)
			} else {
				e.put(0)
			}
			return
		}
		v = v.Elem()
		if v.Kind() != reflect.String {
			e.put(1)
		}
	} else if t.Kind() == reflect.Struct {
		e.put(1)
	}
	e.value(v)
}

func (e *encoder) value(v reflect.Value) {
	if e.err != nil {
		return
	}
	t := v.Type()
	switch t {
	case timeType:
		e.date(v.Interface().(time.Time))
		return
	case failureType:
		e.failure(v.Interface().(model.Failure))
		return
	case arrayType:
		if v.IsNil() {
			e.put(0)
			return
		}
		e.uint(uint64(v.Len() + 1))
		for i := 0; i < v.Len(); i++ {
			e.str(v.Index(i).String())
		}
		return
	}
	switch v.Kind() {
	case reflect.Int, reflect.Int64:
		n := v.Int()
		e.uint(uint64(n<<1) ^ uint64(n>>63))
	case reflect.Bool:
		if v.Bool() {
			e.put(1)
		} else {
			e.put(0)
		}
	case reflect.Float64:
		e.data = binary.LittleEndian.AppendUint64(e.data, math.Float64bits(v.Float()))
	case reflect.String:
		if names, ok := enums[t]; ok {
			if v.String() == "" {
				e.put(0)
				return
			}
			idx := slices.Index(names, v.String())
			if idx < 0 {
				e.err = fmt.Errorf("unknown %s", t)
				return
			}
			e.uint(uint64(idx + 1))
		} else {
			e.str(v.String())
		}
	case reflect.Struct:
		fields, ok := records[t]
		if !ok {
			e.err = fmt.Errorf("unsupported record %s", t)
			return
		}
		for _, f := range fields {
			e.field(v.Field(f.index))
		}
	case reflect.Slice:
		if v.IsNil() {
			e.put(0)
			return
		}
		// All agent lists are homogeneous. ArrayList has one extra byte
		// indicating whether elements can be null.
		if t == setType {
			e.class("java.util.HashSet")
		} else {
			e.class(arrayList)
		}
		if v.Len() == 0 {
			e.put(1)
			return
		}
		e.flagged(v.Len() + 1)
		e.class(classes[t.Elem()])
		e.put(0)
		for i := 0; i < v.Len(); i++ {
			e.value(v.Index(i))
		}
	default:
		e.err = fmt.Errorf("unsupported field %s", t)
	}
}

// IsQueueAdd checks only the envelope. The job itself must be read from
// the queue under a fresh attempt guard.
func IsQueueAdd(data []byte) bool {
	var e encoder
	e.class(events + "QueueItemEvent")
	e.put(1)
	return len(data) >= len(e.data) && string(data[:len(e.data)]) == string(e.data)
}
