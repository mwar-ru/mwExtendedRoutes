package mihomo_embed

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/netip"
	"reflect"
	"runtime"
	"runtime/debug"
	"sort"
	"strconv"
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
	mu             sync.Mutex
	activeTunFd    int
	desktopActive  bool
	lastGroupOrder []string
	lastProxyOrder []string
	logCallback    atomic.Value
	logSubStarted  sync.Once
)

func init() {
	if runtime.GOOS == "android" {
		debug.SetGCPercent(50)
		debug.SetMemoryLimit(96 * 1024 * 1024)
	}
}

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

func sanitizeDesktopTunYaml(configYaml string) string {
	if runtime.GOOS != "linux" {
		return configYaml
	}
	normalized := strings.ReplaceAll(configYaml, "\r\n", "\n")
	lines := strings.Split(normalized, "\n")
	inTun := false
	changed := false
	for i, line := range lines {
		trimmed := strings.TrimSpace(line)
		isTop := len(line) > 0 && line[0] != ' ' && line[0] != '\t' && !strings.HasPrefix(trimmed, "#") && strings.Contains(trimmed, ":")
		if isTop {
			inTun = strings.HasPrefix(trimmed, "tun:")
			continue
		}
		if !inTun || trimmed == "" || strings.HasPrefix(trimmed, "#") {
			continue
		}
		if strings.HasPrefix(trimmed, "device:") {
			rawVal := strings.TrimSpace(strings.TrimPrefix(trimmed, "device:"))
			rawVal = strings.Trim(rawVal, "\"'")
			if rawVal == "" || len(rawVal) > 15 {
				indentLen := len(line) - len(strings.TrimLeft(line, " \t"))
				lines[i] = line[:indentLen] + "device: mwar0"
				changed = true
			}
		}
	}
	if changed {
		if cb, ok := logCallback.Load().(LogFunc); ok && cb != nil {
			cb("INFO", "Linux TUN: имя интерфейса автоматически сокращено до mwar0 (лимит IFNAMSIZ 15 символов)")
		}
		return strings.Join(lines, "\n")
	}
	return configYaml
}

func stopLocked() {
	wasDesktop := desktopActive
	wasAndroid := activeTunFd > 0
	activeTunFd = 0
	desktopActive = false
	lastGroupOrder = nil
	lastProxyOrder = nil
	if wasDesktop && !wasAndroid {
		// На Desktop применяем минимальный конфиг отключения через executor.ApplyConfig:
		// это штатно закрывает Mixed/HTTP/SOCKS, DNS (TCP+UDP) и WinTUN/TUN, а также сбрасывает lastTunConf.
		// Прямой вызов executor.Shutdown() на Desktop оставлял порты 7897/1053 открытыми и блокировал повторный старт WinTUN.
		CloseAllConnections()
		resolver.ClearCache()
		if stopCfg, err := executor.ParseWithBytes([]byte(desktopStopConfigYaml)); err == nil {
			executor.ApplyConfig(stopCfg, true)
		}
		time.Sleep(350 * time.Millisecond)
		debug.FreeOSMemory()
		return
	}
	// ВАЖНО: на Android executor.Shutdown() сам закрывает tunFd внутри sing-tun.
	// Повторный syscall.Close(oldFd) на Android 10+ вызывает краш fdsan (SIGABRT) при переиспользовании fd!
	executor.Shutdown()
	time.Sleep(250 * time.Millisecond)
	debug.FreeOSMemory()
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
	recordYamlOrderLocked(configYaml)
	return nil
}

func StartDesktop(homeDir string, configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	if desktopActive || activeTunFd > 0 {
		stopLocked()
	}

	constant.SetHomeDir(homeDir)

	safeYaml := sanitizeDesktopTunYaml(configYaml)
	cfg, err := executor.ParseWithBytes([]byte(safeYaml))
	if err != nil {
		return fmt.Errorf("parse config.yaml: %w", err)
	}
	desktopActive = true
	executor.ApplyConfig(cfg, true)
	recordYamlOrderLocked(safeYaml)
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
	// force=false: обновляем правила, прокси, группы и DNS на лету БЕЗ пересоздания живого Android TUN FD
	executor.ApplyConfig(cfg, false)
	resolver.ClearCache()
	recordYamlOrderLocked(configYaml)
	return nil
}

