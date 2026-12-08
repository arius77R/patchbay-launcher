/*
 * Patchbay Launcher.exe: starts app\launcher.jar on the Java that ships with Bitwig Studio
 * (javaw.exe, so no console window), the way Patchbay's own bml-ui.cmd finds it. It passes its own
 * path as -Dlauncher.exe so the launcher can make Start menu and desktop shortcuts to it.
 * The Java's output goes to %LOCALAPPDATA%\PatchbayLauncher\logs\launcher.log.
 *
 * Java, in order: PATCHBAY_LAUNCHER_JAVA; the Bitwig chosen in Patchbay's settings
 * (%LOCALAPPDATA%\BML\bml.properties, bitwig.executable); %ProgramFiles%\Bitwig Studio; "Bitwig Studio" or
 * "Program Files\Bitwig Studio" on another fixed drive; JAVA_HOME; else the user is asked for Bitwig's folder.
 * A Bitwig found on another drive or chosen is saved as bitwig.executable, where Patchbay looks for it too.
 *
 * Build: x86_64-w64-mingw32-gcc -municode -mwindows -O2 -s launcher.c patchbay_arg.c resources.o -lole32 -luuid -o "Patchbay Launcher.exe"
 *
 * Only one trailing argument is forwarded to Java, and only when it is a patchbay://
 * URL (see patchbay_arg.c). Anything else is dropped silently so registry / CLI junk
 * cannot become a JVM switch (-jar, -D…, -agentlib, …).
 */
#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#include <windows.h>
#include <shobjidl.h>
#include <stdio.h>
#include <wchar.h>
#include "props.h"
#include "patchbay_arg.h"

#define LONG_PATH 4096

static int is_file(const wchar_t *p) {
    DWORD a = GetFileAttributesW(p);
    return a != INVALID_FILE_ATTRIBUTES && !(a & FILE_ATTRIBUTE_DIRECTORY);
}

static int lang(void) { return PRIMARYLANGID(GetUserDefaultUILanguage()); }

static const wchar_t *pick(const wchar_t *de, const wchar_t *fr, const wchar_t *en) {
    return lang() == LANG_GERMAN ? de : lang() == LANG_FRENCH ? fr : en;
}

static void fail(const wchar_t *de, const wchar_t *fr, const wchar_t *en) {
    MessageBoxW(NULL, pick(de, fr, en), L"Patchbay Launcher", MB_OK | MB_ICONERROR);
}

/* A question with OK and Cancel; 1 for OK. */
static int ask(const wchar_t *de, const wchar_t *fr, const wchar_t *en, UINT icon) {
    return MessageBoxW(NULL, pick(de, fr, en), L"Patchbay Launcher", MB_OKCANCEL | icon) == IDOK;
}

/* The folder part of a path, without the trailing backslash. */
static void parent(wchar_t *p) {
    wchar_t *s = wcsrchr(p, L'\\');
    if (s) *s = 0;
}

static int env(const wchar_t *name, wchar_t *out, DWORD size) {
    DWORD n = GetEnvironmentVariableW(name, out, size);
    return n > 0 && n < size;
}

/* A whole file as text (NUL-terminated, to be freed); NULL when it can't be read. */
static char *read_all(const wchar_t *file) {
    FILE *f = _wfopen(file, L"rb");
    if (!f) return NULL;
    char *text = NULL;
    size_t n = 0;
    char buf[8192];
    for (size_t got; (got = fread(buf, 1, sizeof buf, f)) > 0; ) {
        char *more = realloc(text, n + got + 1);
        if (!more) { free(text); fclose(f); return NULL; }
        text = more;
        memcpy(text + n, buf, got);
        n += got;
    }
    fclose(f);
    if (!text) text = calloc(1, 1);
    else text[n] = 0;
    return text;
}

/* Patchbay's settings file: %LOCALAPPDATA%\BML\bml.properties; 0 without LOCALAPPDATA. */
static int settings_file(wchar_t *file, size_t size) {
    wchar_t base[LONG_PATH];
    if (!env(L"LOCALAPPDATA", base, LONG_PATH)) return 0;
    _snwprintf(file, size, L"%ls\\BML\\bml.properties", base);
    file[size - 1] = 0;
    return 1;
}

/* bitwig.executable in Patchbay's settings; 1 when found. */
static int bitwig_from_settings(wchar_t *out, size_t size) {
    wchar_t file[LONG_PATH];
    if (!settings_file(file, LONG_PATH)) return 0;
    char *text = read_all(file);
    if (!text) return 0;
    int found = bitwig_read(text, out, size);
    free(text);
    return found;
}

