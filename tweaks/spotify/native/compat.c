/* The static libc of API 19 lacks bsd_signal(), which its own header uses for signal(). */
#include <signal.h>
#include <string.h>
typedef void (*handler)(int);
handler bsd_signal(int sig, handler h) {
    struct sigaction a, old;
    memset(&a, 0, sizeof a);
    a.sa_handler = h;
    a.sa_flags = SA_RESTART;
    return sigaction(sig, &a, &old) == 0 ? old.sa_handler : SIG_ERR;
}
