/*
 * Per-app clock shift for WhatsApp 2.11 and 2.12 (ADR-0018). Loaded only into com.whatsapp through the root-set system
 * property wrap.com.whatsapp="LD_PRELOAD=<this .so>". Subtracts an offset (seconds, decimal, read once from
 * /data/data/com.whatsapp/files/pleclock) from the wall clock: gettimeofday, clock_gettime(CLOCK_REALTIME*), time.
 * Monotonic clocks are untouched. No offset file -> no shift.
 *
 * AlarmManager runs in system_server on the real clock, so an RTC alarm the app sets for "now + x" in its shifted
 * time lies years in the past and fires at once; the app re-arms it and spins. ioctl() is therefore wrapped too:
 * on BINDER_WRITE_READ, every BC_TRANSACTION to android.app.IAlarmManager.set() with an RTC type gets the offset
 * added back to its trigger time.
 */
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/time.h>
#include <time.h>
#include <stdarg.h>
#include <stdint.h>
#include <string.h>

#define OFFSET_FILE "/data/data/com.whatsapp/files/pleclock"

static long g_offset;
static int (*real_gettimeofday)(struct timeval *, struct timezone *);
static int (*real_clock_gettime)(clockid_t, struct timespec *);
static int (*real_ioctl)(int, int, ...);

static volatile int g_ready;
static volatile int g_busy; /* guards re-entry: stdio inside init may itself call ioctl() */

/* Resolves the real libc functions and reads the offset. Called from the constructor and, because the Android 4.1
 * linker does not run DT_INIT_ARRAY of LD_PRELOAD libraries (issue #6), lazily from every wrapper too: without it the
 * pointers stayed NULL, gettimeofday() failed and ioctl() broke binder, so the app died before showing anything. */
void plecall_start(void); /* call/plecall.c */
void plecall_binder(void);

static void pleclock_init(void) {
    if (g_ready || g_busy) {
        return;
    }
    g_busy = 1;
    void *libc = dlopen("libc.so", RTLD_NOW);
    if (libc != NULL) {
        real_gettimeofday = (int (*)(struct timeval *, struct timezone *)) dlsym(libc, "gettimeofday");
        real_clock_gettime = (int (*)(clockid_t, struct timespec *)) dlsym(libc, "clock_gettime");
        real_ioctl = (int (*)(int, int, ...)) dlsym(libc, "ioctl");
    }
    FILE *f = fopen(OFFSET_FILE, "r");
    if (f != NULL) {
        char buf[32];
        if (fgets(buf, sizeof buf, f) != NULL) {
            g_offset = strtol(buf, NULL, 10);
        }
        fclose(f);
    }
    g_ready = 1;
    plecall_start();
}

__attribute__((constructor)) static void pleclock_ctor(void) {
    pleclock_init();
}

int gettimeofday(struct timeval *tv, struct timezone *tz) {
    pleclock_init();
    if (real_gettimeofday == NULL) {
        return -1;
    }
    int r = real_gettimeofday(tv, tz);
    if (r == 0 && tv != NULL) {
        tv->tv_sec -= g_offset;
    }
    return r;
}

int clock_gettime(clockid_t id, struct timespec *ts) {
    pleclock_init();
    if (real_clock_gettime == NULL) {
        return -1;
    }
    int r = real_clock_gettime(id, ts);
    if (r == 0 && ts != NULL && (id == CLOCK_REALTIME || id == 8 /* CLOCK_REALTIME_ALARM */)) {
        ts->tv_sec -= g_offset;
    }
    return r;
}

time_t time(time_t *t) {
    struct timeval tv;
    if (gettimeofday(&tv, NULL) != 0) {
        return (time_t) -1;
    }
    if (t != NULL) {
        *t = tv.tv_sec;
    }
    return tv.tv_sec;
}

/* ---- AlarmManager fix-up (32-bit binder ABI of Android 4.x) ---- */

struct ple_binder_write_read {
    long write_size;
    long write_consumed;
    unsigned long write_buffer;
    long read_size;
    long read_consumed;
    unsigned long read_buffer;
};

