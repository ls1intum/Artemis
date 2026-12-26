package main

import (
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"os"
	"sort"
)

// A glyph lookup that reads only what the check needs: the character map of a font. The fonts are the pinned files of the image, but the reader still
// checks every offset, because a wrong font must fail the start of the service and not crash it.

// charMap answers whether a font has a glyph for a character.
type charMap struct {
	// ranges holds format 12 groups sorted by start, and every segment of a format 4 table that maps without an offset table
	ranges []span
	// offsets holds the segments of format 4 tables that map through the glyph index array
	offsets []offsetSegment
}

type span struct{ start, end uint32 }

type offsetSegment struct {
	start, end  uint32
	delta       uint16
	glyphsAt    int // index of the glyph array entry of the first character, in 16 bit units from the start of the table
	table       []byte
	tableOffset int
}

func (m *charMap) has(r rune) bool {
	c := uint32(r)
	i := sort.Search(len(m.ranges), func(i int) bool { return m.ranges[i].end >= c })
	if i < len(m.ranges) && m.ranges[i].start <= c {
		return true
	}
	for _, s := range m.offsets {
		if c < s.start || c > s.end {
			continue
		}
		position := s.tableOffset + 2*(s.glyphsAt+int(c-s.start))
		if position+2 > len(s.table) {
			continue
		}
		if glyph := binary.BigEndian.Uint16(s.table[position:]); glyph != 0 && (glyph+s.delta) != 0 {
			return true
		}
	}
	return false
}

func u16(b []byte, offset int) (uint16, bool) {
	if offset < 0 || offset+2 > len(b) {
		return 0, false
	}
	return binary.BigEndian.Uint16(b[offset:]), true
}

func u32(b []byte, offset int) (uint32, bool) {
	if offset < 0 || offset+4 > len(b) {
		return 0, false
	}
	return binary.BigEndian.Uint32(b[offset:]), true
}

// readCharMaps reads the character maps of a font file, one for every font of a collection.
func readCharMaps(path string) ([]*charMap, error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer file.Close()
	head := make([]byte, 12)
	if _, err := file.ReadAt(head, 0); err != nil {
		return nil, fmt.Errorf("%s: %w", path, err)
	}
	offsets := []int64{0}
	if string(head[:4]) == "ttcf" {
		count, _ := u32(head, 8)
		if count == 0 || count > 64 {
			return nil, fmt.Errorf("%s: unexpected font count %d", path, count)
		}
		table := make([]byte, 4*count)
		if _, err := file.ReadAt(table, 12); err != nil {
			return nil, fmt.Errorf("%s: %w", path, err)
		}
		offsets = offsets[:0]
		for i := uint32(0); i < count; i++ {
			offset, _ := u32(table, int(4*i))
			offsets = append(offsets, int64(offset))
		}
	}
	var maps []*charMap
	for _, offset := range offsets {
		m, err := readCharMap(file, offset)
		if err != nil {
			return nil, fmt.Errorf("%s: %w", path, err)
		}
		maps = append(maps, m)
	}
	return maps, nil
}

func readCharMap(file io.ReaderAt, fontOffset int64) (*charMap, error) {
	head := make([]byte, 12)
	if _, err := file.ReadAt(head, fontOffset); err != nil {
		return nil, err
	}
	tables, _ := u16(head, 4)
	directory := make([]byte, 16*int(tables))
	if _, err := file.ReadAt(directory, fontOffset+12); err != nil {
		return nil, err
	}
	for i := 0; i < int(tables); i++ {
		if string(directory[16*i:16*i+4]) != "cmap" {
			continue
		}
		offset, _ := u32(directory, 16*i+8)
		length, _ := u32(directory, 16*i+12)
		if length == 0 || length > 64<<20 {
			return nil, errors.New("unexpected size of the cmap table")
		}
		table := make([]byte, length)
		if _, err := file.ReadAt(table, int64(offset)); err != nil {
			return nil, err
		}
		return parseCmap(table)
	}
	return nil, errors.New("no cmap table")
}

func parseCmap(table []byte) (*charMap, error) {
	count, ok := u16(table, 2)
	if !ok {
		return nil, errors.New("truncated cmap table")
	}
	m := &charMap{}
	for i := 0; i < int(count); i++ {
		platform, _ := u16(table, 4+8*i)
		encoding, _ := u16(table, 6+8*i)
		offset, ok := u32(table, 8+8*i)
		if !ok {
			return nil, errors.New("truncated cmap records")
		}
		// the Unicode maps: platform 0, and Windows with encoding 1 (BMP) or 10 (all planes)
		if !(platform == 0 || (platform == 3 && (encoding == 1 || encoding == 10))) {
			continue
		}
		format, _ := u16(table, int(offset))
		switch format {
		case 4:
			m.addFormat4(table, int(offset))
		case 12:
			m.addFormat12(table, int(offset))
		}
	}
	sort.Slice(m.ranges, func(i, j int) bool { return m.ranges[i].start < m.ranges[j].start })
	// binary search needs ends in the same order as starts; overlapping spans are merged
	merged := m.ranges[:0]
	for _, s := range m.ranges {
		if n := len(merged); n > 0 && s.start <= merged[n-1].end+1 {
			merged[n-1].end = max(merged[n-1].end, s.end)
		} else {
			merged = append(merged, s)
		}
	}
	m.ranges = merged
	if len(m.ranges) == 0 && len(m.offsets) == 0 {
		return nil, errors.New("no Unicode character map")
	}
	return m, nil
}

func (m *charMap) addFormat12(table []byte, at int) {
	groups, _ := u32(table, at+12)
	for g := 0; g < int(groups) && at+16+12*g+12 <= len(table); g++ {
		start, _ := u32(table, at+16+12*g)
		end, _ := u32(table, at+16+12*g+4)
		glyph, _ := u32(table, at+16+12*g+8)
		if end >= start && (glyph != 0 || end > start) {
			m.ranges = append(m.ranges, span{start, end})
		}
	}
}

func (m *charMap) addFormat4(table []byte, at int) {
	segmentsX2, _ := u16(table, at+6)
	segments := int(segmentsX2) / 2
	ends := at + 14
	starts := ends + 2*segments + 2
	deltas := starts + 2*segments
	rangeOffsets := deltas + 2*segments
	for s := 0; s < segments; s++ {
		end, ok1 := u16(table, ends+2*s)
		start, ok2 := u16(table, starts+2*s)
		delta, ok3 := u16(table, deltas+2*s)
		rangeOffset, ok4 := u16(table, rangeOffsets+2*s)
		if !(ok1 && ok2 && ok3 && ok4) || end < start || start == 0xFFFF {
			continue
		}
		if rangeOffset == 0 {
			// the glyph is the character plus the delta, and glyph 0 is "missing"
			missing := uint32(uint16(0 - delta))
			lo, hi := uint32(start), uint32(end)
			if missing >= lo && missing <= hi {
				if missing > lo {
					m.ranges = append(m.ranges, span{lo, missing - 1})
				}
				if missing < hi {
					m.ranges = append(m.ranges, span{missing + 1, hi})
				}
			} else {
				m.ranges = append(m.ranges, span{lo, hi})
			}
			continue
		}
		// the glyph array entry of the first character lies rangeOffset bytes after the range offset entry itself
		entry := rangeOffsets + 2*s + int(rangeOffset)
		m.offsets = append(m.offsets, offsetSegment{start: uint32(start), end: uint32(end), delta: delta, glyphsAt: 0, table: table, tableOffset: entry})
	}
}
