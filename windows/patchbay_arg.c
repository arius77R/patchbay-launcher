#include "patchbay_arg.h"

static int is_control(wchar_t c) {
    return c < 0x20 || c == 0x7F;
}

static int starts_patchbay(const wchar_t *s) {
    static const wchar_t pref[] = L"patchbay://";
    size_t i;
    for (i = 0; pref[i]; i++) {
        wchar_t a = s[i], b = pref[i];
        if (a >= L'A' && a <= L'Z') a = (wchar_t)(a - L'A' + L'a');
        if (a != b) return 0;
    }
    return 1;
}

int patchbay_arg_ok(const wchar_t *s) {
    size_t n;
    if (s == NULL || s[0] == 0) return 0;
    for (n = 0; s[n]; n++) {
        if (n >= PATCHBAY_ARG_MAX) return 0;
        if (is_control(s[n])) return 0;
    }
    return starts_patchbay(s);
}

int patchbay_arg_quote(const wchar_t *s, wchar_t *out, size_t out_chars) {
    size_t o = 0;
    if (s == NULL || out == NULL || out_chars < 3) return -1;
    /* Always quote so the value cannot be read as a JVM switch. */
    out[o++] = L'"';
    for (;;) {
        size_t backslashes = 0;
        while (s[0] == L'\\') { backslashes++; s++; }
        if (s[0] == 0) {
            /* Trailing backslashes before the closing quote: double them. */
            while (backslashes--) {
                if (o + 2 >= out_chars) return -1;
                out[o++] = L'\\';
                out[o++] = L'\\';
            }
            break;
        }
        if (s[0] == L'"') {
            while (backslashes--) {
                if (o + 2 >= out_chars) return -1;
                out[o++] = L'\\';
                out[o++] = L'\\';
            }
            if (o + 2 >= out_chars) return -1;
            out[o++] = L'\\';
            out[o++] = L'"';
            s++;
            continue;
        }
        while (backslashes--) {
            if (o + 1 >= out_chars) return -1;
            out[o++] = L'\\';
        }
        if (o + 1 >= out_chars) return -1;
        out[o++] = *s++;
    }
    if (o + 1 >= out_chars) return -1;
    out[o++] = L'"';
    out[o] = 0;
    return (int)o;
}

/* Skip ASCII space / tab (Windows command-line whitespace). */
static const wchar_t *skip_ws(const wchar_t *p) {
    while (p && (*p == L' ' || *p == L'\t')) p++;
    return p;
}

/*
 * Copy the first argv token from a Windows-style command-line tail into out.
 * Quoted: "…"; \" and doubled "" are treated as a literal quote inside.
 * Unquoted: until space/tab. Returns 1 when a token was copied.
 */
static int first_token(const wchar_t *p, wchar_t *out, size_t out_chars) {
    size_t o = 0;
    if (out == NULL || out_chars == 0) return 0;
    p = skip_ws(p);
    if (p == NULL || p[0] == 0) { out[0] = 0; return 0; }
    if (p[0] == L'"') {
        p++;
        while (p[0]) {
            if (p[0] == L'"') {
                if (p[1] == L'"') { /* doubled quote */
                    if (o + 1 >= out_chars) return 0;
                    out[o++] = L'"';
                    p += 2;
                    continue;
                }
                p++; /* end of quoted token */
                break;
            }
            if (p[0] == L'\\' && p[1] == L'"') {
                if (o + 1 >= out_chars) return 0;
                out[o++] = L'"';
                p += 2;
                continue;
            }
            if (o + 1 >= out_chars) return 0;
            out[o++] = *p++;
        }
    } else {
        while (p[0] && p[0] != L' ' && p[0] != L'\t') {
            if (o + 1 >= out_chars) return 0;
            out[o++] = *p++;
        }
    }
    out[o] = 0;
    return o > 0;
}

int patchbay_arg_pick(const wchar_t *args_tail, wchar_t *out, size_t out_chars) {
    wchar_t token[PATCHBAY_ARG_MAX + 1];
    if (out == NULL || out_chars == 0) return 0;
    out[0] = 0;
    if (args_tail == NULL || args_tail[0] == 0) return 0;
    if (!first_token(args_tail, token, sizeof token / sizeof token[0])) return 0;
    if (!patchbay_arg_ok(token)) return 0;
    if (wcslen(token) + 1 > out_chars) return 0;
    wcscpy(out, token);
    return 1;
}
