package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/json"
	"fmt"
	"io"
	"mime"
	"net/http"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"
	"unicode/utf8"
)

const maxBook = 32 << 20
const emptyBook = `{"schema":1,"vehicles":[],"fills":[],"costs":[],"drives":[]}`

type storage struct {
	mu       sync.RWMutex
	dir, tag string
	current  []byte
}

func etag(data []byte) string { return fmt.Sprintf(`"%x"`, sha256.Sum256(data)) }
func openStorage(dir string) (*storage, error) {
	raw, err := os.ReadFile(filepath.Join(dir, "book.json"))
	if os.IsNotExist(err) {
		raw = []byte(emptyBook)
	} else if err != nil {
		return nil, err
	}
	if len(raw) > maxBook || !validBook(raw) {
		return nil, fmt.Errorf("invalid book")
	}
	return &storage{dir: dir, tag: etag(raw), current: raw}, nil
}

// Atomic rename on one filesystem. Persists both snapshot and directory entry.
func writeSafe(path string, data []byte) error {
	dir := filepath.Dir(path)
	temp, err := os.CreateTemp(dir, ".pitstop-*")
	if err != nil {
		return err
	}
	defer os.Remove(temp.Name())
	if _, err = temp.Write(data); err == nil {
		err = temp.Sync()
	}
	if e := temp.Close(); err == nil {
		err = e
	}
	if err != nil {
		return err
	}
	if err = os.Rename(temp.Name(), path); err != nil {
		return err
	}
	d, err := os.Open(dir)
	if err != nil {
		return err
	}
	defer d.Close()
	return d.Sync()
}

func (s *storage) save(raw []byte) error {
	if bytes.Equal(s.current, raw) {
		return nil
	}
	path := filepath.Join(s.dir, "book.json")
	history := filepath.Join(s.dir, "history")
	if err := os.MkdirAll(history, 0700); err != nil {
		return err
	}
	if string(s.current) != emptyBook {
		name := fmt.Sprintf("%020d.json", time.Now().UnixNano())
		if err := writeSafe(filepath.Join(history, name), s.current); err != nil {
			return err
		}
	}
	if err := writeSafe(path, raw); err != nil {
		return err
	}
	s.current = raw
	s.tag = etag(raw)
	names, _ := filepath.Glob(filepath.Join(history, "*.json"))
	sort.Strings(names)
	for len(names) > 5 {
		if regexp.MustCompile(`^[0-9]{20}\.json$`).MatchString(filepath.Base(names[0])) {
			_ = os.Remove(names[0])
		}
		names = names[1:]
	}
	return nil
}

func (s *storage) handle(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case "GET", "HEAD":
		s.mu.RLock()
		raw, tag := s.current, s.tag
		s.mu.RUnlock()
		w.Header().Set("ETag", tag)
		w.Header().Set("Content-Type", "application/json")
		if r.Header.Get("If-None-Match") == tag {
			w.WriteHeader(304)
			return
		}
		if r.Method == "GET" {
			w.Write(raw)
		}
	case "PUT":
		typ, _, _ := mime.ParseMediaType(r.Header.Get("Content-Type"))
		if typ != "application/json" {
			http.Error(w, "JSON required", 415)
			return
		}
		expected := r.Header.Get("If-Match")
		if expected == "" {
			http.Error(w, "If-Match required", 428)
			return
		}
		raw, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxBook))
		if err != nil {
			http.Error(w, "Body unreadable or larger than 32 MiB", 413)
			return
		}
		if !validBook(raw) {
			http.Error(w, "Invalid schema or references", 422)
			return
		}
		s.mu.Lock()
		defer s.mu.Unlock()
		if expected != s.tag {
			http.Error(w, "Log changed", 412)
			return
		}
		if err := s.save(raw); err != nil {
			http.Error(w, "Storage failed", 500)
			return
		}
		w.Header().Set("ETag", s.tag)
		w.WriteHeader(http.StatusNoContent)
	default:
		w.Header().Set("Allow", "GET, HEAD, PUT")
		http.Error(w, "Invalid method", 405)
	}
}

var idPattern = regexp.MustCompile(`^[a-zA-Z0-9_-]{1,80}$`)
var currencyPattern = regexp.MustCompile(`^[A-Z]{3}$`)
var codePattern = regexp.MustCompile(`^[PCBU][0-3][0-9A-F]{3}$`)

