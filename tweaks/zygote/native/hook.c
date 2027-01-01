/*
 * Loaded by app_process in front of libandroid_runtime.so (see ElfPatch.java).
 *
 * It takes the place of AndroidRuntime::start(). When the zygote starts, it has the runtime start net.ple.zygote.Start
 * from our jars instead of ZygoteInit; that class installs what each jar brings and then runs ZygoteInit. Everything
 * else that uses app_process (am, pm, ...) is passed on unchanged.
 *
 * A mistake here would keep the phone from starting, so every doubt means "start as usual": no jar, the switch file is
 * there, or the zygote has started more than MAX_STARTS times since the phone was turned on.
 */
#include <android/log.h>
#include <dirent.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

/* ZygotePart.java reads this from the file, so that an older tweak does not replace a newer library. */
__attribute__((visibility("default"))) const char ple_zygote_version[] = "ple-zygote-version=0001";

#define DIR_OF_JARS "/system/framework"
#define OFF "/system/etc/ple-zygote.off"
#define ZYGOTE "com.android.internal.os.ZygoteInit"
#define ENTRY "net.ple.zygote.Start"
#define MAX_STARTS 4

#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "PLe-zygote", __VA_ARGS__)

typedef void (*start_fn)(void *self, const char *name, const char *options);

/* Counts in /dev, which is empty again after every start of the phone. */
static int starts_so_far(void) {
    int fd = open("/dev/.ple-zygote", O_RDWR | O_CREAT | O_APPEND, 0600);
    struct stat s;
    if (fd < 0) return 0;
    if (write(fd, "x", 1) != 1 || fstat(fd, &s) != 0) s.st_size = 0;
    close(fd);
    return (int) s.st_size;
}

static int add(char *path, size_t size, const char *part) {
    if (strlen(path) + strlen(part) + 1 >= size) return 0;
    strcat(path, part);
    return 1;
}

/* Adds /system/framework/ple-*.jar to the path; returns how many. */
static int add_jars(char *path, size_t size) {
    DIR *dir = opendir(DIR_OF_JARS);
    struct dirent *e;
    int count = 0;
    if (!dir) return 0;
    while ((e = readdir(dir))) {
        size_t n = strlen(e->d_name);
        size_t before = strlen(path);
        char file[300];
        struct stat s;
        if (n < 9 || strncmp(e->d_name, "ple-", 4) != 0 || strcmp(e->d_name + n - 4, ".jar") != 0) continue;
        strcpy(file, DIR_OF_JARS "/");
        strcat(file, e->d_name);
        if (stat(file, &s) != 0 || s.st_size < 100 || access(file, R_OK) != 0) continue;
        if ((before == 0 || add(path, size, ":")) && add(path, size, file)) {
            count++;
        } else {
            path[before] = 0;
        }
    }
    closedir(dir);
    return count;
}

__attribute__((visibility("default")))
void hook_start(void *self, const char *name, const char *options) __asm__("_ZN7android14AndroidRuntime5startEPKcS2_");

void hook_start(void *self, const char *name, const char *options) {
    void *lib = dlopen("libandroid_runtime.so", RTLD_NOW);
    start_fn start = lib ? (start_fn) dlsym(lib, "_ZN7android14AndroidRuntime5startEPKcS2_") : 0;
    if (!start || start == hook_start) {
        LOG("AndroidRuntime::start not found");
        _exit(1);
    }
    if (name && strcmp(name, ZYGOTE) == 0 && access(OFF, F_OK) != 0) {
        char path[2048] = "";
        const char *old = getenv("CLASSPATH");
        if (old && strlen(old) < 1024) strcpy(path, old);
        if (add_jars(path, sizeof(path)) > 0) {
            if (starts_so_far() > MAX_STARTS) {
                LOG("the zygote keeps restarting: starting without the hook");
            } else {
                setenv("CLASSPATH", path, 1);
                name = ENTRY;
            }
        }
    }
    start(self, name, options);
}

/*
 * net.ple.zygote.Replace: makes a method of Android a native one that calls a static Java method of ours.
 *
 * The beginning of Dalvik's struct Method, the same from Android 4.0 to 4.4. A jmethodID is a pointer to it.
 */
