package tgws_embed

import (
	"bufio"
	"crypto/aes"
	"crypto/cipher"
	"crypto/rand"
	"crypto/sha1"
	"crypto/tls"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"mwextendedroutes/protect_dialer"
)

const RecommendedVersion = "1.12.0"

var defaultDcIpMap = map[int]string{
	1: "149.154.175.50",
	2: "149.154.167.220",
	3: "149.154.175.100",
	4: "149.154.167.220",
	5: "91.108.56.100",
}

var telegramCidrs []*net.IPNet

func init() {
	rawCidrs := []string{
		"149.154.160.0/20",
		"91.108.4.0/22",
		"91.108.8.0/22",
		"91.108.12.0/22",
		"91.108.16.0/22",
		"91.108.20.0/22",
		"91.108.56.0/22",
		"95.161.64.0/20",
		"185.76.151.0/24",
	}
	for _, c := range rawCidrs {
		if _, ipNet, err := net.ParseCIDR(c); err == nil {
			telegramCidrs = append(telegramCidrs, ipNet)
		}
	}
}

type LogFunc func(level, message string)

var (
	mu          sync.Mutex
	listener    net.Listener
	running     atomic.Bool
	activeAddr  string
	activeDcIps map[int]string
	verboseFlag atomic.Bool
	logFn       atomic.Value
	wsConns     atomic.Int64
	tcpConns    atomic.Int64
)

func SetLogger(fn LogFunc) {
	if fn != nil {
		logFn.Store(fn)
	}
}

func emitLog(level, msg string) {
	if fn, ok := logFn.Load().(LogFunc); ok && fn != nil {
		fn(level, msg)
	}
}

func VersionString() string {
	return "tg-ws-proxy " + RecommendedVersion + " (embedded Go)"
}

func IsRunning() bool {
	return running.Load()
}

func StatusSummary() string {
	if !running.Load() {
		return "Остановлен"
	}
	mu.Lock()
	addr := activeAddr
	mu.Unlock()
	return fmt.Sprintf("Активен %s (v%s · WSS:%d TCP:%d)", addr, RecommendedVersion, wsConns.Load(), tcpConns.Load())
}

func parseDcIpOverrides(csv string) map[int]string {
	out := make(map[int]string, len(defaultDcIpMap))
	for k, v := range defaultDcIpMap {
		out[k] = v
	}
	fields := strings.FieldsFunc(csv, func(r rune) bool {
		return r == ',' || r == ';' || r == '\n' || r == '\r' || r == ' '
	})
	for _, f := range fields {
		parts := strings.SplitN(strings.TrimSpace(f), ":", 2)
		if len(parts) != 2 {
			continue
		}
		dc, err := strconv.Atoi(strings.TrimSpace(parts[0]))
		ip := strings.TrimSpace(parts[1])
		if err == nil && dc >= 1 && dc <= 5 && net.ParseIP(ip) != nil {
			out[dc] = ip
		}
	}
	return out
}

// Start запускает встроенный локальный SOCKS5-сервер tg-ws-proxy.
func Start(listenAddr string, dcIpsCsv string, verbose bool) error {
	mu.Lock()
	defer mu.Unlock()

	if listener != nil {
		_ = listener.Close()
		listener = nil
		running.Store(false)
	}

	addr := strings.TrimSpace(listenAddr)
	if addr == "" {
		addr = "127.0.0.1:10810"
	}
	ln, err := net.Listen("tcp", addr)
	if err != nil {
		return fmt.Errorf("tg-ws-proxy listen %s: %w", addr, err)
	}

	listener = ln
	activeAddr = addr
	activeDcIps = parseDcIpOverrides(dcIpsCsv)
	verboseFlag.Store(verbose)
	running.Store(true)
	wsConns.Store(0)
	tcpConns.Store(0)

	emitLog("INFO", fmt.Sprintf("TG-WS-Proxy v%s запущен на %s", RecommendedVersion, addr))

	go acceptLoop(ln, activeDcIps)
	return nil
}

