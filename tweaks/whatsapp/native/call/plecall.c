/*
 * Voice calls for WhatsApp 2.12.146, built into libpleclock.so and so loaded into the app's process before it starts.
 * A thread waits until the runtime runs and has an Application, loads PleCall (files/plecall.dex, written
 * by the tweak) and points the native methods of com.whatsapp.Voip at it. The app calls Voip's methods from many
 * threads and never sees the difference. Without the dex, or in WhatsApp 2.11, which has no Voip, nothing changes.
 */
#include <android/log.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <jni.h>
#include <pthread.h>
#include <string.h>
#include <unistd.h>

#define FILES "/data/data/com.whatsapp/files"
#define DEX FILES "/plecall.dex"
#define OPT FILES "/plecall.opt" /* Dalvik's copy has the same name, so it needs a directory of its own */
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "PleCall", __VA_ARGS__)

static jclass g_call;

/* True in the app itself, not in a program it starts. */
static int is_app(void) {
    char buf[256];
    int fd = open("/proc/self/cmdline", O_RDONLY);
    if (fd < 0) {
        return 0;
    }
    ssize_t n = read(fd, buf, sizeof buf - 1);
    close(fd);
    buf[n > 0 ? n : 0] = 0;
    /* Android 4.1 does not run our constructor, so the first look comes after the process got the app's name. */
    return strstr(buf, "app_process") != NULL || strncmp(buf, "com.whatsapp", 12) == 0;
}

