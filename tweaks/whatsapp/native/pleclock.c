/*
 * Per-app clock shift for WhatsApp 2.11 (ADR-0018). Loaded only into com.whatsapp through the root-set system
 * property wrap.com.whatsapp="LD_PRELOAD=<this .so>". Subtracts an offset (seconds, decimal, read once from
 * /data/data/com.whatsapp/files/pleclock) from the wall clock: gettimeofday, clock_gettime(CLOCK_REALTIME*), time.
 * Monotonic clocks are untouched. No offset file -> no shift.
 */
#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/time.h>
#include <time.h>

#define OFFSET_FILE "/data/data/com.whatsapp/files/pleclock"

static long g_offset;
static int (*real_gettimeofday)(struct timeval *, struct timezone *);
static int (*real_clock_gettime)(clockid_t, struct timespec *);

__attribute__((constructor)) static void pleclock_init(void) {
    void *libc = dlopen("libc.so", RTLD_NOW);
    if (libc != NULL) {
        real_gettimeofday = (int (*)(struct timeval *, struct timezone *)) dlsym(libc, "gettimeofday");
        real_clock_gettime = (int (*)(clockid_t, struct timespec *)) dlsym(libc, "clock_gettime");
    }
    FILE *f = fopen(OFFSET_FILE, "r");
    if (f != NULL) {
        char buf[32];
        if (fgets(buf, sizeof buf, f) != NULL) {
            g_offset = strtol(buf, NULL, 10);
        }
        fclose(f);
    }
}

int gettimeofday(struct timeval *tv, struct timezone *tz) {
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
