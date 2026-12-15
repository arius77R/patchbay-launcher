import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Interface languages: English, German, French. The language follows the system unless
 * the user picks one; the pick is kept in settings.properties in the launcher's folder.
 * English texts are written at the call site (PatchbayLauncher.t); German and French
 * are looked up here by the English text, and fall back to English when a text is missing.
 */
final class I18n {
    private I18n() { }

    static final List<String> CODES = List.of("en", "de", "fr");
    static final String AUTO = "auto";
    private static String lang;

    static Path settingsFile() { return PatchbayLauncher.data().resolve("settings.properties"); }

    /** The user's pick: auto, en, de or fr. */
    static String choice() {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(settingsFile())) {
            p.load(in);
        } catch (IOException ignored) { }
        String v = p.getProperty("language", AUTO);
        return CODES.contains(v) ? v : AUTO;
    }

    static void choose(String code) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(settingsFile())) {
            p.load(in);
        } catch (IOException ignored) { }
        p.setProperty("language", CODES.contains(code) ? code : AUTO);
        Files.createDirectories(settingsFile().getParent());
        try (OutputStream out = Files.newOutputStream(settingsFile())) {
            p.store(out, "Patchbay Launcher");
        }
        lang = null;
    }

    /** Any other remembered setting; null when it was never set. */
    static String setting(String key) {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(settingsFile())) {
            p.load(in);
        } catch (IOException ignored) { }
        return p.getProperty(key);
    }

    static void remember(String key, String value) {
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(settingsFile())) {
            p.load(in);
        } catch (IOException ignored) { }
        p.setProperty(key, value);
        try {
            Files.createDirectories(settingsFile().getParent());
            try (OutputStream out = Files.newOutputStream(settingsFile())) {
                p.store(out, "Patchbay Launcher");
            }
        } catch (IOException ignored) { }
    }

    /** The language in use: the pick, else the system language if it is one of ours, else English. */
    static String lang() {
        if (lang == null) {
            String c = choice();
            if (c.equals(AUTO)) {
                String system = Locale.getDefault().getLanguage();
                c = CODES.contains(system) ? system : "en";
            }
            lang = c;
        }
        return lang;
    }

    static String t(String en) {
        return switch (lang()) {
            case "de" -> other(en, 0);
            case "fr" -> other(en, 1);
            default -> en;
        };
    }

    private static String other(String en, int index) {
        String[] found = TEXTS.get(en);
        return found == null ? en : found[index];
    }

    private static final Map<String, String[]> TEXTS = new HashMap<>();
    private static void add(String en, String de, String fr) { TEXTS.put(en, new String[] { de, fr }); }

    static {
        // first tab
        add("Go Patchbay", "Zu Patchbay", "Aller à Patchbay");
        add("Mods", "Mods", "Mods");
        add("Patchbay isn't installed yet.", "Patchbay ist noch nicht installiert.", "Patchbay n'est pas encore installé.");
        add("Patchbay isn't installed.", "Patchbay ist nicht installiert.", "Patchbay n'est pas installé.");
        add("Installed version: ", "Installierte Version: ", "Version installée : ");
        add("Latest version: ", "Neueste Version: ", "Dernière version : ");
        add("You have the latest version.", "Du hast die neueste Version.", "Vous avez la dernière version.");
        add("Install", "Installieren", "Installer");
        add("Installed", "Installiert", "Installée");
        add("Update", "Aktualisieren", "Mettre à jour");
        add("Update ", "Aktualisieren ", "Mettre à jour ");
        add("This mod is already installed (version ", "Dieser Mod ist bereits installiert (Version ", "Ce mod est déjà installé (version ");
        add("This mod is already installed (from Bitmod).",
            "Dieser Mod ist bereits installiert (von Bitmod).",
            "Ce mod est déjà installé (depuis Bitmod).");
        add("Listed version: ", "Gelistete Version: ", "Version listée : ");
        add("The versions can't be compared, so the launcher won't update or reinstall from this link.",
            "Die Versionen lassen sich nicht vergleichen; der Launcher aktualisiert oder installiert über diesen Link nicht erneut.",
            "Les versions ne peuvent pas être comparées ; le lanceur ne mettra pas à jour ni ne réinstallera via ce lien.");
        add("Already installed.", "Bereits installiert.", "Déjà installé.");
        add("Couldn't save Bitmod as the source for this mod.",
            "Bitmod konnte nicht als Quelle für diesen Mod gespeichert werden.",
            "Impossible d'enregistrer Bitmod comme source de ce mod.");
        add("Another app handles patchbay:// links (", "Eine andere App öffnet patchbay://-Links (", "Une autre appli ouvre les liens patchbay:// (");
        add("This copy is not inside a Patchbay Launcher.app, so macOS will not open patchbay:// links here. Use the app in Applications, or turn the switch on from that copy.",
            "Diese Kopie liegt nicht in einer Patchbay Launcher.app; macOS öffnet patchbay://-Links hier nicht. Nutze die App in Programme, oder schalte den Schalter dort ein.",
            "Cette copie n'est pas dans une Patchbay Launcher.app ; macOS n'ouvrira pas les liens patchbay:// ici. Utilisez l'app dans Applications, ou activez l'option depuis cette copie.");
        add("Install links: repair", "Installationslinks: reparieren", "Liens d'installation : réparer");
        add("Could not register patchbay:// — registry value is wrong: ",
            "patchbay:// konnte nicht registriert werden — falscher Registry-Wert: ",
            "Impossible d'enregistrer patchbay:// — valeur de registre incorrecte : ");
        add("Could not register patchbay:// — desktop Exec is wrong: ",
            "patchbay:// konnte nicht registriert werden — falsches Desktop-Exec: ",
            "Impossible d'enregistrer patchbay:// — Exec du .desktop incorrect : ");
        add("Could not register patchbay:// — Info.plist is missing the patchbay URL type.",
            "patchbay:// konnte nicht registriert werden — in Info.plist fehlt der patchbay-URL-Typ.",
            "Impossible d'enregistrer patchbay:// — Info.plist sans type d'URL patchbay.");
        add("patchbay:// registration was repaired.",
            "Die patchbay://-Registrierung wurde repariert.",
            "L'enregistrement patchbay:// a été réparé.");
        add("Repair", "Reparieren", "Réparer");
        add("Install cancelled.", "Installation abgebrochen.", "Installation annulée.");
        add("Patchbay is not installed yet. Install the latest Patchbay now, then add ",
            "Patchbay ist noch nicht installiert. Neueste Patchbay jetzt installieren und dann ",
            "Patchbay n'est pas encore installé. Installer la dernière Patchbay maintenant, puis ajouter ");
        add("Install Patchbay and add", "Patchbay installieren und hinzufügen", "Installer Patchbay et ajouter");
        add("Add mod anyway", "Mod trotzdem hinzufügen", "Ajouter le mod quand même");
        add("Patchbay has no map for Bitwig ", "Patchbay hat keine Map für Bitwig ", "Patchbay n'a pas de map pour Bitwig ");
        add("You can still add the mod; it may not run until a map is installed.",
            "Du kannst den Mod trotzdem hinzufügen; ohne Map läuft er vielleicht nicht.",
            "Vous pouvez quand même ajouter le mod ; sans map il risque de ne pas fonctionner.");
        add("This install link can't be used.", "Dieser Installationslink kann nicht verwendet werden.", "Ce lien d'installation ne peut pas être utilisé.");
        add("This install link can't be used: ", "Dieser Installationslink kann nicht verwendet werden: ", "Ce lien d'installation ne peut pas être utilisé : ");
        add("Bitmod couldn't be reached. Check the network and try again.",
            "Bitmod ist nicht erreichbar. Netz prüfen und erneut versuchen.",
            "Bitmod est injoignable. Vérifiez le réseau et réessayez.");
        add("Couldn't check for a map (network or GitHub limit). Try again when online.",
            "Map konnte nicht geprüft werden (Netz oder GitHub-Limit). Später erneut versuchen.",
            "Impossible de vérifier la map (réseau ou limite GitHub). Réessayez en ligne.");
        add("No Patchbay download in the release list.", "Kein Patchbay-Download in der Release-Liste.", "Aucun téléchargement Patchbay dans la liste des releases.");
        add("Patchbay couldn't be installed. Check the network and try again.",
            "Patchbay konnte nicht installiert werden. Netz prüfen und erneut versuchen.",
            "Patchbay n'a pas pu être installé. Vérifiez le réseau et réessayez.");
        add("The mod couldn't be installed. Check the network and try again.",
            "Der Mod konnte nicht installiert werden. Netz prüfen und erneut versuchen.",
            "Le mod n'a pas pu être installé. Vérifiez le réseau et réessayez.");
        add("Not compatible with your Bitwig map — shown under Show: All.",
            "Nicht kompatibel mit deiner Bitwig-Map — unter Anzeigen: Alle.",
            "Incompatible avec votre map Bitwig — affiché sous Afficher : Tous.");
        add(" is installed, but it isn't compatible with your Bitwig map. It is selected under Show: All.",
            " ist installiert, ist aber nicht kompatibel mit deiner Bitwig-Map. Er ist unter Anzeigen: Alle ausgewählt.",
            " est installé, mais n'est pas compatible avec votre map Bitwig. Il est sélectionné sous Afficher : Tous.");
        add("Install Patchbay in the launcher first.", "Installiere zuerst Patchbay im Launcher.", "Installez d'abord Patchbay dans le lanceur.");
        add("Updated ", "Aktualisiert: ", "Mis à jour : ");
        add("Installed ", "Installiert: ", "Installé : ");
        add("Switch to this version", "Zu dieser Version wechseln", "Passer à cette version");
        add("Checking for updates…", "Suche nach Updates…", "Recherche de mises à jour…");
        add("Couldn't check for updates.", "Updates konnten nicht geprüft werden.", "Impossible de vérifier les mises à jour.");
        add("A new Patchbay version is available: ", "Eine neue Patchbay-Version ist verfügbar: ", "Une nouvelle version de Patchbay est disponible : ");
        add("Quit Bitwig Studio and the Patchbay window, then try again.",
            "Beende Bitwig Studio und das Patchbay-Fenster und versuche es dann erneut.",
            "Quittez Bitwig Studio et la fenêtre Patchbay, puis réessayez.");
        add("Downloading ", "Download ", "Téléchargement de ");
        add("Unpacking…", "Entpacken…", "Décompression…");
        add("was rebuilt", "wurde neu gebaut", "a été reconstruit");
        add("Patchbay was rebuilt, update it on the Patchbay page: ", "Patchbay wurde neu gebaut, aktualisiere es auf der Seite Patchbay: ", "Patchbay a été reconstruit, mettez-le à jour sur la page Patchbay : ");
        add("was rebuilt on ", "wurde neu gebaut am ", "a été reconstruit le ");
        add("Carrying over mods, themes and maps…", "Mods, Themes und Maps werden übernommen…", "Reprise des mods, des thèmes et des cartes…");
        add("Done. Active version: ", "Fertig. Aktive Version: ", "Terminé. Version active : ");
        add("Patchbay is already running.", "Patchbay läuft bereits.", "Patchbay est déjà en cours d'exécution.");
        add("Opening Patchbay…", "Patchbay wird geöffnet…", "Ouverture de Patchbay…");
        add("System language", "Systemsprache", "Langue du système");
        add("Add to Dock", "Zum Dock hinzufügen", "Ajouter au Dock");
        add("Add Patchbay Launcher to the Dock, so it's one click away?",
            "Patchbay Launcher zum Dock hinzufügen, damit er mit einem Klick erreichbar ist?",
            "Ajouter Patchbay Launcher au Dock pour l'ouvrir en un clic ?");
        add("Patchbay Launcher is in the Dock now.", "Patchbay Launcher ist jetzt im Dock.", "Patchbay Launcher est maintenant dans le Dock.");
        add("Couldn't add it to the Dock. Drag Patchbay Launcher from Applications onto the Dock instead.",
            "Das Hinzufügen zum Dock hat nicht geklappt. Ziehe Patchbay Launcher stattdessen aus Programme ins Dock.",
            "Impossible de l'ajouter au Dock. Faites plutôt glisser Patchbay Launcher depuis Applications vers le Dock.");
        add("Move Patchbay Launcher to the Applications folder first, then add it to the Dock.",
            "Verschiebe Patchbay Launcher zuerst in den Ordner Programme und füge ihn dann zum Dock hinzu.",
            "Déplacez d'abord Patchbay Launcher dans le dossier Applications, puis ajoutez-le au Dock.");
        // errors
        add("No macOS download in the release list.", "In der Release-Liste gibt es keinen Download für macOS.", "Aucun téléchargement pour macOS dans la liste des versions.");
        add("GitHub is rate-limiting this address. Try again in an hour.",
            "GitHub begrenzt gerade die Anfragen von dieser Adresse. Versuche es in einer Stunde erneut.",
            "GitHub limite temporairement les requêtes depuis cette adresse. Réessayez dans une heure.");
        add("Download failed: HTTP ", "Download fehlgeschlagen: HTTP ", "Échec du téléchargement : HTTP ");
        add("The download is incomplete.", "Der Download ist unvollständig.", "Le téléchargement est incomplet.");
        add("The archive is damaged (unzip: ", "Das Archiv ist beschädigt (unzip: ", "L'archive est endommagée (unzip : ");
        add("the SHA-256 doesn't match, the file was refused.", "die SHA-256-Prüfsumme stimmt nicht, die Datei wurde abgelehnt.", "la somme SHA-256 ne correspond pas, le fichier a été refusé.");
        // devices tab
        add("Devices", "Geräte", "Périphériques");
        add("Device", "Gerät", "Périphérique");
        add("downloaded", "geladen", "téléchargé");
        add("Show folder", "Ordner zeigen", "Afficher le dossier");
        add("Project page", "Projektseite", "Page du projet");
        add("Loading the device list…", "Geräteliste wird geladen…", "Chargement de la liste des périphériques…");
        add("Download ticked (", "Ausgewählte laden (", "Télécharger la sélection (");
        add("Quit Bitwig Studio, then try again.", "Beende Bitwig Studio und versuche es dann erneut.", "Quittez Bitwig Studio, puis réessayez.");
        add("Downloading: ", "Download: ", "Téléchargement : ");
        add("Done. In Patchbay tick \"Framework: Nitro Devices\" and click Load.",
            "Fertig. Aktiviere in Patchbay „Framework: Nitro Devices“ und klicke auf Load.",
            "Terminé. Dans Patchbay, cochez « Framework: Nitro Devices » et cliquez sur Load.");
        add("the file differs from the listed version. Click Refresh and try again.",
            "die Datei weicht von der gelisteten Version ab. Klicke auf Neu laden und versuche es erneut.",
            "le fichier diffère de la version listée. Cliquez sur Actualiser et réessayez.");
        add("Patchbay's folder list can't be read: ", "Patchbays Ordnerliste kann nicht gelesen werden: ", "La liste des dossiers de Patchbay est illisible : ");
        add("Source: ", "Quelle: ", "Source : ");
        // launcher 0.8.0: menu, sections and sources
        add("Sources", "Quellen", "Sources");
        add("Active Patchbay", "Aktives Patchbay", "Patchbay actif");
        add("Patchbay version", "Patchbay-Version", "Version de Patchbay");
        add("Language", "Sprache", "Langue");
        add("Show the data folder", "Datenordner zeigen", "Afficher le dossier des données");
        add("New version ", "Neue Version ", "Nouvelle version ");
        add("New Patchbay Launcher version: ", "Neue Patchbay-Launcher-Version: ", "Nouvelle version de Patchbay Launcher : ");
        add("What's new, and updating the launcher", "Neuerungen und Aktualisierung des Launchers", "Nouveautés et mise à jour du lanceur");
        add("What's new in ", "Neu in ", "Nouveautés de la version ");
        add("Update to ", "Aktualisieren auf ", "Mettre à jour vers ");
        add("Version, what's new and system information", "Version, Neuerungen und Systeminformationen", "Version, nouveautés et informations système");
        add("Source list", "Quellenliste", "Liste des sources");
        add("Active", "Aktiv", "Actives");
        add("Checking the sources on GitHub…", "Quellen auf GitHub werden geprüft…", "Vérification des sources sur GitHub…");
        add("Couldn't get the list of sources from GitHub.", "Die Quellenliste von GitHub konnte nicht geladen werden.", "Impossible d'obtenir la liste des sources depuis GitHub.");
        add("No new sources. You have them all.", "Keine neuen Quellen. Du hast alle.", "Aucune nouvelle source. Vous les avez toutes.");
        add("recommended", "empfohlen", "recommandée");
        add("the list ", "die Liste ", "la liste ");
        add(" and repositories with the topic patchbay-mod, patchbay-devices or patchbay-themes", " und Repositorys mit dem Thema patchbay-mod, patchbay-devices oder patchbay-themes", " et les dépôts avec le sujet patchbay-mod, patchbay-devices ou patchbay-themes");
        add("from the list ", "aus der Liste ", "de la liste ");
        add(", not active yet", ", noch nicht aktiv", ", pas encore actives");
        add("Keep", "Behalten", "Garder");
        add("Guide", "Anleitung", "Guide");
        add("How to use the launcher", "So benutzt du den Launcher", "Comment utiliser le lanceur");
        add("doesn't exist", "existiert nicht", "n'existe pas");
        add("The repository was deleted, made private or renamed. Mods and devices from it still work, but won't get updates. Check the author's account, or remove the source from the list.", "Das Repository wurde gelöscht, privat gemacht oder umbenannt. Mods und Geräte daraus funktionieren weiter, bekommen aber keine Aktualisierungen. Sieh im Konto des Autors nach oder entferne die Quelle aus der Liste.", "Le dépôt a été supprimé, rendu privé ou renommé. Les mods et appareils qui en viennent fonctionnent toujours, mais ne recevront plus de mises à jour. Vérifiez le compte de l'auteur ou retirez la source de la liste.");
        add("Author's page", "Seite des Autors", "Page de l'auteur");
        add("not in sources", "nicht in Quellen", "hors sources");
        add("Bitmod", "Bitmod", "Bitmod");
        add("Source: Bitmod", "Quelle: Bitmod", "Source : Bitmod");
        add("Also on Bitmod", "Auch auf Bitmod", "Aussi sur Bitmod");
        add("Open on Bitmod", "Auf Bitmod öffnen", "Ouvrir sur Bitmod");
        add("Open Bitmod", "Bitmod öffnen", "Ouvrir Bitmod");
        add("View on Bitmod", "Auf Bitmod ansehen", "Voir sur Bitmod");
        add("Only https://bitmod.app pages can be opened.",
            "Nur Seiten unter https://bitmod.app können geöffnet werden.",
            "Seules les pages https://bitmod.app peuvent être ouvertes.");
        add("Installed from Bitmod. Open the page: ", "Von Bitmod installiert. Seite öffnen: ", "Installé depuis Bitmod. Ouvrir la page : ");
        add("This mod is also listed on Bitmod: ", "Dieser Mod ist auch auf Bitmod gelistet: ", "Ce mod est aussi listé sur Bitmod : ");
        add("Check Bitmod for updates of mods installed from it",
            "Bitmod auf Updates für von dort installierte Mods prüfen",
            "Vérifier Bitmod pour les mises à jour des mods installés depuis ce site");
        add("When on, refreshing My gear or Browse asks bitmod.app whether a newer listing exists for mods you installed from Bitmod. Only the mod's slug is sent; no account or other personal data. Turning this off stops those checks; Install in launcher links still work.",
            "Wenn an: beim Aktualisieren von My gear oder Browse fragt der Launcher bitmod.app, ob es eine neuere Listung für Mods gibt, die du von Bitmod installiert hast. Es wird nur der Mod-Slug gesendet; kein Konto und keine anderen persönlichen Daten. Aus = keine solchen Anfragen; Install-in-launcher-Links funktionieren weiter.",
            "Si activé : en actualisant My gear ou Browse, le lanceur demande à bitmod.app s'il existe une liste plus récente pour les mods installés depuis Bitmod. Seul le slug du mod est envoyé ; pas de compte ni d'autres données personnelles. Désactivé = plus de ces requêtes ; les liens Install in launcher fonctionnent toujours.");
        add("Update these mods from Bitmod?", "Diese Mods von Bitmod aktualisieren?", "Mettre à jour ces mods depuis Bitmod ?");
        add("Not in your sources", "Nicht in deinen Quellen", "Hors de vos sources");
        add("No source you have switched on offers this mod: it was added by hand, or its repository is gone. It still works, but the launcher won't update it.", "Keine eingeschaltete Quelle bietet diesen Mod an: Er wurde von Hand hinzugefügt, oder sein Repository gibt es nicht mehr. Er funktioniert weiter, aber der Launcher aktualisiert ihn nicht.", "Aucune source activée ne propose ce mod : il a été ajouté à la main, ou son dépôt n'existe plus. Il fonctionne toujours, mais le lanceur ne le mettra pas à jour.");
        add("from Patchbay", "aus Patchbay", "de Patchbay");
        add("Part of Patchbay", "Teil von Patchbay", "Fait partie de Patchbay");
        add("This mod came with Patchbay. Other mods, devices or themes need it, so keep it. It is updated with a new Patchbay version.",
            "Dieser Mod kam mit Patchbay. Andere Mods, Geräte oder Themes brauchen ihn, also behalte ihn. Er wird mit einer neuen Patchbay-Version aktualisiert.",
            "Ce mod est venu avec Patchbay. D'autres mods, appareils ou thèmes en ont besoin, gardez-le. Il est mis à jour avec une nouvelle version de Patchbay.");
        add("Careful, part of Patchbay: ", "Achtung, Teil von Patchbay: ", "Attention, fait partie de Patchbay : ");
        add("They came with Patchbay and other mods, devices and themes need them. Without them those may stop working. You can bring them back in the Patchbay tab (Restore Patchbay's mods).",
            "Sie kamen mit Patchbay, und andere Mods, Geräte und Themes brauchen sie. Ohne sie funktionieren diese vielleicht nicht mehr. Du kannst sie im Tab Patchbay zurückholen (Patchbay-Mods wiederherstellen).",
            "Ils sont venus avec Patchbay et d'autres mods, appareils et thèmes en ont besoin. Sans eux, ceux-ci peuvent cesser de fonctionner. Vous pouvez les remettre dans l'onglet Patchbay (Restaurer les mods de Patchbay).");
        add("Restore Patchbay's mods", "Patchbay-Mods wiederherstellen", "Restaurer les mods de Patchbay");
        add("Mods that came with this Patchbay version are missing. The button gets it again and adds only the missing ones; nothing is overwritten.",
            "Mods, die mit dieser Patchbay-Version kamen, fehlen. Die Schaltfläche lädt sie erneut und ergänzt nur die fehlenden; nichts wird überschrieben.",
            "Des mods venus avec cette version de Patchbay manquent. Le bouton la télécharge à nouveau et n'ajoute que ceux qui manquent ; rien n'est écrasé.");
        add("Couldn't find version ", "Version nicht gefunden: ", "Version introuvable : ");
        add(" on GitHub. Check the connection and click Refresh.", " auf GitHub. Prüfe die Verbindung und klicke auf Neu laden.", " sur GitHub. Vérifiez la connexion et cliquez sur Actualiser.");
        add("The archive has no mods folder.", "Das Archiv hat keinen Ordner mods.", "L'archive n'a pas de dossier mods.");
        add("Patchbay's mods restored: ", "Patchbay-Mods wiederhergestellt: ", "Mods de Patchbay restaurés : ");
        add("The new launcher version couldn't be put in place, so this one is still running (", "Die neue Launcher-Version konnte nicht eingesetzt werden, daher läuft weiter diese (", "La nouvelle version du lanceur n'a pas pu être mise en place, celle-ci tourne donc toujours (");
        add("). Get the new version from the release page and replace the launcher's folder with it; settings, Patchbay and mods stay.",
            "). Lade die neue Version von der Release-Seite und ersetze damit den Ordner des Launchers; Einstellungen, Patchbay und Mods bleiben.",
            "). Téléchargez la nouvelle version sur la page de la version et remplacez le dossier du lanceur ; réglages, Patchbay et mods restent.");
        add("Release page", "Release-Seite", "Page de la version");
        add("Mod page", "Mod-Seite", "Page du mod");
        add("add", "hinzufügen", "ajouter");
        add("adding…", "wird hinzugefügt…", "ajout…");
        add("Links", "Links", "Liens");
        add("Preview: ", "Vorschau: ", "Aperçu : ");
        add(" and ", " und ", " et ");
        add(" more", " weitere", " autres");
        add("The installed version is in use and can't be replaced. Quit Bitwig Studio and the Patchbay window, then try again.",
            "Die installierte Version wird benutzt und kann nicht ersetzt werden. Beende Bitwig Studio und das Patchbay-Fenster und versuche es erneut.",
            "La version installée est utilisée et ne peut pas être remplacée. Quittez Bitwig Studio et la fenêtre Patchbay, puis réessayez.");
        add("Details: ", "Details: ", "Détails : ");
        add("a list: ", "eine Liste: ", "une liste : ");
        add(" theme repositories", " Theme-Repositorys", " dépôts de thèmes");
        add("withdrawn", "zurückgezogen", "retiré");
        add("removed", "entfernt", "supprimé");
        add("Removed from repo", "Aus dem Repo entfernt", "Supprimés du dépôt");
        add("Not in sources", "Nicht in Quellen", "Hors sources");
        add("New", "Neu", "Nouveaux");
        add("Removed", "Entfernt", "Supprimés");
        add("Show Patchbay's mods in the Mods tab", "Patchbay-Mods im Tab Mods anzeigen", "Afficher les mods de Patchbay dans l'onglet Mods");
        add("frameworks that came with Patchbay; other mods need them", "Frameworks, die mit Patchbay kamen; andere Mods brauchen sie", "frameworks venus avec Patchbay ; d'autres mods en ont besoin");
        add("Clear the GitHub memory", "GitHub-Speicher leeren", "Vider la mémoire GitHub");
        // 0.9.18: the user's GitHub token, for private sources
        add("GitHub token", "GitHub-Token", "Jeton GitHub");
        add("private", "privat", "privé");
        add("not found or private", "nicht gefunden oder privat", "introuvable ou privé");
        add("If this repository is private, add a GitHub token for its account in Settings › GitHub tokens.",
            "Wenn dieses Repository privat ist, füge unter Einstellungen › GitHub-Tokens einen Token für sein Konto hinzu.",
            "Si ce dépôt est privé, ajoutez un jeton GitHub pour son compte dans Réglages › Jetons GitHub.");
        add("There is no such repository, or your GitHub token can't read it.",
            "Dieses Repository gibt es nicht, oder dein GitHub-Token darf es nicht lesen.",
            "Ce dépôt n'existe pas, ou votre jeton GitHub ne peut pas le lire.");
        add("There is no such repository, or it is private. For a private repository, add a GitHub token for its account in Settings › GitHub tokens.",
            "Dieses Repository gibt es nicht, oder es ist privat. Für ein privates Repository füge unter Einstellungen › GitHub-Tokens einen Token für sein Konto hinzu.",
            "Ce dépôt n'existe pas, ou il est privé. Pour un dépôt privé, ajoutez un jeton GitHub pour son compte dans Réglages › Jetons GitHub.");
        add("Add token…", "Token hinzufügen…", "Ajouter un jeton…");
        add("Private repository", "Privates Repository", "Dépôt privé");
        add("GitHub tokens", "GitHub-Tokens", "Jetons GitHub");
        add("rejected by GitHub: expired or revoked", "von GitHub abgelehnt: abgelaufen oder widerrufen", "refusé par GitHub : expiré ou révoqué");
        add("any account", "jedes Konto", "tout compte");
        add("Token: ", "Token: ", "Jeton : ");
        add("Token", "Token", "Jeton");
        add("Description", "Beschreibung", "Description");
        add("e.g. My private mods", "z. B. Meine privaten Mods", "par ex. Mes mods privés");
        add("GitHub account the repositories belong to", "GitHub-Konto, dem die Repositories gehören", "Compte GitHub auquel appartiennent les dépôts");
        add("empty: any account", "leer: jedes Konto", "vide : tout compte");
        add("One token reads the repositories of one account. For private repositories of another account, add another token.",
            "Ein Token liest die Repositories eines Kontos. Für private Repositories eines anderen Kontos füge einen weiteren Token hinzu.",
            "Un jeton lit les dépôts d'un seul compte. Pour les dépôts privés d'un autre compte, ajoutez un autre jeton.");
        add("That doesn't look like a GitHub account name.", "Das sieht nicht wie ein GitHub-Kontoname aus.", "Cela ne ressemble pas à un nom de compte GitHub.");
        add("Remove token ", "Token entfernen: ", "Supprimer le jeton ");
        add("Sources in private GitHub repositories need a GitHub token: one for each account whose private repositories you add. With a token, GitHub also allows many more requests per hour.",
            "Quellen in privaten GitHub-Repositories brauchen einen GitHub-Token: einen für jedes Konto, dessen private Repositories du hinzufügst. Mit einem Token erlaubt GitHub außerdem viel mehr Anfragen pro Stunde.",
            "Les sources dans des dépôts GitHub privés ont besoin d'un jeton GitHub : un pour chaque compte dont vous ajoutez des dépôts privés. Avec un jeton, GitHub autorise aussi beaucoup plus de requêtes par heure.");
        add("Uses the token “", "Verwendet den Token „", "Utilise le jeton « ");
        add("). Tokens are kept in Settings.", "). Tokens werden in den Einstellungen verwaltet.", "). Les jetons sont gérés dans les Réglages.");
        add("A private repository needs a GitHub token.", "Ein privates Repository braucht einen GitHub-Token.", "Un dépôt privé a besoin d'un jeton GitHub.");
        add("No token for ", "Noch kein Token für ", "Pas encore de jeton pour ");
        add(" yet.", ".", ".");
        add("It is kept in Settings.", "Er wird in den Einstellungen gespeichert.", "Il est enregistré dans les Réglages.");
        add("How to add a GitHub token", "So fügst du einen GitHub-Token hinzu", "Comment ajouter un jeton GitHub");
        add("Open GitHub", "GitHub öffnen", "Ouvrir GitHub");
        add("On github.com open <b>Settings › Developer settings › Personal access tokens › Fine-grained tokens</b> and click <b>Generate new token</b>.",
            "Öffne auf github.com <b>Settings › Developer settings › Personal access tokens › Fine-grained tokens</b> und klicke auf <b>Generate new token</b>.",
            "Sur github.com, ouvrez <b>Settings › Developer settings › Personal access tokens › Fine-grained tokens</b> et cliquez sur <b>Generate new token</b>.");
        add("Name it, e.g. <i>Patchbay Launcher</i>. Choose when it expires (e.g. 90 days).",
            "Gib ihm einen Namen, z. B. <i>Patchbay Launcher</i>. Wähle, wann er abläuft (z. B. 90 Tage).",
            "Donnez-lui un nom, par ex. <i>Patchbay Launcher</i>. Choisissez quand il expire (par ex. 90 jours).");
        add("<b>Repository access:</b> <i>Only select repositories</i>, then pick your private repositories.",
            "<b>Repository access:</b> <i>Only select repositories</i>, dann wähle deine privaten Repositories.",
            "<b>Repository access :</b> <i>Only select repositories</i>, puis choisissez vos dépôts privés.");
        add("<b>Permissions › Repository permissions › Contents:</b> <i>Read-only</i>.",
            "<b>Permissions › Repository permissions › Contents:</b> <i>Read-only</i>.",
            "<b>Permissions › Repository permissions › Contents :</b> <i>Read-only</i>.");
        add("Click <b>Generate token</b> and copy it (it starts with github_pat_). GitHub shows it only once.",
            "Klicke auf <b>Generate token</b> und kopiere ihn (er beginnt mit github_pat_). GitHub zeigt ihn nur einmal.",
            "Cliquez sur <b>Generate token</b> et copiez-le (il commence par github_pat_). GitHub ne l'affiche qu'une fois.");
        add("In the launcher click <b>Add token…</b>, give it a description, type the account the repositories belong to and paste the token.",
            "Klicke im Launcher auf <b>Token hinzufügen…</b>, gib eine Beschreibung ein, trage das Konto ein, dem die Repositories gehören, und füge den Token ein.",
            "Dans le lanceur, cliquez sur <b>Ajouter un jeton…</b>, donnez une description, indiquez le compte auquel appartiennent les dépôts et collez le jeton.");
        add("The token is kept in your system's secure storage (Keychain on Mac, protected storage on Windows) and sent only to GitHub. You can remove it in Settings at any time.",
            "Der Token wird im sicheren Speicher deines Systems aufbewahrt (Schlüsselbund auf dem Mac, geschützter Speicher unter Windows) und nur an GitHub gesendet. Du kannst ihn jederzeit in den Einstellungen entfernen.",
            "Le jeton est conservé dans le stockage sécurisé de votre système (Trousseau sur Mac, stockage protégé sous Windows) et envoyé uniquement à GitHub. Vous pouvez le supprimer à tout moment dans les Réglages.");
        add("No token.", "Kein Token.", "Aucun jeton.");
        add("Sources in private GitHub repositories need your own GitHub token. With a token, GitHub also allows many more requests per hour.",
            "Quellen in privaten GitHub-Repositorys brauchen dein eigenes GitHub-Token. Mit Token erlaubt GitHub außerdem viel mehr Anfragen pro Stunde.",
            "Les sources dans des dépôts GitHub privés demandent votre propre jeton GitHub. Avec un jeton, GitHub autorise aussi beaucoup plus de requêtes par heure.");
        add("Paste a GitHub token that can read your private repositories. On github.com: Settings › Developer settings › Fine-grained tokens, with read-only access to the repositories' Contents. The token is kept in your system's secure storage and sent only to GitHub.",
            "Füge ein GitHub-Token ein, das deine privaten Repositorys lesen darf. Auf github.com: Settings › Developer settings › Fine-grained tokens, mit Nur-Lese-Zugriff auf die Contents der Repositorys. Das Token wird im sicheren Speicher deines Systems aufbewahrt und nur an GitHub gesendet.",
            "Collez un jeton GitHub qui peut lire vos dépôts privés. Sur github.com : Settings › Developer settings › Fine-grained tokens, avec un accès en lecture seule aux Contents des dépôts. Le jeton est gardé dans le stockage sécurisé de votre système et n'est envoyé qu'à GitHub.");
        add("That doesn't look like a GitHub token.", "Das sieht nicht wie ein GitHub-Token aus.", "Cela ne ressemble pas à un jeton GitHub.");
        add("The token couldn't be kept in the Keychain.", "Das Token konnte nicht im Schlüsselbund gespeichert werden.", "Le jeton n'a pas pu être enregistré dans le trousseau.");
        add("The token couldn't be kept.", "Das Token konnte nicht gespeichert werden.", "Le jeton n'a pas pu être enregistré.");
        add("Cleared", "Geleert", "Vidée");
        add("The launcher keeps the lists it got from GitHub to save requests. If it shows something its repository no longer has, clear this memory: everything is fetched again. Installed mods, devices and themes stay.",
            "Der Launcher merkt sich die von GitHub geladenen Listen, um Anfragen zu sparen. Zeigt er etwas, das es im Repository nicht mehr gibt, leere diesen Speicher: alles wird neu geladen. Installierte Mods, Geräte und Themes bleiben.",
            "Le lanceur garde les listes reçues de GitHub pour économiser les requêtes. S'il affiche quelque chose que le dépôt n'a plus, videz cette mémoire : tout est téléchargé à nouveau. Les mods, appareils et thèmes installés restent.");
        add("Withdrawn by its author because of problems", "Vom Autor wegen Problemen zurückgezogen", "Retiré par son auteur à cause de problèmes");
        add("Removed from the repository", "Aus dem Repository entfernt", "Supprimé du dépôt");
        add("Best switch it off or uninstall it.", "Am besten ausschalten oder deinstallieren.", "Mieux vaut le désactiver ou le désinstaller.");
        add(" still works, but won't get updates. You can keep it or uninstall it.", " funktioniert weiter, bekommt aber keine Aktualisierungen mehr. Du kannst es behalten oder deinstallieren.", " fonctionne toujours, mais ne recevra plus de mises à jour. Vous pouvez le garder ou le désinstaller.");
        add("This mod", "Dieser Mod", "Ce mod");
        add("This device", "Dieses Gerät", "Cet appareil");
        add("Removed from their repository (still work, no updates): ", "Aus ihrem Repository entfernt (funktionieren weiter, ohne Aktualisierungen): ", "Supprimés de leur dépôt (fonctionnent toujours, sans mises à jour) : ");
        add("The author withdrew because of problems:", "Der Autor hat wegen Problemen zurückgezogen:", "L'auteur a retiré à cause de problèmes :");
        add("Switch off now? The files stay on disk; you can switch them on or uninstall them later.", "Jetzt ausschalten? Die Dateien bleiben auf dem Datenträger; du kannst sie später wieder einschalten oder deinstallieren.", "Désactiver maintenant ? Les fichiers restent sur le disque ; vous pourrez les réactiver ou les désinstaller plus tard.");
        add("Repository", "Repository", "Dépôt");
        add("Click a repository in the list to see who made it and what's in it, and to add it to the active sources.", "Klicke auf ein Repository in der Liste, um zu sehen, wer es gemacht hat und was darin ist, und um es zu den aktiven Quellen hinzuzufügen.", "Cliquez sur un dépôt dans la liste pour voir qui l'a créé et ce qu'il contient, et pour l'ajouter aux sources actives.");
        add("checking…", "wird geprüft…", "vérification…");
        add("couldn't check", "konnte nicht geprüft werden", "vérification impossible");
        add("nothing the launcher can get", "nichts, was der Launcher laden kann", "rien que le lanceur puisse récupérer");
        add("Holds", "Enthält", "Contient");
        add("Last change", "Letzte Änderung", "Dernière modification");
        add("Licence", "Lizenz", "Licence");
        add("Stars", "Sterne", "Étoiles");
        add("Add to active", "Zu den aktiven hinzufügen", "Ajouter aux actives");
        add("Repository page", "Repository-Seite", "Page du dépôt");
        add("Recommended", "Empfohlen", "Recommandées");
        add("Sources view", "Quellenansicht", "Vue des sources");
        add("New: ", "Neu: ", "Nouvelles : ");
        add("New recommended sources: ", "Neue empfohlene Quellen: ", "Nouvelles sources recommandées : ");
        add("a new version is available: ", "eine neue Version ist verfügbar: ", "une nouvelle version est disponible : ");
        add("you have the newest version", "du hast die neueste Version", "vous avez la version la plus récente");
        add("couldn't check for a new version", "neue Version konnte nicht geprüft werden", "impossible de vérifier s'il existe une nouvelle version");
        add("Copy", "Kopieren", "Copier");
        add("Copied", "Kopiert", "Copié");
        add("System information", "Systeminformationen", "Informations système");
        add("Paste this into a problem report. Versions and names only, nothing personal.", "Füge das in eine Problemmeldung ein. Nur Versionen und Namen, nichts Persönliches.", "Collez ceci dans un signalement. Uniquement des versions et des noms, rien de personnel.");
        add("Add", "Hinzufügen", "Ajouter");
        add("Checking the Bitwig version…", "Bitwig-Version wird geprüft…", "Vérification de la version de Bitwig…");
        add(" doesn't support your Bitwig ", " unterstützt dein Bitwig nicht: ", " ne prend pas en charge votre Bitwig ");
        add("Supported Bitwig versions (", "Unterstützte Bitwig-Versionen (", "Versions de Bitwig prises en charge (");
        add("Patchbay won't start with this Bitwig (it stops with \"exit code 1\"). Get the map pack for your Bitwig from Patchbay's \"maps\" release and add it on the Maps page in Patchbay (Import Map), or install a supported Bitwig version.",
            "Mit diesem Bitwig startet Patchbay nicht (es endet mit „exit code 1“). Lade das Map-Paket für dein Bitwig aus dem Release „maps“ von Patchbay und füge es in Patchbay auf der Seite Maps hinzu (Import Map), oder installiere eine unterstützte Bitwig-Version.",
            "Patchbay ne démarrera pas avec ce Bitwig (il s'arrête avec « exit code 1 »). Téléchargez le paquet de cartes pour votre Bitwig dans la version « maps » de Patchbay et ajoutez-le dans Patchbay, page Maps (Import Map), ou installez une version de Bitwig prise en charge.");
        add("Start anyway", "Trotzdem starten", "Démarrer quand même");
        add("Open anyway", "Trotzdem öffnen", "Ouvrir quand même");
        add("OK", "OK", "OK");
        add("Cancel", "Abbrechen", "Annuler");
        // switching off and uninstalling mods and devices
        add("on", "an", "activé");
        add("off", "aus", "désactivé");
        add("Switch off", "Ausschalten", "Désactiver");
        add("Switch on", "Einschalten", "Activer");
        add("Uninstall", "Deinstallieren", "Désinstaller");
        add("Switched-on mods that need them and will stop working: ", "Eingeschaltete Mods, die sie brauchen und nicht mehr funktionieren: ", "Mods activés qui en ont besoin et cesseront de fonctionner : ");
        add(" mods: ", " Mods: ", " mods : ");
        add(" devices: ", " Geräte: ", " appareils : ");
        add(" themes: ", " Themes: ", " thèmes : ");
        add("Category", "Kategorie", "Catégorie");
        add("CATEGORIES", "KATEGORIEN", "CATÉGORIES");
        add("Favourites", "Favoriten", "Favoris");
        add("Add to favourites", "Zu Favoriten hinzufügen", "Ajouter aux favoris");
        add("Remove from favourites", "Aus Favoriten entfernen", "Retirer des favoris");
        add("The files are deleted from Patchbay. To bring a theme back, install it again.", "Die Dateien werden aus Patchbay gelöscht. Um ein Theme zurückzuholen, installiere es erneut.", "Les fichiers sont supprimés de Patchbay. Pour récupérer un thème, réinstallez-le.");
        add("Switch off ", "Ausschalten: ", "Désactiver ");
        add("Switched on: ", "Eingeschaltet: ", "Activé : ");
        add("Not switched on: ", "Nicht eingeschaltet: ", "Non activé : ");
        add("Off", "Aus", "Inactifs");
        add("Disabled", "Deaktiviert", "Désactivés");
        add("Will load", "Wird geladen", "Seront chargés");
        add("Every mod except the disabled ones: Will load + Off.", "Alle Mods außer den deaktivierten: Wird geladen + Aus.", "Tous les mods sauf les désactivés : Seront chargés + Inactifs.");
        add("Ticked: these mods start with Bitwig at Load.", "Angehakt: Diese Mods starten bei Load mit Bitwig.", "Cochés : ces mods démarrent avec Bitwig au Load.");
        add("Unticked: installed, but not started at this Load. Tick a mod to load it.", "Nicht angehakt: installiert, aber bei diesem Load nicht gestartet. Haken setzen, um ihn zu laden.", "Non cochés : installés, mais pas démarrés à ce Load. Cochez un mod pour le charger.");
        add("Set aside with Disable Mod: hidden from the list, never loaded, until Enable Mod.", "Mit Disable Mod beiseitegelegt: nicht in der Liste, nie geladen, bis Enable Mod.", "Mis de côté avec Disable Mod : absents de la liste, jamais chargés, jusqu'à Enable Mod.");
        add("set aside in Patchbay", "in Patchbay beiseitegelegt", "mis de côté dans Patchbay");
        add("Switched off: ", "Ausgeschaltet: ", "Désactivé : ");
        add("Uninstall ", "Deinstallieren: ", "Désinstaller ");
        add("Uninstalled: ", "Deinstalliert: ", "Désinstallé : ");
        add("The files are deleted from disk. To bring a mod back, install it again. To only stop loading it, choose Switch off.",
            "Die Dateien werden von der Festplatte gelöscht. Um einen Mod zurückzuholen, installiere ihn erneut. Um ihn nur nicht mehr zu laden, wähle Ausschalten.",
            "Les fichiers sont supprimés du disque. Pour récupérer un mod, réinstallez-le. Pour seulement ne plus le charger, choisissez Désactiver.");
        add("The files are deleted from disk. To bring a device back, download it again. To only hide it, choose Switch off.",
            "Die Dateien werden von der Festplatte gelöscht. Um ein Gerät zurückzuholen, lade es erneut herunter. Um es nur auszublenden, wähle Ausschalten.",
            "Les fichiers sont supprimés du disque. Pour récupérer un appareil, téléchargez-le à nouveau. Pour seulement le masquer, choisissez Désactiver.");
        add("The changes are described on the release page.", "Die Änderungen stehen auf der Release-Seite.", "Les changements sont décrits sur la page de la version.");
        add("The launcher closes for a moment and starts again. Patchbay, mods and settings stay as they are.", "Der Launcher schließt sich kurz und startet neu. Patchbay, Mods und Einstellungen bleiben unverändert.", "Le lanceur se ferme un instant et redémarre. Patchbay, les mods et les réglages restent tels quels.");
        add("This copy can't update itself: get the new version from the release page.", "Diese Kopie kann sich nicht selbst aktualisieren: Lade die neue Version von der Release-Seite.", "Cette copie ne peut pas se mettre à jour seule : téléchargez la nouvelle version depuis la page de la version.");
        add("Report a problem", "Problem melden", "Signaler un problème");
        add("All", "Alle", "Tous");
        add("Compatible", "Kompatibel", "Compatibles");
        add("Updates", "Updates", "Mises à jour");
        add("Incompatible", "Inkompatibel", "Incompatibles");
        add("incompatible", "inkompatibel", "incompatible");
        add("Compatible with your Bitwig", "Kompatibel mit deinem Bitwig", "Compatible avec votre Bitwig");
        add("Not compatible with your Bitwig", "Nicht kompatibel mit deinem Bitwig", "Incompatible avec votre Bitwig");
        add("Your Bitwig:", "Dein Bitwig:", "Votre Bitwig :");
        add("Your Bitwig", "Dein Bitwig", "Votre Bitwig");
        add("Show", "Anzeigen", "Afficher");
        add("don't know", "weiß nicht", "je ne sais pas");
        add("Built for exactly your Bitwig.", "Genau für dein Bitwig gebaut.", "Compilé exactement pour votre Bitwig.");
        add("Install anyway", "Trotzdem installieren", "Installer quand même");
        add("This mod won't run on your Bitwig, and Patchbay will show it as not available. Install it anyway?", "Dieser Mod läuft auf deinem Bitwig nicht, und Patchbay zeigt ihn als nicht verfügbar. Trotzdem installieren?", "Ce mod ne fonctionnera pas sur votre Bitwig, et Patchbay l'affichera comme indisponible. L'installer quand même ?");
        add("This Patchbay has no map for Bitwig {mine}, so it can't load any mod. Get the map pack for your Bitwig from Patchbay's \"maps\" release and add it on the Maps page in Patchbay (Import Map).",
            "Dieses Patchbay hat keine Map für Bitwig {mine} und kann daher keinen Mod laden. Lade das Map-Paket für dein Bitwig aus dem Release „maps“ von Patchbay und füge es in Patchbay auf der Seite Maps hinzu (Import Map).",
            "Ce Patchbay n'a pas de carte pour Bitwig {mine} et ne peut donc charger aucun mod. Téléchargez le paquet de cartes pour votre Bitwig dans la version « maps » de Patchbay et ajoutez-le dans Patchbay, page Maps (Import Map).");
        add("The mod is built for Bitwig {built}. Patchbay's map for your Bitwig ({mine}) doesn't know that build, so it can't run.", "Der Mod ist für Bitwig {built} gebaut. Die Patchbay-Map für dein Bitwig ({mine}) kennt diesen Build nicht, daher kann er nicht laufen.", "Le mod est compilé pour Bitwig {built}. La carte Patchbay de votre Bitwig ({mine}) ne connaît pas cette version, il ne peut donc pas fonctionner.");
        add("Built for Bitwig {built}. Patchbay translates it to your Bitwig {mine}.", "Gebaut für Bitwig {built}. Patchbay übersetzt ihn für dein Bitwig {mine}.", "Compilé pour Bitwig {built}. Patchbay le traduit pour votre Bitwig {mine}.");
        add("The mod is built for Bitwig {built}, and Patchbay's map for your Bitwig ({mine}) has no translation from that build.", "Der Mod ist für Bitwig {built} gebaut, und die Patchbay-Map für dein Bitwig ({mine}) hat keine Übersetzung von diesem Build.", "Le mod est compilé pour Bitwig {built}, et la carte Patchbay de votre Bitwig ({mine}) n'a pas de traduction depuis cette version.");
        add("Add to the applications menu", "Zum Anwendungsmenü hinzufügen", "Ajouter au menu des applications");
        add("Add Patchbay Launcher to the applications menu?", "Patchbay Launcher zum Anwendungsmenü hinzufügen?", "Ajouter Patchbay Launcher au menu des applications ?");
        add("Patchbay Launcher is in the applications menu now.", "Patchbay Launcher ist jetzt im Anwendungsmenü.", "Patchbay Launcher est maintenant dans le menu des applications.");
        add("Couldn't add it to the applications menu.", "Konnte nicht zum Anwendungsmenü hinzugefügt werden.", "Impossible de l'ajouter au menu des applications.");
        add("Patchbay Launcher is an unofficial project made and supported by Marius R. It is not part of Patchbay: please report problems with the launcher on its GitHub page, not to the authors of Patchbay.",
            "Patchbay Launcher ist ein inoffizielles Projekt, das Marius R entwickelt und betreut. Es ist kein Teil von Patchbay: Probleme mit dem Launcher bitte auf seiner GitHub-Seite melden, nicht bei den Autoren von Patchbay.",
            "Patchbay Launcher est un projet non officiel créé et maintenu par Marius R. Il ne fait pas partie de Patchbay : signalez les problèmes du lanceur sur sa page GitHub, pas aux auteurs de Patchbay.");
        add("Click a mod in the list to see what it does and needs.", "Klicke auf einen Mod in der Liste, um zu sehen, was er macht und braucht.", "Cliquez sur un mod de la liste pour voir ce qu'il fait et ce qu'il nécessite.");
        add("All authors", "Alle Autoren", "Tous les auteurs");
        add("GitHub limit", "GitHub-Limit", "Limite GitHub");
        add("GitHub answers.", "GitHub antwortet.", "GitHub répond.");
        add("Working…", "Läuft…", "En cours…");
        add("Show only the switched-on ones.", "Nur die eingeschalteten zeigen.", "N'afficher que ceux qui sont activés.");
        add("Show only the switched-off ones.", "Nur die ausgeschalteten zeigen.", "N'afficher que ceux qui sont désactivés.");
        add("Shows only the switched-on ones. Click to take this filter off.", "Zeigt nur die eingeschalteten. Klicken, um diesen Filter aufzuheben.", "N'affiche que ceux qui sont activés. Cliquez pour retirer ce filtre.");
        add("Shows only the switched-off ones. Click to take this filter off.", "Zeigt nur die ausgeschalteten. Klicken, um diesen Filter aufzuheben.", "N'affiche que ceux qui sont désactivés. Cliquez pour retirer ce filtre.");
        add(" requests left this hour.", " Anfragen übrig in dieser Stunde.", " requêtes restantes cette heure-ci.");
        add(" of ", " von ", " sur ");
        add("GitHub can't be reached: the launcher shows the lists it kept.", "GitHub ist nicht erreichbar: Der Launcher zeigt die gemerkten Listen.", "GitHub est injoignable : le lanceur montre les listes gardées.");
        add("GitHub holds requests back (hourly limit) until ", "GitHub hält Anfragen zurück (Stundenlimit) bis ", "GitHub retient les requêtes (limite horaire) jusqu'à ");
        add(". Until then the launcher shows the lists it kept.", ". Bis dahin zeigt der Launcher die gemerkten Listen.", ". D'ici là, le lanceur montre les listes gardées.");
        add("GitHub hasn't been asked yet.", "GitHub wurde noch nicht gefragt.", "GitHub n'a pas encore été interrogé.");
        add(" Click to check now.", " Klicken, um jetzt zu prüfen.", " Cliquez pour vérifier maintenant.");
        add("Author", "Autor", "Auteur");
        add("Built for", "Gebaut für", "Compilé pour");
        add("Needs", "Benötigt", "Nécessite");
        add("will be added", "wird mitgeladen", "sera ajouté");
        add("missing", "fehlt", "manquant");
        add("too old", "zu alt", "trop ancien");
        add("Install Patchbay in the Patchbay section first.", "Installiere zuerst Patchbay im Bereich Patchbay.", "Installez d'abord Patchbay dans la section Patchbay.");
        add("Build", "Dateiversion", "Version des fichiers");
        add("Click a device in the list to see its panel and description.", "Klicke auf ein Gerät in der Liste, um sein Panel und seine Beschreibung zu sehen.", "Cliquez sur un périphérique de la liste pour voir son panneau et sa description.");
        add("Panel preview: ", "Panel-Vorschau: ", "Aperçu du panneau : ");
        add("Size", "Größe", "Taille");
        add("all", "alle", "toutes");
        add("All builds", "Alle Builds", "Toutes les versions");
        add("Files in the repository", "Dateien im Repository", "Fichiers du dépôt");
        add("Releases", "Releases", "Versions publiées");
        add("Added by you · ", "Von dir hinzugefügt · ", "Ajouté par vous · ");
        add("The repository exists, but its releases have no files matching the pattern.", "Das Repository existiert, aber seine Releases enthalten keine Dateien, die zum Muster passen.", "Le dépôt existe, mais ses versions publiées ne contiennent aucun fichier correspondant au motif.");
        add("Patchbay versions found: ", "Gefundene Patchbay-Versionen: ", "Versions de Patchbay trouvées : ");
        add(". Latest: ", ". Neueste: ", ". Dernière : ");
        add("The repository exists, but its releases have no mod ZIPs (name-version.zip).", "Das Repository existiert, aber seine Releases enthalten keine Mod-ZIPs (name-version.zip).", "Le dépôt existe, mais ses versions publiées ne contiennent aucun ZIP de mod (nom-version.zip).");
        add("Mods found: ", "Gefundene Mods: ", "Mods trouvés : ");
        add("The repository exists, but it holds no .bwdevice, .bwmodulator or .bwmodule files.", "Das Repository existiert, enthält aber keine .bwdevice-, .bwmodulator- oder .bwmodule-Dateien.", "Le dépôt existe, mais il ne contient aucun fichier .bwdevice, .bwmodulator ou .bwmodule.");
        add("Device files found: ", "Gefundene Gerätedateien: ", "Fichiers de périphériques trouvés : ");
        add("There is no such repository, or it is private.", "Dieses Repository gibt es nicht, oder es ist privat.", "Ce dépôt n'existe pas ou il est privé.");
        add("Add source", "Quelle hinzufügen", "Ajouter une source");
        add("GitHub repositories the launcher gets Patchbay, mods, devices and themes from.", "GitHub-Repositories, aus denen der Launcher Patchbay, Mods, Geräte und Themes lädt.", "Dépôts GitHub d'où le lanceur récupère Patchbay, les mods, les périphériques et les thèmes.");
        add("one active source", "eine aktive Quelle", "une seule source active");
        add("mod ZIPs from releases", "Mod-ZIPs aus Releases", "ZIP de mods des versions publiées");
        add(".bwdevice and .bwmodulator files", ".bwdevice- und .bwmodulator-Dateien", "fichiers .bwdevice et .bwmodulator");
        add("+ Add", "+ Hinzufügen", "+ Ajouter");
        add("Add source: ", "Quelle hinzufügen: ", "Ajouter une source : ");
        add("Turn off ", "Ausschalten: ", "Désactiver ");
        add("Turn on ", "Einschalten: ", "Activer ");
        add("Turn on", "Einschalten", "Activer");
        add("Turn off", "Ausschalten", "Désactiver");
        add("built-in", "eingebaut", "intégrée");
        add("Edit", "Bearbeiten", "Modifier");
        add("Edit ", "Bearbeiten: ", "Modifier ");
        add("Patchbay needs one source switched on.", "Patchbay braucht eine eingeschaltete Quelle.", "Patchbay a besoin d'une source activée.");
        add("New source: ", "Neue Quelle: ", "Nouvelle source : ");
        add("Edit source", "Quelle bearbeiten", "Modifier la source");
        add("Group", "Gruppe", "Groupe");
        add("GitHub repository (owner/name)", "GitHub-Repository (Besitzer/Name)", "Dépôt GitHub (propriétaire/nom)");
        add("GitHub repository", "GitHub-Repository", "Dépôt GitHub");
        add("Where files come from", "Woher die Dateien kommen", "Provenance des fichiers");
        add("Releases (ZIP files)", "Releases (ZIP-Dateien)", "Versions publiées (fichiers ZIP)");
        add("Release file (* = version)", "Release-Datei (* = Version)", "Fichier de version (* = version)");
        add("Which release files", "Welche Release-Dateien", "Quels fichiers de version");
        add("Folder in the repository (empty = all)", "Ordner im Repository (leer = alle)", "Dossier du dépôt (vide = tous)");
        add("Patchbay comes from one source at a time. Switching this one on switches the others off.", "Patchbay kommt immer aus einer Quelle. Wenn du diese einschaltest, werden die anderen ausgeschaltet.", "Patchbay provient d'une seule source à la fois. Activer celle-ci désactive les autres.");
        add("Check", "Prüfen", "Vérifier");
        add("Save", "Speichern", "Enregistrer");
        add("Remove source", "Quelle entfernen", "Supprimer la source");
        add("Type the repository as owner/name, for example polarity/bitwig-mods.", "Gib das Repository als Besitzer/Name ein, zum Beispiel polarity/bitwig-mods.", "Saisissez le dépôt sous la forme propriétaire/nom, par exemple polarity/bitwig-mods.");
        add("Checking…", "Wird geprüft…", "Vérification…");
        add("Mods and devices are code that runs inside Bitwig, and themes change how it looks. Only add repositories you trust.\n\nAdd ",
            "Mods und Geräte sind Code, der in Bitwig läuft, und Themes ändern sein Aussehen. Füge nur Repositories hinzu, denen du vertraust.\n\nHinzufügen: ",
            "Les mods et les périphériques sont du code exécuté dans Bitwig, et les thèmes changent son apparence. N'ajoutez que des dépôts de confiance.\n\nAjouter ");
        add("Added.", "Hinzugefügt.", "Ajoutée.");
        add("Saved.", "Gespeichert.", "Enregistrée.");
        add("Removed ", "Entfernt: ", "Supprimée : ");
        add("Open the list", "Liste öffnen", "Ouvrir la liste");
        // launcher 0.9.0: Windows
        add("No Patchbay for this system in the archive (", "Im Archiv ist kein Patchbay für dieses System (", "Pas de Patchbay pour ce système dans l'archive (");
        add(" missing).", " fehlt).", " manquant).");
        add("Bitwig Studio's Java wasn't found.", "Die Java von Bitwig Studio wurde nicht gefunden.", "Le Java de Bitwig Studio est introuvable.");
        add("Add to the Start menu", "Zum Startmenü hinzufügen", "Ajouter au menu Démarrer");
        add("Add Patchbay Launcher to the Start menu and the desktop?", "Patchbay Launcher zum Startmenü und zum Desktop hinzufügen?", "Ajouter Patchbay Launcher au menu Démarrer et au bureau ?");
        add("The shortcut is in the Start menu and on the desktop.", "Die Verknüpfung ist im Startmenü und auf dem Desktop.", "Le raccourci est dans le menu Démarrer et sur le bureau.");
        add("Couldn't create the shortcut. Right-click Patchbay Launcher.exe and choose \"Pin to Start\".", "Die Verknüpfung konnte nicht erstellt werden. Klicke mit der rechten Maustaste auf Patchbay Launcher.exe und wähle „An Start anheften“.", "Impossible de créer le raccourci. Faites un clic droit sur Patchbay Launcher.exe et choisissez « Épingler à l'écran de démarrage ».");
        // mods tab
        add("Available", "Verfügbar", "Disponible");
        add("Source", "Quelle", "Source");
        add("Status", "Status", "État");
        add("update", "Update", "mise à jour");
        add("installed", "installiert", "installé");
        add("new", "neu", "nouveau");
        add("get", "holen", "obtenir");
        add("More to get in Browse →", "Mehr zum Holen in Browse →", "Plus à obtenir dans Browse →");
        add("Kind", "Art", "Type");
        add("Refresh", "Neu laden", "Actualiser");
        add("Loading the mod list…", "Mod-Liste wird geladen…", "Chargement de la liste des mods…");
        add("Update all (", "Alle aktualisieren (", "Tout mettre à jour (");
        add("Mod updates: ", "Mod-Updates: ", "Mises à jour de mods : ");
        add("Tick all", "Alle auswählen", "Tout cocher");
        add("Untick all", "Auswahl aufheben", "Tout décocher");
        add("Install ticked (", "Ausgewählte installieren (", "Installer la sélection (");
        add("Installing: ", "Installation: ", "Installation : ");
        add("Done. Tick the mods in the Patchbay window and click Load.",
            "Fertig. Aktiviere die Mods im Patchbay-Fenster und klicke auf Load.",
            "Terminé. Cochez les mods dans la fenêtre Patchbay et cliquez sur Load.");

        // Themes
        add("Themes", "Themes", "Thèmes");
        add("Theme", "Theme", "Thème");
        add("active", "aktiv", "actif");
        add("Loading the theme list…", "Theme-Liste wird geladen…", "Chargement de la liste des thèmes…");
        add("Install Patchbay first.", "Installiere zuerst Patchbay.", "Installez d'abord Patchbay.");
        add("A theme changes Bitwig's colours. Click a theme in the list to see a preview.",
            "Ein Theme ändert die Farben von Bitwig. Klicke auf ein Theme in der Liste, um eine Vorschau zu sehen.",
            "Un thème change les couleurs de Bitwig. Cliquez sur un thème de la liste pour voir un aperçu.");
        add("Theme preview: ", "Theme-Vorschau: ", "Aperçu du thème : ");
        add("active in Patchbay", "in Patchbay aktiv", "actif dans Patchbay");
        add("not installed", "nicht installiert", "non installé");
        add("a newer version is out", "eine neuere Version ist da", "une version plus récente existe");
        add("After changing the theme, start Bitwig again from Patchbay (Load).",
            "Starte Bitwig nach dem Theme-Wechsel erneut aus Patchbay (Load).",
            "Après un changement de thème, relancez Bitwig depuis Patchbay (Load).");
        add("Use this theme", "Dieses Theme verwenden", "Utiliser ce thème");
        add("Turn themes off", "Themes ausschalten", "Désactiver les thèmes");
        add("Close the Patchbay window, then try again.", "Schließe das Patchbay-Fenster und versuche es erneut.", "Fermez la fenêtre Patchbay, puis réessayez.");
        add("Theme set: \"", "Theme gesetzt: „", "Thème choisi : « ");
        add("\". Go Patchbay and click Load.", "“. Geh zu Patchbay und klicke auf Load.", " ». Allez à Patchbay et cliquez sur Load.");
        add("Themes are off. Bitwig gets its own colours back at the next start.",
            "Themes sind aus. Bitwig bekommt beim nächsten Start seine eigenen Farben zurück.",
            "Les thèmes sont désactivés. Bitwig retrouve ses couleurs au prochain démarrage.");
        add("Installed. Click \"Use this theme\" to turn it on.",
            "Installiert. Klicke auf „Dieses Theme verwenden“, um es einzuschalten.",
            "Installé. Cliquez sur « Utiliser ce thème » pour l'activer.");
        add("Installed. Pick a theme and click \"Use this theme\".",
            "Installiert. Wähle ein Theme und klicke auf „Dieses Theme verwenden“.",
            "Installé. Choisissez un thème et cliquez sur « Utiliser ce thème ».");
        add("The repository exists, but it holds no themes (.bte files).", "Das Repository existiert, enthält aber keine Themes (.bte-Dateien).", "Le dépôt existe, mais ne contient aucun thème (fichiers .bte).");
        add("Themes found: ", "Gefundene Themes: ", "Thèmes trouvés : ");
        add(".bte themes", ".bte-Themes", "thèmes .bte");

        // New look
        add("Update available", "Update verfügbar", "Mise à jour disponible");
        add("Updates available", "Updates verfügbar", "Mises à jour disponibles");
        add("Updates: ", "Updates: ", "Mises à jour : ");
        add("Sections", "Bereiche", "Sections");
        add("Version", "Version", "Version");
        add("The launcher's channel on the Bitwig Discord", "Kanal des Launchers auf dem Bitwig-Discord", "Le canal du lanceur sur le Discord de Bitwig");
        add("Light appearance", "Helles Erscheinungsbild", "Apparence claire");
        add("Dark appearance", "Dunkles Erscheinungsbild", "Apparence sombre");
        add("Couldn't read the source ", "Quelle konnte nicht gelesen werden: ", "Impossible de lire la source ");
        add("Couldn't read these sources: ", "Diese Quellen konnten nicht gelesen werden: ", "Impossible de lire ces sources : ");
        add("Divider between the list and the details", "Trennlinie zwischen Liste und Details", "Séparateur entre la liste et les détails");
        add("local file", "lokale Datei", "fichier local");
        add("Add a file…", "Datei hinzufügen…", "Ajouter un fichier…");
        add("Add a theme from a .bte file on this computer (themes for Bitwig 6 only)", "Theme aus einer .bte-Datei auf diesem Computer hinzufügen (nur Themes für Bitwig 6)", "Ajouter un thème depuis un fichier .bte de cet ordinateur (thèmes pour Bitwig 6 uniquement)");
        add("Choose a theme file (.bte)", "Theme-Datei wählen (.bte)", "Choisir un fichier de thème (.bte)");
        add("A theme must be a .bte file.", "Ein Theme muss eine .bte-Datei sein.", "Un thème doit être un fichier .bte.");
        add("This isn't a theme: the file holds no colours in the .bte format.", "Das ist kein Theme: Die Datei enthält keine Farben im .bte-Format.", "Ce n'est pas un thème : le fichier ne contient aucune couleur au format .bte.");
        add("This theme is for an older Bitwig: it lacks Bitwig 6's main colours, so it would change very little. It wasn't added.", "Dieses Theme ist für ein älteres Bitwig: Ihm fehlen die Hauptfarben von Bitwig 6, es würde also kaum etwas ändern. Es wurde nicht hinzugefügt.", "Ce thème est destiné à un ancien Bitwig : il lui manque les couleurs principales de Bitwig 6, il changerait donc très peu de choses. Il n'a pas été ajouté.");
        add("A theme with this name is already in Patchbay. Replace it?", "Ein Theme mit diesem Namen ist bereits in Patchbay. Ersetzen?", "Un thème portant ce nom est déjà dans Patchbay. Le remplacer ?");
        add("Added. Click \"Use this theme\" to turn it on.", "Hinzugefügt. Klicke auf „Dieses Theme verwenden“, um es einzuschalten.", "Ajouté. Cliquez sur « Utiliser ce thème » pour l'activer.");
        add("Newest", "Neueste", "Plus récents");
        add("Sort", "Sortieren", "Trier");
        add("Released", "Veröffentlicht", "Publié");
        add("Name", "Name", "Nom");
        add("Search", "Suchen", "Rechercher");
        add("Settings", "Einstellungen", "Réglages");
        add("The launcher's data folder: the installed Patchbay versions, settings and logs.", "Der Datenordner des Launchers: die installierten Patchbay-Versionen, Einstellungen und Protokolle.", "Le dossier de données du launcher : les versions de Patchbay installées, les réglages et les journaux.");
        add("Close", "Schließen", "Fermer");
        add("Look", "Aussehen", "Apparence");
        add("Filter", "Filter", "Filtre");
        add("Modern dark", "Modern dunkel", "Moderne sombre");
        add("Modern light", "Modern hell", "Moderne clair");
        add("default", "Standard", "par défaut");
        add("Classic", "Klassisch", "Classique");
        add("Classic Look by asanielofficial, used with their permission.", "Classic Look von asanielofficial, mit deren Erlaubnis verwendet.",
            "Classic Look par asanielofficial, utilisé avec sa permission.");
        add("The switch on the bottom bar flips dark and light.",
            "Der Schalter in der unteren Leiste wechselt zwischen dunkel und hell.",
            "L'interrupteur de la barre du bas passe de sombre à clair.");
        add("Style", "Stil", "Style");
        add("Colour", "Farbe", "Couleur");
        add("Custom", "Eigene", "Personnalisée");
        add("Custom…", "Eigene…", "Personnaliser…");
        add("Custom colour", "Eigene Farbe", "Couleur personnalisée");
        add("Customize", "Anpassen", "Personnaliser");
        add("Colours", "Farben", "Couleurs");
        add("Text", "Text", "Texte");
        add("Effects", "Effekte", "Effets");
        add("Presets", "Vorlagen", "Préréglages");
        add("(none chosen)", "(keine gewählt)", "(aucun choisi)");
        add("Use", "Verwenden", "Utiliser");
        add("Save as…", "Speichern als…", "Enregistrer sous…");
        add("Delete", "Löschen", "Supprimer");
        add("Name this preset", "Name der Vorlage", "Nom du préréglage");
        add("Preset saved: ", "Vorlage gespeichert: ", "Préréglage enregistré : ");
        add("Reset", "Zurücksetzen", "Réinitialiser");
        add("Reset all", "Alles zurücksetzen", "Tout réinitialiser");
        add("Typeface", "Schriftart", "Police");
        add("Default", "Standard", "Par défaut");
        add("Text size", "Textgröße", "Taille du texte");
        add("Title bar, start", "Titelleiste, Anfang", "Barre de titre, début");
        add("Title bar, end", "Titelleiste, Ende", "Barre de titre, fin");
        add("Selection", "Auswahl", "Sélection");
        add("Background", "Hintergrund", "Arrière-plan");
        add("Button corners", "Ecken der Schaltflächen", "Coins des boutons");
        add("Button gloss", "Glanz der Schaltflächen", "Brillance des boutons");
        add("Top highlight", "Lichtkante oben", "Reflet du haut");
        add("Hover glow", "Leuchten beim Darüberfahren", "Lueur au survol");
        add("Title bar corners", "Ecken der Titelleiste", "Coins de la barre de titre");
        add("Title bar sheen", "Schimmer der Titelleiste", "Lustre de la barre de titre");
        add("Window gradient", "Fensterverlauf", "Dégradé de fenêtre");
        add("Window sheen", "Fensterschimmer", "Lustre de fenêtre");
        add("Selection, lighter top", "Auswahl, hellere Oberseite", "Sélection, haut plus clair");
        add("Selection, darker bottom", "Auswahl, dunklere Unterseite", "Sélection, bas plus foncé");
        add("Selection outline", "Auswahlrand", "Contour de la sélection");
        add("Selection rim", "Auswahlkante", "Liseré de la sélection");
        add("Selection gloss", "Auswahlglanz", "Brillance de la sélection");
        add("Selection without focus", "Auswahl ohne Fokus", "Sélection sans focus");
        add("Shade in fields", "Schatten in Feldern", "Ombre dans les champs");
        add("Import a theme file…", "Designdatei importieren…", "Importer un fichier de thème…");
        add("Export a theme file…", "Designdatei exportieren…", "Exporter un fichier de thème…");
        add("Save the theme file", "Designdatei speichern", "Enregistrer le fichier de thème");
        add("Choose a theme file", "Designdatei wählen", "Choisir un fichier de thème");
        add("Theme file saved: ", "Designdatei gespeichert: ", "Fichier de thème enregistré : ");
        add("Theme file used: ", "Designdatei verwendet: ", "Fichier de thème utilisé : ");
        add("Couldn't save the theme file: ", "Die Designdatei konnte nicht gespeichert werden: ", "Impossible d'enregistrer le fichier de thème : ");
        add("Couldn't use the theme file: ", "Die Designdatei konnte nicht verwendet werden: ", "Impossible d'utiliser le fichier de thème : ");
        add("Saturation and brightness", "Sättigung und Helligkeit", "Saturation et luminosité");
        add("Hue", "Farbton", "Teinte");
        add("Preview", "Vorschau", "Aperçu");
        add("List row", "Listenzeile", "Ligne de liste");
        add("Selected row", "Gewählte Zeile", "Ligne sélectionnée");
        add("Minimize", "Minimieren", "Réduire");
        add("Maximize", "Maximieren", "Agrandir");
        add("Patchbay Launcher couldn't start.", "Patchbay Launcher konnte nicht gestartet werden.", "Patchbay Launcher n'a pas pu démarrer.");
        add("Copy the details", "Details kopieren", "Copier les détails");
        add("Show the log folder", "Log-Ordner anzeigen", "Afficher le dossier des journaux");
        add("The details are in the file: ", "Die Details stehen in der Datei: ", "Les détails sont dans le fichier : ");
        add("Save a backup…", "Sicherung speichern…", "Enregistrer une sauvegarde…");
        add("Restore from a backup…", "Aus Sicherung wiederherstellen…", "Restaurer une sauvegarde…");
        add("A backup of your settings: the mods switched on, the chosen theme with the theme files, and the sources in one file, for example to move to another computer.", "Eine Sicherung deiner Einstellungen: eingeschaltete Mods, das gewählte Theme mit den Theme-Dateien und die Quellen in einer Datei, zum Beispiel für den Umzug auf einen anderen Computer.", "Une sauvegarde de vos réglages : les mods activés, le thème choisi avec ses fichiers et les sources dans un seul fichier, par exemple pour passer sur un autre ordinateur.");
        add("Save the settings backup", "Einstellungs-Sicherung speichern", "Enregistrer la sauvegarde des réglages");
        add("There is nothing to save yet: Patchbay hasn't been started and there are no sources of your own.", "Es gibt noch nichts zu sichern: Patchbay wurde noch nicht gestartet und es gibt keine eigenen Quellen.", "Il n'y a encore rien à enregistrer : Patchbay n'a pas été lancé et il n'y a pas de sources personnelles.");
        add("Backup saved: ", "Sicherung gespeichert: ", "Sauvegarde enregistrée : ");
        add("Couldn't save the backup: ", "Sicherung konnte nicht gespeichert werden: ", "Impossible d'enregistrer la sauvegarde : ");
        add("Close Patchbay and Bitwig, then restore the backup.", "Schließe Patchbay und Bitwig und stelle dann die Sicherung wieder her.", "Fermez Patchbay et Bitwig, puis restaurez la sauvegarde.");
        add("Choose a settings backup", "Einstellungs-Sicherung wählen", "Choisir une sauvegarde des réglages");
        add("Restoring replaces the current list of mods switched on, the chosen theme and the sources. Continue?", "Die Wiederherstellung ersetzt die aktuelle Liste der eingeschalteten Mods, das gewählte Theme und die Quellen. Fortfahren?", "La restauration remplace la liste actuelle des mods activés, le thème choisi et les sources. Continuer ?");
        add("Couldn't restore the backup: ", "Sicherung konnte nicht wiederhergestellt werden: ", "Impossible de restaurer la sauvegarde : ");
        add("This isn't a Patchbay Launcher settings backup.", "Das ist keine Einstellungs-Sicherung von Patchbay Launcher.", "Ce n'est pas une sauvegarde des réglages de Patchbay Launcher.");
        add("Cut", "Ausschneiden", "Couper");
        add("Paste", "Einfügen", "Coller");
        add("Select all", "Alles auswählen", "Tout sélectionner");
        add("Wait until the launcher finishes what it is doing.", "Warte, bis der Launcher fertig ist.", "Attendez que le lanceur ait terminé.");
        add("What's new", "Was ist neu", "Nouveautés");
        add("A new Patchbay Launcher version is available: ", "Eine neue Version von Patchbay Launcher ist verfügbar: ", "Une nouvelle version de Patchbay Launcher est disponible : ");
        add("Starting the new version…", "Neue Version wird gestartet…", "Démarrage de la nouvelle version…");
        add("No permission to write in the folder ", "Keine Schreibrechte im Ordner ", "Pas le droit d'écrire dans le dossier ");
        add("Or download the new version from the project page.", "Oder lade die neue Version von der Projektseite.", "Ou téléchargez la nouvelle version depuis la page du projet.");
        add("Windows lets only administrators change Program Files. Close the launcher and move the whole Patchbay Launcher folder to a folder of yours, e.g. %LOCALAPPDATA%\\Programs or Documents: settings, Patchbay and mods stay.",
            "Windows lässt nur Administratoren Programme (Program Files) ändern. Schließe den Launcher und verschiebe den ganzen Ordner Patchbay Launcher in einen eigenen Ordner, z. B. %LOCALAPPDATA%\\Programs oder Dokumente: Einstellungen, Patchbay und Mods bleiben.",
            "Windows ne laisse que les administrateurs modifier Program Files. Fermez le launcher et déplacez tout le dossier Patchbay Launcher dans un dossier à vous, par ex. %LOCALAPPDATA%\\Programs ou Documents : réglages, Patchbay et mods restent.");
        add("Downloading the launcher ", "Launcher wird geladen: ", "Téléchargement du lanceur ");
        add("The downloaded file differs from the release on GitHub. Try again.", "Die geladene Datei weicht vom Release auf GitHub ab. Versuche es erneut.", "Le fichier téléchargé diffère de la version sur GitHub. Réessayez.");
        add("The downloaded file holds no launcher.", "Die geladene Datei enthält keinen Launcher.", "Le fichier téléchargé ne contient pas de lanceur.");
        add("No sources. Click + Add or Restore built-in.", "Keine Quellen. Klicke auf + Hinzufügen oder Integrierte wiederherstellen.", "Aucune source. Cliquez sur + Ajouter ou Restaurer les sources intégrées.");
        add("Restore built-in", "Integrierte wiederherstellen", "Restaurer les sources intégrées");
        add("built-in · changed", "integriert · geändert", "intégrée · modifiée");
        add("Changed by you · ", "Von dir geändert · ", "Modifiée par vous · ");
        add("A built-in source you changed. \"Restore default\" goes back to the launcher's settings.",
            "Eine integrierte Quelle, die du geändert hast. „Standard wiederherstellen“ kehrt zu den Einstellungen des Launchers zurück.",
            "Une source intégrée que vous avez modifiée. « Restaurer par défaut » revient aux réglages du lanceur.");
        add("A source built into the launcher. You can change or remove it; \"Restore built-in\" at the top brings it back at any time.",
            "Eine im Launcher integrierte Quelle. Du kannst sie ändern oder entfernen; „Integrierte wiederherstellen“ oben holt sie jederzeit zurück.",
            "Une source intégrée au lanceur. Vous pouvez la modifier ou la supprimer ; « Restaurer les sources intégrées » en haut la rétablit à tout moment.");
        add("Restore default", "Standard wiederherstellen", "Restaurer par défaut");
        add("Patchbay needs at least one source. Add another one before you remove this one.",
            "Patchbay braucht mindestens eine Quelle. Füge eine andere hinzu, bevor du diese entfernst.",
            "Patchbay a besoin d'au moins une source. Ajoutez-en une autre avant de supprimer celle-ci.");
        add("Remove the source ", "Quelle entfernen: ", "Supprimer la source ");
        add("\n\nIt is built in: \"Restore built-in\" brings it back later.",
            "\n\nSie ist integriert: „Integrierte wiederherstellen“ holt sie später zurück.",
            "\n\nElle est intégrée : « Restaurer les sources intégrées » la rétablira plus tard.");
        add("Back to the launcher's settings.", "Zurück zu den Einstellungen des Launchers.", "Retour aux réglages du lanceur.");
        add("Bring back the built-in sources as the launcher ships them? Your changes to them are dropped; sources you added stay.",
            "Die integrierten Quellen so wiederherstellen, wie der Launcher sie mitbringt? Deine Änderungen daran gehen verloren; selbst hinzugefügte Quellen bleiben.",
            "Rétablir les sources intégrées telles que le lanceur les fournit ? Vos modifications seront perdues ; les sources que vous avez ajoutées restent.");
        add("Built-in sources restored.", "Integrierte Quellen wiederhergestellt.", "Sources intégrées rétablies.");
        add("Click Edit beside a source to change its settings, or + Add to add a new one. The switch turns a source on and off.",
            "Klicke bei einer Quelle auf Bearbeiten, um ihre Einstellungen zu ändern, oder auf + Hinzufügen für eine neue. Der Schalter schaltet eine Quelle ein und aus.",
            "Cliquez sur Modifier à côté d'une source pour changer ses réglages, ou sur + Ajouter pour en ajouter une. L'interrupteur active ou désactive une source.");
        add("Mods, themes and maps move to the new version.", "Mods, Themes und Maps ziehen in die neue Version um.", "Les mods, thèmes et cartes passent à la nouvelle version.");
        add("The new build gets your mods, themes and maps.", "Der neue Build übernimmt deine Mods, Themes und Maps.", "La nouvelle version reprend vos mods, thèmes et cartes.");
        // 0.9.12.1: limits, pointing to Bitwig Studio
        add(" Topic search (Source list) paused until ", " Themensuche (Source list) pausiert bis ", " Recherche par sujet (Source list) en pause jusqu'à ");
        add(" Topic search: ", " Themensuche: ", " Recherche par sujet : ");
        add(" left this minute.", " übrig in dieser Minute.", " restantes cette minute.");
        add("Bitwig Studio", "Bitwig Studio", "Bitwig Studio");
        add("Bitwig Studio couldn't be saved: ", "Bitwig Studio konnte nicht gespeichert werden: ", "Bitwig Studio n'a pas pu être enregistré : ");
        add("Bitwig Studio found: ", "Bitwig Studio gefunden: ", "Bitwig Studio trouvé : ");
        add("Bitwig Studio wasn't found.", "Bitwig Studio wurde nicht gefunden.", "Bitwig Studio est introuvable.");
        add("Bitwig Studio · found automatically", "Bitwig Studio · automatisch gefunden", "Bitwig Studio · trouvé automatiquement");
        add("Bitwig Studio · your choice", "Bitwig Studio · deine Wahl", "Bitwig Studio · votre choix");
        add("Bitwig's files aren't beside it (%s), so this isn't a complete Bitwig Studio install.", "Bitwigs Dateien liegen nicht daneben (%s); das ist also keine vollständige Bitwig-Studio-Installation.", "Les fichiers de Bitwig ne sont pas à côté (%s) : ce n'est donc pas une installation complète de Bitwig Studio.");
        add("Browse…", "Durchsuchen…", "Parcourir…");
        add("Change…", "Ändern…", "Modifier…");
        add("Choose Bitwig Studio", "Bitwig Studio auswählen", "Choisir Bitwig Studio");
        add("Choose Bitwig…", "Bitwig wählen…", "Choisir Bitwig…");
        add("Choose where it is installed.", "Wähle, wo es installiert ist.", "Choisissez où il est installé.");
        add("GitHub is rate-limiting this address until ", "GitHub bremst diese Adresse bis ", "GitHub limite cette adresse jusqu'à ");
        add("Nothing chosen.", "Nichts gewählt.", "Rien de choisi.");
        add("Paste or pick the path.", "Füge den Pfad ein oder wähle ihn aus.", "Collez ou choisissez le chemin.");
        add("Pick Bitwig Studio.app, or paste its path (for example /Volumes/Music/Bitwig Studio.app).",
            "Wähle Bitwig Studio.app oder füge ihren Pfad ein (zum Beispiel /Volumes/Music/Bitwig Studio.app).",
            "Choisissez Bitwig Studio.app, ou collez son chemin (par exemple /Volumes/Music/Bitwig Studio.app).");
        add("Pick Bitwig Studio.exe, or paste the folder it is in (for example D:\\Bitwig Studio).",
            "Wähle Bitwig Studio.exe oder füge den Ordner ein, in dem sie liegt (zum Beispiel D:\\Bitwig Studio).",
            "Choisissez Bitwig Studio.exe, ou collez le dossier qui le contient (par exemple D:\\Bitwig Studio).");
        add("Pick the bitwig-studio program, or paste Bitwig's install folder (for example /mnt/otherdrive/bitwig-studio).",
            "Wähle das Programm bitwig-studio oder füge Bitwigs Installationsordner ein (zum Beispiel /mnt/otherdrive/bitwig-studio).",
            "Choisissez le programme bitwig-studio, ou collez le dossier d'installation de Bitwig (par exemple /mnt/otherdrive/bitwig-studio).");
        add("That isn't Bitwig Studio.app, nor a folder with it.", "Das ist weder Bitwig Studio.app noch ein Ordner, der sie enthält.", "Ce n'est ni Bitwig Studio.app, ni un dossier qui le contient.");
        add("That isn't Bitwig Studio.exe, nor a folder with it.", "Das ist weder Bitwig Studio.exe noch ein Ordner, der sie enthält.", "Ce n'est ni Bitwig Studio.exe, ni un dossier qui le contient.");
        add("That isn't Bitwig's bitwig-studio program, nor its install folder.", "Das ist weder Bitwigs Programm bitwig-studio noch sein Installationsordner.", "Ce n'est ni le programme bitwig-studio de Bitwig, ni son dossier d'installation.");
        add("That isn't a valid path.", "Das ist kein gültiger Pfad.", "Ce n'est pas un chemin valide.");
        add("That path doesn't exist.", "Dieser Pfad existiert nicht.", "Ce chemin n'existe pas.");
        add("The launcher and Patchbay both use this Bitwig. If it isn't found, or yours is on another drive, choose it here.",
            "Der Launcher und Patchbay benutzen beide dieses Bitwig. Wird es nicht gefunden oder liegt es auf einem anderen Laufwerk, wähle es hier.",
            "Le lanceur et Patchbay utilisent tous deux ce Bitwig. S'il est introuvable, ou sur un autre disque, choisissez-le ici.");
        add("The launcher and Patchbay look for Bitwig in its usual places. If yours is somewhere else, for example on another drive, point to it here: both use it from then on.",
            "Der Launcher und Patchbay suchen Bitwig an den üblichen Orten. Liegt es woanders, zum Beispiel auf einem anderen Laufwerk, gib es hier an: beide benutzen es dann.",
            "Le lanceur et Patchbay cherchent Bitwig aux endroits habituels. S'il est ailleurs, par exemple sur un autre disque, indiquez-le ici : tous deux l'utiliseront ensuite.");
        add("This is the Flatpak version of Bitwig. It runs in a sandbox, and Patchbay starts the program directly, so mods may not load. The .deb or .rpm package works best.",
            "Das ist die Flatpak-Version von Bitwig. Sie läuft in einer Sandbox, und Patchbay startet das Programm direkt; Mods werden daher vielleicht nicht geladen. Das .deb- oder .rpm-Paket funktioniert am besten.",
            "C'est la version Flatpak de Bitwig. Elle tourne dans un bac à sable et Patchbay lance le programme directement : les mods risquent de ne pas se charger. Le paquet .deb ou .rpm convient le mieux.");
        add("Use auto-detect", "Automatisch suchen", "Détection automatique");
        add("Where is Bitwig Studio?", "Wo ist Bitwig Studio?", "Où est Bitwig Studio ?");
        add("Bitwig Studio wasn't found, so Patchbay would say it hasn't been chosen. If it is installed somewhere else, for example on another drive, choose where.",
            "Bitwig Studio wurde nicht gefunden, Patchbay würde also melden, dass es nicht gewählt wurde. Liegt es woanders, zum Beispiel auf einem anderen Laufwerk, wähle den Ort.",
            "Bitwig Studio est introuvable : Patchbay dirait donc qu'il n'a pas été choisi. S'il est installé ailleurs, par exemple sur un autre disque, choisissez l'emplacement.");
        add("Bitwig Studio wasn't found. If it is installed somewhere else, for example on another drive, choose where.",
            "Bitwig Studio wurde nicht gefunden. Liegt es woanders, zum Beispiel auf einem anderen Laufwerk, wähle den Ort.",
            "Bitwig Studio est introuvable. S'il est installé ailleurs, par exemple sur un autre disque, choisissez l'emplacement.");
        add("Get the map for Bitwig ", "Map holen für Bitwig ", "Obtenir la map pour Bitwig ");
        add("Getting the map for Bitwig ", "Hole die Map für Bitwig ", "Téléchargement de la map pour Bitwig ");
        add("Map for Bitwig ", "Map für Bitwig ", "Map pour Bitwig ");
        add(" added.", " hinzugefügt.", " ajoutée.");
        add("The map for Bitwig ", "Die Map für Bitwig ", "La map pour Bitwig ");
        add(" couldn't be added: ", " konnte nicht hinzugefügt werden: ", " n'a pas pu être ajoutée : ");
        add("Don't ask again for Bitwig ", "Nicht mehr fragen für Bitwig ", "Ne plus demander pour Bitwig ");
        add("A map pack for your Bitwig is available.",
            "Ein Map-Paket für dein Bitwig ist verfügbar.",
            "Un pack de map pour votre Bitwig est disponible.");
        add("Proposed: map pack ", "Vorschlag: Map-Paket ", "Proposition : pack de map ");
        add(" for Bitwig ", " für Bitwig ", " pour Bitwig ");
        add("The launcher can download it and add it to Patchbay's maps folder, as Import Map would.",
            "Der Launcher kann es herunterladen und in Patchbays maps-Ordner legen, wie Import Map.",
            "Le lanceur peut le télécharger et l'ajouter au dossier maps de Patchbay, comme Import Map.");
        // keep the old combined sentence for any leftover callers / older strings
        add("A map pack for your Bitwig is available. The launcher can download it and add it to Patchbay's maps folder, as Import Map would.",
            "Ein Map-Paket für dein Bitwig ist verfügbar. Der Launcher kann es herunterladen und in Patchbays maps-Ordner legen, wie Import Map.",
            "Un pack de map pour votre Bitwig est disponible. Le lanceur peut le télécharger et l'ajouter au dossier maps de Patchbay, comme Import Map.");
        add("Ask about maps again", "Wieder nach Maps fragen", "Redemander les maps");
        add("You chose \"Don't ask again\" for map packs on these Bitwig versions: ",
            "Du hast „Nicht mehr fragen“ für Map-Pakete auf diesen Bitwig-Versionen gewählt: ",
            "Vous avez choisi « Ne plus demander » pour les packs de map sur ces versions de Bitwig : ");
        add(". Ask again clears that, so Go Patchbay and Load offer the pack when one is available.",
            ". „Wieder fragen“ hebt das auf, damit Go Patchbay und Load das Paket wieder anbieten, wenn eines da ist.",
            ". « Redemander » efface cela, pour que Go Patchbay et Load proposent à nouveau le pack lorsqu'il est disponible.");
        add("Patchbay won't start with this Bitwig (it stops with \"exit code 1\"). The launcher can get the map pack for your Bitwig from Patchbay's releases and add it, or you can install a supported Bitwig version.",
            "Patchbay startet mit diesem Bitwig nicht (es endet mit \"exit code 1\"). Der Launcher kann das Map-Paket für dein Bitwig aus Patchbays Releases holen und hinzufügen, oder du installierst eine unterstützte Bitwig-Version.",
            "Patchbay ne démarre pas avec ce Bitwig (il s'arrête avec \"exit code 1\"). Le lanceur peut récupérer le pack de map de votre Bitwig dans les releases de Patchbay et l'ajouter, ou vous installez une version de Bitwig prise en charge.");
        add("This isn't a map pack: it should hold one folder.", "Das ist kein Map-Paket: Es sollte einen Ordner enthalten.", "Ce n'est pas un pack de map : il doit contenir un dossier.");
        add("The map pack is damaged: ", "Das Map-Paket ist beschädigt: ", "Le pack de map est endommagé : ");
        add("This Patchbay already has a map for that Bitwig.", "Dieses Patchbay hat bereits eine Map für dieses Bitwig.", "Ce Patchbay a déjà une map pour ce Bitwig.");
        // 0.9.13: the Patchbay panel in the launcher's window, and GitHub's limits
        add("Launcher", "Launcher", "Lanceur");
        add("Back to the launcher (Esc)", "Zurück zum Launcher (Esc)", "Retour au lanceur (Échap)");
        add("Minimize Launcher after Load", "Launcher nach Load minimieren", "Réduire le lanceur après Load");
        add("Bitwig is running with your mods.", "Bitwig läuft mit deinen Mods.", "Bitwig tourne avec vos mods.");
        add("Bitwig hasn't appeared yet; it may still be starting.", "Bitwig ist noch nicht zu sehen; es startet vielleicht noch.", "Bitwig n'est pas encore apparu ; il est peut-être encore en train de démarrer.");
        add("Close anyway", "Trotzdem schließen", "Fermer quand même");
        add("Keep the launcher open", "Launcher offen lassen", "Garder le lanceur ouvert");
        add("Load is still running. Patchbay goes on preparing and starts Bitwig without the launcher, but you won't see whether it worked.",
            "Load läuft noch. Patchbay bereitet weiter vor und startet Bitwig auch ohne den Launcher, aber du siehst dann nicht, ob es geklappt hat.",
            "Load est encore en cours. Patchbay continue la préparation et démarre Bitwig sans le lanceur, mais vous ne verrez pas si cela a marché.");
        add("Load", "Load", "Load");
        add("Launch Bitwig", "Bitwig starten", "Lancer Bitwig");
        add("Start Bitwig with the ticked mods", "Bitwig mit den angehakten Mods starten", "Démarrer Bitwig avec les mods cochés");
        add("Open Patchbay window", "Patchbay-Fenster öffnen", "Ouvrir la fenêtre de Patchbay");
        add("Show log", "Log zeigen", "Afficher le journal");
        add("Hide log", "Log ausblenden", "Masquer le journal");
        add("Reading Patchbay's state…", "Lese den Zustand von Patchbay…", "Lecture de l'état de Patchbay…");
        add("Bitwig: version unknown", "Bitwig: Version unbekannt", "Bitwig : version inconnue");
        add("map ✓", "Map ✓", "carte ✓");
        add("no map", "keine Map", "pas de carte");
        add("No mods installed. Add some in My gear or Browse.", "Keine Mods installiert. Füge welche unter My gear oder Browse hinzu.", "Aucun mod installé. Ajoutez-en dans My gear ou Browse.");
        add("ticked", "angehakt", "cochés");
        add("disabled in Patchbay", "in Patchbay deaktiviert", "désactivés dans Patchbay");
        add("This Patchbay has no launch script, so it can't load from the launcher. Use Patchbay's own window.",
            "Diese Patchbay-Version hat kein Startskript und kann deshalb nicht aus dem Launcher laden. Nutze das Fenster von Patchbay.",
            "Cette version de Patchbay n'a pas de script de lancement : elle ne peut pas charger depuis le lanceur. Utilisez la fenêtre de Patchbay.");
        add("Bitwig is running. Close it before Load: mods are put in place when Bitwig starts.",
            "Bitwig läuft. Schließe es vor Load: Mods werden beim Start von Bitwig eingesetzt.",
            "Bitwig est ouvert. Fermez-le avant Load : les mods sont mis en place au démarrage de Bitwig.");
        add("part of Patchbay", "Teil von Patchbay", "fait partie de Patchbay");
        add("Disabled in Patchbay", "In Patchbay deaktiviert", "Désactivé dans Patchbay");
        add("Not available on this Bitwig", "Auf diesem Bitwig nicht verfügbar", "Non disponible sur ce Bitwig");
        add("Translated", "Übersetzt", "Traduit");
        add("Bitwig is already running. Close it, then press Load again.", "Bitwig läuft bereits. Schließe es und drücke dann erneut Load.", "Bitwig est déjà ouvert. Fermez-le, puis appuyez de nouveau sur Load.");
        add("Patchbay's own window is open. Close it first, so the two don't change the same ticks.",
            "Das Fenster von Patchbay ist offen. Schließe es zuerst, damit nicht beide dieselben Haken ändern.",
            "La fenêtre de Patchbay est ouverte. Fermez-la d'abord, pour que les deux ne modifient pas les mêmes coches.");
        add("Bitwig Studio wasn't found. Choose it in Patchbay's window, or install it in its usual place.",
            "Bitwig Studio wurde nicht gefunden. Wähle es im Fenster von Patchbay aus oder installiere es am üblichen Ort.",
            "Bitwig Studio est introuvable. Choisissez-le dans la fenêtre de Patchbay, ou installez-le à son emplacement habituel.");
        add("Load will most likely stop with \"exit code 1\". Add the map pack for your Bitwig in Patchbay's window (Maps, Import Map), or install a supported Bitwig version.",
            "Load bricht dann sehr wahrscheinlich mit „exit code 1“ ab. Füge das Map-Paket für dein Bitwig im Fenster von Patchbay hinzu (Maps, Import Map) oder installiere eine unterstützte Bitwig-Version.",
            "Load s'arrêtera très probablement avec « exit code 1 ». Ajoutez le pack de cartes de votre Bitwig dans la fenêtre de Patchbay (Maps, Import Map), ou installez une version de Bitwig prise en charge.");
        add("Load anyway", "Trotzdem laden", "Charger quand même");
        add("Preparing mods…", "Bereite Mods vor…", "Préparation des mods…");
        add("Bitwig is starting with your mods.", "Bitwig startet mit deinen Mods.", "Bitwig démarre avec vos mods.");
        add("Load failed.", "Load fehlgeschlagen.", "Load a échoué.");
        add("Opening Patchbay's window…", "Öffne das Fenster von Patchbay…", "Ouverture de la fenêtre de Patchbay…");
        add("Patchbay's window is opening. Press Refresh here after closing it.", "Das Fenster von Patchbay öffnet sich. Drücke hier Neu laden, wenn du es geschlossen hast.", "La fenêtre de Patchbay s'ouvre. Appuyez ici sur Actualiser après l'avoir fermée.");
        add("Patchbay's launch script is missing: ", "Das Startskript von Patchbay fehlt: ", "Le script de lancement de Patchbay manque : ");
        add("Preparing the mods failed. Most often Patchbay has no map for this Bitwig version; the log below says more.",
            "Die Vorbereitung der Mods ist fehlgeschlagen. Meist hat Patchbay keine Map für diese Bitwig-Version; das Log unten sagt mehr.",
            "La préparation des mods a échoué. Le plus souvent, Patchbay n'a pas de carte pour cette version de Bitwig ; le journal ci-dessous en dit plus.");
        add("Patchbay couldn't read what it prepared, or found no Java 21 to prepare with.", "Patchbay konnte das Vorbereitete nicht lesen oder fand kein Java 21 für die Vorbereitung.", "Patchbay n'a pas pu lire ce qu'il a préparé, ou n'a pas trouvé de Java 21 pour préparer.");
        add("Patchbay's agent for this system is missing: install this Patchbay version again.", "Der Agent von Patchbay für dieses System fehlt: installiere diese Patchbay-Version erneut.", "L'agent de Patchbay pour ce système manque : réinstallez cette version de Patchbay.");
        add("Bitwig didn't appear within 30 seconds.", "Bitwig ist nicht innerhalb von 30 Sekunden erschienen.", "Bitwig n'est pas apparu dans les 30 secondes.");
        add("Bitwig started, but Patchbay's tracer didn't confirm it.", "Bitwig wurde gestartet, aber der Tracer von Patchbay hat es nicht bestätigt.", "Bitwig a démarré, mais le traceur de Patchbay ne l'a pas confirmé.");
        add("Bitwig couldn't be started.", "Bitwig konnte nicht gestartet werden.", "Bitwig n'a pas pu être démarré.");
        add("Bitwig started, but Patchbay's agent didn't confirm it loaded.", "Bitwig wurde gestartet, aber der Agent von Patchbay hat das Laden nicht bestätigt.", "Bitwig a démarré, mais l'agent de Patchbay n'a pas confirmé son chargement.");
        add("Patchbay stopped with exit code ", "Patchbay endete mit Exit-Code ", "Patchbay s'est arrêté avec le code de sortie ");
        add("Starting Bitwig…", "Starte Bitwig…", "Démarrage de Bitwig…");
        add("mods", "Mods", "mods");
        add("about ", "noch etwa ", "environ ");
        add(" s left", " s", " s restantes");
        // 0.9.12.1: pointing to Bitwig Studio
        // Patchbay's preparation stages (its PrepareProgress), shown beside the bar
        add("Checking for changes", "Suche nach Änderungen", "Recherche de changements");
        add("Loading the compatibility map", "Lade die Kompatibilitäts-Map", "Chargement de la carte de compatibilité");
        add("Reading mods", "Lese Mods", "Lecture des mods");
        add("Planning hooks", "Plane Hooks", "Planification des hooks");
        add("Merging mod code", "Füge Mod-Code zusammen", "Fusion du code des mods");
        add("Patching Bitwig classes", "Patche Bitwig-Klassen", "Modification des classes de Bitwig");
        add("Verifying patched classes", "Prüfe gepatchte Klassen", "Vérification des classes modifiées");
        add("Checking mod code links", "Prüfe Verweise im Mod-Code", "Vérification des liens du code des mods");
        add("Writing reports", "Schreibe Berichte", "Écriture des rapports");
        add("Updating component bindings", "Aktualisiere Komponenten-Bindungen", "Mise à jour des liaisons de composants");
        // 0.9.12.2: the official note, About
        add("The official Patchbay Launcher is only published at github.com/arius77R/patchbay-launcher. Other copies or renamed versions are not made or supported by me.",
            "Der offizielle Patchbay Launcher wird nur unter github.com/arius77R/patchbay-launcher veröffentlicht. Andere Kopien oder umbenannte Versionen stammen nicht von mir und werden von mir nicht unterstützt.",
            "Le Patchbay Launcher officiel n'est publié que sur github.com/arius77R/patchbay-launcher. Les autres copies ou versions renommées ne sont ni faites ni prises en charge par moi.");
        add("About", "Über", "À propos");
        add("No sound from your audio interface in Bitwig started from the launcher? System Settings › Privacy & Security › Microphone → turn on Patchbay Launcher.",
            "Kein Ton vom Audio-Interface in Bitwig, das vom Launcher gestartet wurde? Systemeinstellungen › Datenschutz und Sicherheit › Mikrofon → Patchbay Launcher einschalten.",
            "Pas de son de votre interface audio dans Bitwig lancé depuis le launcher ? Réglages Système › Confidentialité et sécurité › Microphone → activer Patchbay Launcher.");

        // 0.9.20: Explore
        add("Explore", "Entdecken", "Découvrir");
        add("My Library", "Meine Bibliothek", "Ma bibliothèque");
        add("Back to Explore", "Zurück zu Entdecken", "Retour à Découvrir");
        add("Search mods, devices and themes", "Mods, Geräte und Themes suchen", "Rechercher mods, appareils et thèmes");
        add("Filters", "Filter", "Filtres");
        add("Counting downloads…", "Zähle Downloads…", "Comptage des téléchargements…");
        add("Couldn't reach GitHub", "GitHub nicht erreichbar", "GitHub injoignable");
        add("Updated", "Aktualisiert", "Mis à jour");
        add("Downloads and dates counted from the sources' releases on GitHub", "Downloads und Daten aus den Releases der Quellen auf GitHub gezählt", "Téléchargements et dates comptés depuis les releases des sources sur GitHub");
        add("just now", "gerade eben", "à l'instant");
        add("{n} min ago", "vor {n} Min.", "il y a {n} min");
        add("{n} h ago", "vor {n} Std.", "il y a {n} h");
        add("{n} d ago", "vor {n} T.", "il y a {n} j");
        add("NEW", "NEU", "NOUVEAU");
        add("FEATURED", "EMPFOHLEN", "À LA UNE");
        add("downloads", "Downloads", "téléchargements");
        add("updated", "aktualisiert", "mis à jour");
        add("Open", "Öffnen", "Ouvrir");
        add("Get", "Holen", "Obtenir");
        add("TOP CHARTS", "CHARTS", "CLASSEMENTS");
        add("Top 5 mods", "Top 5 Mods", "Top 5 des mods");
        add("Downloads on GitHub", "Downloads auf GitHub", "Téléchargements sur GitHub");
        add("See all mods", "Alle Mods", "Tous les mods");
        add("By type", "Nach Typ", "Par type");
        add("See all devices", "Alle Geräte", "Tous les appareils");
        add("Recently updated", "Kürzlich aktualisiert", "Mis à jour récemment");
        add("Top 10", "Top 10", "Top 10");
        add("HIGHLIGHTS", "HIGHLIGHTS", "À DÉCOUVRIR");
        add("THEME OF THE MONTH", "THEME DES MONATS", "THÈME DU MOIS");
        add("Loading themes…", "Lade Themes…", "Chargement des thèmes…");
        add("by", "von", "par");
        add("View theme", "Theme ansehen", "Voir le thème");
        add("TUTORIAL", "ANLEITUNG", "TUTORIEL");
        add("Getting started", "Erste Schritte", "Premiers pas");
        add("Install mods, devices and themes, and start Bitwig with them, step by step.", "Mods, Geräte und Themes installieren und Bitwig damit starten, Schritt für Schritt.", "Installez mods, appareils et thèmes, et lancez Bitwig avec eux, pas à pas.");
        add("Read the guide", "Anleitung lesen", "Lire le guide");
    }

    /** "<mod> needs <id> [min version]" in the language in use; installedVersion is null when the needed mod is absent. */
    static String needs(String mod, String id, String minVersion, String installedVersion) {
        boolean min = minVersion != null, absent = installedVersion == null;
        return switch (lang()) {
            case "de" -> mod + " benötigt „" + id + "“" + (min ? " in Version " + minVersion + " oder neuer" : "")
                + (absent ? ", das in dieser Installation fehlt." : "; installiert ist " + installedVersion + ". Aktualisiere Patchbay.");
            case "fr" -> mod + " nécessite « " + id + " »" + (min ? " en version " + minVersion + " ou plus récente" : "")
                + (absent ? ", absent de cette installation." : " ; la version installée est " + installedVersion + ". Mettez Patchbay à jour.");
            default -> mod + " needs \"" + id + "\"" + (min ? " " + minVersion + " or newer" : "")
                + (absent ? ", which isn't in this install." : "; " + installedVersion + " is installed. Update Patchbay.");
        };
    }
}
