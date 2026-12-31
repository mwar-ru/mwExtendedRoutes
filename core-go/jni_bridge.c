#ifdef __ANDROID__
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <stdbool.h>

extern char* mwStartCore(int tunFd, char* homeDir, char* configYaml);
extern void  mwStopCore(void);
extern char* mwReloadYaml(char* configYaml);
extern char* mwGetCoreInfo(void);
extern char* mwGetConnectionsSnapshot(void);
extern void  mwCloseAllConnections(void);
extern bool  mwCloseConnection(char* id);
extern char* mwGetProxiesJson(void);
extern char* mwSelectProxy(char* groupName, char* proxyName);
extern int   mwTestProxyDelay(char* proxyName, char* testUrl, int timeoutMs);
extern char* mwStartTgWs(char* listenAddr, char* dcIpsCsv, bool verbose);
extern void  mwStopTgWs(void);
extern char* mwGetTgWsInfo(void);
extern char* mwFlushDnsAndFakeIp(void);
extern char* mwGetUpdateRoutesJson(void);
extern char* mwFetchUrlViaProxy(char* proxyName, char* method, char* targetUrl, char* headersJson, int timeoutMs, bool followRedirects);
extern char* mwTestProxySpeed(char* proxyName, char* testUrl, int maxBytes, int timeoutMs);
extern char* mwProbeWhoAmI(char* proxyName, int timeoutMs);

static JavaVM* g_jvm = NULL;
static jclass g_bridge_cls = NULL;
static jmethodID g_protect_mid = NULL;
static jmethodID g_uid_mid = NULL;
static jmethodID g_log_mid = NULL;

static JNIEnv* acquire_env(bool* attached) {
    *attached = false;
    if (!g_jvm) return NULL;
    JNIEnv* env = NULL;
    jint status = (*g_jvm)->GetEnv(g_jvm, (void**)&env, JNI_VERSION_1_6);
    if (status == JNI_OK) return env;
    if (status == JNI_EDETACHED) {
        if ((*g_jvm)->AttachCurrentThread(g_jvm, &env, NULL) == JNI_OK) {
            *attached = true;
            return env;
        }
    }
    return NULL;
}

static void release_env(bool attached) {
    if (attached && g_jvm) {
        (*g_jvm)->DetachCurrentThread(g_jvm);
    }
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    (void)reserved;
    g_jvm = vm;
    JNIEnv* env = NULL;
    if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    jclass cls = (*env)->FindClass(env, "ru/mwar/extendedroutes/jni/CoreBridge");
    if (!cls) return JNI_ERR;

    g_bridge_cls = (jclass)(*env)->NewGlobalRef(env, cls);
    g_protect_mid = (*env)->GetStaticMethodID(env, g_bridge_cls, "onProtectSocket", "(I)Z");
    g_uid_mid = (*env)->GetStaticMethodID(
        env, g_bridge_cls, "onResolveUidPackage",
        "(ILjava/lang/String;ILjava/lang/String;I)Ljava/lang/String;"
    );
    g_log_mid = (*env)->GetStaticMethodID(
        env, g_bridge_cls, "onCoreLog",
        "(Ljava/lang/String;Ljava/lang/String;)V"
    );
    (*env)->DeleteLocalRef(env, cls);

    if (!g_protect_mid || !g_uid_mid || !g_log_mid) return JNI_ERR;
    return JNI_VERSION_1_6;
}

bool mw_jni_protect_fd(int fd) {
    if (!g_bridge_cls || !g_protect_mid) return true;
    bool attached = false;
    JNIEnv* env = acquire_env(&attached);
    if (!env) return false;
    jboolean ok = (*env)->CallStaticBooleanMethod(env, g_bridge_cls, g_protect_mid, (jint)fd);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    release_env(attached);
    return ok == JNI_TRUE;
}

char* mw_jni_resolve_uid_pkg(int proto, const char* srcIp, int srcPort, const char* dstIp, int dstPort) {
    if (!g_bridge_cls || !g_uid_mid) return NULL;
    bool attached = false;
    JNIEnv* env = acquire_env(&attached);
    if (!env) return NULL;

    jstring jSrc = (*env)->NewStringUTF(env, srcIp ? srcIp : "");
    jstring jDst = (*env)->NewStringUTF(env, dstIp ? dstIp : "");
    jstring jRes = (jstring)(*env)->CallStaticObjectMethod(
        env, g_bridge_cls, g_uid_mid, (jint)proto, jSrc, (jint)srcPort, jDst, (jint)dstPort
    );

    char* out = NULL;
    if (!(*env)->ExceptionCheck(env) && jRes != NULL) {
        const char* utf = (*env)->GetStringUTFChars(env, jRes, NULL);
        if (utf != NULL) {
            out = strdup(utf);
            (*env)->ReleaseStringUTFChars(env, jRes, utf);
        }
    } else if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }

    if (jRes) (*env)->DeleteLocalRef(env, jRes);
    if (jSrc) (*env)->DeleteLocalRef(env, jSrc);
    if (jDst) (*env)->DeleteLocalRef(env, jDst);
    release_env(attached);
    return out;
}

