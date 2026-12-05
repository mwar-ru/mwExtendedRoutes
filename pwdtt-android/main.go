package main

import (
	"bufio"
	"context"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"flag"
	"fmt"
	"io"
	"net"
	"net/netip"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
	core "wg-turn-client"
)

type tunnelHolder struct {
	mu        sync.Mutex
	wgDev     *device.Device
	tnet      atomic.Pointer[netstack.Net]
	readyCh   chan struct{}
	readyOnce sync.Once
}

func newTunnelHolder() *tunnelHolder {
	return &tunnelHolder{
		readyCh: make(chan struct{}),
	}
}

func (h *tunnelHolder) applyWGConfig(rawConf string, logPrefix string) error {
	localAddrs, dnsAddrs, mtu, uapiConf, err := parseWGConfigForNetstack(rawConf)
	if err != nil {
		return err
	}

	tunDev, tnet, err := netstack.CreateNetTUN(localAddrs, dnsAddrs, mtu)
	if err != nil {
		return fmt.Errorf("CreateNetTUN: %w", err)
	}

	wgDev := device.NewDevice(tunDev, conn.NewDefaultBind(), device.NewLogger(device.LogLevelError, "[WG] "))
	if err := wgDev.IpcSet(uapiConf); err != nil {
		wgDev.Close()
		return fmt.Errorf("wg IpcSet: %w", err)
	}
	if err := wgDev.Up(); err != nil {
		wgDev.Close()
		return fmt.Errorf("wg Up: %w", err)
	}

	h.mu.Lock()
	old := h.wgDev
	h.wgDev = wgDev
	h.tnet.Store(tnet)
	h.readyOnce.Do(func() { close(h.readyCh) })
	h.mu.Unlock()

	if old != nil {
		old.Close()
	}

	fmt.Printf("%s [READY] WireGuard netstack активен (IP=%v, MTU=%d)\n", logPrefix, localAddrs, mtu)
	return nil
}

func (h *tunnelHolder) waitNet(ctx context.Context, timeout time.Duration) (*netstack.Net, error) {
	if n := h.tnet.Load(); n != nil {
		return n, nil
	}
	timer := time.NewTimer(timeout)
	defer timer.Stop()
	select {
	case <-h.readyCh:
		if n := h.tnet.Load(); n != nil {
			return n, nil
		}
		return nil, fmt.Errorf("wireguard netstack unavailable")
	case <-timer.C:
		return nil, fmt.Errorf("timeout waiting for PWDTT WireGuard tunnel")
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}

func (h *tunnelHolder) close() {
	h.mu.Lock()
	old := h.wgDev
	h.wgDev = nil
	h.tnet.Store(nil)
	h.mu.Unlock()
	if old != nil {
		old.Close()
	}
}

func parseWGConfigForNetstack(conf string) (localAddrs []netip.Addr, dnsAddrs []netip.Addr, mtu int, uapi string, err error) {
	mtu = 1280
	var sb strings.Builder
	scanner := bufio.NewScanner(strings.NewReader(conf))
	for scanner.Scan() {
		trimmed := strings.TrimSpace(scanner.Text())
		if trimmed == "" || strings.HasPrefix(trimmed, "#") {
			continue
		}
		if trimmed == "[Interface]" || trimmed == "[Peer]" {
			continue
		}
		parts := strings.SplitN(trimmed, "=", 2)
		if len(parts) != 2 {
			continue
		}
		key := strings.ToLower(strings.TrimSpace(parts[0]))
		val := strings.TrimSpace(parts[1])
		switch key {
		case "address":
			for _, item := range strings.Split(val, ",") {
				ipStr := strings.TrimSpace(item)
				if idx := strings.IndexByte(ipStr, '/'); idx >= 0 {
					ipStr = ipStr[:idx]
				}
				if addr, parseErr := netip.ParseAddr(ipStr); parseErr == nil {
					localAddrs = append(localAddrs, addr)
				}
			}
		case "dns":
			for _, item := range strings.Split(val, ",") {
				ipStr := strings.TrimSpace(item)
				if addr, parseErr := netip.ParseAddr(ipStr); parseErr == nil {
					dnsAddrs = append(dnsAddrs, addr)
				}
			}
		case "mtu":
			if parsed, convErr := strconv.Atoi(val); convErr == nil && parsed >= 576 && parsed <= 9000 {
				mtu = parsed
			}
		case "privatekey":
			sb.WriteString("private_key=" + b64ToHex(val) + "\n")
		case "publickey":
			sb.WriteString("public_key=" + b64ToHex(val) + "\n")
		case "presharedkey":
			sb.WriteString("preshared_key=" + b64ToHex(val) + "\n")
		case "endpoint":
			sb.WriteString("endpoint=" + val + "\n")
		case "allowedips":
			for _, cidr := range strings.Split(val, ",") {
				if c := strings.TrimSpace(cidr); c != "" {
					sb.WriteString("allowed_ip=" + c + "\n")
				}
			}
		case "persistentkeepalive":
			sb.WriteString("persistent_keepalive_interval=" + val + "\n")
		}
	}
	if len(localAddrs) == 0 {
		return nil, nil, 0, "", fmt.Errorf("Address not found in wg_config")
	}
	if len(dnsAddrs) == 0 {
		dnsAddrs = []netip.Addr{
			netip.MustParseAddr("1.1.1.1"),
			netip.MustParseAddr("8.8.8.8"),
		}
	}
	return localAddrs, dnsAddrs, mtu, sb.String(), nil
}

func b64ToHex(b64 string) string {
	raw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(b64))
	if err != nil {
		return strings.TrimSpace(b64)
	}
	return hex.EncodeToString(raw)
}