// Stop останавливает встроенный SOCKS5-сервер tg-ws-proxy.
func Stop() {
	mu.Lock()
	ln := listener
	listener = nil
	running.Store(false)
	mu.Unlock()

	if ln != nil {
		_ = ln.Close()
		emitLog("INFO", "TG-WS-Proxy остановлен")
	}
}

func acceptLoop(ln net.Listener, dcMap map[int]string) {
	for {
		conn, err := ln.Accept()
		if err != nil {
			if !running.Load() {
				return
			}
			continue
		}
		go handleClient(conn, dcMap)
	}
}

func protectedDialer(timeout time.Duration) *net.Dialer {
	return &net.Dialer{
		Timeout:   timeout,
		KeepAlive: 30 * time.Second,
		Control: func(network, address string, c syscall.RawConn) error {
			var pErr error
			err := c.Control(func(fd uintptr) {
				if !protect_dialer.Protect(int(fd)) {
					pErr = errors.New("socket protect failed")
				}
			})
			if err != nil {
				return err
			}
			return pErr
		},
	}
}

func isTelegramIP(host string) bool {
	ip := net.ParseIP(host)
	if ip == nil {
		return false
	}
	for _, n := range telegramCidrs {
		if n.Contains(ip) {
			return true
		}
	}
	return false
}

func guessDcByIP(host string) int {
	ip := net.ParseIP(host).To4()
	if ip == nil {
		return 0
	}
	switch {
	case ip[0] == 149 && ip[1] == 154 && ip[2] == 175 && ip[3] < 60:
		return 1
	case ip[0] == 149 && ip[1] == 154 && ip[2] >= 164 && ip[2] <= 167:
		return 2
	case ip[0] == 149 && ip[1] == 154 && ip[2] == 175:
		return 3
	case ip[0] == 149 && ip[1] == 154 && ip[2] >= 164 && ip[2] <= 171:
		return 4
	case ip[0] == 91 && ip[1] == 108 && ip[2] >= 56 && ip[2] <= 59:
		return 5
	case ip[0] == 91 && ip[1] == 108 && ip[2] >= 4 && ip[2] <= 7:
		return 4
	case ip[0] == 91 && ip[1] == 108 && ip[2] >= 8 && ip[2] <= 15:
		return 2
	default:
		return 0
	}
}

