package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"image"
	"image/jpeg"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"testing"
)

func testService(t *testing.T) *service {
	t.Helper()
	dir := t.TempDir()
	if err := initialize(dir); err != nil {
		t.Fatal(err)
	}
	if err := initialize(dir); err == nil {
		t.Fatal("overwrote token")
	}
	token, err := secretFile(filepath.Join(dir, "access.token"))
	if err != nil || len(token) < 32 {
		t.Fatal("missing token")
	}
	s, err := openStorage(dir)
	if err != nil {
		t.Fatal(err)
	}
	return &service{storage: s, token: token}
}

func exchange(s *service, method, path, body, tag string, authorized bool) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	if authorized {
		r.Header.Set("Authorization", "Bearer "+s.token)
	}
	if tag != "" {
		r.Header.Set("If-Match", tag)
	}
	r.Header.Set("Content-Type", "application/json")
	if strings.Contains(path, "/scan/") {
		r.Header.Set("Content-Type", "image/jpeg")
	}
	w := httptest.NewRecorder()
	s.ServeHTTP(w, r)
	return w
}

const route = "/api/v1/book"
const example = `{"schema":1,"vehicles":[{"id":"car","name":"Demo","units":"METRIC","currency":"EUR"}],"fills":[{"id":"fill","car":"car","km":54000,"date":"2026-03-16","liters":35.6,"cents":6226,"pricePerLiter":1.749,"measure":"L","tank":1,"full":true,"fuel":"Diesel"}],"costs":[{"id":"cost","car":"car","date":"2026-02-01","title":"Service","category":"Oil","cents":14000}],"drives":[{"id":"run","car":"car","source":"WIFI","samples":[{"at":1700000000000,"rpm":1000,"odometer":53453,"mil":false}],"codes":["P0100"]}]}`

func TestAuthorizationAndWeb(t *testing.T) {
	s := testService(t)
	for _, path := range []string{route, "/api/v1/scan/receipt", "/api/v1/scan/odometer"} {
		if exchange(s, "GET", path, "", "", false).Code != 401 {
			t.Fatal("expected 401")
		}
	}
	for _, path := range []string{"/", "/icon.svg", "/app.js", "/messages.js", "/style.css", "/healthz"} {
		res := exchange(s, "GET", path, "", "", false)
		if res.Code != 200 || res.Header().Get("Cache-Control") != "no-store" || res.Header().Get("Content-Security-Policy") == "" || strings.Contains(res.Body.String(), s.token) {
			t.Error(path)
		}
	}
	for _, request := range []struct {
		path, method string
		code         int
	}{
		{"/access.token", "GET", 404}, {"/api/v1/other", "GET", 404}, {route + "?test=1", "GET", 400},
		{route, "POST", 405}, {"/api/v1/scan/receipt", "POST", 503}, {"/api/v1/scan/receipt", "GET", 405},
	} {
		if exchange(s, request.method, request.path, "", "", true).Code != request.code {
			t.Fatal(request)
		}
	}
}

func TestViewerLanguages(t *testing.T) {
	// Both languages ship with the executable. Verify every key used in the page
	// and in the renderer so missing labels cannot pass silently via the English fallback.
	text := func(name string) string {
		b, err := assets.ReadFile("web/" + name)
		if err != nil {
			t.Fatal(err)
		}
		return string(b)
	}
	_, raw, ok := strings.Cut(text("messages.js"), "const messages = ")
	if !ok {
		t.Fatal("missing dictionary")
	}
	var dict map[string]map[string]string
	if err := json.Unmarshal([]byte(strings.TrimSuffix(strings.TrimSpace(raw), ";")), &dict); err != nil {
		t.Fatal(err)
	}
	html := text("index.html")
	script := text("app.js")
	used := map[string]bool{}
	for _, match := range regexp.MustCompile(`(?:data-label=|\b(?:t|setStatus)\()"([a-zA-Z0-9]+)"`).FindAllStringSubmatch(html+"\n"+script, -1) {
		used[match[1]] = true
	}
	if len(used) < 50 {
		t.Fatalf("too few translations in use: %d", len(used))
	}
	if len(dict) != 2 || strings.Count(html, "<option value=") != 2 {
		t.Fatal("only English and Italian are active")
	}
	for _, language := range []string{"en", "it"} {
		if !strings.Contains(html, `<option value="`+language+`"`) {
			t.Errorf("no choice for %s", language)
		}
		entries := dict[language]
		for k := range used {
			if strings.TrimSpace(entries[k]) == "" {
				t.Errorf("%s missing %s", language, k)
			}
		}
		for k := range entries {
			if !used[k] {
				t.Errorf("%s extra %s", language, k)
			}
		}
	}
}

