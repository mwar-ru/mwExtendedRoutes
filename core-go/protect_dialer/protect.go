package protect_dialer

import (
	"errors"
	"sync"
	"sync/atomic"
	"syscall"

	"github.com/metacubex/mihomo/component/dialer"
)

type ProtectFunc func(fd int) bool

var (
	installOnce   sync.Once
	activeProtect atomic.Value
)

// Install подключает dialer.DefaultSocketHook один раз на всё время жизни процесса.
func Install(fn ProtectFunc) {
	activeProtect.Store(fn)
	installOnce.Do(func() {
		dialer.DefaultSocketHook = func(network, address string, conn syscall.RawConn) error {
			var protectErr error
			ctrlErr := conn.Control(func(fd uintptr) {
				if !Protect(int(fd)) {
					protectErr = errors.New("VpnService.protect(fd) returned false")
				}
			})
			if ctrlErr != nil {
				return ctrlErr
			}
			return protectErr
		}
	})
}

func Protect(fd int) bool {
	fn, ok := activeProtect.Load().(ProtectFunc)
	if !ok || fn == nil {
		return true
	}
	return fn(fd)
}
