// PitStop is a single-household sync service. Run one process per data directory.
package main

import (
	"context"
	"crypto/rand"
	"crypto/subtle"
	"embed"
	"encoding/base64"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"
)

//go:embed web/*
var assets embed.FS

type service struct {
	storage *storage
	token   string
	vision  *vision
}

func (s *service) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	h := w.Header()
	h.Set("Cache-Control", "no-store")
	h.Set("X-Content-Type-Options", "nosniff")
	h.Set("Referrer-Policy", "no-referrer")
	h.Set("Content-Security-Policy", "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'none'")
	h.Set("X-Frame-Options", "DENY")
	h.Set("Permissions-Policy", "camera=(),geolocation=(),microphone=()")
	if r.URL.RawQuery != "" {
		http.Error(w, "No query parameters", 400)
		return
	}
	if !strings.HasPrefix(r.URL.Path, "/api/") {
		if r.Method != "GET" && r.Method != "HEAD" {
			http.Error(w, "GET only", 405)
			return
		}
		switch r.URL.Path {
		case "/healthz":
			h.Set("Content-Type", "text/plain; charset=utf-8")
			io.WriteString(w, "ok\n")
			return
		case "/", "/app.js", "/messages.js", "/style.css", "/icon.svg":
			name := strings.TrimPrefix(r.URL.Path, "/")
			if name == "" {
				name = "index.html"
			}
			b, err := assets.ReadFile("web/" + name)
			if err != nil {
				http.NotFound(w, r)
				return
			}
			h.Set("Content-Type", map[string]string{".js": "application/javascript; charset=utf-8", ".html": "text/html; charset=utf-8", ".css": "text/css; charset=utf-8", ".svg": "image/svg+xml"}[filepath.Ext(name)])
			w.Write(b)
			return
		default:
			http.NotFound(w, r)
			return
		}
	}
	if len(r.Header.Values("Authorization")) != 1 ||
		subtle.ConstantTimeCompare([]byte(r.Header.Get("Authorization")), []byte("Bearer "+s.token)) != 1 {
		h.Set("WWW-Authenticate", "Bearer")
		http.Error(w, "Unauthorized", 401)
		return
	}
	switch r.URL.Path {
	case "/api/v1/book":
		s.storage.handle(w, r)
	case "/api/v1/scan/receipt", "/api/v1/scan/odometer":
		if r.Method != "POST" {
			h.Set("Allow", "POST")
			http.Error(w, "POST only", 405)
			return
		}
		if s.vision == nil {
			http.Error(w, "Image analysis disabled", 503)
			return
		}
		s.vision.handle(w, r)
	default:
		http.NotFound(w, r)
	}
}

func secretFile(path string) (string, error) {
	info, err := os.Stat(path)
	if err != nil {
		return "", err
	}
	if !info.Mode().IsRegular() || info.Size() > 8192 || info.Mode().Perm()&0077 != 0 {
		return "", errors.New("secret file must be private (mode 0600)")
	}
	b, err := os.ReadFile(path)
	if err != nil {
		return "", err
	}
	return strings.TrimSpace(string(b)), nil
}

func initialize(dir string) error {
	if err := os.MkdirAll(dir, 0700); err != nil {
		return err
	}
	buf := make([]byte, 32)
	if _, err := rand.Read(buf); err != nil {
		return err
	}
	file, err := os.OpenFile(filepath.Join(dir, "access.token"), os.O_WRONLY|os.O_CREATE|os.O_EXCL, 0600)
	if err != nil {
		return err
	}
	defer file.Close()
	if _, err = fmt.Fprintln(file, base64.RawURLEncoding.EncodeToString(buf)); err != nil {
		return err
	}
	return file.Sync()
}

func main() {
	dir := flag.String("dir", "", "private data directory (required)")
	addr := flag.String("listen", "127.0.0.1:8787", "HTTP listen address behind the TLS proxy")
	initOnly := flag.Bool("init", false, "create a new private token file and exit")
	flag.Parse()
	if *dir == "" {
		log.Fatal("Provide -dir outside the application tree")
	}
	if *initOnly {
		if err := initialize(*dir); err != nil {
			log.Fatal(err)
		}
		log.Print("Created access.token in the data directory. Keep it private.")
		return
	}
	token, err := secretFile(filepath.Join(*dir, "access.token"))
	if err != nil || len(token) < 32 || len(token) > 256 || strings.IndexFunc(token, func(r rune) bool { return r < 33 || r > 126 }) >= 0 {
		log.Fatal("A private access.token file is required. Run -init once.")
	}
	data, err := openStorage(*dir)
	if err != nil {
		log.Fatal("Could not read logbook. Check directory permissions or restore a valid snapshot.")
	}
	api := &service{storage: data, token: token}
	if path := os.Getenv("OPENAI_API_KEY_FILE"); path != "" {
		key, err := secretFile(path)
		if err != nil || len(key) < 16 {
			log.Fatal("OPENAI_API_KEY_FILE must point to a readable private key file")
		}
		api.vision = newVision(key, os.Getenv("OPENAI_MODEL"))
	}
	srv := &http.Server{Addr: *addr, Handler: api, ReadTimeout: 55 * time.Second, ReadHeaderTimeout: 8 * time.Second,
		WriteTimeout: 65 * time.Second, IdleTimeout: 60 * time.Second, MaxHeaderBytes: 16 << 10}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	done := make(chan struct{})
	go func() {
		defer close(done)
		<-ctx.Done()
		grace, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		_ = srv.Shutdown(grace)
	}()
	log.Printf("PitStop listening on %s, image analysis enabled: %t", *addr, api.vision != nil)
	if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
		log.Fatal(err)
	}
	<-done
}