// ═══════════════════════════════════════════════════
// RFC 1928 SOCKS5 SERVER (TCP CONNECT + UDP ASSOCIATE)
// ═══════════════════════════════════════════════════

func serveSocks5(ctx context.Context, ln net.Listener, holder *tunnelHolder, logPrefix string) {
	for {
		c, err := ln.Accept()
		if err != nil {
			if ctx.Err() != nil {
				return
			}
			continue
		}
		go handleSocks5Conn(ctx, c, holder, logPrefix)
	}
}

func handleSocks5Conn(ctx context.Context, c net.Conn, holder *tunnelHolder, logPrefix string) {
	defer c.Close()
	_ = c.SetDeadline(time.Now().Add(20 * time.Second))

	hdr := make([]byte, 2)
	if _, err := io.ReadFull(c, hdr); err != nil || hdr[0] != 0x05 {
		return
	}
	methods := make([]byte, int(hdr[1]))
	if _, err := io.ReadFull(c, methods); err != nil {
		return
	}
	if _, err := c.Write([]byte{0x05, 0x00}); err != nil {
		return
	}

	req := make([]byte, 4)
	if _, err := io.ReadFull(c, req); err != nil || req[0] != 0x05 {
		return
	}
	cmd := req[1]
	atyp := req[3]

	host, port, err := readSocksAddr(c, atyp)
	if err != nil {
		_, _ = c.Write([]byte{0x05, 0x08, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return
	}
	_ = c.SetDeadline(time.Time{})

	switch cmd {
	case 0x01: // CONNECT
		tnet, err := holder.waitNet(ctx, 25*time.Second)
		if err != nil {
			_, _ = c.Write([]byte{0x05, 0x04, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
			return
		}
		dialCtx, dialCancel := context.WithTimeout(ctx, 15*time.Second)
		target := net.JoinHostPort(host, strconv.Itoa(int(port)))
		remote, err := tnet.DialContext(dialCtx, "tcp", target)
		dialCancel()
		if err != nil {
			_, _ = c.Write([]byte{0x05, 0x05, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
			return
		}
		defer remote.Close()

		if _, err := c.Write([]byte{0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0}); err != nil {
			return
		}
		done := make(chan struct{}, 2)
		go func() {
			_, _ = io.Copy(remote, c)
			done <- struct{}{}
		}()
		go func() {
			_, _ = io.Copy(c, remote)
			done <- struct{}{}
		}()
		select {
		case <-done:
		case <-ctx.Done():
		}

	case 0x03: // UDP ASSOCIATE
		handleSocks5UDP(ctx, c, holder, logPrefix)

	default:
		_, _ = c.Write([]byte{0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
	}
}

func readSocksAddr(r io.Reader, atyp byte) (string, uint16, error) {
	var host string
	switch atyp {
	case 0x01:
		buf := make([]byte, 4)
		if _, err := io.ReadFull(r, buf); err != nil {
			return "", 0, err
		}
		host = net.IP(buf).String()
	case 0x03:
		lb := make([]byte, 1)
		if _, err := io.ReadFull(r, lb); err != nil {
			return "", 0, err
		}
		db := make([]byte, int(lb[0]))
		if _, err := io.ReadFull(r, db); err != nil {
			return "", 0, err
		}
		host = string(db)
	case 0x04:
		buf := make([]byte, 16)
		if _, err := io.ReadFull(r, buf); err != nil {
			return "", 0, err
		}
		host = net.IP(buf).String()
	default:
		return "", 0, fmt.Errorf("unsupported atyp %d", atyp)
	}
	pb := make([]byte, 2)
	if _, err := io.ReadFull(r, pb); err != nil {
		return "", 0, err
	}
	return host, binary.BigEndian.Uint16(pb), nil
}

func handleSocks5UDP(ctx context.Context, tcpConn net.Conn, holder *tunnelHolder, logPrefix string) {
	udpLn, err := net.ListenUDP("udp4", &net.UDPAddr{IP: net.IPv4(127, 0, 0, 1), Port: 0})
	if err != nil {
		_, _ = tcpConn.Write([]byte{0x05, 0x01, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return
	}
	defer udpLn.Close()

	bindAddr := udpLn.LocalAddr().(*net.UDPAddr)
	reply := []byte{0x05, 0x00, 0x00, 0x01, 127, 0, 0, 1, byte(bindAddr.Port >> 8), byte(bindAddr.Port)}
	if _, err := tcpConn.Write(reply); err != nil {
		return
	}

	udpCtx, udpCancel := context.WithCancel(ctx)
	defer udpCancel()

	go func() {
		defer udpCancel()
		defer udpLn.Close()
		buf := make([]byte, 32)
		for {
			if _, err := tcpConn.Read(buf); err != nil {
				return
			}
		}
	}()

	type udpPeer struct {
		conn     net.Conn
		lastUsed atomic.Int64
	}
	var peersMu sync.Mutex
	peers := make(map[string]*udpPeer)
	defer func() {
		peersMu.Lock()
		for _, p := range peers {
			_ = p.conn.Close()
		}
		peersMu.Unlock()
	}()

	var clientAddr atomic.Pointer[net.UDPAddr]
	buf := make([]byte, 65535)
	for {
		n, src, err := udpLn.ReadFromUDP(buf)
		if err != nil {
			return
		}
		if n < 10 || buf[2] != 0x00 {
			continue
		}
		clientAddr.Store(src)
		dstHost, dstPort, hdrLen, parseErr := parseSocksUDPPacket(buf[:n])
		if parseErr != nil {
			continue
		}
		payload := buf[hdrLen:n]

		tnet, err := holder.waitNet(udpCtx, 10*time.Second)
		if err != nil {
			continue
		}

		dstKey := net.JoinHostPort(dstHost, strconv.Itoa(int(dstPort)))
		peersMu.Lock()
		peer := peers[dstKey]
		peersMu.Unlock()

		if peer == nil {
			dialTarget := dstKey
			if net.ParseIP(dstHost) == nil {
				resolveCtx, rc := context.WithTimeout(udpCtx, 4*time.Second)
				ips, rerr := tnet.LookupContextHost(resolveCtx, dstHost)
				rc()
				if rerr != nil || len(ips) == 0 {
					continue
				}
				dialTarget = net.JoinHostPort(ips[0], strconv.Itoa(int(dstPort)))
			}
			dialCtx, dc := context.WithTimeout(udpCtx, 5*time.Second)
			rcConn, derr := tnet.DialContext(dialCtx, "udp", dialTarget)
			dc()
			if derr != nil {
				continue
			}
			peer = &udpPeer{conn: rcConn}
			peer.lastUsed.Store(time.Now().Unix())
			peersMu.Lock()
			if existing, exists := peers[dstKey]; exists {
				_ = rcConn.Close()
				peer = existing
			} else {
				peers[dstKey] = peer
				go func(key string, p *udpPeer, origHost string, origPort uint16) {
					defer func() {
						peersMu.Lock()
						delete(peers, key)
						peersMu.Unlock()
						_ = p.conn.Close()
					}()
					rbuf := make([]byte, 65535)
					for {
						_ = p.conn.SetReadDeadline(time.Now().Add(90 * time.Second))
						rn, rerr := p.conn.Read(rbuf)
						if rerr != nil {
							return
						}
						p.lastUsed.Store(time.Now().Unix())
						dstClient := clientAddr.Load()
						if dstClient == nil {
							continue
						}
						pkt := buildSocksUDPPacket(origHost, origPort, rbuf[:rn])
						_, _ = udpLn.WriteToUDP(pkt, dstClient)
					}
				}(dstKey, peer, dstHost, dstPort)
			}
			peersMu.Unlock()
		}

		peer.lastUsed.Store(time.Now().Unix())
		if _, werr := peer.conn.Write(payload); werr != nil {
			_ = logPrefix
		}
	}
}

func parseSocksUDPPacket(pkt []byte) (string, uint16, int, error) {
	if len(pkt) < 7 {
		return "", 0, 0, fmt.Errorf("short udp packet")
	}
	atyp := pkt[3]
	pos := 4
	var host string
	switch atyp {
	case 0x01:
		if len(pkt) < pos+4+2 {
			return "", 0, 0, fmt.Errorf("short ipv4")
		}
		host = net.IP(pkt[pos : pos+4]).String()
		pos += 4
	case 0x03:
		if len(pkt) < pos+1 {
			return "", 0, 0, fmt.Errorf("short domain len")
		}
		dlen := int(pkt[pos])
		pos++
		if len(pkt) < pos+dlen+2 {
			return "", 0, 0, fmt.Errorf("short domain")
		}
		host = string(pkt[pos : pos+dlen])
		pos += dlen
	case 0x04:
		if len(pkt) < pos+16+2 {
			return "", 0, 0, fmt.Errorf("short ipv6")
		}
		host = net.IP(pkt[pos : pos+16]).String()
		pos += 16
	default:
		return "", 0, 0, fmt.Errorf("bad atyp %d", atyp)
	}
	port := binary.BigEndian.Uint16(pkt[pos : pos+2])
	pos += 2
	return host, port, pos, nil
}

func buildSocksUDPPacket(host string, port uint16, payload []byte) []byte {
	ip := net.ParseIP(host)
	var out []byte
	if ip4 := ip.To4(); ip4 != nil {
		out = make([]byte, 0, 10+len(payload))
		out = append(out, 0, 0, 0, 0x01)
		out = append(out, ip4...)
	} else if ip != nil && len(ip) == net.IPv6len {
		out = make([]byte, 0, 22+len(payload))
		out = append(out, 0, 0, 0, 0x04)
		out = append(out, ip...)
	} else {
		if len(host) > 255 {
			host = host[:255]
		}
		out = make([]byte, 0, 7+len(host)+len(payload))
		out = append(out, 0, 0, 0, 0x03, byte(len(host)))
		out = append(out, host...)
	}
	out = append(out, byte(port>>8), byte(port))
	out = append(out, payload...)
	return out
}

func main() {
	peerAddr := flag.String("peer", "", "WDTT server IP:DTLS_PORT")
	password := flag.String("password", "", "WDTT server password")
	hashesCSV := flag.String("hashes", "", "Comma-separated VK call hashes")
	socksAddr := flag.String("socks", "127.0.0.1:10808", "Local SOCKS5 listen address")
	deviceID := flag.String("device-id", "android-mwextendedroutes", "Persistent device ID")
	workers := flag.Int("workers", 18, "Number of TURN workers (9..108)")
	obfsMode := flag.String("obfs", "audio", "Obfuscation profile: audio or video")
	turnTCP := flag.Bool("turn-tcp", false, "Use TCP transport for TURN")
	name := flag.String("name", "PWDTT", "Profile name for logs")
	flag.Parse()

	logPrefix := "[" + strings.TrimSpace(*name) + "]"

	var hashes []string
	for _, raw := range strings.Split(*hashesCSV, ",") {
		h := strings.TrimSpace(raw)
		if h != "" {
			hashes = append(hashes, h)
		}
	}
	if strings.TrimSpace(*peerAddr) == "" || strings.TrimSpace(*password) == "" || len(hashes) == 0 {
		fmt.Fprintf(os.Stderr, "%s [ERROR] Не заданы обязательные параметры (-peer, -password, -hashes)\n", logPrefix)
		os.Exit(2)
	}

	ctx, stopSignals := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stopSignals()

	socksLn, err := net.Listen("tcp", *socksAddr)
	if err != nil {
		fmt.Fprintf(os.Stderr, "%s [ERROR] Не удалось открыть SOCKS5 %s: %v\n", logPrefix, *socksAddr, err)
		os.Exit(1)
	}
	defer socksLn.Close()
	fmt.Printf("%s [INFO] SOCKS5 слушает %s (TCP + UDP ASSOCIATE), подключение к %s...\n", logPrefix, *socksAddr, *peerAddr)

	holder := newTunnelHolder()
	defer holder.close()

	go serveSocks5(ctx, socksLn, holder, logPrefix)

	cfg := core.Config{
		PeerAddr:    strings.TrimSpace(*peerAddr),
		Password:    strings.TrimSpace(*password),
		Hashes:      hashes,
		DeviceID:    strings.TrimSpace(*deviceID),
		Workers:     *workers,
		Listen:      "127.0.0.1:0",
		CaptchaMode: "auto",
		ObfsMode:    strings.TrimSpace(*obfsMode),
		Fingerprint: "android",
		TurnTCP:     *turnTCP,
	}

	pwdttCore := core.New(cfg)
	events, err := pwdttCore.Start()
	if err != nil {
		fmt.Fprintf(os.Stderr, "%s [ERROR] Ошибка запуска ядра PWDTT: %v\n", logPrefix, err)
		os.Exit(1)
	}

	go func() {
		<-ctx.Done()
		pwdttCore.Stop()
		_ = socksLn.Close()
	}()

	for ev := range events {
		switch ev.Type {
		case core.EventState:
			fmt.Printf("%s [STATE] %s\n", logPrefix, ev.Status)
		case core.EventLog:
			if ev.Level != "SKIP" {
				fmt.Printf("%s [%s] %s\n", logPrefix, ev.Level, ev.Message)
			}
		case core.EventError:
			fmt.Printf("%s [ERROR] %s\n", logPrefix, ev.Message)
		case core.EventEvent:
			switch ev.Name {
			case "wg_config":
				fmt.Printf("%s [INFO] Получен конфиг WireGuard от сервера, запуск netstack...\n", logPrefix)
				if applyErr := holder.applyWGConfig(ev.Data, logPrefix); applyErr != nil {
					fmt.Printf("%s [ERROR] Ошибка запуска WireGuard netstack: %v\n", logPrefix, applyErr)
				}
			case "ready":
				fmt.Printf("%s [INFO] Туннель VK TURN готов к передаче данных\n", logPrefix)
			case "captcha_required":
				fmt.Printf("%s [WARN] VK запросил капчу (попробуйте другой VK-хеш звонка)\n", logPrefix)
			}
		}
	}
	fmt.Printf("%s [INFO] Процесс PWDTT завершён\n", logPrefix)
}
