# PitStop 1.6.1 · Archive

[Télécharger l’APK signé](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk) · Android 8 ou version ultérieure · Sans compte

## Installer PitStop

Ouvre l’APK sur ton téléphone. Si nécessaire, autorise ton navigateur ou ton gestionnaire de fichiers à installer l’application. Tu peux ensuite retirer cette autorisation.

La langue initiale dépend de la région choisie dans Android. Pour la changer, ouvre **Plus → Langue**.

## Recevoir les mises à jour

Depuis la version 1.6.1, PitStop recherche par défaut les mises à jour à l’ouverture, généralement une fois par jour. Si tu as désactivé **Plus → Mises à jour → Vérifier au démarrage**, PitStop conserve ton choix.

Sur l’écran d’accueil, **Mettre à jour** affiche les nouveautés et la taille du fichier. **Plus tard** reporte l’annonce de cette version de 24 heures. Touche **Télécharger la mise à jour**, puis **Installer la mise à jour** et confirme dans Android sans désinstaller PitStop.

## Enregistrer un plein

Touche **Essayer la démo** pour explorer le tableau de bord avec des données simulées, sans modifier ton journal.

Quitte la démo, puis choisis **Ajouter un véhicule** ou **Importer depuis Fuelio**. Importe un CSV par véhicule et vérifie les dates, les unités et la devise.

Touche le bouton +, puis **Pompe/ticket**. Photographie le ticket ou l’afficheur de la pompe, puis le kilométrage total avec **Compteur**. Vérifie les valeurs avant d’enregistrer. **Plus → Prix en station** couvre uniquement l’Italie.

## Lire un panneau orange

À l’arrêt, ouvre **Numéros ONU**. Touche le micro et dicte les quatre chiffres du bas, par exemple « un deux zéro trois ». Si PitStop reconnaît 1203, il enregistre l’observation et ouvre la fiche sur l’essence. Touche **Écouter** pour entendre le résumé.

Le **Catalogue** fonctionne hors ligne. La dictée Android peut nécessiter Internet. Retrouve les [références ADR](../../../docs/ADR.md) dans **Sources de la fiche**. Un numéro peut couvrir plusieurs produits. La rareté n’indique pas le danger.

Le journal des observations reste sur ton téléphone, sans audio ni position. Il est exclu des sauvegardes du garage et de la synchronisation avec le [serveur facultatif](../../../server/README.md). Exporte-le dans **Voix et journal**.

<p align="center">
  <img src="screens/un-1203-fr.webp" width="36%" alt="La fiche de l’essence en français sur Android">
</p>

## Suivre un trajet

À l’arrêt, [configure l’adaptateur OBD-II](../../../docs/Guida.md#collegare-lauto). **Connecter et enregistrer** affiche la vitesse, le régime moteur et la consommation.

Le GPS automatique est désactivé par défaut. Pour l’utiliser, active **Démarrer le GPS avec l’OBD** pour ce véhicule et autorise la localisation précise et les notifications. Le suivi GPS conserve uniquement les distances et les horaires.

## Sur ton ordinateur

La page du serveur reprend la langue du navigateur. Le menu en haut à droite permet de changer de langue. Dans **Journal → Station**, deux achats de gazole et de HVO au même arrêt comptent pour un seul passage si PitStop les a regroupés.

<img src="screens/station-web-fr.webp" width="320" alt="Deux achats au même arrêt sur la page du serveur">
