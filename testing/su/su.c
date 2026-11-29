/*
 * P:Le test su — EMULATOR USE ONLY (ADR-0012).
 *
 * The AOSP su shipped in emulator images only lets uid root/shell switch to root, so apps under test cannot
 * get root. This minimal su grants root to ANY caller. It must never be installed on a real device:
 * scripts/e2e.sh refuses unless ro.kernel.qemu=1.
 *
 * Supported forms (enough for net.ple.root.SuSession and common callers):
 *   su                      interactive /system/bin/sh as root (reads commands from stdin)
 *   su -c "cmd"             run cmd with /system/bin/sh -c
 *   su 0 | su root [...]    explicit target user (only root is supported)
 *   su - | su -l [...]      login flag, accepted and ignored
 *   su -v | su --version    prints "ple-test-su 1"
 *   su -V                   prints "1"
 */
#include <grp.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

static const char *SHELL = "/system/bin/sh";

static int usage(void) {
    fprintf(stderr, "usage: su [0|root] [-|-l] [-c command] | -v\n");
    return 1;
}

int main(int argc, char **argv) {
    const char *command = NULL;
    for (int i = 1; i < argc; i++) {
        const char *a = argv[i];
        if (strcmp(a, "-v") == 0 || strcmp(a, "--version") == 0) {
            puts("ple-test-su 1");
            return 0;
        } else if (strcmp(a, "-V") == 0) {
            puts("1");
            return 0;
        } else if (strcmp(a, "0") == 0 || strcmp(a, "root") == 0 || strcmp(a, "-") == 0 || strcmp(a, "-l") == 0
                || strcmp(a, "--login") == 0 || strcmp(a, "-mm") == 0 || strcmp(a, "--mount-master") == 0) {
            continue;
        } else if (strcmp(a, "-c") == 0 || strcmp(a, "--command") == 0) {
            if (i + 1 >= argc) {
                return usage();
            }
            command = argv[++i];
        } else {
            fprintf(stderr, "su: unsupported argument '%s'\n", a);
            return usage();
        }
    }
    if (setgroups(0, NULL) != 0 || setgid(0) != 0 || setuid(0) != 0) {
        perror("su: cannot switch to root (is the binary setuid root?)");
        return 1;
    }
    if (command != NULL) {
        execl(SHELL, "sh", "-c", command, (char *) NULL);
    } else {
        execl(SHELL, "sh", (char *) NULL);
    }
    perror("su: exec /system/bin/sh");
    return 127;
}