func ReloadDesktop(configYaml string) error {
	mu.Lock()
	defer mu.Unlock()

	safeYaml := sanitizeDesktopTunYaml(configYaml)
	cfg, err := executor.ParseWithBytes([]byte(safeYaml))
	if err != nil {
		return fmt.Errorf("reload parse config.yaml: %w", err)
	}
	// force=false: обновляем правила, прокси, группы и DNS на лету БЕЗ пересоздания WinTUN / Linux TUN
	// (исключает гонки драйвера WinTun / netlink и обрывы соединений при обновлении конфига)
	executor.ApplyConfig(cfg, false)
	resolver.ClearCache()
	recordYamlOrderLocked(safeYaml)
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

func extractYamlSectionNames(yamlText, sectionKey string) []string {
	normalized := strings.ReplaceAll(yamlText, "\r\n", "\n")
	lines := strings.Split(normalized, "\n")
	inSection := false
	seen := make(map[string]bool)
	out := make([]string, 0, 16)
	for _, raw := range lines {
		trimmed := strings.TrimSpace(raw)
		if trimmed == "" || strings.HasPrefix(trimmed, "#") {
			continue
		}
		isTopLevel := raw[0] != ' ' && raw[0] != '\t'
		if isTopLevel {
			inSection = strings.HasPrefix(trimmed, sectionKey+":")
			continue
		}
		if !inSection {
			continue
		}
		idx := strings.Index(trimmed, "name:")
		if idx < 0 {
			continue
		}
		prefix := strings.TrimSpace(trimmed[:idx])
		if prefix != "-" && prefix != "- {" && prefix != "{" {
			continue
		}
		val := strings.TrimSpace(trimmed[idx+len("name:"):])
		if strings.HasPrefix(val, "\"") {
			if end := strings.Index(val[1:], "\""); end >= 0 {
				val = val[1 : 1+end]
			}
		} else if strings.HasPrefix(val, "'") {
			if end := strings.Index(val[1:], "'"); end >= 0 {
				val = val[1 : 1+end]
			}
		} else {
			if cIdx := strings.IndexAny(val, ",}#"); cIdx >= 0 {
				val = val[:cIdx]
			}
			val = strings.TrimSpace(val)
		}
		if val != "" && !seen[val] {
			seen[val] = true
			out = append(out, val)
		}
	}
	return out
}

func recordYamlOrderLocked(configYaml string) {
	lastGroupOrder = extractYamlSectionNames(configYaml, "proxy-groups")
	lastProxyOrder = extractYamlSectionNames(configYaml, "proxies")
}

func isSyntheticOrBuiltInProxy(name string) bool {
	trimmed := strings.TrimSpace(name)
	if trimmed == "" {
		return true
	}
	upper := strings.ToUpper(trimmed)
	switch upper {
	case "DIRECT", "REJECT", "REJECT-DROP", "PASS", "COMPATIBLE", "GLOBAL", "TG-WS", "TG_WS":
		return true
	}
	return strings.HasPrefix(trimmed, "Цепочка ·") ||
		strings.HasPrefix(trimmed, "Цепочка:") ||
		strings.HasPrefix(trimmed, "Приоритет ·") ||
		strings.HasPrefix(trimmed, "Приоритет:") ||
		strings.HasPrefix(trimmed, "mw_chain_") ||
		strings.HasPrefix(trimmed, "mw_prio_") ||
		strings.HasPrefix(trimmed, "__mw_chain_") ||
		strings.HasPrefix(trimmed, "__mw_prio_")
}

func resolveLeafProxyName(proxies map[string]constant.Proxy, name string) string {
	cur := strings.TrimSpace(name)
	for depth := 0; depth < 6; depth++ {
		p, ok := proxies[cur]
		if !ok || p == nil {
			return cur
		}
		nowFn := findProxyMethod(p, "Now")
		if !nowFn.IsValid() || nowFn.Type().NumIn() != 0 {
			return cur
		}
		nr := nowFn.Call(nil)
		if len(nr) == 0 || nr[0].Kind() != reflect.String {
			return cur
		}
		next := strings.TrimSpace(nr[0].String())
		if next == "" || next == cur {
			return cur
		}
		cur = next
	}
	return cur
}

// GetUpdateRouteCandidatesJSON возвращает принудительный список приоритета подключений для проверки обновлений:
// 1) DIRECT, 2) активные proxy-groups в порядке конфига, 3) оставшиеся активные прокси, не входящие в proxy-groups.
func GetUpdateRouteCandidatesJSON() string {
	mu.Lock()
	running := desktopActive || activeTunFd > 0
	groupOrder := append([]string(nil), lastGroupOrder...)
	proxyOrder := append([]string(nil), lastProxyOrder...)
	mu.Unlock()

	type routesPayload struct {
		Running bool     `json:"running"`
		Routes  []string `json:"routes"`
	}

	if !running {
		b, _ := json.Marshal(routesPayload{Running: false, Routes: []string{"DIRECT"}})
		return string(b)
	}

	proxies := tunnel.Proxies()
	allGroupSet := make(map[string]bool)
	userGroupSet := make(map[string]bool)
	inUserGroup := make(map[string]bool)

	for name, p := range proxies {
		if p == nil {
			continue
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
		allGroupSet[name] = true
		if isSyntheticOrBuiltInProxy(name) {
			continue
		}
		userGroupSet[name] = true
		for _, member := range allSlice {
			if m := strings.TrimSpace(member); m != "" {
				inUserGroup[m] = true
			}
		}
	}

	routes := []string{"DIRECT"}
	triedLeaf := map[string]bool{"DIRECT": true}

	// 1. Активные proxy-groups (сначала в порядке YAML, затем оставшиеся по алфавиту)
	orderedGroups := make([]string, 0, len(userGroupSet))
	seenGroup := make(map[string]bool)
	for _, g := range groupOrder {
		if userGroupSet[g] && !seenGroup[g] {
			seenGroup[g] = true
			orderedGroups = append(orderedGroups, g)
		}
	}
	extraGroups := make([]string, 0)
	for g := range userGroupSet {
		if !seenGroup[g] {
			extraGroups = append(extraGroups, g)
		}
	}
	sort.Strings(extraGroups)
	orderedGroups = append(orderedGroups, extraGroups...)

	for _, g := range orderedGroups {
		leaf := resolveLeafProxyName(proxies, g)
		leafUpper := strings.ToUpper(leaf)
		if leafUpper == "REJECT" || leafUpper == "REJECT-DROP" || leafUpper == "TG-WS" || leafUpper == "TG_WS" {
			continue
		}
		if leaf != "" && triedLeaf[leaf] {
			continue
		}
		routes = append(routes, g)
		if leaf != "" {
			triedLeaf[leaf] = true
		}
	}

	// 2. Оставшиеся активные прокси, которых не было в активных proxy-groups
	standaloneSet := make(map[string]bool)
	for name, p := range proxies {
		if p == nil || allGroupSet[name] || isSyntheticOrBuiltInProxy(name) || inUserGroup[name] {
			continue
		}
		standaloneSet[name] = true
	}
	orderedStandalone := make([]string, 0, len(standaloneSet))
	seenStandalone := make(map[string]bool)
	for _, pn := range proxyOrder {
		if standaloneSet[pn] && !seenStandalone[pn] {
			seenStandalone[pn] = true
			orderedStandalone = append(orderedStandalone, pn)
		}
	}
	extraStandalone := make([]string, 0)
	for pn := range standaloneSet {
		if !seenStandalone[pn] {
			extraStandalone = append(extraStandalone, pn)
		}
	}
	sort.Strings(extraStandalone)
	orderedStandalone = append(orderedStandalone, extraStandalone...)

	for _, pn := range orderedStandalone {
		if triedLeaf[pn] {
			continue
		}
		routes = append(routes, pn)
		triedLeaf[pn] = true
	}

	b, err := json.Marshal(routesPayload{Running: true, Routes: routes})
	if err != nil {
		return `{"running":true,"routes":["DIRECT"]}`
	}
	return string(b)
}

func dialViaProxy(ctx context.Context, p constant.Proxy, addr string) (net.Conn, error) {
	host, portStr, err := net.SplitHostPort(addr)
	if err != nil {
		return nil, err
	}
	portNum, err := strconv.ParseUint(portStr, 10, 16)
	if err != nil {
		return nil, err
	}
	md := &constant.Metadata{
		NetWork: constant.TCP,
		Host:    host,
		DstPort: uint16(portNum),
	}
	if ip, ipErr := netip.ParseAddr(host); ipErr == nil {
		md.DstIP = ip
		md.Host = ""
	}
	conn, err := p.DialContext(ctx, md)
	if err != nil {
		return nil, err
	}
	return conn, nil
}

// FetchURLViaProxyJSON выполняет HTTP-запрос напрямую через выбранный outbound ядра mihomo (игнорируя все правила).
func FetchURLViaProxyJSON(proxyName, method, targetURL, headersJSON string, timeoutMs int, followRedirects bool) string {
	type proxyHTTPResp struct {
		OK             bool   `json:"ok"`
		StatusCode     int    `json:"statusCode"`
		Body           string `json:"body"`
		Location       string `json:"location,omitempty"`
		ETag           string `json:"etag,omitempty"`
		RetryAfter     string `json:"retryAfter,omitempty"`
		RateLimitReset string `json:"rateLimitReset,omitempty"`
		ProxyUsed      string `json:"proxyUsed,omitempty"`
		Error          string `json:"error,omitempty"`
	}
	marshalResp := func(r proxyHTTPResp) string {
		b, err := json.Marshal(r)
		if err != nil {
			return `{"ok":false,"error":"json marshal failed"}`
		}
		return string(b)
	}

	if strings.TrimSpace(targetURL) == "" {
		return marshalResp(proxyHTTPResp{OK: false, ProxyUsed: proxyName, Error: "empty url"})
	}
	if strings.TrimSpace(method) == "" {
		method = http.MethodGet
	}
	if timeoutMs <= 0 {
		timeoutMs = 7000
	}
	timeout := time.Duration(timeoutMs) * time.Millisecond

	mu.Lock()
	running := desktopActive || activeTunFd > 0
	mu.Unlock()

	var targetProxy constant.Proxy
	usedName := strings.TrimSpace(proxyName)
	if usedName == "" {
		usedName = "DIRECT"
	}
	if running {
		if p, ok := tunnel.Proxies()[usedName]; ok && p != nil {
			targetProxy = p
		} else if !strings.EqualFold(usedName, "DIRECT") {
			return marshalResp(proxyHTTPResp{
				OK:        false,
				ProxyUsed: usedName,
				Error:     "proxy not found: " + usedName,
			})
		}
	}

	baseDialer := &net.Dialer{Timeout: timeout}
	tr := &http.Transport{
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			if targetProxy != nil {
				return dialViaProxy(ctx, targetProxy, addr)
			}
			return baseDialer.DialContext(ctx, network, addr)
		},
		DisableKeepAlives:     true,
		TLSHandshakeTimeout:   timeout,
		ResponseHeaderTimeout: timeout,
		ForceAttemptHTTP2:     false,
	}
	defer tr.CloseIdleConnections()

	client := &http.Client{
		Transport: tr,
		Timeout:   timeout,
	}
	if !followRedirects {
		client.CheckRedirect = func(req *http.Request, via []*http.Request) error {
			return http.ErrUseLastResponse
		}
	}

	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()

	req, err := http.NewRequestWithContext(ctx, method, targetURL, nil)
	if err != nil {
		return marshalResp(proxyHTTPResp{OK: false, ProxyUsed: usedName, Error: err.Error()})
	}
	if strings.TrimSpace(headersJSON) != "" && strings.TrimSpace(headersJSON) != "{}" {
		var hdrs map[string]string
		if json.Unmarshal([]byte(headersJSON), &hdrs) == nil {
			for k, v := range hdrs {
				if strings.TrimSpace(k) != "" {
					req.Header.Set(k, v)
				}
			}
		}
	}

	resp, err := client.Do(req)
	if err != nil {
		return marshalResp(proxyHTTPResp{OK: false, ProxyUsed: usedName, Error: err.Error()})
	}
	defer resp.Body.Close()

	bodyBytes, readErr := io.ReadAll(io.LimitReader(resp.Body, 2*1024*1024))
	if readErr != nil && method != http.MethodHead {
		return marshalResp(proxyHTTPResp{
			OK:         false,
			StatusCode: resp.StatusCode,
			ProxyUsed:  usedName,
			Error:      readErr.Error(),
		})
	}

	return marshalResp(proxyHTTPResp{
		OK:             true,
		StatusCode:     resp.StatusCode,
		Body:           string(bodyBytes),
		Location:       resp.Header.Get("Location"),
		ETag:           resp.Header.Get("ETag"),
		RetryAfter:     resp.Header.Get("Retry-After"),
		RateLimitReset: resp.Header.Get("X-RateLimit-Reset"),
		ProxyUsed:      usedName,
	})
}

// TestProxySpeedJSON измеряет реальную пропускную способность (Mbps) и задержку TTFB (мс)
// через конкретный outbound/группу ядра mihomo, не затрагивая активные соединения пользователя.
func TestProxySpeedJSON(proxyName, testURL string, maxBytes int, timeoutMs int) string {
	type speedResp struct {
		OK        bool    `json:"ok"`
		ProxyUsed string  `json:"proxyUsed,omitempty"`
		PingMs    int     `json:"pingMs"`
		SpeedMbps float64 `json:"speedMbps"`
		Bytes     int64   `json:"bytes"`
		ElapsedMs int64   `json:"elapsedMs"`
		Error     string  `json:"error,omitempty"`
	}
	marshalSpeed := func(r speedResp) string {
		b, err := json.Marshal(r)
		if err != nil {
			return `{"ok":false,"error":"json marshal failed"}`
		}
		return string(b)
	}

	if maxBytes <= 0 {
		maxBytes = 2500000
	}
	if maxBytes > 10*1024*1024 {
		maxBytes = 10 * 1024 * 1024
	}
	if timeoutMs <= 0 {
		timeoutMs = 12000
	}
	timeout := time.Duration(timeoutMs) * time.Millisecond

	mu.Lock()
	running := desktopActive || activeTunFd > 0
	mu.Unlock()

	usedName := strings.TrimSpace(proxyName)
	if usedName == "" {
		usedName = "DIRECT"
	}
	var targetProxy constant.Proxy
	if running {
		if p, ok := tunnel.Proxies()[usedName]; ok && p != nil {
			targetProxy = p
		} else if !strings.EqualFold(usedName, "DIRECT") {
			return marshalSpeed(speedResp{OK: false, ProxyUsed: usedName, Error: "proxy not found: " + usedName})
		}
	}

	urls := []string{}
	if strings.TrimSpace(testURL) != "" {
		urls = append(urls, strings.TrimSpace(testURL))
	} else {
		urls = append(urls,
			fmt.Sprintf("https://speed.cloudflare.com/__down?bytes=%d", maxBytes),
			"https://cachefly.cachefly.net/1mb.test",
		)
	}

	baseDialer := &net.Dialer{Timeout: 6 * time.Second}
	tr := &http.Transport{
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			if targetProxy != nil {
				return dialViaProxy(ctx, targetProxy, addr)
			}
			return baseDialer.DialContext(ctx, network, addr)
		},
		DisableKeepAlives:     true,
		TLSHandshakeTimeout:   6 * time.Second,
		ResponseHeaderTimeout: 7 * time.Second,
		ForceAttemptHTTP2:     false,
	}
	defer tr.CloseIdleConnections()
	client := &http.Client{Transport: tr, Timeout: timeout}

	var lastErr string
	for _, u := range urls {
		ctx, cancel := context.WithTimeout(context.Background(), timeout)
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
		if err != nil {
			cancel()
			lastErr = err.Error()
			continue
		}
		req.Header.Set("User-Agent", "mwExtendedRoutes-SpeedTest/1.3.10")
		req.Header.Set("Accept-Encoding", "identity")

		t0 := time.Now()
		resp, err := client.Do(req)
		if err != nil {
			cancel()
			lastErr = err.Error()
			continue
		}
		ttfbMs := int(time.Since(t0).Milliseconds())
		if resp.StatusCode < 200 || resp.StatusCode >= 300 {
			resp.Body.Close()
			cancel()
			lastErr = fmt.Sprintf("HTTP %d", resp.StatusCode)
			continue
		}
		tRead := time.Now()
		n, readErr := io.Copy(io.Discard, io.LimitReader(resp.Body, int64(maxBytes)))
		elapsed := time.Since(tRead)
		resp.Body.Close()
		cancel()

		if n < 16384 && readErr != nil {
			lastErr = readErr.Error()
			continue
		}
		if n <= 0 {
			lastErr = "empty payload"
			continue
		}
		elapsedMs := elapsed.Milliseconds()
		if elapsedMs < 1 {
			elapsedMs = 1
		}
		mbps := (float64(n) * 8.0) / (float64(elapsedMs) * 1000.0)
		return marshalSpeed(speedResp{
			OK:        true,
			ProxyUsed: usedName,
			PingMs:    ttfbMs,
			SpeedMbps: mbps,
			Bytes:     n,
			ElapsedMs: elapsedMs,
		})
	}
	if lastErr == "" {
		lastErr = "speed test failed"
	}
	return marshalSpeed(speedResp{OK: false, ProxyUsed: usedName, Error: lastErr})
}