type book struct {
	Schema   int       `json:"schema"`
	Vehicles []vehicle `json:"vehicles"`
	Fills    []fill    `json:"fills"`
	Costs    []cost    `json:"costs"`
	Drives   []drive   `json:"drives"`
}
type vehicle struct {
	ID       string   `json:"id"`
	Name     string   `json:"name"`
	Fuel     string   `json:"fuel"`
	Currency string   `json:"currency"`
	Units    string   `json:"units"`
	Plate    string   `json:"plate"`
	Capacity *float64 `json:"capacityL"`
	Seed     *float64 `json:"seedL100"`
	Note     string   `json:"note"`
}
type fill struct {
	ID         string   `json:"id"`
	Car        string   `json:"car"`
	Date       string   `json:"date"`
	KM         *float64 `json:"km"`
	Liters     float64  `json:"liters"`
	Cents      *int64   `json:"cents"`
	Full       bool     `json:"full"`
	Missed     bool     `json:"missed"`
	Fuel       string   `json:"fuel"`
	Station    string   `json:"station"`
	Note       string   `json:"note"`
	Tank       int      `json:"tank"`
	Price      *float64 `json:"pricePerLiter"`
	Location   string   `json:"location"`
	Measure    string   `json:"measure"`
	StationID  string   `json:"stationId"`
	Stop       string   `json:"stop"`
	At         *int64   `json:"at"`
	TankAfterL *float64 `json:"tankAfterL"`
	FuelioType *int     `json:"fuelioType"`
}
type cost struct {
	ID       string   `json:"id"`
	Car      string   `json:"car"`
	Date     string   `json:"date"`
	Title    string   `json:"title"`
	Category *string  `json:"category"`
	Cents    *int64   `json:"cents"`
	KM       *float64 `json:"km"`
	Note     string   `json:"note"`
	DueOn    string   `json:"dueOn"`
	DueKM    *float64 `json:"dueKm"`
	Done     bool     `json:"done"`
}
type drive struct {
	ID      string   `json:"id"`
	Car     string   `json:"car"`
	Source  string   `json:"source"`
	Samples []point  `json:"samples"`
	Codes   []string `json:"codes"`
}
type point struct {
	At       int64          `json:"at"`
	RPM      *float64       `json:"rpm"`
	Speed    *float64       `json:"speed"`
	Coolant  *float64       `json:"coolant"`
	Volts    *float64       `json:"volts"`
	Tank     *float64       `json:"tank"`
	Odometer *float64       `json:"odometer"`
	Load     *float64       `json:"load"`
	Intake   *float64       `json:"intake"`
	Throttle *float64       `json:"throttle"`
	Oil      *float64       `json:"oil"`
	Rate     *float64       `json:"rate"`
	MIL      *bool          `json:"mil"`
	Filter   *filterReading `json:"filter"`
	Lifetime *lifetime      `json:"lifetime"`
	Motion   *motion        `json:"motion"`
	Measured *fuelMeter     `json:"measured"`
}

func within(n *float64, lo, hi float64) bool { return n == nil || *n >= lo && *n <= hi }
func priceOK(c *int64) bool                  { return c == nil || *c >= 0 && *c <= 1_000_000_000_000 }
func dateOK(s string) bool {
	date, e := time.Parse("2006-01-02", s)
	return e == nil && date.Year() >= 1
}
func maxlen(s string, n int) bool {
	// Match Kotlin's UTF-16 length, including supplementary-plane characters.
	c := 0
	for _, r := range s {
		c++
		if r > 0xffff {
			c++
		}
		if c > n {
			return false
		}
	}
	return true
}