func TestStorageConcurrencyRestartAndHistory(t *testing.T) {
	s := testService(t)
	first := exchange(s, "GET", route, "", "", true)
	et := first.Header().Get("ETag")
	if first.Code != 200 || et != etag([]byte(emptyBook)) || first.Body.String() != emptyBook {
		t.Fatal("initial")
	}
	if exchange(s, "PUT", route, example, "", true).Code != 428 {
		t.Fatal("no precondition")
	}
	var wg sync.WaitGroup
	codes := make(chan int, 8)
	for i := 0; i < 8; i++ {
		wg.Add(1)
		go func() { defer wg.Done(); codes <- exchange(s, "PUT", route, example, et, true).Code }()
	}
	wg.Wait()
	close(codes)
	wins := 0
	for code := range codes {
		if code == 204 {
			wins++
		} else if code != 412 {
			t.Fatal(code)
		}
	}
	if wins != 1 {
		t.Fatal("write conflict")
	}
	for i := 1; i <= 8; i++ {
		data := strings.Replace(example, "Demo", fmt.Sprintf("Car %d", i), 1)
		result := exchange(s, "PUT", route, data, s.storage.tag, true)
		if result.Code != 204 || result.Header().Get("ETag") != etag([]byte(data)) {
			t.Fatal("PUT failed")
		}
	}
	db, err := openStorage(s.storage.dir)
	if err != nil || !bytes.Equal(db.current, s.storage.current) {
		t.Fatal("reopen")
	}
	snapshots, err := os.ReadDir(filepath.Join(db.dir, "history"))
	if err != nil || len(snapshots) != 5 {
		t.Fatal("rotation")
	}
	for _, f := range snapshots {
		info, err := f.Info()
		if err != nil || info.Mode().Perm() != 0600 {
			t.Fatal("snapshot permissions")
		}
	}
	if err := os.WriteFile(filepath.Join(db.dir, "book.json"), []byte("{}"), 0600); err != nil {
		t.Fatal(err)
	}
	if _, err := openStorage(db.dir); err == nil {
		t.Fatal("accepted corrupt book")
	}
}

func TestInvalidInputLeavesOriginal(t *testing.T) {
	s := testService(t)
	for _, change := range [][2]string{
		{`"schema":1`, `"schema":2`}, {`"fuel":"Diesel"`, `"photo":"image"`},
		{`"car":"car"`, `"car":"unknown"`}, {`"id":"fill"`, `"id":"car"`},
		{"2026-02-01", "2026-02-30"}, {"14000", "-35"}, {"P0100", "AAAAA"},
		{"35.6", "0"}, {"1000", "26000"},
		{`"measure":"L"`, `"measure":"unknown"`},
	} {
		json := strings.Replace(example, change[0], change[1], 1)
		if exchange(s, "PUT", route, json, s.storage.tag, true).Code != 422 {
			t.Fatalf("invalid value %s", change[1])
		}
	}
	for _, doc := range []string{"", "null", "{}", example + "{}"} {
		if validBook([]byte(doc)) {
			t.Fatal("malformed")
		}
	}
	if string(s.storage.current) != emptyBook {
		t.Fatal("invalid input changed book")
	}
}