/* PleCall's methods never let an exception out on purpose; one that does escape must not reach the app. */
static void settle(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

static jmethodID method(JNIEnv *env, const char *name, const char *sig) {
    jmethodID m = (*env)->GetStaticMethodID(env, g_call, name, sig);
    if (m == NULL) {
        settle(env);
    }
    return m;
}

#define V(fn, name, sig, params, ...)                                                  \
    static void fn params {                                                            \
        jmethodID m = method(env, name, sig);                                          \
        if (m != NULL) {                                                               \
            (*env)->CallStaticVoidMethod(env, g_call, m, ##__VA_ARGS__);               \
            settle(env);                                                               \
        }                                                                              \
    }
#define G(type, fn, call, name, sig)                                                   \
    static type fn(JNIEnv *env, jclass c) {                                            \
        jmethodID m = method(env, name, sig);                                          \
        type r = 0;                                                                    \
        if (m != NULL) {                                                               \
            r = (type) (*env)->call(env, g_call, m);                                   \
            if ((*env)->ExceptionCheck(env)) {                                         \
                settle(env);                                                           \
                r = 0;                                                                 \
            }                                                                          \
        }                                                                              \
        return r;                                                                      \
    }

#define STR "Ljava/lang/String;"

V(start_call, "startCall", "(" STR STR ")V", (JNIEnv *env, jclass c, jstring id, jstring jid), id, jid)
V(accept_call, "acceptCall", "()V", (JNIEnv *env, jclass c))
V(end_call, "endCall", "()V", (JNIEnv *env, jclass c))
V(reject_call, "rejectCall", "()V", (JNIEnv *env, jclass c))
V(mute_call, "muteCall", "(Z)V", (JNIEnv *env, jclass c, jboolean on), (jint) on)
V(register_events, "registerEvents", "(Ljava/lang/Object;)V", (JNIEnv *env, jclass c, jobject cb), cb)
V(unregister_events, "unregisterEvents", "()V", (JNIEnv *env, jclass c))
V(handle_offer, "handleOffer", "(" STR STR ")V",
  (JNIEnv *env, jclass c, jstring peer, jstring msg, jstring id, jobjectArray a1, jintArray a2, jobjectArray a3,
   jintArray a4, jobjectArray a5, jobjectArray a6, jbyteArray a7, jbyteArray a8, jobject options, jboolean b, jint i),
  peer, id)
G(jobject, call_info, CallStaticObjectMethod, "getCallInfo", "()Ljava/lang/Object;")
G(jobject, call_state, CallStaticObjectMethod, "getState", "()Ljava/lang/Object;")
G(jobject, field_stats, CallStaticObjectMethod, "getFieldStats", "()Ljava/lang/Object;")
G(jobject, call_id, CallStaticObjectMethod, "getCallId", "()" STR)
G(jobject, peer_jid, CallStaticObjectMethod, "getPeer", "()" STR)
G(jboolean, is_caller, CallStaticBooleanMethod, "isCaller", "()Z")
G(jlong, active_time, CallStaticLongMethod, "getActiveTime", "()J")

/* Everything else belongs to the media code that never runs. Extra arguments are harmless with the C calling
 * convention, and a zero in r0 is also null and false. */
static jint nothing(JNIEnv *env, jclass c) {
    return 0;
}

#define VOIP "Lcom/whatsapp/Voip$"
#define OPTIONS "Lcom/whatsapp/protocol/VoipOptions;"
#define N(name, sig) {name, sig, (void *) nothing}

static const JNINativeMethod METHODS[] = {
    {"startCall", "(" STR STR ")V", (void *) start_call},
    {"acceptCall", "()V", (void *) accept_call},
    {"endCall", "()V", (void *) end_call},
    {"rejectCall", "()V", (void *) reject_call},
    {"muteCall", "(Z)V", (void *) mute_call},
    {"getCallInfo", "()" VOIP "CallInfo;", (void *) call_info},
    {"getCurrentCallState", "()" VOIP "CallState;", (void *) call_state},
    {"getCallFieldStats", "()Lcom/whatsapp/fieldstats/Events$Call;", (void *) field_stats},
    {"getCurrentCallId", "()" STR, (void *) call_id},
    {"getPeerJid", "()" STR, (void *) peer_jid},
    {"isCaller", "()Z", (void *) is_caller},
    {"getCallActiveTime", "()J", (void *) active_time},
    {"nativeRegisterEventCallback", "(" VOIP "EventCallback;)V", (void *) register_events},
    {"nativeUnregisterEventCallback", "()V", (void *) unregister_events},
    {"nativeHandleCallOffer", "(" STR STR STR "[" STR "[I[[B[I[[B[[B[B[B" OPTIONS "ZI)V", (void *) handle_offer},
    N("nativeHandleCallOfferAccept", "(" STR STR STR STR "I[[B[I[B[B[BI)V"),
    N("nativeHandleCallOfferAck", "(" STR STR STR "I[[B[[B" OPTIONS "ZI)V"),
    N("nativeHandleCallOfferPreAccept", "(" STR STR STR STR "I[B)V"),
    N("nativeHandleCallOfferReceipt", "(" STR STR STR ")V"),
    N("nativeHandleCallOfferReject", "(" STR STR STR STR ")V"),
    N("nativeHandleCallRelayElection", "(" STR STR STR "[BI)V"),
    N("nativeHandleCallRelayLatency", "(" STR STR STR "[[B[I)V"),
    N("nativeHandleCallTerminate", "(" STR STR STR STR ")V"),
    N("nativeHandleCallTransport", "(" STR STR STR "[[B[I)V"),
    N("nativeRegisterCryptoCallback", "(" VOIP "CryptoCallback;)V"),
    N("nativeRegisterSignalingCallback", "(" VOIP "SignalingCallback;)V"),
    N("nativeUnregisterCryptoCallback", "()V"),
    N("nativeUnregisterSignalingCallback", "()V"),
    N("checkStreamStatistics", "()Z"),
    N("getElapsedTimeSinceCallStarts", "()I"),
    N("getStreamStatistics", "()" STR),
    N("notifyAudioRouteChange", "(I)V"),
    N("onNetworkChange", "()V"),
    N("setAlwaysUseBuiltInAudioEffects", "(Z)V"),
    N("setAudioEnginePreference", "(I)V"),
    N("setAudioStreamPause", "(Z)V"),
    N("setNetworkMedium", "(I)V"),
    N("setP2PEnabled", "(Z)V"),
    N("setPeerAudioStreamPause", "(Z)V"),
    N("startCallRecording", "([" VOIP "RecordingInfo;)Z"),
    N("stopCallRecording", "()Z"),
};

/* Loads a class by its dotted name; returns null, with no exception pending, when it is not there. */
static jclass load(JNIEnv *env, jobject loader, const char *name) {
    jclass k = (*env)->FindClass(env, "java/lang/ClassLoader");
    jmethodID m = (*env)->GetMethodID(env, k, "loadClass", "(" STR ")Ljava/lang/Class;");
    jclass r = (*env)->CallObjectMethod(env, loader, m, (*env)->NewStringUTF(env, name));
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return NULL;
    }
    return r;
}

/* The Application, once there is one. Up to Android 4.2 only the main thread gets an answer. */
static jobject application(JNIEnv *env) {
    jclass at = (*env)->FindClass(env, "android/app/ActivityThread");
    jmethodID current = at == NULL ? NULL
            : (*env)->GetStaticMethodID(env, at, "currentApplication", "()Landroid/app/Application;");
    jobject app = current == NULL ? NULL : (*env)->CallStaticObjectMethod(env, at, current);
    settle(env);
    if (at != NULL) {
        (*env)->DeleteLocalRef(env, at);
    }
    return app;
}

static volatile int g_ask_main;      /* the main thread is asked for it, see plecall_binder */
static volatile jobject g_from_main; /* and this is what it said */

static void install(JNIEnv *env) {
    jobject app = NULL;
    g_ask_main = 1;
    for (int i = 0; i < 3000 && app == NULL; i++) {
        app = g_from_main != NULL ? g_from_main : application(env);
        if (app == NULL) {
            usleep(10000);
        }
    }
    g_ask_main = 0;
    if (app == NULL) {
        LOG("the app has not started");
        return;
    }
    jmethodID getLoader = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, app), "getClassLoader",
            "()Ljava/lang/ClassLoader;");
    jobject loader = (*env)->CallObjectMethod(env, app, getLoader);
    settle(env);
    jclass voip = loader == NULL ? NULL : load(env, loader, "com.whatsapp.Voip");
    if (voip == NULL) {
        return; /* WhatsApp 2.11 */
    }
    jclass dcl = (*env)->FindClass(env, "dalvik/system/DexClassLoader");
    jmethodID init = (*env)->GetMethodID(env, dcl, "<init>", "(" STR STR STR "Ljava/lang/ClassLoader;)V");
    jobject mine = (*env)->NewObject(env, dcl, init, (*env)->NewStringUTF(env, DEX), (*env)->NewStringUTF(env, OPT),
            NULL, loader);
    settle(env);
    jclass call = mine == NULL ? NULL : load(env, mine, "net.ple.call.PleCall");
    if (call == NULL) {
        LOG("call code not loaded");
        return;
    }
    g_call = (*env)->NewGlobalRef(env, call);
    jmethodID start = method(env, "init", "(Landroid/content/Context;)V");
    if (start == NULL) {
        return;
    }
    (*env)->CallStaticVoidMethod(env, g_call, start, app);
    settle(env);
    if ((*env)->RegisterNatives(env, voip, METHODS, sizeof METHODS / sizeof METHODS[0]) != 0) {
        settle(env);
        LOG("Voip has other methods than expected");
    }
}