func handleClient(client net.Conn, dcMap map[int]string) {
	defer client.Close()
	_ = client.SetDeadline(time.Now().Add(15 * time.Second))

	targetHost, targetPort, err := socks5Handshake(client)
	if err != nil {
		return
	}

	_ = client.SetDeadline(time.Time{})

	// Если цель — не Telegram IP, сразу пробрасываем напрямую (TCP passthrough)
	if !isTelegramIP(targetHost) {
		bridgeDirectTCP(client, net.JoinHostPort(targetHost, strconv.Itoa(targetPort)), nil)
		return
	}

	// Читаем первые 64 байта для инспекции MTProto obfuscated2
	initBuf := make([]byte, 64)
	_ = client.SetReadDeadline(time.Now().Add(4 * time.Second))
	n, readErr := io.ReadFull(client, initBuf)
	_ = client.SetReadDeadline(time.Time{})
	if readErr != nil || n < 64 {
		if n > 0 {
			bridgeDirectTCP(client, net.JoinHostPort(targetHost, strconv.Itoa(targetPort)), initBuf[:n])
		}
		return
	}

	dc, isMedia, ok := extractMtprotoDC(initBuf)
	if !ok || dc < 1 || dc > 5 {
		dc = guessDcByIP(targetHost)
	}
	if dc < 1 || dc > 5 {
		bridgeDirectTCP(client, net.JoinHostPort(targetHost, strconv.Itoa(targetPort)), initBuf)
		return
	}

	dcIP := dcMap[dc]
	if dcIP == "" {
		dcIP = targetHost
	}

	ws, err := dialTelegramWSS(dc, isMedia, dcIP)
	if err != nil {
		if verboseFlag.Load() {
			emitLog("WARN", fmt.Sprintf("TG-WS DC%d fallback TCP (%s): %v", dc, targetHost, err))
		}
		bridgeDirectTCP(client, net.JoinHostPort(targetHost, strconv.Itoa(targetPort)), initBuf)
		return
	}
	defer ws.Close()

	wsConns.Add(1)
	defer wsConns.Add(-1)

	if verboseFlag.Load() {
		suffix := ""
		if isMedia {
			suffix = "-1"
		}
		emitLog("INFO", fmt.Sprintf("TG-WS DC%d -> wss://kws%d%s.web.telegram.org/apiws via %s", dc, dc, suffix, dcIP))
	}

	if err := ws.WriteBinary(initBuf); err != nil {
		return
	}

	done := make(chan struct{}, 2)
	go func() {
		buf := make([]byte, 32*1024)
		for {
			nr, rErr := client.Read(buf)
			if nr > 0 {
				if wErr := ws.WriteBinary(buf[:nr]); wErr != nil {
					break
				}
			}
			if rErr != nil {
				break
			}
		}
		done <- struct{}{}
	}()

	go func() {
		for {
			payload, rErr := ws.ReadMessage()
			if len(payload) > 0 {
				if _, wErr := client.Write(payload); wErr != nil {
					break
				}
			}
			if rErr != nil {
				break
			}
		}
		done <- struct{}{}
	}()

	<-done
}

func extractMtprotoDC(init64 []byte) (int, bool, bool) {
	if len(init64) < 64 {
		return 0, false, false
	}
	// Отбрасываем очевидный HTTP/TLS
	if init64[0] == 0x16 && init64[1] == 0x03 {
		return 0, false, false
	}
	block, err := aes.NewCipher(init64[8:40])
	if err != nil {
		return 0, false, false
	}
	stream := cipher.NewCTR(block, init64[40:56])
	decrypted := make([]byte, 64)
	stream.XORKeyStream(decrypted, init64)

	tag := binary.LittleEndian.Uint32(decrypted[56:60])
	if tag != 0xeeeeeeee && tag != 0xdddddddd && tag != 0xefefefef {
		return 0, false, false
	}
	rawDc := int(int16(binary.LittleEndian.Uint16(decrypted[60:62])))
	isMedia := false
	if rawDc < 0 {
		isMedia = true
		rawDc = -rawDc
	}
	if rawDc >= 1 && rawDc <= 5 {
		return rawDc, isMedia, true
	}
	return 0, false, false
}

func bridgeDirectTCP(client net.Conn, targetAddr string, prefix []byte) {
	d := protectedDialer(8 * time.Second)
	up, err := d.Dial("tcp", targetAddr)
	if err != nil {
		return
	}
	defer up.Close()

	tcpConns.Add(1)
	defer tcpConns.Add(-1)

	if len(prefix) > 0 {
		if _, err := up.Write(prefix); err != nil {
			return
		}
	}

	done := make(chan struct{}, 2)
	go func() {
		_, _ = io.Copy(up, client)
		done <- struct{}{}
	}()
	go func() {
		_, _ = io.Copy(client, up)
		done <- struct{}{}
	}()
	<-done
}

