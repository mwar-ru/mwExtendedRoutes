package main

import (
	"context"
	"encoding/json"
	"flag"
	"fmt"
	"net/http"
	"os"
	"os/signal"
	"strings"
	"sync"
	"syscall"
	"time"

	"mwextendedroutes/mihomo_embed"
	"mwextendedroutes/tgws_embed"
)

type logEntry struct {
	Time    string `json:"time"`
	Level   string `json:"level"`
	Tag     string `json:"tag"`
	Message string `json:"message"`
}

var (
	logMu   sync.Mutex
	logRing []logEntry
	coreRun bool
	coreMu  sync.Mutex
)

func appendCoreLog(tag, level, message string) {
	logMu.Lock()
	defer logMu.Unlock()
	logRing = append(logRing, logEntry{
		Time:    time.Now().Format("15:04:05"),
		Level:   strings.ToUpper(level),
		Tag:     tag,
		Message: message,
	})
	if len(logRing) > 5000 {
		logRing = logRing[len(logRing)-5000:]
	}
}

func main() {
	listen := flag.String("listen", "127.0.0.1:19099", "HTTP control API address")
	token := flag.String("token", "", "Optional X-Mw-Token auth header")
	flag.Parse()

	mihomo_embed.SetLogger(func(level, message string) {
		appendCoreLog("mihomo", level, message)
	})
	tgws_embed.SetLogger(func(level, message string) {
		appendCoreLog("TG-WS", level, message)
	})

	auth := func(next http.HandlerFunc) http.HandlerFunc {
		return func(w http.ResponseWriter, r *http.Request) {
			if *token != "" && r.Header.Get("X-Mw-Token") != *token {
				http.Error(w, "unauthorized", http.StatusUnauthorized)
				return
			}
			w.Header().Set("Content-Type", "application/json; charset=utf-8")
			next(w, r)
		}
	}

	mux := http.NewServeMux()

	mux.HandleFunc("/api/health", auth(func(w http.ResponseWriter, r *http.Request) {
		coreMu.Lock()
		running := coreRun
		coreMu.Unlock()
		_ = json.NewEncoder(w).Encode(map[string]any{
			"ok":          true,
			"running":     running,
			"coreInfo":    mihomo_embed.VersionString(),
			"tgWsRunning": tgws_embed.IsRunning(),
			"tgWsInfo":    tgws_embed.VersionString(),
			"tgWsStatus":  tgws_embed.StatusSummary(),
		})
	}))

	mux.HandleFunc("/api/start", auth(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		var req struct {
			HomeDir    string `json:"homeDir"`
			ConfigYaml string `json:"configYaml"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		if err := mihomo_embed.StartDesktop(req.HomeDir, req.ConfigYaml); err != nil {
			appendCoreLog("core", "ERROR", err.Error())
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		coreMu.Lock()
		coreRun = true
		coreMu.Unlock()
		appendCoreLog("core", "INFO", "mihomo desktop core started")
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true, "coreInfo": mihomo_embed.VersionString()})
	}))

	mux.HandleFunc("/api/reload", auth(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		var req struct {
			ConfigYaml string `json:"configYaml"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		if err := mihomo_embed.ReloadDesktop(req.ConfigYaml); err != nil {
			appendCoreLog("core", "ERROR", err.Error())
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		appendCoreLog("core", "INFO", "config.yaml reloaded")
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true})
	}))

	mux.HandleFunc("/api/stop", auth(func(w http.ResponseWriter, r *http.Request) {
		mihomo_embed.Stop()
		coreMu.Lock()
		coreRun = false
		coreMu.Unlock()
		appendCoreLog("core", "INFO", "mihomo desktop core stopped")
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true})
	}))

	mux.HandleFunc("/api/connections", auth(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(mihomo_embed.GetConnectionsSnapshotJSON()))
	}))

	mux.HandleFunc("/api/connections/close-all", auth(func(w http.ResponseWriter, r *http.Request) {
		mihomo_embed.CloseAllConnections()
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true})
	}))

	mux.HandleFunc("/api/connections/close", auth(func(w http.ResponseWriter, r *http.Request) {
		id := r.URL.Query().Get("id")
		ok := mihomo_embed.CloseConnectionByID(id)
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": ok})
	}))

	mux.HandleFunc("/api/cache/flush", auth(func(w http.ResponseWriter, r *http.Request) {
		msg := mihomo_embed.FlushDnsAndFakeIP()
		appendCoreLog("core", "INFO", msg)
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true, "message": msg})
	}))

	mux.HandleFunc("/api/proxies", auth(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(mihomo_embed.GetProxiesJSON()))
	}))

	mux.HandleFunc("/api/proxies/select", auth(func(w http.ResponseWriter, r *http.Request) {
		var req struct {
			Group string `json:"group"`
			Proxy string `json:"proxy"`
		}
		_ = json.NewDecoder(r.Body).Decode(&req)
		errStr := mihomo_embed.SelectProxyInGroup(req.Group, req.Proxy)
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": errStr == "", "error": errStr})
	}))

	mux.HandleFunc("/api/proxies/delay", auth(func(w http.ResponseWriter, r *http.Request) {
		name := r.URL.Query().Get("name")
		url := r.URL.Query().Get("url")
		ms := mihomo_embed.TestProxyDelay(name, url, 5000)
		_ = json.NewEncoder(w).Encode(map[string]any{"delay": ms})
	}))

	mux.HandleFunc("/api/proxies/speed", auth(func(w http.ResponseWriter, r *http.Request) {
		name := r.URL.Query().Get("name")
		url := r.URL.Query().Get("url")
		maxBytes := 2500000
		if rawB := strings.TrimSpace(r.URL.Query().Get("bytes")); rawB != "" {
			var parsed int
			if _, err := fmt.Sscanf(rawB, "%d", &parsed); err == nil && parsed > 0 {
				maxBytes = parsed
			}
		}
		timeoutMs := 12000
		if rawT := strings.TrimSpace(r.URL.Query().Get("timeoutMs")); rawT != "" {
			var parsed int
			if _, err := fmt.Sscanf(rawT, "%d", &parsed); err == nil && parsed > 0 {
				timeoutMs = parsed
			}
		}
		_, _ = w.Write([]byte(mihomo_embed.TestProxySpeedJSON(name, url, maxBytes, timeoutMs)))
	}))

	mux.HandleFunc("/api/net/whoami", auth(func(w http.ResponseWriter, r *http.Request) {
		proxyName := r.URL.Query().Get("proxy")
		timeoutMs := 8000
		if rawT := strings.TrimSpace(r.URL.Query().Get("timeoutMs")); rawT != "" {
			var parsed int
			if _, err := fmt.Sscanf(rawT, "%d", &parsed); err == nil && parsed > 0 {
				timeoutMs = parsed
			}
		}
		_, _ = w.Write([]byte(mihomo_embed.ProbeWhoAmIJSON(proxyName, timeoutMs)))
	}))

	mux.HandleFunc("/api/proxies/update-routes", auth(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(mihomo_embed.GetUpdateRouteCandidatesJSON()))
	}))

	mux.HandleFunc("/api/http/fetch", auth(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			http.Error(w, "method not allowed", http.StatusMethodNotAllowed)
			return
		}
		var req struct {
			Proxy           string            `json:"proxy"`
			Method          string            `json:"method"`
			URL             string            `json:"url"`
			Headers         map[string]string `json:"headers"`
			TimeoutMs       int               `json:"timeoutMs"`
			FollowRedirects *bool             `json:"followRedirects"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		headersJSON := "{}"
		if len(req.Headers) > 0 {
			if hb, err := json.Marshal(req.Headers); err == nil {
				headersJSON = string(hb)
			}
		}
		follow := true
		if req.FollowRedirects != nil {
			follow = *req.FollowRedirects
		}
		_, _ = w.Write([]byte(mihomo_embed.FetchURLViaProxyJSON(
			req.Proxy,
			req.Method,
			req.URL,
			headersJSON,
			req.TimeoutMs,
			follow,
		)))
	}))

	mux.HandleFunc("/api/tgws/start", auth(func(w http.ResponseWriter, r *http.Request) {
		var req struct {
			ListenAddr string `json:"listenAddr"`
			DcIps      string `json:"dcIps"`
			Verbose    bool   `json:"verbose"`
		}
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		if err := tgws_embed.Start(req.ListenAddr, req.DcIps, req.Verbose); err != nil {
			_ = json.NewEncoder(w).Encode(map[string]any{"ok": false, "error": err.Error()})
			return
		}
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true, "status": tgws_embed.StatusSummary()})
	}))

	mux.HandleFunc("/api/tgws/stop", auth(func(w http.ResponseWriter, r *http.Request) {
		tgws_embed.Stop()
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true})
	}))

	mux.HandleFunc("/api/tgws/status", auth(func(w http.ResponseWriter, r *http.Request) {
		_ = json.NewEncoder(w).Encode(map[string]any{
			"running": tgws_embed.IsRunning(),
			"version": tgws_embed.RecommendedVersion,
			"info":    tgws_embed.VersionString(),
			"status":  tgws_embed.StatusSummary(),
		})
	}))

	mux.HandleFunc("/api/logs", auth(func(w http.ResponseWriter, r *http.Request) {
		logMu.Lock()
		copied := make([]logEntry, len(logRing))
		copy(copied, logRing)
		logMu.Unlock()
		_ = json.NewEncoder(w).Encode(copied)
	}))

	srv := &http.Server{
		Addr:    *listen,
		Handler: mux,
	}

	mux.HandleFunc("/api/shutdown", auth(func(w http.ResponseWriter, r *http.Request) {
		_ = json.NewEncoder(w).Encode(map[string]any{"ok": true})
		go func() {
			tgws_embed.Stop()
			mihomo_embed.ShutdownFinal()
			ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
			defer cancel()
			_ = srv.Shutdown(ctx)
		}()
	}))

	go func() {
		sigCh := make(chan os.Signal, 1)
		signal.Notify(sigCh, os.Interrupt, syscall.SIGTERM)
		<-sigCh
		tgws_embed.Stop()
		mihomo_embed.ShutdownFinal()
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		defer cancel()
		_ = srv.Shutdown(ctx)
	}()

	fmt.Printf("mwcore-desktop listening on %s (%s, %s)\n", *listen, mihomo_embed.VersionString(), tgws_embed.VersionString())
	if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
		fmt.Fprintf(os.Stderr, "mwcore-desktop error: %v\n", err)
		os.Exit(1)
	}
}
