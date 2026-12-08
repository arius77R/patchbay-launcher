/*
 * Filter + quote one Windows command-line argument for Patchbay Launcher.
 * Only a single patchbay://… value is forwarded to Java (never JVM options).
 * Portable: no Windows headers; selftest compiles with clang/gcc on macOS/Linux.
 */
#ifndef PATCHBAY_ARG_H
#define PATCHBAY_ARG_H

#include <stddef.h>
#include <wchar.h>

/* Max accepted URL length in characters (not counting NUL). Longer → ignore. */
#define PATCHBAY_ARG_MAX 2048

/*
 * 1 when s is safe to forward: non-empty, ≤ PATCHBAY_ARG_MAX, no control chars
 * (U+0000…U+001F, U+007F), starts with "patchbay://" (ASCII, case-insensitive scheme).
 */
int patchbay_arg_ok(const wchar_t *s);

/*
 * Write s into out as one CreateProcess / CommandLineToArgvW argument (always quoted).
 * Returns number of wchar_t written excluding NUL, or -1 if out is too small / s is NULL.
 */
int patchbay_arg_quote(const wchar_t *s, wchar_t *out, size_t out_chars);

/*
 * From WinMain's args tail (text after the exe path): take the first argv token only.
 * If it passes patchbay_arg_ok, copy the unquoted token into out (NUL-terminated).
 * Returns 1 when accepted, 0 when missing / ignored (no error UI).
 */
int patchbay_arg_pick(const wchar_t *args_tail, wchar_t *out, size_t out_chars);

#endif
