# PitStop su Android

[Scarica PitStop](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk) · [English](../README.md) · [Server e Nginx](../server/README.md)

<img src="screens/welcome-it.webp" align="right" width="211" alt="Schermata iniziale di PitStop">

## Prima prova

1. Apri il link sul telefono. Se Android lo chiede, autorizza il browser o l’app File a installare l’APK. Dopo l’installazione puoi togliere di nuovo il permesso.
2. Avvia **PitStop**. Tocca **EN** per passare all’italiano, se necessario.
3. Con **Prova la demo** puoi esplorare il garage di esempio e provare la scansione senza toccare il tuo registro. Apri **OBD-II**, tocca il serbatoio o il motore e scegli una sessione per scorrere i dati nel tempo. I dati della demo sono simulati. Esci dalla demo per usare l’adattatore, importare file o conservare nuove voci.
4. Scegli **Aggiungi veicolo** oppure **Importa da Fuelio**. Per l’Italia usa km, litri ed EUR. Puoi registrare sia gasolio sia HVO sullo stesso veicolo.

Se hai la versione 1.0.0, apri il nuovo APK e scegli **Aggiorna**. La versione 1.0.1 corregge la lettura del testo e conserva il registro.

Per una prova nella demo, salva lo [scontrino di esempio](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/receipt.jpg) e il [contachilometri](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/odometer.jpg). Apri **+**, scegli **Pompa / scontrino**, poi **Scegli una foto → Leggi sul dispositivo → Usa questi valori**. Ripeti con **Contachilometri** nella stessa scheda. Verifica che compaiano **20 L di gasolio, 41,98 € e 85.394 km**.

## Portare il registro da Fuelio

Conserva una copia del file originale. Esporta da Fuelio un CSV di un singolo veicolo. Aprilo in PitStop e controlla anteprima, unità, valuta e date. Puoi creare un veicolo o aggiungere le voci a un veicolo esistente. PitStop segnala le righe non valide e tenta di escludere i duplicati.

