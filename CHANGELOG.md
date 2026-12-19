# Changelog

## 0.9.20

- **The last version of Patchbay Launcher.** Patchbay now does most of what the launcher did: it updates itself and its maps, gets mods, devices and themes from GitHub sources, and has its own Library. Two apps doing the same thing only confuse people, especially when it comes to support, so the launcher ends here. When Patchbay 1.0 is out, use Patchbay itself. This version keeps working with Patchbay 0.36 until then. Once Patchbay 1.0 is out, the launcher will no longer be supported.
- **Explore** (designed by Zacchino, made in collaboration). The tabs at the top are now **Explore**, **My Library** (was My gear) and **Sources**. Explore is the front page: **New** and **Featured** mods, **Top 5 mods** by downloads, **Recently updated**, the devices from your sources by type, a theme of the month and the guide. Downloads and dates are counted from the mod sources' releases on GitHub each time the launcher starts and on **Refresh**. Typing in Search, or opening a mod, goes to the full list (was Browse), with **Back to Explore**.
- **Classic look: the latest spec and a Customize section** (by asanielofficial). Selection in tables, lists, menus and Sources rows, tabs, ticks, field shade and effects follow Classic Look's spec. **Settings › Classic › Customize**: own title-bar, selection and background colours, typeface and text size, 15 effect sliders, saved presets, and theme-file import and export.

## 0.9.19