func socks5Handshake(conn net.Conn) (string, int, error) {
	hdr := make([]byte, 2)
	if _, err := io.ReadFull(conn, hdr); err != nil {
		return "", 0, err
	}
	if hdr[0] != 0x05 {
		return "", 0, errors.New("not socks5")
	}
	nMethods := int(hdr[1])
	methods := make([]byte, nMethods)
	if _, err := io.ReadFull(conn, methods); err != nil {
		return "", 0, err
	}
	if _, err := conn.Write([]byte{0x05, 0x00}); err != nil {
		return "", 0, err
	}

	req := make([]byte, 4)
	if _, err := io.ReadFull(conn, req); err != nil {
		return "", 0, err
	}
	if req[0] != 0x05 || req[1] != 0x01 {
		_, _ = conn.Write([]byte{0x05, 0x07, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return "", 0, errors.New("only CONNECT supported")
	}

	var host string
	switch req[3] {
	case 0x01: // IPv4
		addr := make([]byte, 4)
		if _, err := io.ReadFull(conn, addr); err != nil {
			return "", 0, err
		}
		host = net.IP(addr).String()
	case 0x03: // Domain
		lb := make([]byte, 1)
		if _, err := io.ReadFull(conn, lb); err != nil {
			return "", 0, err
		}
		dom := make([]byte, int(lb[0]))
		if _, err := io.ReadFull(conn, dom); err != nil {
			return "", 0, err
		}
		host = string(dom)
	case 0x04: // IPv6
		addr := make([]byte, 16)
		if _, err := io.ReadFull(conn, addr); err != nil {
			return "", 0, err
		}
		host = net.IP(addr).String()
	default:
		_, _ = conn.Write([]byte{0x05, 0x08, 0x00, 0x01, 0, 0, 0, 0, 0, 0})
		return "", 0, errors.New("unsupported atyp")
	}

	portBuf := make([]byte, 2)
	if _, err := io.ReadFull(conn, portBuf); err != nil {
		return "", 0, err
	}
	port := int(binary.BigEndian.Uint16(portBuf))

	if _, err := conn.Write([]byte{0x05, 0x00, 0x00, 0x01, 0, 0, 0, 0, 0, 0}); err != nil {
		return "", 0, err
	}
	return host, port, nil
}

// Минимальный RFC 6455 WebSocket клиент поверх защищённого TLS-сокета (без внешних зависимостей)
type rawWS struct {
	conn net.Conn
	br   *bufio.Reader
	wmu  sync.Mutex
}

func dialTelegramWSS(dc int, isMedia bool, dcIP string) (*rawWS, error) {
	host := fmt.Sprintf("kws%d.web.telegram.org", dc)
	if isMedia {
		host = fmt.Sprintf("kws%d-1.web.telegram.org", dc)
	}
	ws, err := dialWSSAttempt(dcIP, host, "binary")
	if err == nil {
		return ws, nil
	}
	return dialWSSAttempt(dcIP, host, "apiws")
}

func dialWSSAttempt(targetIP, wsHost, subprotocol string) (*rawWS, error) {
	d := protectedDialer(7 * time.Second)
	rawConn, err := d.Dial("tcp", net.JoinHostPort(targetIP, "443"))
	if err != nil {
		return nil, err
	}

	tlsConn := tls.Client(rawConn, &tls.Config{
		ServerName: wsHost,
		MinVersion: tls.VersionTLS12,
	})
	_ = tlsConn.SetDeadline(time.Now().Add(7 * time.Second))
	if err := tlsConn.Handshake(); err != nil {
		_ = tlsConn.Close()
		return nil, err
	}

	keyBytes := make([]byte, 16)
	_, _ = rand.Read(keyBytes)
	wsKey := base64.StdEncoding.EncodeToString(keyBytes)

	req := fmt.Sprintf(
		"GET /apiws HTTP/1.1\r\n"+
			"Host: %s\r\n"+
			"Upgrade: websocket\r\n"+
			"Connection: Upgrade\r\n"+
			"Sec-WebSocket-Key: %s\r\n"+
			"Sec-WebSocket-Version: 13\r\n"+
			"Sec-WebSocket-Protocol: %s\r\n"+
			"Origin: https://web.telegram.org\r\n"+
			"User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0.0.0 Safari/537.36\r\n\r\n",
		wsHost, wsKey, subprotocol,
	)
	if _, err := tlsConn.Write([]byte(req)); err != nil {
		_ = tlsConn.Close()
		return nil, err
	}

	br := bufio.NewReaderSize(tlsConn, 32*1024)
	resp, err := http.ReadResponse(br, &http.Request{Method: "GET"})
	if err != nil {
		_ = tlsConn.Close()
		return nil, err
	}
	if resp.StatusCode != http.StatusSwitchingProtocols {
		_ = tlsConn.Close()
		return nil, fmt.Errorf("ws HTTP %d", resp.StatusCode)
	}

	h := sha1.Sum([]byte(wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"))
	expectedAccept := base64.StdEncoding.EncodeToString(h[:])
	if !strings.EqualFold(strings.TrimSpace(resp.Header.Get("Sec-WebSocket-Accept")), expectedAccept) {
		_ = tlsConn.Close()
		return nil, errors.New("invalid Sec-WebSocket-Accept")
	}

	_ = tlsConn.SetDeadline(time.Time{})
	return &rawWS{conn: tlsConn, br: br}, nil
}

func (w *rawWS) Close() error {
	return w.conn.Close()
}

func (w *rawWS) WriteBinary(data []byte) error {
	return w.writeFrame(0x02, data)
}

func (w *rawWS) writeFrame(opcode byte, data []byte) error {
	w.wmu.Lock()
	defer w.wmu.Unlock()

	var maskKey [4]byte
	_, _ = rand.Read(maskKey[:])

	n := len(data)
	header := make([]byte, 0, 14)
	header = append(header, 0x80|opcode)
	switch {
	case n < 126:
		header = append(header, 0x80|byte(n))
	case n <= 65535:
		header = append(header, 0x80|126, byte(n>>8), byte(n))
	default:
		header = append(header, 0x80|127,
			byte(uint64(n)>>56), byte(uint64(n)>>48), byte(uint64(n)>>40), byte(uint64(n)>>32),
			byte(uint64(n)>>24), byte(uint64(n)>>16), byte(uint64(n)>>8), byte(n))
	}
	header = append(header, maskKey[:]...)

	masked := make([]byte, n)
	for i := 0; i < n; i++ {
		masked[i] = data[i] ^ maskKey[i&3]
	}

	if _, err := w.conn.Write(header); err != nil {
		return err
	}
	if n > 0 {
		if _, err := w.conn.Write(masked); err != nil {
			return err
		}
	}
	return nil
}

func (w *rawWS) ReadMessage() ([]byte, error) {
	for {
		b0, err := w.br.ReadByte()
		if err != nil {
			return nil, err
		}
		b1, err := w.br.ReadByte()
		if err != nil {
			return nil, err
		}
		opcode := b0 & 0x0f
		masked := (b1 & 0x80) != 0
		length := uint64(b1 & 0x7f)

		switch length {
		case 126:
			var ext [2]byte
			if _, err := io.ReadFull(w.br, ext[:]); err != nil {
				return nil, err
			}
			length = uint64(binary.BigEndian.Uint16(ext[:]))
		case 127:
			var ext [8]byte
			if _, err := io.ReadFull(w.br, ext[:]); err != nil {
				return nil, err
			}
			length = binary.BigEndian.Uint64(ext[:])
		}

		if length > 16*1024*1024 {
			return nil, errors.New("ws frame too large")
		}

		var maskKey [4]byte
		if masked {
			if _, err := io.ReadFull(w.br, maskKey[:]); err != nil {
				return nil, err
			}
		}

		payload := make([]byte, length)
		if length > 0 {
			if _, err := io.ReadFull(w.br, payload); err != nil {
				return nil, err
			}
			if masked {
				for i := range payload {
					payload[i] ^= maskKey[i&3]
				}
			}
		}

		switch opcode {
		case 0x01, 0x02, 0x00:
			return payload, nil
		case 0x08:
			return nil, io.EOF
		case 0x09: // ping -> pong
			_ = w.writeFrame(0x0A, payload)
		case 0x0A: // pong
			continue
		}
	}
}