/* Saves bitwig_exe as bitwig.executable in Patchbay's settings, the rest of the file kept. */
static void save_bitwig(const wchar_t *bitwig_exe) {
    wchar_t file[LONG_PATH], dir[LONG_PATH];
    if (!settings_file(file, LONG_PATH)) return;
    wcscpy(dir, file);
    parent(dir);
    CreateDirectoryW(dir, NULL);
    char *old = read_all(file);
    size_t size = (old ? strlen(old) : 0) + 6 * wcslen(bitwig_exe) + 64;
    char *text = malloc(size);
    size_t n = text ? bitwig_write(old ? old : "", bitwig_exe, text, size) : 0;
    if (n > 0) {
        wchar_t temp[LONG_PATH];
        _snwprintf(temp, LONG_PATH, L"%ls.tmp", file);
        temp[LONG_PATH - 1] = 0;
        FILE *f = _wfopen(temp, L"wb");
        if (f) {
            int ok = fwrite(text, 1, n, f) == n;
            ok = fclose(f) == 0 && ok;
            if (!ok || !MoveFileExW(temp, file, MOVEFILE_REPLACE_EXISTING)) DeleteFileW(temp);
        }
    }
    free(text);
    free(old);
}

/* jre\bin\javaw.exe next to a Bitwig Studio.exe; 1 when both exist. */
static int java_beside(const wchar_t *bitwig_exe, wchar_t *java, size_t size) {
    wchar_t dir[LONG_PATH];
    wcsncpy(dir, bitwig_exe, LONG_PATH - 1);
    dir[LONG_PATH - 1] = 0;
    parent(dir);
    _snwprintf(java, size, L"%ls\\jre\\bin\\javaw.exe", dir);
    java[size - 1] = 0;
    return is_file(bitwig_exe) && is_file(java);
}

/* Bitwig in "Bitwig Studio" or "Program Files\Bitwig Studio" on any fixed drive; 1 when found. */
static int bitwig_on_drives(wchar_t *bitwig_exe, wchar_t *java, size_t size) {
    static const wchar_t *places[] = { L"%lc:\\Bitwig Studio\\Bitwig Studio.exe", L"%lc:\\Program Files\\Bitwig Studio\\Bitwig Studio.exe" };
    DWORD drives = GetLogicalDrives();
    for (wchar_t d = L'A'; d <= L'Z'; d++) {
        if (!(drives & (1u << (d - L'A')))) continue;
        wchar_t root[] = { d, L':', L'\\', 0 };
        if (GetDriveTypeW(root) != DRIVE_FIXED) continue;
        for (size_t i = 0; i < sizeof places / sizeof places[0]; i++) {
            _snwprintf(bitwig_exe, size, places[i], d);
            bitwig_exe[size - 1] = 0;
            if (java_beside(bitwig_exe, java, size)) return 1;
        }
    }
    return 0;
}

/* The folder the user picks in Windows' folder dialog; 1 when one was picked. */
static int pick_folder(wchar_t *out, size_t size) {
    int picked = 0;
    if (FAILED(CoInitializeEx(NULL, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE))) return 0;
    IFileOpenDialog *dialog = NULL;
    if (SUCCEEDED(CoCreateInstance(&CLSID_FileOpenDialog, NULL, CLSCTX_INPROC_SERVER, &IID_IFileOpenDialog, (void **) &dialog))) {
        DWORD options = 0;
        dialog->lpVtbl->GetOptions(dialog, &options);
        dialog->lpVtbl->SetOptions(dialog, options | FOS_PICKFOLDERS | FOS_FORCEFILESYSTEM | FOS_PATHMUSTEXIST);
        dialog->lpVtbl->SetTitle(dialog, pick(L"Ordner von Bitwig Studio wählen", L"Choisir le dossier de Bitwig Studio", L"Choose the Bitwig Studio folder"));
        IShellItem *item = NULL;
        if (SUCCEEDED(dialog->lpVtbl->Show(dialog, NULL)) && SUCCEEDED(dialog->lpVtbl->GetResult(dialog, &item))) {
            PWSTR path = NULL;
            if (SUCCEEDED(item->lpVtbl->GetDisplayName(item, SIGDN_FILESYSPATH, &path))) {
                wcsncpy(out, path, size - 1);
                out[size - 1] = 0;
                picked = 1;
                CoTaskMemFree(path);
            }
            item->lpVtbl->Release(item);
        }
        dialog->lpVtbl->Release(dialog);
    }
    CoUninitialize();
    return picked;
}

