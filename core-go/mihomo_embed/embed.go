package mihomo_embed

import (
	"context"
	"encoding/json"
	"fmt"
	"reflect"
	"runtime"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"github.com/metacubex/mihomo/component/resolver"
	"github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/hub/executor"
	"github.com/metacubex/mihomo/log"
	"github.com/metacubex/mihomo/tunnel"
	"github.com/metacubex/mihomo/tunnel/statistic"
)

type LogFunc func(level, message string)

var (
	mu            sync.Mutex
	activeTunFd   int
	desktopActive bool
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

const desktopStopConfigYaml = "mode: direct\nmixed-port: 0\nport: 0\nsocks-port: 0\nredir-port: 0\ntproxy-port: 0\ndns:\n  enable: false\ntun:\n  enable: false\nsniffer:\n  enable: false\n"

func stopLocked() {
	wasDesktop := desktopActive
	wasAndroid := activeTunFd > 0
	activeTunFd = 0
	desktopActive = false
	if wasDesktop && !wasAndroid {
		// На Desktop применяем минимальный конфиг отключения через executor.ApplyConfig:
		// это штатно закрывает Mixed/HTTP/SOCKS, DNS (TCP+UDP) и WinTUN, а также сбрасывает lastTunConf.
		// Прямой вызов executor.Shutdown() на Desktop оставлял порты 7897/1053 открытыми и блокировал повторный старт WinTUN.
		CloseAllConnections()
		if stopCfg, err := executor.ParseWithBytes([]byte(desktopStopConfigYaml)); err == nil {
			executor.ApplyConfig(stopCfg, true)
		}
		time.Sleep(200 * time.Millisecond)
		return
	}
	// ВАЖНО: на Android executor.Shutdown() сам закрывает tunFd внутри sing-tun.
	// Повторный syscall.Close(oldFd) на Android 10+ вызывает краш fdsan (SIGABRT) при переиспользовании fd!
	executor.Shutdown()
	time.Sleep(250 * time.Millisecond)
}

func Start(tunFd int, homeDir string, configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	if activeTunFd > 0 || desktopActive {
		stopLocked()
	}

	constant.SetHomeDir(homeDir)

	patched := injectAndroidTunBlock(configYaml, tunFd)
	cfg, err := executor.ParseWithBytes([]byte(patched))
	if err != nil {
		// Закрываем дублированный tunFd при ошибке парсинга, чтобы не оставлять висячий VPN-интерфейс
		if tunFd > 0 {
			closeTunFd(tunFd)
		}
		return fmt.Errorf("parse config.yaml: %w", err)
	}
	activeTunFd = tunFd
	executor.ApplyConfig(cfg, true)
	return nil
}

func StartDesktop(homeDir string, configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	if desktopActive || activeTunFd > 0 {
		stopLocked()
	}

	constant.SetHomeDir(homeDir)

	cfg, err := executor.ParseWithBytes([]byte(configYaml))
	if err != nil {
		return fmt.Errorf("parse config.yaml: %w", err)
	}
	desktopActive = true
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

func ReloadDesktop(configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	cfg, err := executor.ParseWithBytes([]byte(configYaml))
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

// FlushDnsAndFakeIP сбрасывает DNS-кэш и пул FakeIP в работающем ядре mihomo.
func FlushDnsAndFakeIP() string {
	resolver.ClearCache()
	if err := resolver.FlushFakeIP(); err != nil {
		return "DNS-кэш очищен (FakeIP: " + err.Error() + ")"
	}
	return "DNS-кэш и пул FakeIP очищены"
}

// ShutdownFinal вызывается только перед окончательным завершением процесса mwcore-desktop.
func ShutdownFinal() {
	mu.Lock()
	defer mu.Unlock()
	stopLocked()
	executor.Shutdown()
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

func closeReflectValue(v reflect.Value) bool {
	if !v.IsValid() {
		return false
	}
	switch v.Kind() {
	case reflect.Interface, reflect.Pointer, reflect.Chan, reflect.Func, reflect.Map, reflect.Slice:
		if v.IsNil() {
			return false
		}
	}
	if v.CanInterface() {
		if cl, ok := v.Interface().(interface{ Close() error }); ok {
			_ = cl.Close()
			return true
		}
		if cl, ok := v.Interface().(interface{ Close() }); ok {
			cl.Close()
			return true
		}
	}
	if m := v.MethodByName("Close"); m.IsValid() && m.Type().NumIn() == 0 {
		m.Call(nil)
		return true
	}
	return false
}

func CloseAllConnections() {
	if mgr := reflect.ValueOf(statistic.DefaultManager); mgr.IsValid() {
		if closeAll := mgr.MethodByName("CloseAll"); closeAll.IsValid() && closeAll.Type().NumIn() == 0 {
			closeAll.Call(nil)
			return
		}
	}
	snap := statistic.DefaultManager.Snapshot()
	type idGetter interface{ ID() string }
	for _, c := range snap.Connections {
		if closeReflectValue(reflect.ValueOf(c)) {
			continue
		}
		if g, ok := any(c).(idGetter); ok {
			CloseConnectionByID(g.ID())
			continue
		}
		if b, err := json.Marshal(c); err == nil {
			var probe struct {
				ID string `json:"id"`
			}
			if json.Unmarshal(b, &probe) == nil && probe.ID != "" {
				CloseConnectionByID(probe.ID)
			}
		}
	}
}

func CloseConnectionByID(id string) bool {
	if id == "" {
		return false
	}
	// В mihomo v1.19+ Snapshot().Connections возвращает []*statistic.TrackerInfo без Close(),
	// поэтому получаем живой Tracker через statistic.DefaultManager.Get(id).
	if mgr := reflect.ValueOf(statistic.DefaultManager); mgr.IsValid() {
		if getFn := mgr.MethodByName("Get"); getFn.IsValid() && getFn.Type().NumIn() == 1 && getFn.Type().In(0).Kind() == reflect.String {
			res := getFn.Call([]reflect.Value{reflect.ValueOf(id)})
			if len(res) > 0 && closeReflectValue(res[0]) {
				return true
			}
		}
	}
	// Фоллбэк для версий mihomo, где элементы Snapshot().Connections сами реализуют Close().
	snap := statistic.DefaultManager.Snapshot()
	type idGetter interface{ ID() string }
	for _, c := range snap.Connections {
		if g, ok := any(c).(idGetter); ok && g.ID() == id {
			return closeReflectValue(reflect.ValueOf(c))
		}
		if b, err := json.Marshal(c); err == nil {
			var probe struct {
				ID string `json:"id"`
			}
			if json.Unmarshal(b, &probe) == nil && probe.ID == id {
				return closeReflectValue(reflect.ValueOf(c))
			}
		}
	}
	return false
}

func proxyReflectCandidates(p any) []reflect.Value {
	rv := reflect.ValueOf(p)
	if !rv.IsValid() {
		return nil
	}
	out := []reflect.Value{rv}
	elem := rv
	if elem.Kind() == reflect.Interface && !elem.IsNil() {
		elem = elem.Elem()
		out = append(out, elem)
	}
	if elem.Kind() == reflect.Pointer && !elem.IsNil() && elem.Elem().Kind() == reflect.Struct {
		if field := elem.Elem().FieldByName("ProxyAdapter"); field.IsValid() {
			out = append(out, field)
			if field.Kind() == reflect.Interface && !field.IsNil() {
				out = append(out, field.Elem())
			}
		}
	}
	return out
}

func findProxyMethod(p any, name string) reflect.Value {
	for _, v := range proxyReflectCandidates(p) {
		if !v.IsValid() {
			continue
		}
		if m := v.MethodByName(name); m.IsValid() {
			return m
		}
	}
	return reflect.Value{}
}

func reflectValueToInt(v reflect.Value) int {
	if !v.IsValid() {
		return 0
	}
	switch v.Kind() {
	case reflect.Int, reflect.Int8, reflect.Int16, reflect.Int32, reflect.Int64:
		return int(v.Int())
	case reflect.Uint, reflect.Uint8, reflect.Uint16, reflect.Uint32, reflect.Uint64:
		return int(v.Uint())
	default:
		return 0
	}
}

// GetProxiesJSON возвращает список proxy-groups (now/all/selectable) и последние известные задержки прокси.
func GetProxiesJSON() string {
	type groupItem struct {
		Name       string   `json:"name"`
		Type       string   `json:"type"`
		Now        string   `json:"now"`
		All        []string `json:"all"`
		Selectable bool     `json:"selectable"`
	}
	proxies := tunnel.Proxies()
	groups := make([]groupItem, 0, 8)
	delays := make(map[string]int, len(proxies))

	for name, p := range proxies {
		if p == nil {
			continue
		}
		if ld := findProxyMethod(p, "LastDelay"); ld.IsValid() && ld.Type().NumIn() == 0 {
			res := ld.Call(nil)
			if len(res) > 0 {
				if d := reflectValueToInt(res[0]); d > 0 {
					delays[name] = d
				}
			}
		}
		allFn := findProxyMethod(p, "All")
		if !allFn.IsValid() || allFn.Type().NumIn() != 0 {
			continue
		}
		allRes := allFn.Call(nil)
		if len(allRes) == 0 {
			continue
		}
		allSlice, ok := allRes[0].Interface().([]string)
		if !ok || len(allSlice) == 0 {
			continue
		}
		nowStr := ""
		if nowFn := findProxyMethod(p, "Now"); nowFn.IsValid() && nowFn.Type().NumIn() == 0 {
			if nr := nowFn.Call(nil); len(nr) > 0 && nr[0].Kind() == reflect.String {
				nowStr = nr[0].String()
			}
		}
		typeStr := ""
		if tFn := findProxyMethod(p, "Type"); tFn.IsValid() && tFn.Type().NumIn() == 0 {
			if tr := tFn.Call(nil); len(tr) > 0 {
				typeStr = fmt.Sprint(tr[0].Interface())
			}
		}
		selectable := strings.EqualFold(typeStr, "Selector") ||
			findProxyMethod(p, "Set").IsValid() ||
			findProxyMethod(p, "ForceSet").IsValid()
		groups = append(groups, groupItem{
			Name:       name,
			Type:       typeStr,
			Now:        nowStr,
			All:        allSlice,
			Selectable: selectable,
		})
	}

	sort.Slice(groups, func(i, j int) bool {
		if groups[i].Name == "GLOBAL" {
			return false
		}
		if groups[j].Name == "GLOBAL" {
			return true
		}
		return groups[i].Name < groups[j].Name
	})

	payload := struct {
		Groups []groupItem    `json:"groups"`
		Delays map[string]int `json:"delays"`
	}{
		Groups: groups,
		Delays: delays,
	}
	b, err := json.Marshal(payload)
	if err != nil {
		return "{}"
	}
	return string(b)
}

// SelectProxyInGroup переключает активный узел внутри select-группы на лету без перезапуска VPN.
func SelectProxyInGroup(groupName, proxyName string) string {
	p, ok := tunnel.Proxies()[groupName]
	if !ok || p == nil {
		return "Группа не найдена: " + groupName
	}
	if setFn := findProxyMethod(p, "Set"); setFn.IsValid() && setFn.Type().NumIn() == 1 && setFn.Type().In(0).Kind() == reflect.String {
		res := setFn.Call([]reflect.Value{reflect.ValueOf(proxyName)})
		if len(res) > 0 && !res[len(res)-1].IsNil() {
			if err, ok := res[len(res)-1].Interface().(error); ok && err != nil {
				return err.Error()
			}
		}
		return ""
	}
	if forceFn := findProxyMethod(p, "ForceSet"); forceFn.IsValid() && forceFn.Type().NumIn() == 1 && forceFn.Type().In(0).Kind() == reflect.String {
		forceFn.Call([]reflect.Value{reflect.ValueOf(proxyName)})
		return ""
	}
	return "Группа не поддерживает ручной выбор"
}

// TestProxyDelay замеряет реальную задержку указанного прокси через URLTest ядра mihomo.
func TestProxyDelay(proxyName, testUrl string, timeoutMs int) int {
	p, ok := tunnel.Proxies()[proxyName]
	if !ok || p == nil {
		return -1
	}
	if testUrl == "" {
		testUrl = "https://www.gstatic.com/generate_204"
	}
	if timeoutMs <= 0 {
		timeoutMs = 5000
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Duration(timeoutMs)*time.Millisecond)
	defer cancel()

	fn := findProxyMethod(p, "URLTest")
	if !fn.IsValid() || fn.Type().NumIn() < 2 {
		return -1
	}
	args := make([]reflect.Value, fn.Type().NumIn())
	args[0] = reflect.ValueOf(ctx)
	args[1] = reflect.ValueOf(testUrl)
	for i := 2; i < len(args); i++ {
		args[i] = reflect.Zero(fn.Type().In(i))
	}
	res := fn.Call(args)
	if len(res) == 0 {
		return -1
	}
	if len(res) >= 2 && !res[len(res)-1].IsNil() {
		if err, ok := res[len(res)-1].Interface().(error); ok && err != nil {
			return -1
		}
	}
	delay := reflectValueToInt(res[0])
	if delay <= 0 {
		return -1
	}
	return delay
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
