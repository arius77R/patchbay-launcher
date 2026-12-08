/*
 * Selftest for patchbay_arg.c — compiles on macOS/Linux (no Windows SDK):
 *   clang -O2 -Wall -Wextra -o patchbay_arg_selftest patchbay_arg.c patchbay_arg_selftest.c
 * Prints one line per case; ends with PATCHBAY_ARG_SELFTEST_OK or FAIL.
 */
#include "patchbay_arg.h"
#include <stdio.h>
#include <string.h>
#include <wchar.h>

static int fails;

static void expect_ok(const char *name, const wchar_t *s, int want) {
    int got = patchbay_arg_ok(s);
    if (got != want) {
        printf("FAIL  %s (ok=%d want=%d)\n", name, got, want);
        fails++;
    } else {
        printf("ok    %s\n", name);
    }
}

static void expect_pick(const char *name, const wchar_t *tail, int want_pick, const wchar_t *want_url) {
    wchar_t out[PATCHBAY_ARG_MAX + 1];
    int got = patchbay_arg_pick(tail, out, sizeof out / sizeof out[0]);
    if (got != want_pick) {
        printf("FAIL  %s (pick=%d want=%d)\n", name, got, want_pick);
        fails++;
        return;
    }
    if (want_pick && wcscmp(out, want_url) != 0) {
        printf("FAIL  %s (url mismatch)\n", name);
        fails++;
        return;
    }
    printf("ok    %s\n", name);
}

static void expect_quote(const char *name, const wchar_t *in, const wchar_t *want) {
    wchar_t out[PATCHBAY_ARG_MAX * 2 + 16];
    int n = patchbay_arg_quote(in, out, sizeof out / sizeof out[0]);
    if (n < 0 || wcscmp(out, want) != 0) {
        printf("FAIL  %s (quote)\n", name);
        fails++;
        return;
    }
    printf("ok    %s\n", name);
}

int main(void) {
    const wchar_t *good = L"patchbay://install?mod=a&source=bitmod.app&v=1";
    wchar_t longbuf[PATCHBAY_ARG_MAX + 32];
    wchar_t with_quote[128];
    wchar_t with_ctrl[128];
    wchar_t bel[64];
    size_t i, n;

    /* 1. brak */
    expect_pick("brak argumentów", L"", 0, NULL);
    expect_pick("same spacje", L"   \t  ", 0, NULL);
    expect_ok("pusty string", L"", 0);

    /* 2. poprawny link */
    expect_ok("poprawny link", good, 1);
    expect_pick("poprawny (bez cudzysłowu)", good, 1, good);
    expect_pick("poprawny (w cudzysłowie)", L"\"patchbay://install?mod=a&source=bitmod.app&v=1\"", 1, good);
    expect_ok("PATCHBAY:// wielkość liter", L"PATCHBAY://install?mod=a&source=bitmod.app&v=1", 1);
    /* Prefiks patchbay:// — ukośnik po install zostaje dla Javy (BitmodInstall). */
    expect_ok("ukośnik po install", L"patchbay://install/?mod=a&source=bitmod.app&v=1", 1);
    expect_pick("pick ukośnik po install", L"patchbay://install/?mod=a&source=bitmod.app&v=1",
                1, L"patchbay://install/?mod=a&source=bitmod.app&v=1");
    expect_pick("tylko pierwszy token",
                L"patchbay://install?mod=a&source=bitmod.app&v=1 -jar evil.jar",
                1, good);

    /* 3. -jar / -D… — ignoruj (pierwszy token nie jest patchbay://) */
    expect_pick("ignoruj -jar x", L"-jar x", 0, NULL);
    expect_pick("ignoruj -Dfoo=bar", L"-Dfoo=bar", 0, NULL);
    expect_pick("ignoruj -agentlib", L"-agentlib:jdwp=transport=dt_socket", 0, NULL);
    expect_pick("ignoruj --add-opens", L"--add-opens=java.base/java.lang=ALL-UNNAMED", 0, NULL);
    expect_ok("nie-patchbay https", L"https://bitmod.app/", 0);
    expect_ok("patchbay bez //", L"patchbay:install", 0);

    /* 4. cudzysłów w środku URL → ok + quote z \" */
    wcscpy(with_quote, L"patchbay://install?mod=a\"b&source=bitmod.app&v=1");
    expect_ok("link z cudzysłowem w środku", with_quote, 1);
    expect_quote("quote z \" w środku", with_quote,
                 L"\"patchbay://install?mod=a\\\"b&source=bitmod.app&v=1\"");
    expect_pick("pick z \\\" w ogonie WinMain",
                L"\"patchbay://install?mod=a\\\"b&source=bitmod.app&v=1\"",
                1, with_quote);

    /* 5. bardzo długi → ignoruj */
    wcscpy(longbuf, L"patchbay://");
    for (i = wcslen(longbuf); i < PATCHBAY_ARG_MAX + 8; i++) longbuf[i] = L'x';
    longbuf[i] = 0;
    expect_ok("za długi (>2048)", longbuf, 0);
    expect_pick("pick za długiego", longbuf, 0, NULL);

    wcscpy(longbuf, L"patchbay://");
    for (i = wcslen(longbuf); i < PATCHBAY_ARG_MAX; i++) longbuf[i] = L'y';
    longbuf[PATCHBAY_ARG_MAX] = 0;
    expect_ok("dokładnie 2048", longbuf, 1);

    /* 6. znaki sterujące */
    wcscpy(with_ctrl, L"patchbay://install?mod=a");
    n = wcslen(with_ctrl);
    with_ctrl[n] = 0x01;
    with_ctrl[n + 1] = 0;
    expect_ok("znak sterujący w URL", with_ctrl, 0);
    expect_pick("pick ze sterującym", with_ctrl, 0, NULL);

    wcscpy(bel, L"patchbay://xy");
    bel[12] = 0x07;
    bel[13] = 0;
    expect_ok("BEL w URL", bel, 0);

    /* Literalne %00 (nie bajt NUL): C przepuszcza; Java BitmodInstall odmawia % w query. */
    expect_ok("literalne %00 w query", L"patchbay://install?mod=a%00&source=bitmod.app&v=1", 1);

    expect_quote("quote trailing backslash", L"patchbay://x\\", L"\"patchbay://x\\\\\"");
    expect_quote("quote zwykły", good, L"\"patchbay://install?mod=a&source=bitmod.app&v=1\"");

    if (fails) {
        printf("PATCHBAY_ARG_SELFTEST_FAIL %d\n", fails);
        return 1;
    }
    printf("PATCHBAY_ARG_SELFTEST_OK\n");
    return 0;
}
