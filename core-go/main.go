//go:build android

package main

/*
#include <stdlib.h>
#include <stdbool.h>

extern bool mw_jni_protect_fd(int fd);
extern char* mw_jni_resolve_uid_pkg(int proto, const char* srcIp, int srcPort, const char* dstIp, int dstPort);
extern void mw_jni_log(const char* level, const char* message);
*/
import "C"

import (
	"mwextendedroutes/mihomo_embed"
	"mwextendedroutes/protect_dialer"
	"mwextendedroutes/tgws_embed"
	"mwextendedroutes/uid_finder"
	"unsafe"
)

func init() {
	// Устанавливаем хуки один раз при загрузке библиотеки (никогда не сбрасываем в nil)
	protect_dialer.Install(func(fd int) bool {
		return bool(C.mw_jni_protect_fd(C.int(fd)))
	})

	uid_finder.Install(func(proto int, srcIP string, srcPort int, dstIP string, dstPort int) string {
		cSrc := C.CString(srcIP)
		cDst := C.CString(dstIP)
		defer C.free(unsafe.Pointer(cSrc))
		defer C.free(unsafe.Pointer(cDst))

		cRes := C.mw_jni_resolve_uid_pkg(C.int(proto), cSrc, C.int(srcPort), cDst, C.int(dstPort))
		if cRes == nil {
			return ""
		}
		defer C.free(unsafe.Pointer(cRes))
		return C.GoString(cRes)
	})

	jniLog := func(level, message string) {
		cLvl := C.CString(level)
		cMsg := C.CString(message)
		C.mw_jni_log(cLvl, cMsg)
		C.free(unsafe.Pointer(cLvl))
		C.free(unsafe.Pointer(cMsg))
	}
	mihomo_embed.SetLogger(jniLog)
	tgws_embed.SetLogger(jniLog)
}

//export mwStartCore
func mwStartCore(tunFd C.int, homeDir *C.char, configYaml *C.char) *C.char {
	err := mihomo_embed.Start(int(tunFd), C.GoString(homeDir), C.GoString(configYaml))
	if err != nil {
		return C.CString(err.Error())
	}
	return C.CString("")
}

//export mwStopCore
func mwStopCore() {
	mihomo_embed.Stop()
}

//export mwReloadYaml
func mwReloadYaml(configYaml *C.char) *C.char {
	if err := mihomo_embed.Reload(C.GoString(configYaml)); err != nil {
		return C.CString(err.Error())
	}
	return C.CString("")
}

//export mwGetCoreInfo
func mwGetCoreInfo() *C.char {
	return C.CString(mihomo_embed.VersionString())
}

//export mwGetConnectionsSnapshot
func mwGetConnectionsSnapshot() *C.char {
	return C.CString(mihomo_embed.GetConnectionsSnapshotJSON())
}

//export mwCloseAllConnections
func mwCloseAllConnections() {
	mihomo_embed.CloseAllConnections()
}

//export mwCloseConnection
func mwCloseConnection(id *C.char) C.bool {
	return C.bool(mihomo_embed.CloseConnectionByID(C.GoString(id)))
}

//export mwGetProxiesJson
func mwGetProxiesJson() *C.char {
	return C.CString(mihomo_embed.GetProxiesJSON())
}

//export mwSelectProxy
func mwSelectProxy(groupName *C.char, proxyName *C.char) *C.char {
	return C.CString(mihomo_embed.SelectProxyInGroup(C.GoString(groupName), C.GoString(proxyName)))
}

//export mwTestProxyDelay
func mwTestProxyDelay(proxyName *C.char, testUrl *C.char, timeoutMs C.int) C.int {
	return C.int(mihomo_embed.TestProxyDelay(C.GoString(proxyName), C.GoString(testUrl), int(timeoutMs)))
}

//export mwStartTgWs
func mwStartTgWs(listenAddr *C.char, dcIpsCsv *C.char, verbose C.bool) *C.char {
	if err := tgws_embed.Start(C.GoString(listenAddr), C.GoString(dcIpsCsv), bool(verbose)); err != nil {
		return C.CString(err.Error())
	}
	return C.CString("")
}

//export mwStopTgWs
func mwStopTgWs() {
	tgws_embed.Stop()
}

//export mwGetTgWsInfo
func mwGetTgWsInfo() *C.char {
	return C.CString(tgws_embed.VersionString())
}

//export mwFlushDnsAndFakeIp
func mwFlushDnsAndFakeIp() *C.char {
	return C.CString(mihomo_embed.FlushDnsAndFakeIP())
}

//export mwGetUpdateRoutesJson
func mwGetUpdateRoutesJson() *C.char {
	return C.CString(mihomo_embed.GetUpdateRouteCandidatesJSON())
}

//export mwFetchUrlViaProxy
func mwFetchUrlViaProxy(proxyName *C.char, method *C.char, targetUrl *C.char, headersJson *C.char, timeoutMs C.int, followRedirects C.bool) *C.char {
	return C.CString(mihomo_embed.FetchURLViaProxyJSON(
		C.GoString(proxyName),
		C.GoString(method),
		C.GoString(targetUrl),
		C.GoString(headersJson),
		int(timeoutMs),
		bool(followRedirects),
	))
}

//export mwTestProxySpeed
func mwTestProxySpeed(proxyName *C.char, testUrl *C.char, maxBytes C.int, timeoutMs C.int) *C.char {
	return C.CString(mihomo_embed.TestProxySpeedJSON(
		C.GoString(proxyName),
		C.GoString(testUrl),
		int(maxBytes),
		int(timeoutMs),
	))
}

//export mwProbeWhoAmI
func mwProbeWhoAmI(proxyName *C.char, timeoutMs C.int) *C.char {
	return C.CString(mihomo_embed.ProbeWhoAmIJSON(
		C.GoString(proxyName),
		int(timeoutMs),
	))
}

func main() {}