struct method {
    void *clazz;
    uint32_t access;
    uint16_t index, registers, outs, ins;
    const char *name;
    void *proto_dex;
    uint32_t proto;
    const char *shorty;
    const uint16_t *code;
    int jni_args;
    void *native;
};

#define ACC_STATIC 0x8
#define ACC_SYNCHRONIZED 0x20
#define ACC_NATIVE 0x100
#define ACC_ABSTRACT 0x400

#define MAX_REPLACED 8
static struct { jclass clazz; jmethodID target; } replaced[MAX_REPLACED];
static int count;

/* One function for each place in the table: that is how a call finds its target. */
static jobject call(JNIEnv *env, int i, jobject self, jobject a, jint b) {
    return (*env)->CallStaticObjectMethod(env, replaced[i].clazz, replaced[i].target, self, a, b);
}
#define AT(i) static jobject at##i(JNIEnv *env, jobject self, jobject a, jint b) { return call(env, i, self, a, b); } \
              static jobject none##i(JNIEnv *env, jobject self) { return call(env, i, self, 0, 0); }
AT(0) AT(1) AT(2) AT(3) AT(4) AT(5) AT(6) AT(7)
static void *const with_arguments[] = {at0, at1, at2, at3, at4, at5, at6, at7};
static void *const without[] = {none0, none1, none2, none3, none4, none5, none6, none7};

/*
 * original: an instance method "Object f()" or "Object f(Object, int)", given as a reflected method with its signature.
 * model: a native instance method of ours with the same kinds of arguments; Dalvik has worked out its jni_args.
 * target: "static Object t(Object self, Object a, int b)".
 */
__attribute__((visibility("default")))
jstring Java_net_ple_zygote_Replace_replace(JNIEnv *env, jclass self, jobject original, jstring signature, jobject model,
                                            jclass owner, jobject target) {
    struct method *m = (struct method *) (*env)->FromReflectedMethod(env, original);
    struct method *k = (struct method *) (*env)->FromReflectedMethod(env, model);
    const char *problem = 0;
    JNINativeMethod n;
    jclass c;
    (void) self;
    if (!m || !k) return (*env)->NewStringUTF(env, "no such method");
    if (strcmp(k->name, "model") != 0 || !(k->access & ACC_NATIVE) || k->ins != (k->shorty[1] ? 3 : 1)) {
        return (*env)->NewStringUTF(env, "this Dalvik is laid out in another way");
    }
    if (strcmp(m->shorty, k->shorty) != 0 || m->ins != k->ins || !m->code || m->registers < m->ins
            || (m->access & (ACC_STATIC | ACC_SYNCHRONIZED | ACC_NATIVE | ACC_ABSTRACT))) {
        return (*env)->NewStringUTF(env, "the method is not as expected");
    }
    if (count == MAX_REPLACED) return (*env)->NewStringUTF(env, "too many");
    c = (jclass) (*env)->CallObjectMethod(env, original, (*env)->GetMethodID(env, (*env)->GetObjectClass(env, original),
            "getDeclaringClass", "()Ljava/lang/Class;"));
    n.name = m->name;
    n.signature = (*env)->GetStringUTFChars(env, signature, 0);
    n.fnPtr = k->shorty[1] ? with_arguments[count] : without[count];
    replaced[count].clazz = (jclass) (*env)->NewGlobalRef(env, owner);
    replaced[count].target = (*env)->FromReflectedMethod(env, target);
    {
        struct method before = *m;
        m->access |= ACC_NATIVE;
        m->registers = m->ins;
        m->outs = 0;
        m->code = 0;
        m->jni_args = k->jni_args;
        if ((*env)->RegisterNatives(env, c, &n, 1) != 0) {
            (*env)->ExceptionClear(env);
            *m = before;
            problem = "RegisterNatives failed";
        } else {
            count++;
        }
    }
    (*env)->ReleaseStringUTFChars(env, signature, n.signature);
    return problem ? (*env)->NewStringUTF(env, problem) : 0;
}
