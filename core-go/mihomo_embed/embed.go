package mihomo_embed

import (
	"encoding/json"
	"fmt"
	"runtime"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/hub/executor"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel/statistic"
)

type LogFunc func(level, message string)

var (
	mu            sync.Mutex
	activeTunFd   int
	logCallback   atomic.Value
	logSubStarted sync.Once
)

func SetLogger(fn LogFunc) {
	logCallback.Store(fn)
	logSubStarted.Do(func() {
		go func() {
			sub := log.Subscribe()
			defer log.UnSubscribe(sub)
			for ev := range sub {
				if cb, ok := logCallback.Load().(LogFunc); ok && cb != nil {
					cb(ev.Type(), ev.Payload)
				}
			}
		}()
	})
}

func VersionString() string {
	return fmt.Sprintf("mihomo %s (gvisor)", constant.Version)
}

func stopLocked() {
	activeTunFd = 0
	// ВАЖНО: executor.Shutdown() сам закрывает tunFd внутри sing-tun.
	// Повторный syscall.Close(oldFd) на Android 10+ вызывает краш fdsan (SIGABRT) при переиспользовании fd!
	executor.Shutdown()
	time.Sleep(250 * time.Millisecond)
}

func Start(tunFd int, homeDir string, configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	if activeTunFd > 0 {
		stopLocked()
	}

	constant.SetHomeDir(homeDir)

	patched := injectAndroidTunBlock(configYaml, tunFd)
	cfg, err := executor.ParseWithBytes([]byte(patched))
	if err != nil {
		// Закрываем дублированный tunFd при ошибке парсинга, чтобы не оставлять висячий VPN-интерфейс
		if tunFd > 0 {
			_ = syscall.Close(tunFd)
		}
		return fmt.Errorf("parse config.yaml: %w", err)
	}
	activeTunFd = tunFd
	executor.ApplyConfig(cfg, true)
	return nil
}

func Reload(configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	patched := injectAndroidTunBlock(configYaml, activeTunFd)
	cfg, err := executor.ParseWithBytes([]byte(patched))
	if err != nil {
		return fmt.Errorf("reload parse config.yaml: %w", err)
	}
	executor.ApplyConfig(cfg, true)
	return nil
}

func Stop() {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()
}

// GetConnectionsSnapshotJSON возвращает живой снимок соединений, скорости ↓/↑ и памяти ядра в формате JSON.
func GetConnectionsSnapshotJSON() string {
	up, down := statistic.DefaultManager.Now()
	snap := statistic.DefaultManager.Snapshot()
	var m runtime.MemStats
	runtime.ReadMemStats(&m)
	env := struct {
		UpSpeed   int64               `json:"upSpeed"`
		DownSpeed int64               `json:"downSpeed"`
		Memory    uint64              `json:"memory"`
		Snapshot  *statistic.Snapshot `json:"snapshot"`
	}{
		UpSpeed:   up,
		DownSpeed: down,
		Memory:    m.Alloc,
		Snapshot:  snap,
	}
	b, err := json.Marshal(env)
	if err != nil {
		return "{}"
	}
	return string(b)
}

func CloseAllConnections() {
	snap := statistic.DefaultManager.Snapshot()
	for _, c := range snap.Connections {
		_ = c.Close()
	}
}

func CloseConnectionByID(id string) bool {
	if id == "" {
		return false
	}
	snap := statistic.DefaultManager.Snapshot()
	type idGetter interface{ ID() string }
	for _, c := range snap.Connections {
		if g, ok := any(c).(idGetter); ok && g.ID() == id {
			_ = c.Close()
			return true
		}
		if b, err := json.Marshal(c); err == nil {
			var probe struct {
				ID string `json:"id"`
			}
			if json.Unmarshal(b, &probe) == nil && probe.ID == id {
				_ = c.Close()
				return true
			}
		}
	}
	return false
}

// injectAndroidTunBlock гарантирует корректный блок tun: с file-descriptor от Android VpnService.
func injectAndroidTunBlock(yamlText string, tunFd int) string {
	if tunFd <= 0 {
		return yamlText
	}
	normalized := strings.ReplaceAll(yamlText, "\r\n", "\n")
	lines := strings.Split(normalized, "\n")
	out := make([]string, 0, len(lines)+12)
	skippingTun := false

	for _, line := range lines {
		trimmed := strings.TrimSpace(line)
		isTopLevel := len(line) > 0 && line[0] != ' ' && line[0] != '\t' && !strings.HasPrefix(trimmed, "#") && strings.Contains(trimmed, ":")
		if isTopLevel {
			if strings.HasPrefix(trimmed, "tun:") {
				skippingTun = true
				continue
			}
			skippingTun = false
		}
		if !skippingTun {
			out = append(out, line)
		}
	}

	tunBlock := fmt.Sprintf(
		"\ntun:\n  enable: true\n  stack: gvisor\n  auto-route: false\n  auto-redirect: false\n  auto-detect-interface: false\n  strict-route: false\n  mtu: 9000\n  file-descriptor: %d\n  dns-hijack:\n    - any:53\n    - tcp://any:53\n",
		tunFd,
	)
	return strings.Join(out, "\n") + tunBlock
}