Il lettore riconosce le sezioni veicolo, rifornimenti, categorie e spese del [formato CSV di Fuelio](https://www.fuel.io/en-US/faq/import-from-other-apps/). Non importa allegati, modelli di spesa ricorrente o ogni campo proprietario. Verifica i prodotti quando il file contiene solo codici numerici. Il CSV esportato da PitStop contiene anche colonne per il nome del carburante, l’unità e l’ID dell’impianto. Per ripristinare **tutto il registro** di PitStop usa il backup JSON.

<br clear="right">

## Registrare un rifornimento

Tocca **+**, poi **Pompa / scontrino**. Inquadra importo, quantità e prezzo al litro, oppure scegli una foto già scattata. Seleziona **Leggi sul dispositivo**, verifica i dati e tocca **Usa questi valori**. Per il chilometraggio, premi **Contachilometri** e inquadra il totale ODO con l’unità, evitando il parziale TRIP. In alternativa usa la lettura OBD se l’auto la fornisce.

Se il prodotto non si legge, scegli **Diesel** o **HVO**, digita un altro nome o premi **Cerca impianto e carburante · MIMIT**. Per localizzare il distributore usa **Vicino a me**, il comune, l’indirizzo o l’ID. Il prezzo da solo potrebbe corrispondere a più prodotti.

Puoi compilare manualmente due campi tra quantità, prezzo unitario e totale. PitStop calcola il terzo. Se aggiungi due prodotti allo stesso serbatoio, segna come pieno soltanto l’ultimo acquisto e solo se hai riempito il serbatoio. La media si calcola da pieno a pieno, includendo i rabbocchi intermedi. Se hai saltato una registrazione, usa **Rifornimento saltato** per iniziare un nuovo intervallo.

## Foto automatiche alla stazione

Da fermo apri **Altro → Rileva rifornimenti**. La funzione è disattivata all’installazione.

1. Imposta il limite **N** per le foto, da 2 a 50. Per due carburanti e il contachilometri servono almeno tre foto. Il valore iniziale è 10.
2. Se fai spesso rabbocchi, disabilita **Considera pieno completo**. Per verificare sempre le voci prima del salvataggio, disattiva **Salva soste verificate**.
3. Attiva il rilevamento con l’app aperta. Consenti posizione precisa, notifiche e accesso a tutte le foto. La selezione limitata di Android esclude le nuove foto. La prima volta serve una connessione per scaricare l’elenco nazionale.
4. La notifica indica che il rilevamento è attivo. PitStop cerca una sosta di almeno 20 secondi a bassa velocità entro 125 m da un impianto censito. Quando si apre la finestra, usa la normale fotocamera e scatta **una foto per prodotto e una del contachilometri totale**. Ad esempio, gasolio, HVO e ODO.
5. PitStop legge sul telefono fino a N nuovi scatti della fotocamera nel periodo di 20 minuti. Puoi anche premere **Concludi adesso**. Le voci con importi coerenti, un solo chilometraggio attendibile e corrispondenze univoche vengono salvate insieme. Tutte le voci della sosta hanno lo stesso chilometraggio. Controlla **Da verificare** quando un dato è ambiguo o manca una foto.
6. Per una sosta singola puoi premere **Avvia finestra di 20 minuti** durante il monitoraggio. Se manca un distributore o viaggi all’estero, da fermo usa **I miei impianti → Aggiungi qui**. Le coordinate restano nel telefono. Per questi impianti dovrai confermare i prodotti. Se non ci sono foto riconosciute, registra l’acquisto con **+**. Android, il risparmio energetico, il GPS o una fotocamera che salva in una cartella diversa possono ritardare o impedire il rilevamento. Dopo un riavvio o un arresto forzato verifica che la notifica sia presente.

L’app usa i [dati aperti del MIMIT](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti). Il confronto avviene sul telefono. **Verifica prezzi in tempo reale** interroga [Osservaprezzi](https://carburanti.mise.gov.it/ospzSearch/) e comunica gli ID degli impianti vicini al Ministero. Questi ID possono rivelare la zona della sosta. L’opzione è disattivata all’inizio. I prezzi pubblicati possono differire da quelli effettivi. PitStop conserva i nomi commerciali, ad esempio Gasolio e HVOlution.

## Collegare l’auto

A veicolo fermo inserisci l’adattatore compatibile ELM327 e accendi il quadro secondo le indicazioni del veicolo. Apri **OBD-II** e scegli la connessione.

- **Bluetooth classico** richiede prima l’associazione nelle impostazioni di Android.
- **BLE** permette la ricerca di adattatori con servizio seriale compatibile.
- **Wi-Fi** richiede il collegamento alla rete dell’adattatore. Inserisci il suo indirizzo IPv4 locale e la porta TCP. Su Android 17 consenti l’accesso alla rete locale.

PitStop interroga i sensori disponibili e i codici di guasto memorizzati. Ogni veicolo espone un insieme diverso di dati. I valori mancanti sono indicati da un trattino. La vista dell’auto è illustrativa. Le sessioni salvano un campione ogni 15 secondi circa e l’ultimo valore alla chiusura. Interrompi la registrazione dalla notifica o dalla scheda OBD. Non usare il telefono durante la guida.

## Backup e riconoscimento

**Altro → Importa ed esporta → Crea backup** salva veicoli, rifornimenti, spese e sessioni OBD in un file JSON leggibile. Tienilo al sicuro. Il ripristino sostituisce il registro dopo conferma. Le foto, le coordinate degli impianti salvati, le soste in attesa, il token e le preferenze non sono inclusi. Disinstallare l’app cancella i dati locali.

Il lettore di display e l’OCR sono inclusi. Se il telefono supporta [Gemini Nano](https://developers.google.com/ml-kit/genai/prompt/android), **Altro** ne mostra lo stato e l’eventuale download. Il modello lavora sul testo OCR delle scansioni manuali. Per usare i modelli OpenAI imposta il [server personale](../server/README.md), poi scegli l’analisi online per la singola foto. Servono un’API key sul server e un account API con fatturazione. Il rilevamento automatico delle soste resta locale.