// ProbeWhoAmIJSON определяет выходной IP, страну, город, провайдера (ASN) и DNS-резолвер
// через конкретный outbound ядра mihomo (или напрямую, если proxyName пустой / DIRECT).
func ProbeWhoAmIJSON(proxyName string, timeoutMs int) string {
	type whoAmIResp struct {
		OK          bool   `json:"ok"`
		ProxyUsed   string `json:"proxyUsed,omitempty"`
		IP          string `json:"ip,omitempty"`
		Country     string `json:"country,omitempty"`
		CountryCode string `json:"countryCode,omitempty"`
		City        string `json:"city,omitempty"`
		ISP         string `json:"isp,omitempty"`
		ASN         string `json:"asn,omitempty"`
		DnsIP       string `json:"dnsIp,omitempty"`
		DnsGeo      string `json:"dnsGeo,omitempty"`
		LatencyMs   int    `json:"latencyMs"`
		Error       string `json:"error,omitempty"`
	}
	marshalWho := func(r whoAmIResp) string {
		b, err := json.Marshal(r)
		if err != nil {
			return `{"ok":false,"error":"json marshal failed"}`
		}
		return string(b)
	}

	if timeoutMs <= 0 {
		timeoutMs = 8000
	}
	timeout := time.Duration(timeoutMs) * time.Millisecond

	mu.Lock()
	running := desktopActive || activeTunFd > 0
	mu.Unlock()

	usedName := strings.TrimSpace(proxyName)
	var targetProxy constant.Proxy
	if usedName != "" && running {
		if p, ok := tunnel.Proxies()[usedName]; ok && p != nil {
			targetProxy = p
		} else if !strings.EqualFold(usedName, "DIRECT") {
			return marshalWho(whoAmIResp{OK: false, ProxyUsed: usedName, Error: "proxy not found: " + usedName})
		}
	}
	if usedName == "" {
		usedName = "SYSTEM"
	}

	baseDialer := &net.Dialer{Timeout: 5 * time.Second}
	tr := &http.Transport{
		DialContext: func(ctx context.Context, network, addr string) (net.Conn, error) {
			if targetProxy != nil {
				return dialViaProxy(ctx, targetProxy, addr)
			}
			return baseDialer.DialContext(ctx, network, addr)
		},
		DisableKeepAlives:     true,
		TLSHandshakeTimeout:   5 * time.Second,
		ResponseHeaderTimeout: 6 * time.Second,
		ForceAttemptHTTP2:     false,
	}
	defer tr.CloseIdleConnections()
	client := &http.Client{Transport: tr, Timeout: timeout}

	doJSON := func(u string, perReqTimeout time.Duration) (map[string]any, int, error) {
		ctx, cancel := context.WithTimeout(context.Background(), perReqTimeout)
		defer cancel()
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, u, nil)
		if err != nil {
			return nil, 0, err
		}
		req.Header.Set("User-Agent", "mwExtendedRoutes/1.3.10")
		req.Header.Set("Accept", "application/json")
		t0 := time.Now()
		resp, err := client.Do(req)
		if err != nil {
			return nil, 0, err
		}
		defer resp.Body.Close()
		ms := int(time.Since(t0).Milliseconds())
		if resp.StatusCode < 200 || resp.StatusCode >= 300 {
			return nil, ms, fmt.Errorf("HTTP %d", resp.StatusCode)
		}
		b, err := io.ReadAll(io.LimitReader(resp.Body, 256*1024))
		if err != nil {
			return nil, ms, err
		}
		var m map[string]any
		if err := json.Unmarshal(b, &m); err != nil {
			return nil, ms, err
		}
		return m, ms, nil
	}
	strOf := func(m map[string]any, key string) string {
		if m == nil {
			return ""
		}
		if v, ok := m[key]; ok && v != nil {
			switch tv := v.(type) {
			case string:
				return strings.TrimSpace(tv)
			case float64:
				return strconv.FormatInt(int64(tv), 10)
			}
		}
		return ""
	}

	res := whoAmIResp{ProxyUsed: usedName}
	var lastErr string

	// 1. ipwho.is (подробные IP/страна/город/ISP/ASN)
	if m, ms, err := doJSON("https://ipwho.is/", 5*time.Second); err == nil && strOf(m, "ip") != "" {
		res.OK = true
		res.IP = strOf(m, "ip")
		res.Country = strOf(m, "country")
		res.CountryCode = strOf(m, "country_code")
		res.City = strOf(m, "city")
		res.LatencyMs = ms
		if connMap, ok := m["connection"].(map[string]any); ok {
			res.ISP = strOf(connMap, "isp")
			if res.ISP == "" {
				res.ISP = strOf(connMap, "org")
			}
			asn := strOf(connMap, "asn")
			if asn != "" {
				res.ASN = "AS" + strings.TrimPrefix(asn, "AS")
			}
		}
	} else {
		if err != nil {
			lastErr = err.Error()
		}
		// 2. Резерв: ipinfo.io/json
		if m2, ms2, err2 := doJSON("https://ipinfo.io/json", 5*time.Second); err2 == nil && strOf(m2, "ip") != "" {
			res.OK = true
			res.IP = strOf(m2, "ip")
			res.CountryCode = strOf(m2, "country")
			res.Country = res.CountryCode
			res.City = strOf(m2, "city")
			res.ISP = strOf(m2, "org")
			res.LatencyMs = ms2
		} else {
			if err2 != nil {
				lastErr = err2.Error()
			}
			// 3. Минимальный резерв: api.ipify.org
			if m3, ms3, err3 := doJSON("https://api.ipify.org?format=json", 4*time.Second); err3 == nil && strOf(m3, "ip") != "" {
				res.OK = true
				res.IP = strOf(m3, "ip")
				res.LatencyMs = ms3
			} else if err3 != nil {
				lastErr = err3.Error()
			}
		}
	}

	if !res.OK {
		res.Error = lastErr
		if res.Error == "" {
			res.Error = "не удалось определить IP"
		}
		return marshalWho(res)
	}

	// Best-effort проверка DNS-резолвера (не блокирует основной результат)
	if dnsMap, _, derr := doJSON("http://edns.ip-api.com/json", 3500*time.Millisecond); derr == nil && dnsMap != nil {
		if dnsObj, ok := dnsMap["dns"].(map[string]any); ok {
			res.DnsIP = strOf(dnsObj, "ip")
			res.DnsGeo = strOf(dnsObj, "geo")
		}
	}

	return marshalWho(res)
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
		"\ntun:\n  enable: true\n  stack: gvisor\n  endpoint-independent-nat: true\n  auto-route: false\n  auto-redirect: false\n  auto-detect-interface: false\n  strict-route: false\n  mtu: 9000\n  file-descriptor: %d\n  dns-hijack:\n    - any:53\n    - tcp://any:53\n",
		tunFd,
	)
	return strings.Join(out, "\n") + tunBlock
}
