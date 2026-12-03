package uid_finder

import (
	"sync"
	"sync/atomic"

	"github.com/metacubex/mihomo/component/process"
	"github.com/metacubex/mihomo/constant"
)

type ResolverFunc func(proto int, srcIP string, srcPort int, dstIP string, dstPort int) string

var (
	installOnce sync.Once
	resolver    atomic.Value
)

// Install регистрирует DefaultPackageNameResolver один раз, без сброса в nil.
func Install(fn ResolverFunc) {
	resolver.Store(fn)
	installOnce.Do(func() {
		process.DefaultPackageNameResolver = func(metadata *constant.Metadata) (string, error) {
			if metadata == nil {
				return "", nil
			}
			fn, ok := resolver.Load().(ResolverFunc)
			if !ok || fn == nil {
				return "", nil
			}
			proto := 6 // IPPROTO_TCP
			if metadata.NetWork == constant.UDP {
				proto = 17 // IPPROTO_UDP
			}
			srcIP := ""
			if metadata.SrcIP.IsValid() {
				srcIP = metadata.SrcIP.Unmap().String()
			}
			dstIP := ""
			if metadata.DstIP.IsValid() {
				dstIP = metadata.DstIP.Unmap().String()
			}
			if srcIP == "" || dstIP == "" {
				return "", nil
			}
			pkg := fn(proto, srcIP, int(metadata.SrcPort), dstIP, int(metadata.DstPort))
			return pkg, nil
		}
	})
}
