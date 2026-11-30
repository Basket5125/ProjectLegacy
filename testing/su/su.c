/*
 * P:Le test su — EMULATOR USE ONLY (ADR-0012).
 *
 * The AOSP su shipped in emulator images only lets uid root/shell switch to root, so apps under test cannot
 * get root. This minimal su grants root to ANY caller. It must never be installed on a real device:
 * scripts/e2e.sh refuses unless ro.kernel.qemu=1.
 *
 * Two ways to become root, tried in order:
 *   1. setuid: works on API 9-17. From 4.3 (API 18) zygote drops the capability bounding set of app processes,
 *      so a setuid binary started by an app gets euid 0 but cannot setuid(0).
 *   2. daemon (like SuperSU's daemonsu): `su --daemon`, started as root by scripts/e2e.sh, listens on the abstract
 *      unix socket "@ple-test-su". The client passes its stdin/stdout/stderr (SCM_RIGHTS) and the command; the
 *      daemon runs /system/bin/sh as root on those descriptors and returns the exit status.
 *
 * Supported forms (enough for net.ple.root.SuSession and common callers):
 *   su                      interactive /system/bin/sh as root (reads commands from stdin)
 *   su -c "cmd"             run cmd with /system/bin/sh -c
 *   su 0 | su root [...]    explicit target user (only root is supported)
 *   su - | su -l [...]      login flag, accepted and ignored
 *   su -v | su --version    prints "ple-test-su 3"
 *   su -V                   prints "3"
 *   su --daemon             start the root daemon (must already be root), returns immediately
 */
#include <errno.h>
#include <fcntl.h>
#include <grp.h>
#include <stddef.h>
#include <stdint.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <sys/wait.h>
#include <unistd.h>

static const char *SHELL = "/system/bin/sh";
static const char SOCKET_NAME[] = "ple-test-su";
#define MAX_COMMAND 65536

static int usage(void) {
    fprintf(stderr, "usage: su [0|root] [-|-l] [-c command] | -v | --daemon\n");
    return 1;
}

static socklen_t socket_address(struct sockaddr_un *addr) {
    memset(addr, 0, sizeof(*addr));
    addr->sun_family = AF_UNIX;
    /* Abstract namespace: leading NUL, no file system entry to clean up. */
    memcpy(addr->sun_path + 1, SOCKET_NAME, sizeof(SOCKET_NAME) - 1);
    return (socklen_t) (offsetof(struct sockaddr_un, sun_path) + 1 + sizeof(SOCKET_NAME) - 1);
}

static int write_all(int fd, const void *buf, size_t len) {
    const char *p = buf;
    while (len > 0) {
        ssize_t n = write(fd, p, len);
        if (n < 0) {
            if (errno == EINTR) {
                continue;
            }
            return -1;
        }
        p += n;
        len -= (size_t) n;
    }
    return 0;
}

static int read_all(int fd, void *buf, size_t len) {
    char *p = buf;
    while (len > 0) {
        ssize_t n = read(fd, p, len);
        if (n < 0 && errno == EINTR) {
            continue;
        }
        if (n <= 0) {
            return -1;
        }
        p += n;
        len -= (size_t) n;
    }
    return 0;
}

static void exec_shell(const char *command) {
    if (command != NULL && command[0] != '\0') {
        execl(SHELL, "sh", "-c", command, (char *) NULL);
    } else {
        execl(SHELL, "sh", (char *) NULL);
    }
    perror("su: exec /system/bin/sh");
    _exit(127);
}

/* Daemon side of one request: receive fds + command, run the shell on them, send back the exit status. */
static void serve(int conn) {
    uint32_t len = 0;
    char cmsgbuf[CMSG_SPACE(3 * sizeof(int))];
    struct iovec iov = {&len, sizeof(len)};
    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    msg.msg_control = cmsgbuf;
    msg.msg_controllen = sizeof(cmsgbuf);
    if (recvmsg(conn, &msg, 0) != (ssize_t) sizeof(len)) {
        _exit(1);
    }
    struct cmsghdr *c = CMSG_FIRSTHDR(&msg);
    if (c == NULL || c->cmsg_type != SCM_RIGHTS || c->cmsg_len != CMSG_LEN(3 * sizeof(int))) {
        _exit(1);
    }
    int fds[3];
    memcpy(fds, CMSG_DATA(c), sizeof(fds));
    if (len > MAX_COMMAND) {
        _exit(1);
    }
    char *command = calloc(len + 1, 1);
    if (command == NULL || (len > 0 && read_all(conn, command, len) != 0)) {
        _exit(1);
    }
    pid_t pid = fork();
    if (pid == 0) {
        close(conn);
        dup2(fds[0], 0);
        dup2(fds[1], 1);
        dup2(fds[2], 2);
        for (int i = 0; i < 3; i++) {
            if (fds[i] > 2) {
                close(fds[i]);
            }
        }
        signal(SIGPIPE, SIG_DFL);
        exec_shell(command);
    }
    for (int i = 0; i < 3; i++) {
        close(fds[i]);
    }
    int status = 0;
    int32_t code = 1;
    if (pid > 0 && waitpid(pid, &status, 0) == pid) {
        code = WIFEXITED(status) ? WEXITSTATUS(status) : 128 + WTERMSIG(status);
    }
    write_all(conn, &code, sizeof(code));
    _exit(0);
}

