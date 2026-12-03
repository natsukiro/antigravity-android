#define _GNU_SOURCE
#include <errno.h>
#include <signal.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/un.h>
#include <unistd.h>

static const char SOCKET_NAME[] = "com.agy.rt.phone.v1";

static void print_usage(void) {
    puts(
        "phone-root identity | demo-diagnose | build-demo\n"
        "Keep Antigravity Root visible. Each operation requires confirmation on this phone."
    );
}

int main(int argc, char **argv) {
    signal(SIGPIPE, SIG_IGN);

    if (argc != 2) {
        print_usage();
        return 64;
    }

    const char *arg = argv[1];
    if (strcmp(arg, "--help") == 0 || strcmp(arg, "-h") == 0) {
        print_usage();
        return 0;
    }

    uint8_t op = 0;
    if (strcmp(arg, "identity") == 0) {
        op = 1;
    } else if (strcmp(arg, "demo-diagnose") == 0) {
        op = 2;
    } else if (strcmp(arg, "build-demo") == 0) {
        op = 3;
    } else {
        static const char msg[] = "Unknown operation; no command was executed.\n";
        fwrite(msg, sizeof(msg) - 1, 1, stderr);
        return 64;
    }

    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    struct sockaddr_un addr;
    memset(&addr, 0, sizeof(addr));
    addr.sun_family = AF_UNIX;
    addr.sun_path[0] = '\0';
    memcpy(addr.sun_path + 1, SOCKET_NAME, sizeof(SOCKET_NAME) - 1);
    socklen_t addr_len = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + 1 + (sizeof(SOCKET_NAME) - 1));

    if (fd < 0 || connect(fd, (const struct sockaddr *)&addr, addr_len) != 0) {
        if (fd >= 0) close(fd);
        static const char msg[] = "Open Antigravity Root in the foreground and retry.\n";
        fwrite(msg, sizeof(msg) - 1, 1, stderr);
        return 69;
    }

    struct ucred cred;
    memset(&cred, 0, sizeof(cred));
    socklen_t cred_len = sizeof(cred);
    if (getsockopt(fd, SOL_SOCKET, SO_PEERCRED, &cred, &cred_len) != 0 ||
        cred_len != sizeof(cred) ||
        cred.uid != getuid()) {
        close(fd);
        static const char msg[] = "Wrong local peer.\n";
        fwrite(msg, sizeof(msg) - 1, 1, stderr);
        return 77;
    }

    struct timeval tv;
    tv.tv_sec = 95;
    tv.tv_usec = 0;
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));

    if (write(fd, &op, 1) != 1) {
        close(fd);
        return 74;
    }

    char buf[480];
    size_t total = 0;
    while (total < sizeof(buf) - 1) {
        ssize_t r = read(fd, buf + total, (sizeof(buf) - 1) - total);
        if (r < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (r == 0) break;
        total += (size_t)r;
        if (memchr(buf, '\n', total) != NULL) break;
    }
    close(fd);

    if (total == 0 || buf[total - 1] != '\n') {
        static const char msg[] = "No complete reply. Nothing confirmed.\n";
        fwrite(msg, sizeof(msg) - 1, 1, stderr);
        return 75;
    }

    buf[total] = '\0';
    fputs(buf, stdout);
    return (total >= 3 && buf[0] == 'O' && buf[1] == 'K' && buf[2] == ' ') ? 0 : 1;
}