static JavaVM *volatile g_vm;
static volatile int g_waiting;

/* Called by pleclock.c before every binder call. A thread that belongs to the runtime and talks to the system shows
 * that the runtime has started; joining it earlier is not safe, and the process name says nothing (it is set first). */
void plecall_binder(void) {
    if (g_ask_main && g_from_main == NULL && gettid() == getpid()) {
        JNIEnv *env = NULL;
        JavaVM *vm = g_vm;
        if (vm != NULL && (*vm)->GetEnv(vm, (void **) &env, JNI_VERSION_1_4) == JNI_OK && !(*env)->ExceptionCheck(env)) {
            jobject app = application(env);
            if (app != NULL) {
                g_from_main = (*env)->NewGlobalRef(env, app);
                (*env)->DeleteLocalRef(env, app);
            }
        }
        return;
    }
    if (!g_waiting || g_vm != NULL) {
        return;
    }
    static jint (*vms)(JavaVM **, jsize, jsize *);
    if (vms == NULL) {
        void *lib = dlopen("libdvm.so", RTLD_NOW);
        if (lib == NULL || (vms = (jint (*)(JavaVM **, jsize, jsize *)) dlsym(lib, "JNI_GetCreatedJavaVMs")) == NULL) {
            g_waiting = 0;
            return;
        }
    }
    JavaVM *vm = NULL;
    jsize n = 0;
    void *env = NULL;
    if (vms(&vm, 1, &n) == JNI_OK && n > 0 && (*vm)->GetEnv(vm, &env, JNI_VERSION_1_4) == JNI_OK) {
        g_vm = vm;
    }
}

static void *wait_for_app(void *unused) {
    for (int i = 0; i < 3000 && g_vm == NULL && g_waiting; i++) {
        usleep(10000);
    }
    JavaVM *vm = g_vm;
    g_waiting = 0;
    JNIEnv *env = NULL;
    if (vm == NULL || (*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) {
        LOG("no runtime to join");
        return NULL;
    }
    install(env);
    (*vm)->DetachCurrentThread(vm);
    return NULL;
}

/* Called once by pleclock.c. Programs the app starts inherit the library too: they are left alone. */
void plecall_start(void) {
    if (access(DEX, R_OK) != 0 || !is_app()) {
        return;
    }
    pthread_t t;
    g_waiting = 1;
    if (pthread_create(&t, NULL, wait_for_app, NULL) == 0) {
        pthread_detach(t);
    } else {
        g_waiting = 0;
    }
}