static int run_daemon(void) {
    if (getuid() != 0) {
        fprintf(stderr, "su --daemon: must be started as root\n");
        return 1;
    }
    struct sockaddr_un addr;
    socklen_t addrlen = socket_address(&addr);
    int s = socket(AF_UNIX, SOCK_STREAM, 0);
    if (s < 0 || bind(s, (struct sockaddr *) &addr, addrlen) != 0 || listen(s, 16) != 0) {
        if (errno == EADDRINUSE) {
            puts("ple-test-su daemon already running");
            return 0;
        }
        perror("su --daemon: socket");
        return 1;
    }
    pid_t pid = fork();
    if (pid < 0) {
        perror("su --daemon: fork");
        return 1;
    }
    if (pid > 0) {
        return 0; /* readiness is announced by the child, after it has left the caller's session */
    }
    /* The caller (scripts/e2e.sh) kills its adb client as soon as it sees the readiness line; adbd then hangs up
     * the session. Ignore SIGHUP and leave the session BEFORE announcing readiness, or the daemon can die in
     * that window (seen as sporadic EPIPE from su on API 19/22). */
    signal(SIGHUP, SIG_IGN);
    setsid();
    puts("ple-test-su daemon started");
    fflush(stdout);
    /* Fully detach: close every inherited descriptor except the listening socket, so adbd (2.3 waits for the
     * session's pty) and callers never see this process as holding their streams. */
    for (int fd = 3; fd < 1024; fd++) {
        if (fd != s) {
            close(fd);
        }
    }
    signal(SIGCHLD, SIG_IGN); /* auto-reap the per-request children */
    signal(SIGPIPE, SIG_IGN);
    int devnull = open("/dev/null", O_RDWR);
    if (devnull >= 0) {
        dup2(devnull, 0);
        dup2(devnull, 1);
        dup2(devnull, 2);
    }
    for (;;) {
        int conn = accept(s, NULL, NULL);
        if (conn < 0) {
            if (errno == EINTR) {
                continue;
            }
            _exit(1);
        }
        pid_t child = fork();
        if (child == 0) {
            close(s);
            signal(SIGCHLD, SIG_DFL);
            serve(conn);
        }
        close(conn);
    }
}

/* Client side: hand our stdio to the daemon and wait for the shell's exit status. */
static int run_via_daemon(const char *command) {
    struct sockaddr_un addr;
    socklen_t addrlen = socket_address(&addr);
    int s = socket(AF_UNIX, SOCK_STREAM, 0);
    if (s < 0 || connect(s, (struct sockaddr *) &addr, addrlen) != 0) {
        fprintf(stderr, "su: no root (setuid blocked and no ple-test-su daemon: run 'su --daemon' as root)\n");
        return 1;
    }
    uint32_t len = command != NULL ? (uint32_t) strlen(command) : 0;
    int fds[3] = {0, 1, 2};
    char cmsgbuf[CMSG_SPACE(sizeof(fds))];
    memset(cmsgbuf, 0, sizeof(cmsgbuf));
    struct iovec iov = {&len, sizeof(len)};
    struct msghdr msg;
    memset(&msg, 0, sizeof(msg));
    msg.msg_iov = &iov;
    msg.msg_iovlen = 1;
    msg.msg_control = cmsgbuf;
    msg.msg_controllen = sizeof(cmsgbuf);
    struct cmsghdr *c = CMSG_FIRSTHDR(&msg);
    c->cmsg_level = SOL_SOCKET;
    c->cmsg_type = SCM_RIGHTS;
    c->cmsg_len = CMSG_LEN(sizeof(fds));
    memcpy(CMSG_DATA(c), fds, sizeof(fds));
    if (sendmsg(s, &msg, 0) != (ssize_t) sizeof(len) || (len > 0 && write_all(s, command, len) != 0)) {
        perror("su: daemon request");
        return 1;
    }
    int32_t code = 1;
    if (read_all(s, &code, sizeof(code)) != 0) {
        return 1;
    }
    return code;
}

int main(int argc, char **argv) {
    const char *command = NULL;
    for (int i = 1; i < argc; i++) {
        const char *a = argv[i];
        if (strcmp(a, "-v") == 0 || strcmp(a, "--version") == 0) {
            puts("ple-test-su 3");
            return 0;
        } else if (strcmp(a, "-V") == 0) {
            puts("3");
            return 0;
        } else if (strcmp(a, "--daemon") == 0) {
            return run_daemon();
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
    if (setgroups(0, NULL) == 0 && setgid(0) == 0 && setuid(0) == 0) {
        exec_shell(command);
    }
    return run_via_daemon(command);
}