/* Asks for Bitwig's folder until one with Bitwig Studio.exe and its Java is picked; 0 when the user gives up. */
static int ask_for_bitwig(wchar_t *bitwig_exe, wchar_t *java, size_t size) {
    if (!ask(L"Bitwig Studio wurde an seinem üblichen Ort nicht gefunden.\n\nKlicke auf OK und wähle den Ordner, in dem Bitwig Studio installiert ist (den mit Bitwig Studio.exe).",
             L"Bitwig Studio est introuvable à son emplacement habituel.\n\nCliquez sur OK et choisissez le dossier où Bitwig Studio est installé (celui qui contient Bitwig Studio.exe).",
             L"Bitwig Studio wasn't found in its usual place.\n\nClick OK and choose the folder Bitwig Studio is installed in (the one with Bitwig Studio.exe).",
             MB_ICONINFORMATION)) return 0;
    for (;;) {
        wchar_t folder[LONG_PATH];
        if (!pick_folder(folder, LONG_PATH)) return 0;
        _snwprintf(bitwig_exe, size, L"%ls\\Bitwig Studio.exe", folder);
        bitwig_exe[size - 1] = 0;
        if (java_beside(bitwig_exe, java, size)) return 1;
        if (!ask(L"In diesem Ordner sind Bitwig Studio.exe und sein Ordner jre nicht.\n\nKlicke auf OK und wähle den Ordner von Bitwig Studio.",
                 L"Ce dossier ne contient pas Bitwig Studio.exe et son dossier jre.\n\nCliquez sur OK et choisissez le dossier de Bitwig Studio.",
                 L"That folder doesn't have Bitwig Studio.exe and its jre folder.\n\nClick OK and choose the Bitwig Studio folder.",
                 MB_ICONWARNING)) return 0;
    }
}

static int find_java(wchar_t *java, size_t size) {
    wchar_t buf[LONG_PATH], file[LONG_PATH];
    if (env(L"PATCHBAY_LAUNCHER_JAVA", buf, LONG_PATH) && is_file(buf)) {
        wcsncpy(java, buf, size - 1);
        java[size - 1] = 0;
        return 1;
    }
    if (bitwig_from_settings(buf, LONG_PATH) && java_beside(buf, java, size)) return 1;
    if (env(L"ProgramFiles", buf, LONG_PATH)) {
        _snwprintf(file, LONG_PATH, L"%ls\\Bitwig Studio\\Bitwig Studio.exe", buf);
        file[LONG_PATH - 1] = 0;
        if (java_beside(file, java, size)) return 1;
    }
    if (bitwig_on_drives(file, java, size)) {
        save_bitwig(file);
        return 1;
    }
    if (env(L"JAVA_HOME", buf, LONG_PATH)) {
        _snwprintf(java, size, L"%ls\\bin\\javaw.exe", buf);
        java[size - 1] = 0;
        if (is_file(java)) return 1;
    }
    if (ask_for_bitwig(file, java, size)) {
        save_bitwig(file);
        return 1;
    }
    return 0;
}