struct ple_binder_transaction_data {
    uint32_t target;
    uint32_t cookie;
    uint32_t code;
    uint32_t flags;
    int32_t sender_pid;
    uint32_t sender_euid;
    uint32_t data_size;
    uint32_t offsets_size;
    uint32_t buffer;
    uint32_t offsets;
};

#define PLE_BINDER_WRITE_READ 0xc0186201u /* _IOWR('b', 1, struct binder_write_read) */
#define PLE_BC_TRANSACTION 0x40286300u    /* _IOW('c', 0, struct binder_transaction_data) */
#define PLE_IOC_SIZE(cmd) (((cmd) >> 16) & 0x3fffu)
#define ALARM_SET_CODE 1u                 /* IAlarmManager.set: FIRST_CALL_TRANSACTION */
#define ALARM_DESCRIPTOR "android.app.IAlarmManager"

/* Parcel: int32 strict-mode policy, String16 descriptor (int32 length, UTF-16 chars + NUL, padded to 4). */
static int is_alarm_set(const struct ple_binder_transaction_data *tr, uint32_t *type_off) {
    static const char desc[] = ALARM_DESCRIPTOR;
    const uint32_t n = sizeof desc - 1;
    const uint32_t str_bytes = ((n + 1) * 2 + 3) & ~3u;
    const uint32_t need = 4 + 4 + str_bytes + 4 + 8;
    if (tr->code != ALARM_SET_CODE || tr->data_size < need || tr->buffer == 0) {
        return 0;
    }
    const uint8_t *d = (const uint8_t *) (uintptr_t) tr->buffer;
    int32_t len;
    memcpy(&len, d + 4, 4);
    if (len != (int32_t) n) {
        return 0;
    }
    for (uint32_t i = 0; i < n; i++) {
        if (d[8 + 2 * i] != (uint8_t) desc[i] || d[8 + 2 * i + 1] != 0) {
            return 0;
        }
    }
    *type_off = 8 + str_bytes;
    return 1;
}

static void fix_alarm_writes(struct ple_binder_write_read *bwr) {
    if (bwr->write_size <= bwr->write_consumed || bwr->write_buffer == 0) {
        return;
    }
    uint8_t *p = (uint8_t *) bwr->write_buffer + bwr->write_consumed;
    uint8_t *end = (uint8_t *) bwr->write_buffer + bwr->write_size;
    while (p + 4 <= end) {
        uint32_t cmd;
        memcpy(&cmd, p, 4);
        uint32_t size = PLE_IOC_SIZE(cmd);
        if (p + 4 + size > end) {
            return;
        }
        if (cmd == PLE_BC_TRANSACTION && size == sizeof(struct ple_binder_transaction_data)) {
            struct ple_binder_transaction_data tr;
            memcpy(&tr, p + 4, sizeof tr);
            uint32_t off;
            if (is_alarm_set(&tr, &off)) {
                uint8_t *d = (uint8_t *) (uintptr_t) tr.buffer;
                int32_t type;
                memcpy(&type, d + off, 4);
                if (type == 0 /* RTC_WAKEUP */ || type == 1 /* RTC */) {
                    int64_t trigger;
                    memcpy(&trigger, d + off + 4, 8);
                    trigger += (int64_t) g_offset * 1000;
                    memcpy(d + off + 4, &trigger, 8);
                }
            }
        }
        p += 4 + size;
    }
}

int ioctl(int fd, int request, ...) {
    va_list ap;
    va_start(ap, request);
    void *arg = va_arg(ap, void *);
    va_end(ap);
    pleclock_init();
    if (real_ioctl == NULL) {
        return -1;
    }
    if ((unsigned) request == PLE_BINDER_WRITE_READ) {
        plecall_binder();
    }
    if (g_offset != 0 && (unsigned) request == PLE_BINDER_WRITE_READ && arg != NULL) {
        fix_alarm_writes((struct ple_binder_write_read *) arg);
    }
    return real_ioctl(fd, request, arg);
}
