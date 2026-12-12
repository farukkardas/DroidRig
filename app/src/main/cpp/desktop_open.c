// xdg-open adapter for the browser authorization step of the Linux ACP process.
// Only DroidRig's foreground Activity opens the validated link. The agent owns the callback.
#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

int main(int argc, char **argv) {
    static const char onboarding[] = "http://127.0.0.1:";
    static const char google[] = "https://accounts.google.com/o/oauth2/auth?";
    const char *home = getenv("HOME");
    if (!home || argc != 2) return 1;
    if (strncmp(argv[1], onboarding, sizeof(onboarding) - 1) &&
        strncmp(argv[1], google, sizeof(google) - 1)) return 1;
    const size_t length = strlen(argv[1]);
    if (length > 8192 || chdir(home)) return 1;
    int fd = open("browser.tmp", O_CREAT | O_EXCL | O_NOFOLLOW | O_WRONLY, 0600);
    if (fd < 0) return 1;
    ssize_t count = write(fd, argv[1], length);
    close(fd);
    if (count == (ssize_t)length && !rename("browser.tmp", "browser.url")) return 0;
    unlink("browser.tmp");
    return 1;
}
