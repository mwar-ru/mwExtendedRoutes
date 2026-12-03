package uid_finder

import (
	"net"
	"net/netip"
	"strconv"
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

func extractAddrPort(raw net.Addr, fallbackIP netip.Addr, fallbackPort uint16) (string, int) {
	if raw != nil {
		if host, portStr, err := net.SplitHostPort(raw.String()); err == nil {
			if addr, parseErr := netip.ParseAddr(host); parseErr == nil {
				if p, portErr := strconv.Atoi(portStr); portErr == nil && p > 0 {
					return addr.Unmap().String(), p
				}
			}
		}
	}
	if fallbackIP.IsValid() {
		return fallbackIP.Unmap().String(), int(fallbackPort)
	}
	return "", int(fallbackPort)
}

// Install регистрирует DefaultPackageNameResolver один раз, без сброса в nil.
// Приоритетно использует RawDstAddr/RawSrcAddr (оригинальный fake-ip сокета Android 198.18.x.y),
// с фолбэком на DstIP/SrcIP, чтобы PROCESS-NAME работал для TCP и UDP в режиме fake-ip.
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

			srcIP, srcPort := extractAddrPort(metadata.RawSrcAddr, metadata.SrcIP, metadata.SrcPort)
			dstIP, dstPort := extractAddrPort(metadata.RawDstAddr, metadata.DstIP, metadata.DstPort)

			if srcIP != "" && dstIP != "" {
				if pkg := fn(proto, srcIP, srcPort, dstIP, dstPort); pkg != "" {
					return pkg, nil
				}
			}

			// Фолбэк на реальный DstIP/SrcIP, если RawDstAddr отличался от сокета
			if metadata.SrcIP.IsValid() && metadata.DstIP.IsValid() {
				fbSrcIP := metadata.SrcIP.Unmap().String()
				fbDstIP := metadata.DstIP.Unmap().String()
				fbSrcPort := int(metadata.SrcPort)
				fbDstPort := int(metadata.DstPort)
				if fbSrcIP != srcIP || fbDstIP != dstIP || fbSrcPort != srcPort || fbDstPort != dstPort {
					if pkg := fn(proto, fbSrcIP, fbSrcPort, fbDstIP, fbDstPort); pkg != "" {
						return pkg, nil
					}
				}
			}
			return "", nil
		}
	})
}
