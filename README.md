<p align="center"><img src="icon/patchbay-launcher.svg" width="128" alt="Patchbay Launcher icon"></p>

# Patchbay Launcher

A small desktop app for macOS, Windows and Linux that installs, updates and opens [Patchbay](https://github.com/shaboogen-dev/Patchbay), the mod loader for Bitwig Studio, without Terminal or a console window. It also downloads and updates mods, devices and themes from GitHub.

> **0.9.20 is the last version.** Patchbay now does most of what the launcher did (updates, maps, mods, devices and themes from GitHub sources, its own Library), so the launcher ends here. When Patchbay 1.0 is out, use [Patchbay](https://github.com/shaboogen-dev/Patchbay) itself. 0.9.20 keeps working with Patchbay 0.36 until then.

> **Official source.** The official Patchbay Launcher is only published at [github.com/arius77R/patchbay-launcher](https://github.com/arius77R/patchbay-launcher). Other copies or renamed versions are not made or supported by me.

> **Unofficial, made and supported by [Marius R (arius77R)](https://github.com/arius77R).** Patchbay Launcher is a separate project from Patchbay: it is not made by the authors of Patchbay, the mods or the devices it downloads, nor by Bitwig GmbH. **Questions and problems with the launcher go to this repository's [Issues](../../issues)**, not to Patchbay. Bitwig and Bitwig Studio are trademarks of Bitwig GmbH.
>
> **Bitmod** is a separate site; not affiliated with Bitwig or with this launcher.
>
> **Beta.** Patchbay itself is not at 1.0 yet and some of what the launcher relies on (release file names, the mods folder layout) may still change. The launcher will follow those changes.

<p align="center"><img src="docs/screenshots/mods.png" width="820" alt="Browse, Mods: categories, catalogue with checkboxes, status and details"></p>

## Download

Get the latest version from [Releases](../../releases):

| System | File | First start |
|---|---|---|
| macOS (tested on macOS 27.2 on Apple M6 and macOS 26 Tahoe on Intel) | `Patchbay-Launcher-<version>-macos.dmg` | Drag the app to Applications. If macOS blocks it, open **System Settings → Privacy & Security** and click **Open Anyway**. |
| Windows 10 / 11, 64-bit (tested on Windows 10) | `Patchbay-Launcher-<version>-windows.zip` | Unzip, open the `Patchbay Launcher` folder and start `Patchbay Launcher.exe`. If SmartScreen appears, click **More info → Run anyway**. |
| Linux x64 (**beta, testers wanted**) | `Patchbay-Launcher-<version>-linux.tar.gz` | `tar -xzf` it, then run `Patchbay-Launcher/patchbay-launcher`. The launcher offers to add itself to the applications menu. Needs Bitwig from bitwig.com (`/opt/bitwig-studio`); with Bitwig from Flathub, install a Java 21 runtime (not "headless"). |

The app is not signed (no Apple Developer ID, no Windows code-signing certificate), which is why the system asks once.

### No sound from the audio interface (macOS)

No sound from your audio interface in Bitwig started from the launcher? System Settings › Privacy & Security › Microphone → turn on Patchbay Launcher.

### If Windows Security blocks it

Windows Security (Defender) may wrongly flag the launcher or Patchbay: neither is signed, and both start Java and change program files when they update. If it quarantines or blocks them:

1. **Get it back:** Windows Security → **Virus & threat protection → Protection history**, open the entry and choose **Actions → Restore** (or **Allow on device**).
2. **Keep it from happening again:** Virus & threat protection → **Manage settings → Exclusions → Add or remove exclusions → Add an exclusion → Folder**, and add the `Patchbay Launcher` folder and `%LOCALAPPDATA%\PatchbayLauncher` (where the launcher keeps Patchbay).
3. **If Ransomware protection is on** (Controlled folder access) and blocks saving: Virus & threat protection → **Ransomware protection → Allow an app through Controlled folder access**, and add `Patchbay Launcher.exe` and Bitwig's `javaw.exe`.
4. **Smart App Control** (Windows 11) can also block an unsigned app. Turning it off (App & browser control → Smart App Control) is a last resort: on a Windows 11 without recent updates it can only be turned back on by reinstalling Windows.
5. **Report the false positive** to Microsoft at [microsoft.com/wdsi/filesubmission](https://www.microsoft.com/en-us/wdsi/filesubmission), so the next update stops flagging it.

**Requirement:** Bitwig Studio must be installed. The launcher runs on the Java that comes with Bitwig, so nothing else is needed.

## What it does

- **Patchbay:** lists Patchbay releases, downloads and unpacks the one for your system, carries your mods and themes over to the new version, keeps the previous version, and opens Patchbay in the launcher window (**Go Patchbay**). It notifies you when a new version is out. **Restore Patchbay's mods** puts back the frameworks that came with Patchbay if one was uninstalled.
- **My gear and Browse:** My gear lists what you have installed (mods, devices, themes) to switch on and off, update and uninstall; Browse lists everything your sources offer, with "+ get" on what you don't have yet. Both have the categories at the left and Show, Author, Sort and Search over the list.
- **Mods:** a catalogue from the mod repositories with checkboxes, "Tick all", "Update all" and details. Filter by Show, Author and Search; the **ON** and **OFF** keys under the list show only the switched-on or only the switched-off mods. It checks each mod against your Bitwig the way Patchbay does (with the map packs in the installed Patchbay), shows which mods won't run on your Bitwig and why, and lets you show only the ones that work. Mods are installed the same way as Patchbay's own **Add Mod…**, with a SHA-256 check and their required mods. The details show the mod's picture, its guide and the author's links.
- **Devices:** `.bwdevice`, `.bwmodulator` and `.bwmodule` files, picked for your Bitwig version, checked against GitHub and added to Patchbay's Device Folders. The same Show, Author, Search, ON and OFF as in Mods.
- **Themes:** `.bte` colour themes for Patchbay's **Framework: Themes**, with a preview, installed into the active Patchbay's `components/` folder. "Use this theme" picks it in Patchbay's settings (Patchbay must be closed); restart Bitwig from Patchbay to see it.
- **Sources:** built-in and your own GitHub repositories for Patchbay, mods, devices and themes; switch them on and off, add, edit, remove. **Source list** finds repositories by topic (`patchbay-mod`, `patchbay-devices`, `patchbay-themes`), **Recommended** shows the list in [arius77R/bitwig-mods-list](https://github.com/arius77R/bitwig-mods-list).
- **Updates itself:** shows when a new Patchbay Launcher release is out and installs it with one click (from 0.9.3 on).
- **Connection lamp and progress:** a lamp on the bottom bar shows whether GitHub answers, is offline or holds requests back (with the time they come back); a thin line under it shows loading and how far an install got.
- **Look:** a dark graphite look with one orange accent, and a light one (sun and moon on the bottom bar).
- **Languages:** English, Deutsch, Français. Other system languages use English.
- **Guide:** a Guide button on the bottom bar opens the guide in the app, offline. Read it here too: [Guide](docs/GUIDE.md).

| Patchbay | Devices |
|---|---|
| ![Patchbay section](docs/screenshots/patchbay.png) | ![Devices section](docs/screenshots/devices.png) |
| **Themes** | **Sources** |
| ![Themes section](docs/screenshots/themes.png) | ![Sources section](docs/screenshots/sources.png) |

Built-in sources: [shaboogen-dev/Patchbay](https://github.com/shaboogen-dev/Patchbay), [shaboogen-dev/Mods](https://github.com/shaboogen-dev/Mods), [polarity/bitwig-mods](https://github.com/polarity/bitwig-mods), [polarity/bitwig-devices](https://github.com/polarity/bitwig-devices), [csabacsaba/bw6themes](https://github.com/csabacsaba/bw6themes). The theme source is borrowed for now, mainly to test the Themes section (MIT licence; its author hasn't been asked yet, so thanks to csabacsaba), and may change.

GitHub allows 60 requests an hour without signing in (and 10 a minute for its search, which the launcher uses only on Sources › Source list); the launcher keeps answers for 20 minutes, reads the known sources from the list's catalog.json when there is one, and the connection lamp says when the limit is reached and when GitHub counts again.

## Install links (bitmod.app)

[bitmod.app](https://bitmod.app) lists community mods and can open an **Install in launcher** link:

```
patchbay://install?mod=<slug>&source=bitmod.app&v=1
```

With **Settings › Open patchbay:// links in this launcher** on (or after answering Yes to the first-run question), the system opens that link in this app. The launcher comes to the front, fetches `https://bitmod.app/mods/<slug>/install.json`, asks you to confirm (name, version, author, Source: Bitmod), downloads only the listed github.com asset, checks SHA-256, and installs like **Add Mod…**. A matching checksum only shows that the file matches Bitmod's listing. Successful installs are remembered as **Source: Bitmod** in My gear (not "not in sources"); a settings backup includes that origin. Spec for other launchers: [bitmod.app/launchers](https://bitmod.app/launchers).

**Settings › Check Bitmod for updates of mods installed from it** (on by default) lets My gear / Browse refresh ask bitmod.app for a newer listing of those mods — only the mod's slug is sent, no account or other personal data. Newer versions show as **update** (Available column) like GitHub catalogue updates; **Update** / **Update all** confirm once, then use the same GitHub-host and SHA-256 rules as the install link. Turn the switch off to stop those checks (links still work). If the same mod is also in a GitHub source, GitHub wins and Bitmod is not queried for it.

After you confirm: if Patchbay isn't installed yet, the launcher offers to install the latest Patchbay and then add the mod (same download as the Patchbay tab). If Patchbay is there but your Bitwig has no map, it offers the map pack the same way as Go Patchbay (**Get the map** / **Add mod anyway** / Cancel; "Don't ask again" is shared). Failures (network, missing Bitwig, GitHub limit) show a short dialog — never a silent return. The mod is then selected in My gear; if Show=Compatible would hide it, the list switches to All.

If that mod is already in the active Patchbay's mods folder (same `mod_id`, or name/slug when `mod_id` is missing), the launcher does not install it again: same or older listed version → **already installed (version X)** with no Install button; a newer listed version → **Update X → Y** (same checks). When the versions can't be compared, it only shows information.

If several apps register `patchbay://`, the operating system chooses which one opens — the launcher does not fight that; Settings then shows **Another app handles patchbay:// links (path)**. Every mod page on Bitmod also keeps a plain download. On macOS the app uses a native stub so links reach the running window (a plain `java -jar` copy is seen as another Java app by the system).

## For mod authors

The launcher finds mods in GitHub releases on its own, but only in repositories that follow one layout: one `<mod-id>-<version>.zip` per mod for every system, the same `mod.json` in the repository at `<mod-id>/mod.json`, and a mod name that starts with a category from a fixed list, for example `Arranger: Add Automation Points`. [shaboogen-dev/Mods](https://github.com/shaboogen-dev/Mods) and [polarity/bitwig-mods](https://github.com/polarity/bitwig-mods) already work this way.

Full rules, the list of categories, a checklist and a ready-made prompt for an AI agent: [Publishing mods](docs/PUBLISHING.md).

## Where it keeps things

| | macOS | Windows | Linux |
|---|---|---|---|
| Patchbay versions, devices, cache, settings | `~/Library/Application Support/PatchbayLauncher/` | `%LOCALAPPDATA%\PatchbayLauncher\` | `~/.local/share/PatchbayLauncher/` |
| Patchbay's own settings (read and updated) | `~/Library/Application Support/BML/` | `%LOCALAPPDATA%\BML\` | `~/.config/bml/` |

## Fonts

The launcher bundles [Inter](https://rsms.me/inter/) and [JetBrains Mono](https://www.jetbrains.com/lp/mono/), both under the SIL Open Font License 1.1 (`res/fonts/`).

## Classic Look

The Classic look (Bevel, Gel and Glass, light and dark, with a colour choice or a colour of your own) is [Classic Look](https://github.com/asanielofficial/Classic-Look) by asanielofficial, used with their permission: the palettes in `res/themes.json` and its drawing recipes, ported to Swing in `src/ClassicLook.java`.

## Building

Requires JDK 21. MinGW-w64 (`x86_64-w64-mingw32-gcc`) is optional, for the Windows `.exe`.

```sh
./build.sh                    # build/launcher.jar, macOS .zip, Linux .tar.gz, Windows .zip
macos/build-dmg.command       # on a Mac, after build.sh: build/…-macos.dmg
```

| Folder | Contents |
|---|---|
| `src/` | The app (Java Swing, only `java.base` and `java.desktop`). `Platform.java` holds everything that differs between macOS and Windows. |
| `macos/app/` | The `.app` bundle without `launcher.jar`; its start script finds Java inside `Bitwig Studio.app`. |
| `macos/dmg/` | Disk image background and install note. |
| `linux/` | The Linux start script (finds Java the way Patchbay's `loader/platform.sh` does, Bitwig's own first) and its README. |
| `windows/` | `Patchbay Launcher.exe` source (C): finds `javaw.exe` from Bitwig the way Patchbay's `find-java.cmd` does, then starts `app\launcher.jar` without a console. |
| `icon/` | The app icon (SVG). |
| `test/fixtures/` | Sample GitHub API responses for the offline self-test. |

Offline self-test (also needs a Patchbay release ZIP and a few mod ZIPs in the fixtures folder):

```sh
java -Dlauncher.data=<empty dir> -Dlauncher.bmlsettings=<empty dir> \
     -jar build/launcher.jar --selftest <BML zip> <version> test/fixtures
```

Add `-Dlauncher.os=mac`, `windows` or `linux` (with that system's Patchbay ZIP) to test each system's code paths on any system.

## License

[MIT](LICENSE)
