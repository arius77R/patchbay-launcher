/*
 * Patchbay Launcher (macOS): stands in for nohup on the launcher's PATH.
 *
 * Patchbay's launch-bitwig.sh starts Bitwig with `nohup …`. Started that way from the launcher,
 * macOS counts the launcher as responsible for Bitwig, so Bitwig's audio inputs (the
 * "microphone") depend on the launcher's permission. This program runs the real nohup with
 * responsibility disclaimed: Bitwig is then responsible for itself and its own microphone
 * permission applies, as when it is opened from the Dock. Nothing to click.
 *
 * start-jar puts this folder (PATCHBAY_HELPERS) first on PATH. The real program is the next one
 * on PATH (else /usr/bin/<name>); the PATH it gets no longer holds this folder. Where macOS has
 * no disclaim call, the real program runs as before. Same arguments, same exit status.
 *
 * Built universal (x86_64 + arm64) by build.sh; see macos/helpers/README.txt.
 */
#include <dlfcn.h>
#include <errno.h>
#include <limits.h>
#include <mach-o/dyld.h>
#include <signal.h>
#include <spawn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

extern char **environ;

/* realpath of p into out, or "" */
static void real_of(const char *p, char out[PATH_MAX]) {
    if (!p || !realpath(p, out)) out[0] = 0;
}

int main(int argc, char **argv) {
    (void)argc;
    const char *slash = strrchr(argv[0], '/');
    const char *name = slash ? slash + 1 : argv[0];

    char self[PATH_MAX] = "", selfReal[PATH_MAX], own[PATH_MAX];
    uint32_t size = sizeof self;
    if (_NSGetExecutablePath(self, &size) != 0) self[0] = 0;
    real_of(self, selfReal);
    real_of(getenv("PATCHBAY_HELPERS"), own);

    /* PATH without this folder, and the first other `name` on it */
    static char clean[16384], copy[16384];
    char real[PATH_MAX] = "";
    const char *path = getenv("PATH");
    if (path && strlen(path) < sizeof copy) {
        strcpy(copy, path);
        clean[0] = 0;
        for (char *dir = strtok(copy, ":"); dir; dir = strtok(NULL, ":")) {
            char dirReal[PATH_MAX];
            real_of(dir, dirReal);
            if (own[0] && dirReal[0] && strcmp(dirReal, own) == 0) continue;
            if (clean[0]) strcat(clean, ":");
            strcat(clean, dir);
            if (!real[0]) {
                char cand[PATH_MAX], candReal[PATH_MAX];
                snprintf(cand, sizeof cand, "%s/%s", dir, name);
                real_of(cand, candReal);
                if (candReal[0] && access(candReal, X_OK) == 0 && strcmp(candReal, selfReal) != 0)
                    snprintf(real, sizeof real, "%s", cand);
            }
        }
        setenv("PATH", clean, 1);
    }
    unsetenv("PATCHBAY_HELPERS");
    if (!real[0]) snprintf(real, sizeof real, "/usr/bin/%s", name);
    argv[0] = real;

    signal(SIGHUP, SIG_IGN); /* as nohup: closing the launcher leaves Bitwig running */

    posix_spawnattr_t attr;
    posix_spawnattr_init(&attr);
    int (*disclaim)(posix_spawnattr_t *, int) =
        (int (*)(posix_spawnattr_t *, int))dlsym(RTLD_DEFAULT, "responsibility_spawnattrs_setdisclaim");
    if (disclaim) disclaim(&attr, 1);
    pid_t pid;
    int rc = posix_spawn(&pid, real, NULL, &attr, argv, environ);
    posix_spawnattr_destroy(&attr);
    if (rc != 0) { /* run it as before rather than not at all */
        execv(real, argv);
        fprintf(stderr, "%s: %s: %s\n", name, real, strerror(errno));
        return 127;
    }
    int status;
    while (waitpid(pid, &status, 0) < 0)
        if (errno != EINTR) return 1;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    return 128 + WTERMSIG(status);
}
