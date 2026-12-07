//go:build !windows

package mihomo_embed

import "syscall"

func closeTunFd(fd int) {
	if fd > 0 {
		_ = syscall.Close(fd)
	}
}