void mw_jni_log(const char* level, const char* message) {
    if (!g_bridge_cls || !g_log_mid) return;
    bool attached = false;
    JNIEnv* env = acquire_env(&attached);
    if (!env) return;

    jstring jLvl = (*env)->NewStringUTF(env, level ? level : "INFO");
    jstring jMsg = (*env)->NewStringUTF(env, message ? message : "");
    (*env)->CallStaticVoidMethod(env, g_bridge_cls, g_log_mid, jLvl, jMsg);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (jLvl) (*env)->DeleteLocalRef(env, jLvl);
    if (jMsg) (*env)->DeleteLocalRef(env, jMsg);
    release_env(attached);
}

static jstring cstr_to_jstring_and_free(JNIEnv* env, char* s) {
    if (!s) return (*env)->NewStringUTF(env, "");
    jstring res = (*env)->NewStringUTF(env, s);
    free(s);
    return res;
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeStartCore(
    JNIEnv* env, jobject thiz, jint tunFd, jstring homeDir, jstring configYaml
) {
    (void)thiz;
    const char* cHome = (*env)->GetStringUTFChars(env, homeDir, NULL);
    const char* cYaml = (*env)->GetStringUTFChars(env, configYaml, NULL);
    char* err = mwStartCore((int)tunFd, (char*)cHome, (char*)cYaml);
    (*env)->ReleaseStringUTFChars(env, homeDir, cHome);
    (*env)->ReleaseStringUTFChars(env, configYaml, cYaml);
    return cstr_to_jstring_and_free(env, err);
}

JNIEXPORT void JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeStopCore(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mwStopCore();
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeReloadYaml(
    JNIEnv* env, jobject thiz, jstring configYaml
) {
    (void)thiz;
    const char* cYaml = (*env)->GetStringUTFChars(env, configYaml, NULL);
    char* err = mwReloadYaml((char*)cYaml);
    (*env)->ReleaseStringUTFChars(env, configYaml, cYaml);
    return cstr_to_jstring_and_free(env, err);
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeGetCoreInfo(JNIEnv* env, jobject thiz) {
    (void)thiz;
    return cstr_to_jstring_and_free(env, mwGetCoreInfo());
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeGetConnectionsSnapshot(JNIEnv* env, jobject thiz) {
    (void)thiz;
    return cstr_to_jstring_and_free(env, mwGetConnectionsSnapshot());
}

JNIEXPORT void JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeCloseAllConnections(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mwCloseAllConnections();
}

JNIEXPORT jboolean JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeCloseConnection(
    JNIEnv* env, jobject thiz, jstring connId
) {
    (void)thiz;
    if (!connId) return JNI_FALSE;
    const char* cId = (*env)->GetStringUTFChars(env, connId, NULL);
    bool closed = mwCloseConnection((char*)cId);
    (*env)->ReleaseStringUTFChars(env, connId, cId);
    return closed ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeGetProxiesJson(JNIEnv* env, jobject thiz) {
    (void)thiz;
    return cstr_to_jstring_and_free(env, mwGetProxiesJson());
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeSelectProxy(
    JNIEnv* env, jobject thiz, jstring groupName, jstring proxyName
) {
    (void)thiz;
    if (!groupName || !proxyName) return (*env)->NewStringUTF(env, "empty args");
    const char* cGroup = (*env)->GetStringUTFChars(env, groupName, NULL);
    const char* cProxy = (*env)->GetStringUTFChars(env, proxyName, NULL);
    char* err = mwSelectProxy((char*)cGroup, (char*)cProxy);
    (*env)->ReleaseStringUTFChars(env, groupName, cGroup);
    (*env)->ReleaseStringUTFChars(env, proxyName, cProxy);
    return cstr_to_jstring_and_free(env, err);
}

JNIEXPORT jint JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeTestProxyDelay(
    JNIEnv* env, jobject thiz, jstring proxyName, jstring testUrl, jint timeoutMs
) {
    (void)thiz;
    if (!proxyName) return -1;
    const char* cProxy = (*env)->GetStringUTFChars(env, proxyName, NULL);
    const char* cUrl = testUrl ? (*env)->GetStringUTFChars(env, testUrl, NULL) : NULL;
    int ms = mwTestProxyDelay((char*)cProxy, (char*)(cUrl ? cUrl : ""), (int)timeoutMs);
    (*env)->ReleaseStringUTFChars(env, proxyName, cProxy);
    if (testUrl && cUrl) (*env)->ReleaseStringUTFChars(env, testUrl, cUrl);
    return (jint)ms;
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeGetUpdateRoutesJson(JNIEnv* env, jobject thiz) {
    (void)thiz;
    return cstr_to_jstring_and_free(env, mwGetUpdateRoutesJson());
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeFetchUrlViaProxy(
    JNIEnv* env, jobject thiz, jstring proxyName, jstring method, jstring targetUrl,
    jstring headersJson, jint timeoutMs, jboolean followRedirects
) {
    (void)thiz;
    const char* cProxy = proxyName ? (*env)->GetStringUTFChars(env, proxyName, NULL) : NULL;
    const char* cMethod = method ? (*env)->GetStringUTFChars(env, method, NULL) : NULL;
    const char* cUrl = targetUrl ? (*env)->GetStringUTFChars(env, targetUrl, NULL) : NULL;
    const char* cHeaders = headersJson ? (*env)->GetStringUTFChars(env, headersJson, NULL) : NULL;
    char* res = mwFetchUrlViaProxy(
        (char*)(cProxy ? cProxy : ""),
        (char*)(cMethod ? cMethod : "GET"),
        (char*)(cUrl ? cUrl : ""),
        (char*)(cHeaders ? cHeaders : "{}"),
        (int)timeoutMs,
        followRedirects == JNI_TRUE
    );
    if (proxyName && cProxy) (*env)->ReleaseStringUTFChars(env, proxyName, cProxy);
    if (method && cMethod) (*env)->ReleaseStringUTFChars(env, method, cMethod);
    if (targetUrl && cUrl) (*env)->ReleaseStringUTFChars(env, targetUrl, cUrl);
    if (headersJson && cHeaders) (*env)->ReleaseStringUTFChars(env, headersJson, cHeaders);
    return cstr_to_jstring_and_free(env, res);
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeTestProxySpeed(
    JNIEnv* env, jobject thiz, jstring proxyName, jstring testUrl, jint maxBytes, jint timeoutMs
) {
    (void)thiz;
    const char* cProxy = proxyName ? (*env)->GetStringUTFChars(env, proxyName, NULL) : NULL;
    const char* cUrl = testUrl ? (*env)->GetStringUTFChars(env, testUrl, NULL) : NULL;
    char* res = mwTestProxySpeed(
        (char*)(cProxy ? cProxy : ""),
        (char*)(cUrl ? cUrl : ""),
        (int)maxBytes,
        (int)timeoutMs
    );
    if (proxyName && cProxy) (*env)->ReleaseStringUTFChars(env, proxyName, cProxy);
    if (testUrl && cUrl) (*env)->ReleaseStringUTFChars(env, testUrl, cUrl);
    return cstr_to_jstring_and_free(env, res);
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeProbeWhoAmI(
    JNIEnv* env, jobject thiz, jstring proxyName, jint timeoutMs
) {
    (void)thiz;
    const char* cProxy = proxyName ? (*env)->GetStringUTFChars(env, proxyName, NULL) : NULL;
    char* res = mwProbeWhoAmI(
        (char*)(cProxy ? cProxy : ""),
        (int)timeoutMs
    );
    if (proxyName && cProxy) (*env)->ReleaseStringUTFChars(env, proxyName, cProxy);
    return cstr_to_jstring_and_free(env, res);
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeStartTgWs(
    JNIEnv* env, jobject thiz, jstring listenAddr, jstring dcIpsCsv, jboolean verbose
) {
    (void)thiz;
    const char* cAddr = listenAddr ? (*env)->GetStringUTFChars(env, listenAddr, NULL) : NULL;
    const char* cDc = dcIpsCsv ? (*env)->GetStringUTFChars(env, dcIpsCsv, NULL) : NULL;
    char* err = mwStartTgWs(
        (char*)(cAddr ? cAddr : "127.0.0.1:10810"),
        (char*)(cDc ? cDc : ""),
        verbose == JNI_TRUE
    );
    if (listenAddr && cAddr) (*env)->ReleaseStringUTFChars(env, listenAddr, cAddr);
    if (dcIpsCsv && cDc) (*env)->ReleaseStringUTFChars(env, dcIpsCsv, cDc);
    return cstr_to_jstring_and_free(env, err);
}

JNIEXPORT void JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeStopTgWs(JNIEnv* env, jobject thiz) {
    (void)env;
    (void)thiz;
    mwStopTgWs();
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeGetTgWsInfo(JNIEnv* env, jobject thiz) {
    (void)thiz;
    return cstr_to_jstring_and_free(env, mwGetTgWsInfo());
}

JNIEXPORT jstring JNICALL
Java_ru_mwar_extendedroutes_jni_CoreBridge_nativeFlushDnsAndFakeIp(JNIEnv* env, jobject thiz) {
    (void)thiz;
    return cstr_to_jstring_and_free(env, mwFlushDnsAndFakeIp());
}
#endif