func TestVisionConfiguration(t *testing.T) {
	for _, model := range []string{"", "test-model"} {
		v := newVision("", model)
		var body struct {
			Model     string
			Reasoning *struct{ Effort string }
			Store     *bool
		}
		if err := json.Unmarshal(v.payload([]byte("sample"), false), &body); err != nil {
			t.Fatal(err)
		}
		if body.Store == nil || *body.Store {
			t.Fatal("storage must be disabled")
		}
		if model == "" {
			if body.Model != "gpt-6-luna" || body.Reasoning == nil || body.Reasoning.Effort != "none" {
				t.Fatal("unexpected default model settings")
			}
		} else if body.Model != model || body.Reasoning != nil {
			t.Fatal("model override")
		}
	}
}

func TestImageAnalysis(t *testing.T) {
	s := testService(t)
	var buffer bytes.Buffer
	if err := jpeg.Encode(&buffer, image.NewGray(image.Rect(0, 0, 64, 64)), nil); err != nil {
		t.Fatal(err)
	}
	v := newVision(s.token, "test-model")
	s.vision = v
	remote := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var payload struct {
			Store *bool
			Model string
			Input []struct {
				Content []struct {
					Type, Text string
					URL        string `json:"image_url"`
				}
			}
			Text struct {
				Format struct {
					Type   string
					Strict bool
					Schema struct{ Required []string }
				}
			}
		}
		if r.Header.Get("Authorization") != "Bearer "+v.key || r.Method != "POST" ||
			json.NewDecoder(r.Body).Decode(&payload) != nil || payload.Store == nil || *payload.Store || payload.Model != "test-model" ||
			!payload.Text.Format.Strict || payload.Text.Format.Type != "json_schema" || len(payload.Text.Format.Schema.Required) != 10 ||
			len(payload.Input) != 1 || len(payload.Input[0].Content) != 2 ||
			!strings.HasPrefix(payload.Input[0].Content[1].URL, "data:image/jpeg;base64,") {
			t.Error("unexpected provider request")
			http.Error(w, "invalid", 400)
			return
		}
		text := `{"quantity":35.6,"unit":"L","price":1.749,"total":62.26,"fuel":null,"odometer":null}`
		if strings.Contains(payload.Input[0].Content[0].Text, "odometer only") {
			text = `{"odometer":123456,"distanceUnit":"km","price":1.2}`
		}
		json.NewEncoder(w).Encode(object{"status": "completed", "output": []object{{"type": "message", "content": []object{{"type": "output_text", "text": text}}}}})
	}))
	defer remote.Close()
	v.endpoint = remote.URL
	if exchange(s, "POST", "/api/v1/scan/receipt", "fake", "", true).Code != 422 {
		t.Fatal("malformed image")
	}
	for _, path := range []string{"receipt", "odometer"} {
		res := exchange(s, "POST", "/api/v1/scan/"+path, buffer.String(), "", true)
		var a reading
		if res.Code != 200 || json.NewDecoder(res.Body).Decode(&a) != nil {
			t.Fatalf("invalid response: %d", res.Code)
		}
		if path == "odometer" && (a.Price != nil || a.Odometer == nil || *a.Odometer != 123456) {
			t.Fatal("odometer")
		}
		if path == "receipt" && (a.Fuel != nil || a.Quantity == nil || *a.Quantity != 35.6) {
			t.Fatal("receipt")
		}
	}
	for _, text := range []string{`{"total":-1}`, `{"total":42,"other":"x"}`, `{"total":42,"currency":"EURO"}`, "{}"} {
		if _, ok := parseReading(text, false); ok {
			t.Fatal("invalid reading")
		}
	}
	v.used = 10
	if exchange(s, "POST", "/api/v1/scan/receipt", buffer.String(), "", true).Code != 429 {
		t.Fatal("limit")
	}
	entries, _ := os.ReadDir(s.storage.dir)
	if len(entries) != 1 {
		t.Fatal("unexpected persisted data")
	}
}