/* An append-only handle to the launcher's log for the child's output; INVALID_HANDLE_VALUE when it can't be made. */
static HANDLE open_log(void) {
    wchar_t base[LONG_PATH], path[LONG_PATH];
    if (!env(L"LOCALAPPDATA", base, LONG_PATH)) return INVALID_HANDLE_VALUE;
    _snwprintf(path, LONG_PATH, L"%ls\\PatchbayLauncher", base);
    CreateDirectoryW(path, NULL);
    _snwprintf(path, LONG_PATH, L"%ls\\PatchbayLauncher\\logs", base);
    CreateDirectoryW(path, NULL);
    _snwprintf(path, LONG_PATH, L"%ls\\PatchbayLauncher\\logs\\launcher.log", base);
    path[LONG_PATH - 1] = 0;
    SECURITY_ATTRIBUTES sa = { sizeof sa, NULL, TRUE };
    return CreateFileW(path, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE, &sa, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
}

int WINAPI wWinMain(HINSTANCE h, HINSTANCE prev, PWSTR args, int show) {
    (void) h; (void) prev; (void) show;
    wchar_t exe[LONG_PATH], dir[LONG_PATH], jar[LONG_PATH], java[LONG_PATH];
    DWORD n = GetModuleFileNameW(NULL, exe, LONG_PATH);
    if (n == 0 || n >= LONG_PATH) return 1;
    wcscpy(dir, exe);
    parent(dir);
    _snwprintf(jar, LONG_PATH, L"%ls\\app\\launcher.jar", dir);
    jar[LONG_PATH - 1] = 0;
    if (!is_file(jar)) {
        fail(L"Die Datei app\\launcher.jar fehlt neben dem Programm.\n\nEntpacke die ganze ZIP-Datei in einen Ordner und starte Patchbay Launcher.exe von dort (nicht aus der ZIP-Vorschau).",
             L"Le fichier app\\launcher.jar est absent à côté du programme.\n\nDécompressez tout le fichier ZIP dans un dossier et lancez Patchbay Launcher.exe depuis celui-ci (pas depuis l'aperçu du ZIP).",
             L"app\\launcher.jar is missing next to the program.\n\nUnpack the whole ZIP file into one folder and run Patchbay Launcher.exe from there (not from the ZIP preview).");
        return 2;
    }
    if (!find_java(java, LONG_PATH)) {
        fail(L"Bitwig Studio wurde nicht gefunden.\n\nPatchbay Launcher läuft mit der Java von Bitwig Studio. Installiere Bitwig Studio und starte Patchbay Launcher erneut; liegt es in einem eigenen Ordner, wähle diesen Ordner, wenn der Launcher danach fragt.",
             L"Bitwig Studio est introuvable.\n\nPatchbay Launcher utilise le Java fourni avec Bitwig Studio. Installez Bitwig Studio et relancez Patchbay Launcher ; s'il est dans un autre dossier, choisissez ce dossier quand le launcher le demande.",
             L"Bitwig Studio wasn't found.\n\nPatchbay Launcher runs on the Java that comes with Bitwig Studio. Install Bitwig Studio and run Patchbay Launcher again; if it's in a folder of its own, choose that folder when the launcher asks.");
        return 3;
    }
    /* args = WinMain tail after the exe. Forward at most one quoted patchbay://… value. */
    static wchar_t cmd[3 * LONG_PATH + PATCHBAY_ARG_MAX + 64];
    static wchar_t link[PATCHBAY_ARG_MAX + 1];
    static wchar_t quoted[PATCHBAY_ARG_MAX * 2 + 8];
    if (patchbay_arg_pick(args, link, sizeof link / sizeof link[0])
        && patchbay_arg_quote(link, quoted, sizeof quoted / sizeof quoted[0]) > 0)
        _snwprintf(cmd, sizeof cmd / sizeof cmd[0], L"\"%ls\" \"-Dlauncher.exe=%ls\" -jar \"%ls\" %ls", java, exe, jar, quoted);
    else
        _snwprintf(cmd, sizeof cmd / sizeof cmd[0], L"\"%ls\" \"-Dlauncher.exe=%ls\" -jar \"%ls\"", java, exe, jar);
    cmd[sizeof cmd / sizeof cmd[0] - 1] = 0;

    STARTUPINFOW si;
    PROCESS_INFORMATION pi;
    ZeroMemory(&si, sizeof si);
    ZeroMemory(&pi, sizeof pi);
    si.cb = sizeof si;
    HANDLE log = open_log();
    BOOL inherit = FALSE;
    if (log != INVALID_HANDLE_VALUE) {
        si.dwFlags = STARTF_USESTDHANDLES;
        si.hStdInput = NULL;
        si.hStdOutput = log;
        si.hStdError = log;
        inherit = TRUE;
    }
    if (!CreateProcessW(java, cmd, NULL, NULL, inherit, CREATE_NO_WINDOW, NULL, dir, &si, &pi)) {
        wchar_t msg[LONG_PATH + 256];
        _snwprintf(msg, sizeof msg / sizeof msg[0], L"Java could not be started (error %lu):\n%ls", GetLastError(), java);
        msg[sizeof msg / sizeof msg[0] - 1] = 0;
        MessageBoxW(NULL, msg, L"Patchbay Launcher", MB_OK | MB_ICONERROR);
        if (log != INVALID_HANDLE_VALUE) CloseHandle(log);
        return 4;
    }
    CloseHandle(pi.hThread);
    CloseHandle(pi.hProcess);
    if (log != INVALID_HANDLE_VALUE) CloseHandle(log);
    return 0;
}
