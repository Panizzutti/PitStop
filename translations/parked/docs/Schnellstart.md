# PitStop 1.6.1 · Archive

[PitStop für Android herunterladen](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk) · Signierte APK ab Android 8 · [SHA-256](../../../downloads/PitStop.apk.sha256)

Mit PitStop führst du dein Tankbuch ohne Anmeldung.

## Installieren und ausprobieren

Öffne die APK auf deinem Smartphone. Falls Android nachfragt, erlaube dem Browser oder Dateimanager die Installation. Danach kannst du die Berechtigung entziehen.

Beim ersten Start bestimmt die Android-Region die Sprache. Ändere sie über das Zahnrad oder unter **Mehr → Sprache**.

Über **Demo testen** siehst du simulierte Fahrdaten und kannst Fotos einlesen. Beim Beenden verwirft PitStop die Änderungen.

## Updates

Ab Version 1.6.1 sucht die offizielle App beim Öffnen standardmäßig einmal täglich auf GitHub nach Updates. Deine Wahl unter **Mehr → App-Updates → Beim Start prüfen** bleibt bei Updates erhalten.

Auf der Startseite öffnet **Aktualisieren** die Versionshinweise samt Downloadgröße. **Später** verschiebt den Hinweis für diese Version um 24 Stunden. Tippe auf **Update herunterladen**, dann auf **Update installieren** und bestätige in Android.

Ab Version 1.4.1 startest du die Suche manuell über **Mehr → App-Updates → Nach Updates suchen**. Sichere bei älteren Versionen deine Garage und öffne die APK, ohne PitStop zu deinstallieren.

## Tankbuch führen

Wähle **Fahrzeug hinzufügen** oder **Aus Fuelio importieren**. Öffne beim Import eine CSV-Datei pro Fahrzeug. Prüfe Datum, Einheiten, Währung und übersprungene Zeilen.

Tippe aufs Pluszeichen und auf **Säule/Beleg**. Fotografiere die Zapfsäule oder den Beleg. Wähle **Auf dem Gerät auslesen** und prüfe Menge, Literpreis und Gesamtbetrag. Fotografiere unter **Tachostand** den Gesamtkilometerstand separat.

**Mehr → Tankstellenpreise** zeigt nur Preise aus Italien.

## Orange Warntafeln verstehen

Öffne im Stand **UN-Nummern**, tippe auf **Diktieren** und sag „eins zwei null drei“. Die untere Zahl 1203 steht für Benzin. Eindeutige Treffer speichert PitStop sofort. Androids Spracheingabe braucht eventuell Internet.

Mit **Vorlesen** hörst du eine kurze Erklärung zu Verwendung und Gefahren. Unter **Quellen zur Karte** findest du den ADR-Eintrag und [weitere Quellen](../../../docs/ADR.md). Die Tafel verrät weder die genaue Ladung noch die Menge. Im **Katalog** suchst du offline, ohne Sichtungen zu speichern.

PitStop speichert Sichtungen lokal ohne Standort und Tonaufnahmen. Der Verlauf bleibt vom Garagen-Backup und Server getrennt. Unter **Stimme & Verlauf** kannst du Sichtungen separat exportieren und importieren.

<p align="center">
  <img src="screens/un-1203-de.webp" width="36%" alt="Die deutsche Karte für Benzin auf Android">
</p>

## Live-Dashboard und GPS

Richte deinen [OBD-II-Adapter](../../../README.md#diagnostics-and-history) im Stand ein. **Verbinden und aufzeichnen** öffnet die Fahransicht mit Tempo, Drehzahl und Verbrauch.

**GPS mit OBD starten** ist standardmäßig aus. Wenn du die Option für dein Fahrzeug aktivierst, erlaube Benachrichtigungen und den Zugriff auf deinen genauen Standort. Die GPS-Aufzeichnung speichert nur Zeiten und Entfernungen.

[Eigenen Server einrichten](../../../server/README.md)

Die Webansicht übernimmt die Sprache deines Browsers. Du kannst sie oben rechts ändern. Wenn PitStop Diesel und HVO für denselben Halt erfasst hat, siehst du unter **Logbuch → Tankstelle** einen Tankstopp mit zwei Käufen.

<img src="screens/station-web-de.webp" width="320" alt="Zwei Käufe an einer Tankstelle in der Webansicht">
