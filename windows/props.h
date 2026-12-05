/*
 * bitwig.executable in Patchbay's settings file (bml.properties, a Java properties file), read and written
 * without Windows calls so it can be tested anywhere. Read: ISO-8859-1 or UTF-8 text with Java's \ escapes.
 * Written: ASCII only, everything else as \uXXXX, as Java's Properties.store does with a stream.
 */
#ifndef PROPS_H
#define PROPS_H

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

static const char BITWIG_KEY[] = "bitwig.executable";

/* The value of the bitwig.executable line that starts at p (NULL: the line is another key). */
static const char *bitwig_value(const char *p) {
    while (*p == ' ' || *p == '\t') p++;
    size_t k = strlen(BITWIG_KEY);
    if (strncmp(p, BITWIG_KEY, k) != 0) return NULL;
    p += k;
    while (*p == ' ' || *p == '\t') p++;
    if (*p != '=' && *p != ':') return NULL;
    p++;
    while (*p == ' ' || *p == '\t') p++;
    return p;
}

/* One code point as UTF-8 into b; the bytes written. */
static size_t utf8_put(unsigned long c, unsigned char *b) {
    if (c < 0x80) { b[0] = (unsigned char) c; return 1; }
    if (c < 0x800) { b[0] = (unsigned char) (0xC0 | c >> 6); b[1] = (unsigned char) (0x80 | (c & 0x3F)); return 2; }
    b[0] = (unsigned char) (0xE0 | c >> 12); b[1] = (unsigned char) (0x80 | (c >> 6 & 0x3F)); b[2] = (unsigned char) (0x80 | (c & 0x3F));
    return 3;
}

/* bytes as UTF-8 into wide characters (UTF-16 on Windows); 0 when they aren't valid UTF-8. */
static int utf8_wide(const unsigned char *b, size_t n, wchar_t *out, size_t size) {
    size_t o = 0;
    for (size_t i = 0; i < n; ) {
        unsigned long c;
        int more;
        if (b[i] < 0x80) { c = b[i]; more = 0; }
        else if ((b[i] & 0xE0) == 0xC0) { c = b[i] & 0x1F; more = 1; }
        else if ((b[i] & 0xF0) == 0xE0) { c = b[i] & 0x0F; more = 2; }
        else if ((b[i] & 0xF8) == 0xF0) { c = b[i] & 0x07; more = 3; }
        else return 0;
        if (i + (size_t) more >= n) return 0;
        for (int m = 1; m <= more; m++) {
            if ((b[i + m] & 0xC0) != 0x80) return 0;
            c = c << 6 | (b[i + m] & 0x3F);
        }
        i += (size_t) more + 1;
        if (sizeof(wchar_t) == 2 && c > 0xFFFF) {
            if (o + 2 >= size) return 0;
            c -= 0x10000;
            out[o++] = (wchar_t) (0xD800 | c >> 10);
            out[o++] = (wchar_t) (0xDC00 | (c & 0x3FF));
        } else {
            if (o + 1 >= size) return 0;
            out[o++] = (wchar_t) c;
        }
    }
    out[o] = 0;
    return 1;
}

/* bitwig.executable from the text of a properties file; 1 when found. */
static int bitwig_read(const char *text, wchar_t *out, size_t size) {
    for (const char *line = text; line && *line; line = strchr(line, '\n') ? strchr(line, '\n') + 1 : NULL) {
        const char *p = bitwig_value(line);
        if (!p) continue;
        unsigned char raw[8192];
        size_t n = 0;
        int escaped = 0; /* \uXXXX makes the value UTF-8 here, whatever the file's own bytes are */
        for (; *p && *p != '\r' && *p != '\n' && n + 4 < sizeof raw; p++) {
            if (*p == '\\' && p[1] && p[1] != '\r' && p[1] != '\n') {
                p++;
                if (*p == 'u' && p[1] && p[2] && p[3] && p[4]) {
                    char hex[5] = { p[1], p[2], p[3], p[4], 0 };
                    n += utf8_put(strtoul(hex, NULL, 16), raw + n);
                    escaped = 1;
                    p += 4;
                } else raw[n++] = (unsigned char) (*p == 't' ? '\t' : *p);
            } else raw[n++] = (unsigned char) *p;
        }
        if (n == 0) return 0;
        if (utf8_wide(raw, n, out, size)) return 1;
        if (escaped || n >= size) return 0;
        for (size_t i = 0; i < n; i++) out[i] = (wchar_t) raw[i]; /* ISO-8859-1 */
        out[n] = 0;
        return 1;
    }
    return 0;
}

/*
 * The text of the properties file with bitwig.executable set to exe: the other lines kept as they are, an old
 * bitwig.executable line dropped, the new one at the end. 0 when it doesn't fit in out.
 */
static size_t bitwig_write(const char *old, const wchar_t *exe, char *out, size_t size) {
    size_t o = 0;
    for (const char *line = old; line && *line; ) {
        const char *end = strchr(line, '\n');
        size_t len = end ? (size_t) (end - line) + 1 : strlen(line);
        if (!bitwig_value(line)) {
            if (o + len + 1 >= size) return 0;
            memcpy(out + o, line, len);
            o += len;
            if (!end) out[o++] = '\n';
        }
        line = end ? end + 1 : NULL;
    }
    size_t k = strlen(BITWIG_KEY);
    if (o + k + 2 >= size) return 0;
    memcpy(out + o, BITWIG_KEY, k);
    o += k;
    out[o++] = '=';
    for (const wchar_t *c = exe; *c; c++) {
        if (o + 8 >= size) return 0;
        unsigned long v = (unsigned long) *c;
        if (v == '\\' || v == ':' || v == '=' || v == '#' || v == '!' || (v == ' ' && c == exe)) {
            out[o++] = '\\';
            out[o++] = (char) v;
        } else if (v >= 0x20 && v < 0x7F) out[o++] = (char) v;
        else o += (size_t) sprintf(out + o, "\\u%04lX", v & 0xFFFF);
    }
    out[o++] = '\n';
    out[o] = 0;
    return o;
}

#endif