- **Devices downloaded but missing in Bitwig** ([#19](https://github.com/arius77R/patchbay-launcher/issues/19)). The launcher put on Patchbay's Device Folders list the build that was in view in the build list, so downloading a device while another build was shown could take the right build's folder off the list, and Bitwig no longer saw those devices. The list now always gets the build for the installed Bitwig, and the launcher puts it right each time the device list is read, not only after a download or an uninstall. It takes effect the next time Bitwig starts.
- **An expired or revoked GitHub token no longer stops everything.** GitHub answers every request made with such a token with an error, public sources included. The launcher now sets the token aside for that run, asks again without it, and marks it in Settings › GitHub tokens as *rejected by GitHub: expired or revoked*.

## 0.9.18

- **Launch Bitwig in Patchbay's window** ([#18](https://github.com/arius77R/patchbay-launcher/issues/18)). In Go Patchbay, Patchbay's Load button is replaced by **↳ Launch Bitwig**, as in #18's mockup: the same height as Patchbay's buttons, the accent colour and a soft glow that grows on hover. The tooltip says how many mods are ticked.
- **Private sources with a GitHub token.** Sources in private GitHub repositories work with a token of one's own. A source can be marked **Private repository** when it is added; without a token for its account, the token window opens. Several tokens can be kept, one per GitHub account, each with a description; the launcher sends each repository its own account's token, and only to GitHub's hosts. Tokens are listed in Settings › GitHub tokens (Add token…, Remove). They are kept in the system's secure storage: the Keychain on macOS, Windows' protected storage (DPAPI), the Secret Service on Linux. A private source has a green **private** mark and says which token it uses; a source GitHub doesn't show says **not found or private** with an **Add token…** button. An **ⓘ** beside the tick box and in Settings explains how to make a fine-grained token on github.com, with **Open GitHub**.
- **Devices: All builds** (asked by Funkboy Pablo). The build list in Devices starts with **All builds**: devices of every Bitwig build at once, each marked with its build. Patchbay's Device Folders still get only the build for the installed Bitwig, since two builds of a device share an ID. The choice is kept.

## 0.9.17

- **Classic look: Bevel, Gel and Glass, a colour of one's own and the theme's own window frames** (by asanielofficial, [#16](https://github.com/arius77R/patchbay-launcher/pull/16)). Windows Classic, Luna and Aero are now called Bevel, Gel and Glass; a saved choice carries over. *Custom…* under Colour opens a colour picker. On Windows and Linux the window and its dialogs get Classic's title bar and frame; on macOS the traffic lights stay and Classic's title colours sit behind them. Modern looks keep the system's frames.
- **Dashboard category.** Mods named `Dashboard: …` (such as josepi909's Project Preview and Project Browser) are listed under Dashboard, as in Patchbay, instead of Other. Added to the category list in `docs/PUBLISHING.md`.
- **Windows: a launcher in Program Files says why it can't update itself** and how to move it to a folder of one's own (settings, Patchbay and mods stay). The check now makes a small file in the folder, since Windows can report Program Files as writable when it is not.
- **Classic look: Classic Look's effects.** Gel and Glass buttons get gloss, an inner highlight and a hover glow; the title bar gets Gel's sheen or Glass's two reflections; the window body lightens toward the top (Glass adds a diagonal sheen); the front or hovered tab has a 2 px stripe. The strengths are the `effects` in `res/themes.json`. Bevel is unchanged.

## 0.9.16

- **macOS: audio inputs work in Bitwig started from the launcher, with nothing to click.** Since Patchbay moved into the launcher window (0.9.13), the launcher starts Bitwig, so macOS counted the launcher as responsible for Bitwig and its microphone permission decided whether Bitwig's audio inputs worked (0.9.15 asked for it once). The app now has a small helper, `Contents/Helpers/nohup`, that Patchbay's `launch-bitwig.sh` uses when it starts Bitwig: it runs the real `nohup` with responsibility disclaimed, so Bitwig is responsible for itself and its own microphone permission applies, as when it is opened from the Dock. Both Load buttons (the launcher's and Patchbay's) go this way. If the helper can't be used, the 0.9.15 behaviour stays (the launcher's own microphone permission).
- **A new launcher version is seen at once, and also while the launcher stays open.** The check for a newer launcher asks GitHub's latest release directly (with the kept answer and its ETag) instead of `catalog.json`, which GitHub regenerates only a few times a day, so 0.9.15 wasn't offered until the catalog caught up. The check runs at start and every 3 hours while the launcher is open.

## 0.9.15

- **macOS microphone permission.** The app's Info.plist declares `NSMicrophoneUsageDescription`, so Bitwig started from Patchbay Launcher can open audio-interface inputs. Without this key, macOS treats Bitwig as part of the launcher and blocks the device because the launcher had no Microphone entry.
- **Switch on clears Patchbay's Disable Mod list.** My gear › Switch on used to write only `mod.<id>=true`. A mod set aside with Patchbay's Disable Mod (`mods.disabled`) stayed Off after rebuild, while the status still said Switched on. Switch on now takes the id off `mods.disabled` first (same split / trim as choosing a theme), then writes the tick. The status says **Switched on** only after a read-back that the mod is On; otherwise **Not switched on: name: reason**.
- **macOS: the app runs on Intel Macs again (0.9.14 started only on Apple silicon).**
- **Windows: turning on install links no longer shows a false 'registry value is wrong' error (#15).** The control read is UTF-8 PowerShell (not `reg.exe` OEM), so a path with Ł / ü still matches.
- **My gear shows a mod disabled in Patchbay.** A mod set aside with *Disable Mod* in Patchbay's window now shows **Disabled in Patchbay** (Off) in My gear, also for mods that came with Patchbay, came from Bitmod or are in no source. Going back from Patchbay's window (← Launcher) reads the list again, so the change shows at once.
- **Show as tiles in Patchbay's window.** In Go Patchbay, Show is a row of tiles with a count on each: **All** (= Will load + Off), **Will load** (ticked), **Off** (unticked) and, after a line, **Disabled** (set aside with Disable Mod) with an orange dot while anything is set aside. A tooltip says what each means. The tiles drive Patchbay's own Show setting; a Patchbay whose window has another Show keeps its own list.
- **macOS: no second Patchbay icon in the Dock; Patchbay lives in the launcher's window.** The .app stub does not take a Dock tile; the launcher's own process keeps the name, icon and menu. Opening Patchbay's separate window, if you do, does not add a Dock tile either. Windows and Linux do not start a second Patchbay window for Go Patchbay or Load. Bitwig is not given `JAVA_TOOL_OPTIONS`.

## 0.9.14

- **Bitmod in the header.** The empty strip before the Patchbay tab shows the drawn **b** chip and the name **Bitmod** as a link to `https://bitmod.app` (hand cursor; only that host). Visible in Modern dark, Modern light and Classic.
- **Uninstall removes every folder for the mod id.** My gear › Uninstall deletes all `mods/` children whose folder name or `mod.json` id matches (named folder + a renamed leftover), clears Bitmod origin and in-memory Bitmod cache, rebuilds the list, and only then shows **Uninstalled: …**. If anything remains, the error names the path — never a success line over a leftover row.
- **Open on Bitmod.** In My gear, a Bitmod status mark (**Bitmod**, **on · Bitmod**, **off · Bitmod**, **update · Bitmod**) is clickable (hand cursor, tooltip **Open on Bitmod**) and opens the mod's page in the default browser. The details pane adds an **Open on Bitmod** button; install / already-installed dialogs offer **View on Bitmod**. Only `https://bitmod.app/…` is opened (other hosts show a short note). The URL is the listing's `page_url` (remembered or from the 30 min `install.json` cache); when missing, a quiet fetch; when that fails, `https://bitmod.app/mods/<slug>`. Network work stays off the UI thread.
- **Uninstall is atomic vs the status line.** My gear › Uninstall removes the mod folder, clears the Bitmod origin in `bitmod-sources.json`, rebuilds the list, and only then shows **Uninstalled: …**. If the folder or Bitmod entry is still there, the launcher shows an error instead of success (so a leftover row with version / Source: Bitmod cannot follow a success message).
- **Install links from bitmod.app.** An `Install in launcher` button on [bitmod.app](https://bitmod.app) opens `patchbay://install?mod=<slug>&source=bitmod.app&v=1`. The launcher asks Bitmod over https for that mod's listing, shows a confirmation with name, version and author (and platform / Bitwig warnings when they apply), downloads only the listed github.com release asset, checks SHA-256, and installs through the same path as Add Mod…. A matching checksum only means the file matches Bitmod's listing — the dialog says so. The link alone never installs anything. Spec: [bitmod.app/launchers](https://bitmod.app/launchers).
- **Window on top for install links.** A `patchbay://` click (cold start, second instance, or OpenURI) brings the launcher out of minimize/hide, raises it above the browser and takes focus before the confirmation (Windows: brief always-on-top; macOS: `Desktop.requestForeground`; last resort: Dock/taskbar attention). The confirm dialog is modal to the main window and shows a drawn Bitmod chip (no copied site logo).
- **Source: Bitmod.** A successful install from a Bitmod link writes `bitmod-sources.json` (`mod_id` → source, slug, page URL, version, installed_at). My gear shows **Bitmod** (with the chip) instead of "not in sources"; those mods stay out of Show › Not in sources. When the same mod later appears in a GitHub catalogue, GitHub status wins and an **Also on Bitmod** note remains. Uninstall removes the entry; Save a backup… / Restore include the file.
- **Bitmod updates in My gear.** On My gear / Browse refresh, mods remembered from Bitmod (and not already offered by a GitHub source) are checked via `install.json` in the background (30 min cache, parallelism 2). A newer listed version shows as **update** with the Available version; **Update** / **Update all** use one confirmation (name, old → new, author, page) and the same GitHub-host + SHA-256 rules as the install link. Settings › Install links has **Check Bitmod for updates of mods installed from it** (default on); off = no bitmod.app queries except clicking a link. Network / 404 / bad schema stay silent.
- **Install link guides you.** After you confirm the mod: if Patchbay isn't installed, the launcher offers **Install Patchbay and add** (same download path as the Patchbay tab), then continues the mod install. If Patchbay is there but your Bitwig has no map (same check as Go Patchbay), it offers **Get the map** / **Add mod anyway** / Cancel — "Don't ask again" from Go Patchbay is respected. Network, Bitwig-not-found and GitHub-limit failures show a one-line dialog (never silent). After install, My gear reloads with the mod selected; if Show=Compatible would hide it, the list switches to All and says so.
- **Already installed.** The same mod (by `mod_id`, or by name/slug when `mod_id` is missing) already in Patchbay's mods folder does not install again. **Same listed version:** the launcher quietly writes Bitmod as the origin in `bitmod-sources.json` (no zip, no mod file changes) when the match is unambiguous (`mod_id` or slug), shows **already installed (from Bitmod)** with optional **View on Bitmod**, and refreshes My gear so Source: Bitmod and the chip appear — useful for mods installed by hand or an older launcher. A second click overwrites the same key (no duplicate). **Older** listed version or versions that can't be compared: information only, no origin write. A newer listed version offers **Update X → Y** (same GitHub host and SHA-256 checks).
- **Open patchbay:// only with your OK.** Settings › Install links has **Open patchbay:// links in this launcher**. After an update the launcher asks once (Yes / Not now / Don't ask again). Windows registers `HKCU\Software\Classes\patchbay`; Linux adds `MimeType=x-scheme-handler/patchbay` to the applications-menu entry; macOS declares the scheme in Info.plist and refreshes Launch Services when you enable it. Turning the switch off unregisters where this launcher registered it. When another .app owns `patchbay://`, Settings shows **Another app handles patchbay:// links (path)**.
- **macOS URL delivery.** The app executable is a small native stub (keeps `io.github.patchbay-launcher`) that starts Java and forwards `patchbay://` through the single-instance socket. A shell + `java -jar` alone was seen by macOS as Azul Zulu Java, so browser / `open` links never reached the running window.
- **One window.** A second start with a link forwards it to the running launcher (local socket). While Go Patchbay's panel or Load is open, the confirmation waits until you return.
- Bitmod is a separate site; not affiliated with Bitwig or with this launcher (Settings › About and README).
- Based on 0.9.13 (panel, map packs, Go Patchbay).

## 0.9.13

- **Patchbay inside the launcher: one window.** Go Patchbay opens Patchbay in this window (no second window, no closing the launcher after 2.5 seconds). Patchbay slides in over the page, in the launcher's window. It is Patchbay's own window of the version in use, not a copy: the sidebar (Mods, Maps, Errors, Sessions, Settings), the Mods list with its columns, search, Show, Select All, Refresh and Add Mod…, the status line with its progress bar, Stop / Quit and Load, and every other page and function, since it is Patchbay's own code of that version. Only the colours change: they follow the launcher's look (Modern dark, Modern light, Classic in each style, colour and dark mode), outlines included, also in the light looks. The button is named **Go Patchbay** (not "Start"), because Patchbay opens in place.
- **← Launcher** (or Esc) takes the panel away and the page it covered is back as it was. **Minimize Launcher after Load** is a switch in the panel (off by default): when Bitwig's process is there, the launcher goes to the Dock or taskbar. Closing the launcher while Load runs asks first; a new look or language waits until Load is over.
- **Your Bitwig, in the panel too.** The bar above Patchbay's window shows where Bitwig is and how it was found, with Change… , and is the same choice as Settings › Bitwig Studio and Patchbay's own setting; a change in one place shows in the other.
- **Map pack on Go Patchbay / Load.** When a map pack for your Bitwig is on Patchbay's releases (or the "maps" release) and not yet in maps/, Go Patchbay and Load ask "Get the map for Bitwig …?" every time, with Get map / Open anyway (or Load anyway) and "Don't ask again for Bitwig …" (per Bitwig version; Settings › Ask about maps again undoes it). A built-in map for that Bitwig no longer hides a newer pack: the launcher compares content (id + format + target_jar_sha256 + file_sha256) or the zip SHA, and replaces the old pack when Get map brings a different one. Identical content is not offered again. When there is no pack to download and Patchbay has no map, the previous "no map" warning stays. Offline or a GitHub limit with nothing kept: no question and no block (release lists still prefer catalog.json when it answers).
- When Patchbay's window can't be shown this way (a Patchbay made differently, or `-Dlauncher.embed=false`), a simpler panel is shown instead: the mods with their ticks, Load with its progress and log, and Patchbay's exit codes in words.
- Based on 0.9.12.2 (Modern light redone, official-source note) and 0.9.12.1 (Bitwig choice, map download, GitHub limits, Catalog).

## 0.9.12.2

- **Modern light, redone.** The dark look got its redesign in 0.9.9; light now has the same care. Three layers: bars and window edge in a stone grey, the page lighter, cards and lists in white, with headers and hovers in between. Keys, fields, drop-downs, check boxes and switches have firm outlines (3:1 against white); every word colour reaches 4.5:1 (WCAG AA) on every layer, the orange words and the category colours are darker so they read, and the main key keeps dark words on Bitwig's orange, also under the pointer. Lists are white and the row under the pointer is tinted. Focus is a 2 px orange ring (a click into a field shows it now, in light and dark alike). Switches have a white knob, tooltips are dark with white words, and Settings dims the window with a veil, not a black. Dark is as it was.
- **Classic light:** the words the launcher mixes itself (quiet text, orange words, "update", errors) are darkened where a Classic palette left them under 4.5:1. The palettes of Classic Look are untouched (Aero's own selection blue keeps white words, as in Windows).
- **Official source.** Settings › About and the top of the README say that the official Patchbay Launcher is only published at github.com/arius77R/patchbay-launcher, and that other copies or renamed versions are not made or supported by me.

## 0.9.12.1

A small update to 0.9.12 with the fixes that matter most, nothing else changed.

- **Bitwig 6.1.10 (#14): the launcher gets the map for you.** When Patchbay has no map for your Bitwig, Start offers "Get the map for Bitwig 6.1.10": the launcher downloads the pack Patchbay publishes for it (from the Patchbay release, or the "maps" release), checks it against GitHub's SHA-256 and the hashes inside the pack, and adds it to Patchbay's maps folder, as Import Map would. Then Patchbay starts. Nothing to do by hand.
- **Point to Bitwig Studio yourself.** Settings › Bitwig Studio shows where Bitwig is and how it was found, with Choose / Change… and Use auto-detect. The choice is checked for your system (Bitwig Studio.exe on Windows, Bitwig Studio.app on macOS, bitwig-studio on Linux, with Bitwig's files beside it), kept in the launcher and in Patchbay's own setting (bitwig.executable), so both use the same Bitwig. A Bitwig chosen in Patchbay's own window is taken over. When Bitwig isn't found, Start and the "Your Bitwig" box on the Mods page offer "Choose Bitwig…". A Bitwig in a custom place has its version read from its bitwig.jar against Patchbay's maps. Thanks to everyone with Bitwig on another drive.
- **GitHub's limits are kinder.** The topic search of Sources runs only when you open the Source list, not at start. A kept answer counts as fresh for 20 minutes. When GitHub says 403 (limit), the launcher shows what it kept instead of an error, with the time the limit ends and what is left of it. Catalog: lists are read from a catalog.json when the project publishes one, falling back to GitHub's API.
- **Mods ON/OFF as Patchbay shows it.** A mod you just installed, with no saved tick, is ON in Patchbay, so it is ON in the launcher too (unless it can't run on your Bitwig, is a parent mod, or was set aside with Disable Mod in Patchbay).
- Windows: Bitwig is searched for on every drive (as in 0.9.12), and the same list is used for the choice above.

## 0.9.12

- **Fixed: mods asking for "Framework: Panels" although Patchbay was installed.** Patchbay 0.36.0-dev.17 was rebuilt on 23 November with newer frameworks under the same version number, so installs from before the rebuild kept the old Panels. The launcher now notices a rebuilt release, shows "Update available · 0.36.0-dev.17 was rebuilt on 23 Nov" and puts the new build in place. Your mods, themes and imported maps come over, and the download is checked against GitHub's SHA-256. If something fails on the way, the old folder is put back. Thanks to Kev Long, jj7452, Funkboy Pablo and Alban1806 for the reports.
- **Maps for newer Bitwig builds:** map packs you added with Import Map come along when you switch Patchbay versions. When there is no map for your Bitwig, the launcher points to the pack in Patchbay's "maps" release and to Import Map on Patchbay's Maps page.
- **Classic look on macOS and Linux too,** with every control drawn to match: check boxes, radio buttons, progress bar, menus, counts and dividers. Thanks to asanielofficial.
- **Changing the look or language no longer reloads every list.** While a list loads, a turning sign with a short text sits over it. Thanks to Zacchino (#12).
- **Outlines whole at 125 % and 150 % on Windows:** the top and left lines of keys, fields and cards no longer look cut off. Thanks to Zacchino (#11).
- **Windows: Bitwig on another drive.** The launcher looks for Bitwig in "Bitwig Studio" and "Program Files\Bitwig Studio" on every drive and, if it still can't find it, asks for Bitwig's folder once. The choice is saved in Patchbay's settings, so Patchbay finds Bitwig too. Thanks to AG3ИT H for the report.
- **Changing the display scale with the launcher open** no longer leaves the window in pieces: it is drawn again at the new scale.
- **Sources › Source list** shows at the right of each row whether a source is active, switched off or still to add: "+ add" adds it and "off" switches it on, right from the row. The card beside the list has Turn on and Turn off. A source found by topic can be added also while GitHub is at its limit. Long descriptions no longer make the list scroll sideways.
- **What's new** shows tables from release notes as tables.

## 0.9.11

- **Browse shows everything again:** in 0.9.10, ON / OFF and the Show choice kept from 0.9.9 also filtered Browse, so only installed mods were listed there. Now ON and OFF are in My gear only, and My gear and Browse each keep their own Show choice. Thanks to Alban1806 and Funkboy Pablo for the reports.
- **My gear lists what you have, also without GitHub:** while GitHub is offline or at its limit, installed mods, downloaded devices and installed themes are still listed and can be switched on, off or uninstalled.
- **A new layout from a designer's mockups:** the name first in the lists, counts beside the Mods / Devices / Themes tabs, a small colour square for each category, categories always open, ON and OFF under them, "More to get in Browse →" at the foot of the list. A mod's details start with its versions, Update / Install and Switch off, what's new in its release and whether it runs on your Bitwig; Release page and Mod page sit under the details. A narrow list hides the version columns before the names.
- **Top and bottom bars:** My gear, Browse and Sources in the middle of the top bar; Patchbay's tab next to its version and Start. The bottom bar has the dark / light switch, icons only (Settings, Guide, Report a problem, Project page, Discord), the GitHub key with a running line while the launcher waits for GitHub, what the launcher is doing, and its own version.
- **Settings in a window over the launcher:** Look (Modern dark, Modern light, and Classic on Windows), Language, then the rest.
- **Classic look on Windows:** [Classic Look](https://github.com/asanielofficial/Classic-Look) by asanielofficial, used with their permission: Windows Classic, Luna and Aero, light and dark, with a colour choice. The dark / light switch on the bottom bar flips it too.
- **Patchbay page:** what's new in the picked Patchbay version in its own frame, which scrolls on its own. After switching to an older Patchbay, the Update key to the newest one is there at once.
- **What's new** in a mod's own release, in its details.
- **Sources:** a source's author comes from its mods' and devices' own files.
- **Keyboard:** Space ticks the selected rows, Cmd / Ctrl+F jumps to Search. The focus ring shows only after keyboard use.
- **macOS: dark title bar** that follows the launcher's look.
- **Windows: dark title bar:** the window's title bar and frame follow the launcher's colours instead of staying white (dark on Windows 10, the exact colours on Windows 11). Thanks to Zacchino for the report.
- **Languages:** English, Deutsch and Français (Polish is no longer offered; a launcher set to Polish starts in English). The guide is in English.

## 0.9.10

- **My gear and Browse:** the top bar is now Patchbay, My gear, Browse and Sources. **My gear** lists what you have installed (mods, devices, themes): switch on and off, update, uninstall. **Browse** lists everything your sources offer, with "+ get" on what you don't have yet. Each has Mods, Devices and Themes under it and remembers which you had open.
- **Back to a flat look in dark mode:** graphite with thin lines and one orange accent, instead of the rack look from 0.9.8. A switched-on mod has an orange dot in the list, a switched-off one an empty ring. Thanks to Fatyzzz, Polarity and Tekm for the feedback.
- **Tools line up with the list:** Show stands over the categories; Author, Sort and Search start at the list's edge, and so do ON and OFF under it. In Devices the Bitwig build is over the details, next to Refresh.
- **Progress as a thin line** under the connection lamp and ON / OFF, in place of the small squares. Its place is kept, so nothing moves when it shows.
- **Mod details:** a picture at the top, the mod's guide, its page (Mod page, next to Release page) and up to three links from the author (video, Discord, documentation). Devices show the author's links too.
- **Languages** in Settings in the order English, Deutsch, Français, Polski.
- **Fix:** a mod's picture no longer disappears after you change the language.

## 0.9.9

- **Author filter shows the real author:** in Mods, the author comes from the mod itself (the `author` field of its `mod.json`); in Devices, from the device file (its maker, read from the first kilobyte, which doesn't count against GitHub's limit, and remembered). The GitHub account of the source is used only when the mod or device doesn't name an author. Details and Search use the same author.

## 0.9.8

- **New look in dark mode:** the launcher looks like a rack unit — a brushed black faceplate, aluminium ears with screws, keys with capital lettering and status lamps. Category colours stay. Light mode is unchanged.
- **ON and OFF keys** under the list in Mods and Devices: ON shows only the switched-on ones, OFF only the switched-off ones, both together every installed one, neither shows everything. They work together with Show, Author and Search, and the launcher remembers your choice. A switched-on mod has a green lamp in the list.
- **Author filter** in Mods and Devices: a list of authors (the GitHub account of the source), remembered. Thanks to Zacchino for the idea (#6).
- **GitHub connection lamp** on the bottom bar: Online, Offline or GitHub limit with the time requests come back. A click checks right away (without using up the limit). While GitHub holds requests back, the launcher shows the lists it kept.
- **A progress meter of small squares** in the row of keys: it runs while lists load, and counts how far it got when you install several mods or devices (for example 3 / 8).
- **Mods that came with Patchbay** (its frameworks) no longer take up room in Mods. Show them with a switch in the Patchbay tab.
- **Devices:** a Show list (All, New, Removed).
- **Themes:** choosing a theme switches Framework: Themes back on if it was set aside with Patchbay's "Disable Mod" — otherwise Patchbay cleared the theme's tick on start. System information names the chosen theme. Thanks to Zacchino for the report (#4).
- **If Windows Security blocks the launcher:** a new section in the README and a note in the guide (restore from quarantine, exclusions, Ransomware protection). Thanks to itjhowe and Zacchino (#5, #7).
- **Fix:** in a narrow window the lists over the table (Status, Search) are no longer squeezed.

## 0.9.7

- **Fixed: the launcher couldn't update itself on Windows.** It closed, reopened and was still the old version: Windows wouldn't rename the launcher's folder while the update script was working inside it. The script now works from the folder above, tries again for a few seconds if something holds the folder, and if the update still fails the launcher says why on its next start and links the release page. Thanks to Alban1806 for the report (#2).
- **Ticks add up across categories:** in Mods and Devices, ticks stay when you change the category, Show or Search, so you can pick from several categories and install them together. Tick all adds the visible ones to the ticked; Untick all removes only those. Thanks to rjsmith for the idea (#1).

**On Windows with 0.9.4–0.9.6:** please update by hand this once (download the Windows ZIP and replace the launcher's folder; settings, Patchbay and mods stay). From 0.9.7 on, updates work from the launcher.

## 0.9.6

- **Guide in the launcher:** a Guide button on the bottom bar; in English, Polish, German and French, works offline and always fits the version.
- **Sources in three tabs:** **Active** (the sources you use), **Source list** (GitHub repositories with the topic `patchbay-mod`, `patchbay-devices` or `patchbay-themes`) and **Recommended** (the list kept in `arius77R/bitwig-mods-list`).
- **Repository card:** a click on a repository shows its author, what it holds, last change, licence and stars, with **Add to active** and **Repository page**. A red count on the Sources tab says how many recommended ones are new.
- **Refresh on every Sources tab:** reads the sources again.
- **A source that no longer exists** on GitHub is marked "doesn't exist", with a button to the author's page. Nothing disappears by itself.
- **Mods and devices removed from their repository:** installed ones are marked "removed" (with a one-time notice) and are no longer offered for install.
- **Withdrawn by the author** (a `withdrawn.json` file): marked "withdrawn" with the reason, and the launcher offers once to switch them off.
- **Installed mods not in any source** show in the list as "not in sources". Show → Not in sources, Tick all and Uninstall remove them in three clicks.
- **Mods that came with Patchbay** (its frameworks) are marked "from Patchbay": kept out of Not in sources and Tick all, with a clear warning before switching one off or uninstalling it. **Restore Patchbay's mods** in the Patchbay tab puts back the missing ones from the same version; nothing is overwritten.
- **Side panel in Mods and Devices:** All, Favourites and the categories with icons and counts; a star marks favourites; favourites are kept in the settings backup.
- **Device type icons:** Audio FX, Instrument, Note FX, Note generator, Modulator, Grid module.
- **Switch off and uninstall several at once:** tick mods, devices or themes and use the buttons under the list; they stay grey until something is ticked. Confirmations list what changes and stay narrow, however many items there are.
- **Launcher page in the main window:** version, update, what's new, and system information with Copy. "Report a problem" adds the system information. A warning before starting Patchbay on a Bitwig its maps don't cover.
- **Settings → Clear the GitHub memory:** a last resort when the launcher still shows something a repository no longer has after Refresh; it fetches everything again, installed things stay.
- **The window** opens scaled to the screen, and after that where and as big as it was closed.
- **Fix:** a mod that is no longer in its repository isn't shown again from an old kept copy.
- **Fix:** a repository that keeps its mods' files elsewhere (no `<mod-id>/mod.json` folders) no longer makes all its mods look removed.

## 0.9.5

- **Search in Mods and Devices:** type part of a name to narrow the list; the type and the author are searched too ("audio fx", "polarity").
- **Settings:** a Settings button in the bottom bar (where the language choice was) opens a page with the language, the settings backup, the data folder and whose project this is. The Patchbay section keeps only Patchbay's versions.
- **Settings backup:** in Settings, "Save a backup…" writes the mods switched on, the chosen theme with the theme files, and the sources into one file; "Restore from a backup…" brings them back, for example on another computer.
- **Type column:** Mods and Devices both start with a Type column, then the name. A mod's type is the part of its name before the colon ("Arranger"), shown apart from the name. Each type has its own colour; neighbouring types never share one. In Mods the sort by category is now called Type, as in Devices.
- **Device author:** a device's details name its author (the owner of its repository).
- **Themes without a screenshot** (such as one added from a file) show a picture of their own colours.
- **After updating, Mods goes back to the list:** when Show was on Updates and nothing is left to update, it returns to the choice before (All by default) instead of an empty list.
- **Enter no longer starts Patchbay:** pressing Enter, for example in Search, did the same as clicking Start Patchbay. Now Patchbay starts only with a click.
- **When the launcher can't open its window** it says so, keeps the details in `logs/start-error.log`, and offers to copy them or show the folder, instead of closing without a word.

## 0.9.4

- **List repositories:** a theme source whose repository has no `.bte` themes but links to theme repositories in its README (like `Berikai/awesome-bitwig-themes`) brings in the `.bte` themes of every repository it links to. Only `.bte` files are themes: older Theme Editor `.json` themes were made for Bitwig 5 and change little in Bitwig 6, so they are not listed.
- **Themes from a file:** "Add a file…" in Themes adds a `.bte` file from this computer. It is added only when it has Bitwig 6's main colours; a theme for an older Bitwig or a file that isn't a theme is refused with the reason. Themes already in Patchbay's `components/` folder that come from no repository are listed as "local file".
- **Sorting:** Mods can be sorted by status, by category (the part of a mod's name before the colon) or newest first, and show when the available version was released; Devices by status, type or name. The choice is remembered.
- **One layout for Mods, Devices and Themes:** the title with the counts at the right of its line, then one row of controls that follows the divider: what to show and how to sort over the list, Tick all at the list's right edge, Refresh at the window's.
- **macOS, the launcher didn't open and said nothing** when Bitwig Studio wasn't at `/Applications/Bitwig Studio.app` and the Mac had an old Java: it started on that Java and closed at once. Now Bitwig Studio is found under any name and in any folder, only a Java 21 or later is used, and when there is none a window says so.
- **Bottom bar:** on the left a **sun / moon** switch for the light or dark look (light colours on warm off-white), on the right a button to the launcher's channel on the Bitwig Discord.
- Changing the look or the language keeps the window where it was, at the same size and on the same tab.
- **Copy and paste on macOS:** ⌘V, ⌘C, ⌘X and ⌘A work in every text field (pasting a repository link into Sources didn't); a right-click menu with Cut, Copy, Paste and Select all in every text field.
- Themes: a theme source that can't be read (GitHub limiting requests, a moved or private repository) is named under the list instead of being left out silently. A repository typed as `github.com/owner/name` without `https://` is accepted too.
- A bigger app icon in the top bar, with the version under the name. "Report a problem" (with a bug icon) and "Project page" moved to the bottom bar; hovering them says whose project this is. "Show the data folder" sits in the version line, and the language choice in the bottom bar beside the dark / light switch.
- Theme and device details scroll when they are taller than the window, so the buttons stay in view.

## 0.9.3

- **New look:** the sections are tabs in a bar across the top (more room for the lists), Bitwig's orange for what you can do, a teal "Start Patchbay", Inter and JetBrains Mono (bundled, SIL Open Font License), thin frames, status as coloured text with a mark.
- **List and details side by side, resizable:** the details take about a third of the window (more room for descriptions and previews in a bigger window); drag the divider between them to change it, double-click it to reset. The launcher remembers it for Mods, Devices and Themes.
- **The launcher updates itself:** when a newer Patchbay Launcher release is out, the Patchbay section shows it (with a red count on the tab and a notification); "Update the launcher" downloads this system's package from the release, checks its SHA-256, puts it in place of the installed copy and starts it again. Patchbay, mods and settings are not touched. Releases must keep the `Patchbay-Launcher-<version>-macos.zip`, `-windows.zip` and `-linux.tar.gz` files.
- **Sources:** built-in sources can now be changed and removed too (marked "built-in · changed"); "Restore default" undoes changes to one, "Restore built-in" brings them all back. Removing asks first; Patchbay always keeps at least one source. Nothing is picked when the section opens.
- **Updates as macOS shows them:** a red count on the Patchbay and Mods tabs, and an "Update available" bar; in Mods it lists what changed and a click shows only the mods with updates.
- **Linux (beta):** `Patchbay-Launcher-<version>-linux.tar.gz` with a start script that finds Bitwig's Java (`/opt/bitwig-studio/lib/jre`, or the Bitwig chosen in Patchbay), Patchbay's Linux build (`BML-*-linux.zip`), settings in `~/.config/bml`, data in `~/.local/share/PatchbayLauncher`, Bitwig's version from dpkg / rpm / Flatpak, notifications with `notify-send`, and an "Add to the applications menu" entry.
- Folders and web pages open with `xdg-open` where Java can't open them.
- **Mods work on your Bitwig?** The launcher checks each mod's `built_against` against the map packs in the installed Patchbay, the way Patchbay does: mods that can't run are marked "incompatible", can't be ticked, sit at the end of the list and say why; mods built for another Bitwig say Patchbay translates them. A **Show** filter: All, Compatible, Installed, Updates, Incompatible. "Install anyway" for a mod that won't run.
- The Bitwig chosen in Patchbay's settings is the one the launcher reads the version of (macOS and Windows); when the version can't be read, the Mods section asks for it.
- "Start Patchbay" is orange.
- **Themes section:** `.bte` themes for Patchbay's Framework: Themes, from [csabacsaba/bw6themes](https://github.com/csabacsaba/bw6themes) and any repository you add under Sources → Themes. Preview, install (checked against GitHub's file hashes) into `components/` of the active Patchbay, update, remove, and "Use this theme", which picks it in Patchbay's settings and switches Framework: Themes on. The active theme is shown at the top of the list.

## 0.9.2

- Mods: the list no longer stays empty after installing Patchbay for the first time.
- GitHub answers are cached with their ETag: unchanged lists don't count against GitHub's hourly limit, and when GitHub can't be reached or is rate-limiting, the last list is shown instead of an empty one. A failed request is retried once.
- Mods: up to 500 releases per source are read (100 per page) instead of 30, so older mods no longer drop out of the catalogue.
- Mod details show which Bitwig version the mod was built for (`built_against` in its manifest).
- About card in the Patchbay section: the launcher is an unofficial project made and supported by Marius R; "Report a problem" opens this repository's Issues. The same note is in the README and the install notes.
- A refresh asked for while the list is loading (after changing sources, say) now runs when the first one ends.

## 0.9.1

- New app icon (patch panel with two cables).

## 0.9.0

- First version for Windows 10 / 11: `Patchbay Launcher.exe`, no console window, Start menu and desktop shortcuts.
- macOS disk image.

## 0.8.x

- New look in Patchbay's colours, sidebar, Sources section (Patchbay, Mods, Devices), app icon.

## 0.3 – 0.7

- Mods section with checkboxes, "Select all", details; English, Polish, German, French; Devices section (polarity/bitwig-devices); "Add to Dock".

## 0.2

- First version for macOS: installs, updates and starts Patchbay without Terminal.
