//go:build faults

package wire

import (
	"bytes"
	"fmt"
	"reflect"

	"github.com/ls1intum/Artemis/buildagent/internal/model"
)

// DecodeResult reads a result of either agent. The Java agent sends the stack
// trace of a failure, which Decode does not support because no agent reads
// results. The exception is the last component of the record, so everything
// before it is decoded and only the kind of the exception is recognized.
func DecodeResult(data []byte) (result model.Result, err error) {
	defer func() {
		if r := recover(); r != nil {
			err = fmt.Errorf("decode result: %v", r)
		}
	}()
	d := kryoDecoder{data: data}
	t := reflect.TypeFor[model.Result]()
	d.expectClass(t)
	v := reflect.ValueOf(&result).Elem()
	for _, f := range records[t] {
		if f.name != "exception" {
			d.readField(v.Field(f.index))
			continue
		}
		if !d.readBoolean() {
			continue
		}
		rest := d.data[d.position:]
		result.Exception = &model.Failure{Status: model.Failed}
		if bytes.Contains(rest, []byte("java.util.concurrent.TimeoutException")) {
			result.Exception.Status = model.Timeout
		} else if bytes.Contains(rest, []byte("java.util.concurrent.CancellationException")) {
			result.Exception.Status = model.Cancelled
		}
	}
	return result, nil
}