func validBook(raw []byte) bool {
	if !utf8.Valid(raw) {
		return false
	}
	var b book
	d := json.NewDecoder(bytes.NewReader(raw))
	d.DisallowUnknownFields()
	if d.Decode(&b) != nil || d.Decode(&struct{}{}) != io.EOF || b.Schema != 1 ||
		b.Vehicles == nil || b.Fills == nil || b.Costs == nil || b.Drives == nil || len(b.Vehicles) > 1000 ||
		len(b.Vehicles)+len(b.Fills)+len(b.Costs)+len(b.Drives) > 150000 {
		return false
	}
	ids := map[string]bool{}
	vehicles := map[string]bool{}
	claim := func(id string) bool {
		if ids[id] || !idPattern.MatchString(id) {
			return false
		}
		ids[id] = true
		return true
	}
	for _, v := range b.Vehicles {
		if !claim(v.ID) || strings.TrimSpace(v.Name) == "" || !maxlen(v.Name, 100) || !maxlen(v.Plate, 40) ||
			!maxlen(v.Fuel, 80) || !maxlen(v.Note, 4000) || !currencyPattern.MatchString(v.Currency) ||
			!within(v.Seed, 0.01, 1000) || (v.Capacity != nil && (*v.Capacity <= 0 || *v.Capacity > 1e6)) {
			return false
		}
		switch v.Units {
		case "METRIC", "US", "UK", "MILES_L":
		default:
			return false
		}
		vehicles[v.ID] = true
	}
	for _, f := range b.Fills {
		if !claim(f.ID) || !vehicles[f.Car] || !dateOK(f.Date) || (f.At != nil && (*f.At <= 0 || *f.At > 32_503_680_000_000)) || f.KM == nil || !within(f.KM, 0, 1e9) ||
			f.Liters <= 0 || f.Liters > 1e6 || !priceOK(f.Cents) || f.Tank < 1 || f.Tank > 99 || !within(f.Price, 0, 1e8) ||
			!maxlen(f.Note, 4000) || !maxlen(f.Station, 512) || !maxlen(f.Fuel, 80) || !maxlen(f.Location, 256) ||
			!maxlen(f.StationID, 64) || !maxlen(f.Stop, 80) {
			return false
		}
		if f.TankAfterL != nil && (f.Full || f.Measure != "L" || *f.TankAfterL <= 0 ||
			*f.TankAfterL+1e-7 < f.Liters || *f.TankAfterL > 1e6) {
			return false
		}
		if f.FuelioType != nil && (*f.FuelioType < 1 || *f.FuelioType > 999999) {
			return false
		}
		switch f.Measure {
		case "L", "kg", "kWh", "":
		default:
			return false
		}
	}
	for _, c := range b.Costs {
		if !claim(c.ID) || !vehicles[c.Car] || !dateOK(c.Date) || !within(c.KM, 0, 1e9) || c.Cents == nil || !priceOK(c.Cents) ||
			strings.TrimSpace(c.Title) == "" || !maxlen(c.Title, 256) || c.Category == nil || !maxlen(*c.Category, 150) || !maxlen(c.Note, 4000) ||
			(c.DueOn != "" && !dateOK(c.DueOn)) || !within(c.DueKM, 0, 1e9) {
			return false
		}
	}
	for _, d := range b.Drives {
		if !claim(d.ID) || !vehicles[d.Car] || len(d.Codes) > 256 || len(d.Samples) == 0 || len(d.Samples) > 4096 {
			return false
		}
		switch d.Source {
		case "BT", "BLE", "WIFI":
		case "ODO", "GPS":
			if d.Codes != nil || (d.Source == "ODO" && len(d.Samples) != 1) {
				return false
			}
		default:
			return false
		}
		for _, code := range d.Codes {
			if !codePattern.MatchString(code) {
				return false
			}
		}
		var prev int64
		for _, p := range d.Samples {
			if !p.validTrip(d.Source) || p.At <= prev || p.At > 32_503_680_000_000 ||
				!within(p.RPM, 0, 16384) || !within(p.Speed, 0, 255) || !within(p.Coolant, -40, 215) || !within(p.Volts, 0, 100) ||
				!within(p.Tank, 0, 100) || !within(p.Odometer, 0, 429496729.5) || !within(p.Load, 0, 100) ||
				!within(p.Intake, -40, 215) || !within(p.Throttle, 0, 100) || !within(p.Oil, -40, 215) || !within(p.Rate, 0, 3276.75) {
				return false
			}
			if p.RPM == nil && p.Speed == nil && p.Coolant == nil && p.Volts == nil && p.Tank == nil && p.Odometer == nil && p.Load == nil && p.Intake == nil && p.Throttle == nil && p.Oil == nil && p.Rate == nil && p.MIL == nil && p.Filter == nil && p.Motion == nil && p.Lifetime == nil {
				return false
			}
			prev = p.At
		}
	}
	return true
}
