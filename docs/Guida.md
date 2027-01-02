# PitStop su Android

[Scarica PitStop](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk) · [English](../README.md) · [Server e Nginx](../server/README.md)

<img src="screens/welcome-it.webp" align="right" width="211" alt="Schermata iniziale di PitStop">

## Prima prova

1. Apri il link sul telefono. Se Android lo chiede, autorizza il browser o l’app File a installare l’APK. Dopo l’installazione puoi togliere di nuovo il permesso.
2. Avvia **PitStop**. L’APK di GitHub non comunica il paese del download. Al primo avvio PitStop usa la regione di Android, senza chiederti posizione o configurazione. Parte in italiano in Italia, a San Marino, nella Città del Vaticano e in Svizzera con il telefono in italiano. Altrove parte in inglese. Puoi cambiare lingua dall’ingranaggio iniziale o in **Altro → Lingua**. Gli aggiornamenti conservano la scelta fra italiano e inglese. Chi usava francese o tedesco passa all’inglese.
3. Con **Prova la demo** puoi esplorare il cruscotto e provare la scansione senza toccare il tuo registro. Apri **OBD-II → Schema auto**, tocca il serbatoio o il motore e scegli una sessione per scorrere i dati nel tempo. I dati della demo sono simulati. Esci dalla demo per usare l’adattatore, importare file o conservare nuove voci.
4. Scegli **Aggiungi veicolo** oppure **Importa da Fuelio**. Per l’Italia usa km, litri ed EUR. Puoi registrare sia gasolio sia HVO sullo stesso veicolo.

Se hai **PitStop 1.4.1 o successivo**, per installare la **1.7.9** puoi usare **Altro → Aggiornamenti → Controlla aggiornamenti**. Se hai una versione precedente, crea un backup da **Altro → Importa ed esporta**, apri l’APK e scegli **Aggiorna**. Mantieni installata la vecchia app fino all’aggiornamento. Lo schema del garage è invariato rispetto alla 1.4.1.

Dalla 1.7.8 il canale di aggiornamento è attivo solo per ARM a 64 bit, inclusi i Pixel recenti. La 1.7.7 resta disponibile per [ARM a 32 bit](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/armeabi-v7a/PitStop.apk) e per dispositivi Intel ([x86_64](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/x86_64/PitStop.apk), [x86](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/x86/PitStop.apk)).

**Novità della 1.7.9** · In alto sul cruscotto compare **Rigenerazione DPF in corso** quando la centralina la conferma. Tocca la barra per aprire il filtro. Una semplice richiesta di rigenerazione resta nei dettagli. La barra sparisce quando la rigenerazione termina o il dato scade. Se la centralina non trasmette lo stato, la barra può restare assente anche durante una rigenerazione.

Le schede ONU occupano un terzo dello schermo e si chiudono cinque secondi dopo la lettura. Il jingle è facoltativo e parte disattivato anche dopo l’aggiornamento.

**Novità della 1.7.8** · Il cruscotto mostra **Sali**, **Tieni** o **Scala** e tiene conto anche della pendenza quando il GPS lo consente. Per le schede comuni si sente un solo arpeggio di 1,22 secondi. PitStop prepara prima la voce e chiede al lettore musicale di fare una pausa durante il jingle e la lettura. Il controllo manuale cerca le nuove versioni anche quando la cache di GitHub sta ancora mostrando quella precedente. Una risposta vecchia non può più far sparire un aggiornamento già trovato.

**Novità della 1.7.7** · Ogni rarità ha una melodia di circa due secondi e una cornice con un rombo in più per livello. Lo sfondo della scheda segue la rarità, dal verde menta all’oro. Il pericolo rimane evidenziato in arancione.

**Novità della 1.7.6** · La scheda ONU occupa metà schermo e la voce inizia dal nome del prodotto dopo un breve suono di rarità. Sul cruscotto arriva la [marcia consigliata](#marcia-consigliata) per il diesel manuale a sei marce.

**Novità della 1.7.5** · I codici ONU tornano alla voce di Android anche dopo l’aggiornamento. Puoi riattivare una voce già scaricata in **Codici ONU → Voce e registro**.

**Novità della 1.7.4** · [Rianalizza una giornata](#rianalizzare-una-giornata), confronta gli scatti con il registro e riunisci le erogazioni di una sosta. Lo schermo resta acceso finché PitStop è visibile.

**Novità della 1.7.3** · [Collega una volta l’adattatore](#collegare-lauto). La connessione OBD può partire anche quando il telefono si collega all’autoradio. La Home propone Gemma, voci e GPS e mostra lo stato dei download.

**Novità della 1.7.2** · Il [cruscotto](#il-cruscotto) mostra i litri del viaggio e della giornata. Dal pulsante arancione puoi dettare un codice ONU. Puoi [recuperare i rifornimenti dalle foto](#foto-automatiche-alla-stazione), scaricare Gemma 4 e creare un backup privato direttamente da **Altro**. Il [profilo Grandland](Grandland.md) distingue le temperature per componente. Se usi il server, aggiornalo prima di sincronizzare le nuove sessioni.

Per una prova nella demo, salva lo [scontrino di esempio](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/receipt.jpg) e il [contachilometri](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/odometer.jpg). Apri **+**, scegli **Pompa / scontrino**, poi **Scegli una foto → Leggi sul dispositivo → Usa questi valori**. Ripeti con **Contachilometri** nella stessa scheda. Verifica che compaiano **20 L di gasolio, 41,98 € e 85.394 km**.

## Configura PitStop dalla Home

A veicolo fermo la Home propone un’opzione alla volta. La **×** chiude quella proposta. Con **Vedi tutto** o **Configura PitStop** sotto al cruscotto puoi rivedere le opzioni in qualsiasi momento.

- **Scarica Gemma 4** installa sul telefono il modello per foto di pompa, scontrino e contachilometri. Il download pesa 2,59 GB. Tieni liberi circa 4 GB per il modello e i file di lavoro. Puoi usare la rete mobile.
- **Scarica le voci** installa le quattro voci locali per i codici ONU, circa 400 MB in totale. Il pulsante di riproduzione apre le anteprime. Il download e le anteprime lasciano invariata la voce che usi.
- Ogni download ha una barra in alto con dimensioni, percentuale e pulsante di pausa. Puoi cambiare schermata, riprendere il trasferimento o riprovare dopo un errore. Prima di attivare i file PitStop ne verifica l’integrità.
- Il rilevamento delle soste e le foto hanno un consenso separato dal GPS del viaggio. Puoi anche limitare il controllo delle foto all’apertura dell’app.

<p>
  <img src="screens/welcome-model-it.webp" width="31%" alt="Proposta di Gemma in Home">
  <img src="screens/progress-it.webp" width="31%" alt="Gemma e voci in scaricamento con comandi separati">
  <img src="screens/progress-paused-it.webp" width="31%" alt="Gemma in pausa mentre le voci continuano">
</p>

## Aggiornamenti dall’app

Se la 1.4.0 mostra **Verifica fallita**, apri il [download ufficiale](https://raw.githubusercontent.com/Panizzutti/PitStop/main/downloads/PitStop.apk) e scegli **Aggiorna**. La 1.4.1 corregge la lettura del certificato su Android 9 e sulle altre versioni interessate.

Puoi aprire **Altro → Aggiornamenti → Controlla aggiornamenti** anche senza server personale. Se il garage è vuoto trovi **Aggiornamenti** in fondo alla schermata iniziale.

1. Dalla 1.6.1 **Controlla all’apertura** è attivo per impostazione predefinita. Se l’avevi disattivato, PitStop rispetta la tua scelta. L’app controlla il [file di versione su GitHub](../downloads/update.json) alla prima apertura e poi quando riapri l’app dopo almeno 10 minuti. Dopo un errore riprova alla prima riapertura trascorso un minuto. **Controlla aggiornamenti** ignora questa attesa e consulta prima l’API di GitHub. Se l’API non risponde, usa il file di versione abituale.
2. Se c’è una versione compatibile, in alto nella home trovi numero e dimensione anche a garage vuoto. **Aggiorna** apre le novità. **Più tardi** rimanda l’avviso di quella versione di 24 ore. PitStop evita di mostrartelo durante una registrazione GPS, OBD o di una sosta. Da **Altro → Aggiornamenti** puoi disattivare il controllo.
3. Tocca **Scarica aggiornamento**. PitStop verifica dimensione, SHA-256, identificativo, versione e certificato di firma dell’APK. Se uno dei controlli fallisce l’installazione si ferma.
4. Termina eventuali registrazioni GPS, OBD o di una sosta in corso. Tocca **Installa aggiornamento**. La prima volta Android può chiedere di consentire a PitStop l’installazione di app da questa fonte. Conferma l’aggiornamento nel pannello di Android senza disinstallare la versione precedente.

Il controllo e il download contattano GitHub. I dati del veicolo, le foto e il token del server restano sul telefono. Se manca la connessione puoi riprovare più tardi. Se Android segnala una firma incompatibile, conserva il registro e verifica di usare la stessa distribuzione dell’app.

<p align="center">
  <img src="screens/update-offer-it.webp" width="31%" alt="Esempio di aggiornamento nella home con versione fittizia, dimensione e pulsanti Aggiorna e Più tardi">
  <img src="screens/language-it.webp" width="31%" alt="Scelta della lingua nelle impostazioni di PitStop">
</p>

## Codici ONU sui mezzi di trasporto

Apri **Codici ONU** dalla schermata iniziale o da **Altro**. Funziona anche senza aggiungere l’auto. Per provare senza salvare dati, entra prima nella demo. Fai inserire i codici a un passeggero o aspetta di essere in sosta.

<p align="center">
  <img src="screens/un-shelf-it.webp" width="31%" alt="La raccolta personale con i colori delle rarità">
  <img src="screens/un-pad-it.webp" width="31%" alt="Il tastierino con le due righe del cartello">
  <img src="screens/un-petrol-it.webp" width="31%" alt="Scheda del numero ONU 1203, benzina">
</p>

1. Leggi le **quattro cifre in basso**, compresi gli eventuali zeri iniziali. Tocca **Inserisci** e digita **1203**. Se conosci il codice di pericolo in alto, tocca prima **Riga sopra** e inserisci anche quello. Per la benzina puoi provare **33** sopra e **1203** sotto. La X, quando presente, fa parte della riga superiore.
2. Dal cruscotto o dalla modalità guida, tocca il microfono arancione **ONU**. Puoi dire **«uno due zero tre»** oppure **«trentatré barra uno due zero tre»**. PitStop registra subito la prima interpretazione che corrisponde a un codice valido e apre la scheda. Se è sbagliata, tocca **Annulla** o correggila nello storico.
3. **Ascolta** inizia dal nome, ad esempio «Benzina», poi descrive gli impieghi e i pericoli. Il numero resta visibile sulla scheda. La scheda sul cruscotto rimane per cinque secondi dopo la lettura. In **Altro → Jingle ONU** o in **Voce e registro** scegli **Nessuno** per sentire subito la voce, **Semplice** per il suono originale di meno di mezzo secondo o **Melodia** per i motivi della 1.7.8. La scelta vale per entrambe le schermate e resta salvata sul telefono. La dettatura usa il riconoscimento di Android, che può richiedere una connessione secondo le impostazioni del telefono. PitStop non memorizza l’audio.
4. **Catalogo** permette di scorrere e cercare tutte le 2.351 schede offline, senza aggiungere avvistamenti. Da una scheda puoi usare **Avvistato**. Dalla raccolta apri **Storico** per correggere o eliminare singoli avvistamenti. Puoi anche annullare una registrazione appena fatta.
5. Tocca il trofeo per vedere livello e medaglie. Conta quanti numeri diversi hai visto. I colori della rarità si basano su conteggi stradali storici per una parte dei codici e su stime per gli altri. Lo stesso numero avvistato in giornate diverse può diventare più comune nella tua raccolta. La rarità non indica il pericolo.

<p align="center">
  <img src="screens/un-progress-it.webp" width="31%" alt="Livello, colori e medaglie della raccolta">
  <img src="screens/un-sources-it.webp" width="31%" alt="Fonti specifiche della scheda e dei pericoli">
  <img src="screens/un-intro-it.webp" width="31%" alt="Introduzione di Wikipedia disponibile offline">
</p>

**Quanto puoi dedurre dal cartello?** Il **1202** comprende diversi tipi di gasolio, anche per riscaldamento. Non basta per distinguere il gasolio fossile dall’HVO. Altri codici indicano intere famiglie di prodotti. La scheda non può stabilire composizione esatta, quantità, stato del mezzo o probabilità di esplosione. In caso di incidente resta a distanza e chiama i soccorsi. Non avvicinarti per leggere il cartello.

### Come cambio la voce?

Apri **Codici ONU → Voce e registro**, oppure tocca l’icona con le onde sonore in alto nella scheda. Scegli la lingua e ascolta il codice 1977 con il pulsante ▶ su ogni riga. Tocca la riga per selezionare la voce. Puoi scegliere M1 o M4 per un timbro maschile, F1 o F4 per un timbro femminile. La scelta vale per la lingua selezionata. Se passi alla voce Android e poi disattivi l’opzione, ritrovi il timbro scelto.

Le anteprime sono già nell’app e non creano avvistamenti. Su un telefono a 64 bit, **Scarica le voci · 400 MB** installa tutte e quattro le voci per italiano e inglese, anche su rete mobile. Puoi mettere il download in pausa, riprenderlo o eliminare il pacchetto. Per impostazione predefinita **Prova la voce** legge una scheda con la voce di Android. Se scegli una voce naturale, PitStop la userà appena il pacchetto sarà pronto. Per tornare alla voce originale attiva **Usa la voce Android**.

Le voci sono [sintetizzate da Supertonic 3](ADR.md#choosing-a-voice) sul telefono. Il modello per le foto si scarica separatamente. La pronuncia può essere imprecisa, soprattutto per i nomi chimici.

### Come scopro dove si usa?

Cerca **cartiere**, **concerie** o **industria alimentare** nel catalogo. In 439 schede, l’icona della fabbrica segnala un esempio d’impiego. La lettura riprende la stessa spiegazione. Se il codice comprende sostanze diverse, la scheda precisa che si tratta di un esempio. Il cartello non indica la destinazione effettiva della cisterna.

<p align="center">
  <img src="screens/un-natural-it.webp" width="32%" alt="Anteprime delle quattro voci locali">
  <img src="screens/un-industry-it.webp" width="32%" alt="Azoto liquido usato per surgelare gli alimenti">
</p>

**Da dove vengono i testi?** In **Fonti della scheda** trovi la voce ADR, i riferimenti della spiegazione breve, quelli sui pericoli e i dati utilizzati per la rarità. La voce legge la sintesi di PitStop. Per approfondire, **Leggi l’introduzione offline** apre il solo inizio di una voce di Wikipedia sul prodotto o su un argomento correlato. I collegamenti alle fonti originali richiedono Internet. [Metodo, copertura e crediti](ADR.md)

**Come trasferisco la raccolta?** Il registro ONU contiene numero, eventuale riga superiore, data e ora e un identificativo casuale per avvistamento. Rimane sul telefono, separato dal server e dal backup del garage. PitStop non memorizza registrazioni audio o coordinate con gli avvistamenti. Da **Voce e registro** puoi esportarli in JSON e importarli su un altro telefono. Prima di disinstallare l’app, salva entrambe le copie se vuoi conservare anche il garage.

## Portare il registro da Fuelio

Esporta da Fuelio il CSV di un singolo veicolo. Conserva l’originale, anche con le date nel formato `2026-03-19 11:08`. In PitStop scegli **Importa da Fuelio** alla prima apertura oppure **Altro → Importa ed esporta → Apri CSV Fuelio**.

1. Confronta date, erogazioni, importo e litri con l’originale. Le righe illeggibili sono segnalate. Le coordinate `0,0` e l’ID interno di Fuelio non assegnano un distributore.
2. In **Verifica i carburanti**, controlla i nomi suggeriti per i codici numerici. Modificando un nome lo applichi a tutte le erogazioni associate. Una nota che indica solo HVO può suggerire il prodotto per lo stesso codice. I codici personalizzati possono variare.
3. Scegli il veicolo in cui aggiungere le voci o creane uno nuovo. Il nome uguale preseleziona l’auto esistente. Se il CSV indica una valuta diversa, crea un veicolo separato. PitStop mantiene la capacità già impostata e usa quella del CSV se manca. Salta i duplicati riconosciuti e mantiene distinte le erogazioni di pari importo e quantità a orari diversi.

Per reimportare lo stesso file dopo un viaggio scegli lo stesso veicolo. PitStop usa l’orario scritto nel CSV. Se il primo import risale alla 1.7.0 o a una versione precedente, l’app cerca corrispondenze su almeno due giorni diversi prima di correggere una differenza di fuso. Con lo storico di una sola sosta o con orari incoerenti, ricontrolla il numero di nuove voci prima di confermare.
4. Tocca **Importa** e controlla il **Registro**. Due prodotti diversi alla stessa ora o a pochi minuti di distanza, con stessa data, stesso serbatoio, stessi km e riferimenti all’impianto coerenti, possono formare una sosta unica. Mantengono prezzi e quantità distinti. Solo l’ultima erogazione chiude il pieno.

Per una prova puoi usare il [CSV di esempio](https://raw.githubusercontent.com/Panizzutti/PitStop/main/docs/samples/fuelio.csv) e scegliere **Nuovo veicolo**. Contiene 4 erogazioni in 3 soste, 76 L, 142,60 € e un livello di 28 L dopo l’ultimo rabbocco. Puoi poi eliminare il veicolo **Demo Fuelio**.

Il lettore riconosce le sezioni veicolo, rifornimenti, categorie e spese del [formato CSV di Fuelio](https://www.fuel.io/en-US/faq/import-from-other-apps/). Non importa allegati, modelli di spesa ricorrente o ogni campo proprietario. Verifica i prodotti quando il file contiene solo codici numerici. Il CSV esportato da PitStop contiene anche colonne per il nome del carburante, l’unità e l’ID dell’impianto. Per ripristinare **tutto il registro** di PitStop usa il backup JSON.

<br clear="right">

## Quanto carburante rimane dopo un rabbocco

In **Rifornisci** disattiva **Pieno completo**. In **Carburante rimasto** scegli **Dopo il rabbocco** per inserire il totale presente nel serbatoio oppure **Prima** per indicare il residuo prima di erogare. Il valore comprende tutti i prodotti nello stesso serbatoio. Se non lo conosci, lascia il campo vuoto. Puoi anche correggerlo dal **Registro**.

- In un serbatoio da 50 L, con 8 L prima e 20 L aggiunti, restano **28 L** e mancano **22 L** al pieno. Per la capacità usa **Garage**. Senza capacità puoi comunque salvare il livello.
- Se usi **HVO e gasolio** o confermi più foto, indica il livello una sola volta per l’intera sosta. Per esempio, con 22 L da reintegrare al 30/70, il calcolatore propone 6,60 L di HVO e 15,40 L di gasolio. La composizione del residuo richiede una percentuale nota.
- L’importatore legge `Full=2` e `TankCalc` come [rabbocco con livello](https://www.fuel.io/en-US/faq/fuel-consumption/). Un livello impossibile viene segnalato e l’erogazione rimane nel registro. Quando conosci due livelli, **Aggiorna km** stima i litri consumati sommando il livello iniziale e gli acquisti e sottraendo il livello finale.
- I km continuano dall’ultimo pieno reale. Il livello corregge la stima del momento. Al pieno successivo il consumo medio si basa sull’intero intervallo, includendo i rabbocchi una volta sola. **Rifornimento saltato** interrompe il conteggio.

<p align="center">
  <img src="screens/fuelio-preview-it.webp" width="31%" alt="Anteprima importazione da Fuelio">
  <img src="screens/tank-before-it.webp" width="31%" alt="Residuo prima di aggiungere 20 litri">
  <img src="screens/tank-saved-it.webp" width="31%" alt="Livello dopo il rabbocco con km e consumo stimato">
</p>

## Km e litri dall’ultimo pieno

La home mostra quanti km hai percorso dall’ultimo pieno del serbatoio selezionato e il carburante consumato. In **Aggiorna km** puoi digitare il contachilometri totale, fotografarlo oppure inserire anche i litri consumati indicati dal computer di bordo. Per correggere una lettura manuale eliminala dallo **Storico percorrenza** e salvala di nuovo.

- **Con OBD** PitStop usa il contachilometri quando disponibile, altrimenti somma i tratti coperti dalle letture di velocità. Due letture coerenti dei contatori OBFCM possono fornire i litri consumati. Se manca questo dato, l’app usa la portata OBD per i tratti osservati e la media per i km scoperti.
- **Senza OBD** puoi avviare **Viaggio GPS** da fermo e terminarlo dal telefono o dalla notifica una volta parcheggiato. PitStop conserva orari e distanze cumulative. In galleria o con segnale incerto può perdere dei km. Se registri anche via OBD, i tratti sovrapposti contano una volta sola. Una lettura successiva del contachilometri sostituisce la distanza stimata fino a quel momento.
- **Prima dei primi due pieni** puoi impostare il consumo iniziale nelle impostazioni del veicolo. Senza una media precedente, dopo almeno 10 km con consumo rilevato PitStop può estendere la media osservata ai km successivi. Se mancano dati sufficienti vedrai un trattino. Con capacità del serbatoio e livello OBD disponibili appare anche una stima indicativa basata sul livello.
- **A ogni pieno** il riquadro **Stima dai pieni** confronta i litri previsti con quelli effettivi, inclusi i rabbocchi. Ogni intervallo valido pesa in proporzione ai km percorsi. A ogni nuovo pieno il peso dei precedenti si riduce del 20%. Una registrazione saltata interrompe il confronto. Modificando lo storico, le medie vengono ricalcolate.

<p align="center">
  <img src="screens/dashboard-it.webp" width="31%" alt="Riepilogo dei km dall’ultimo pieno">
  <img src="screens/trip-it.webp" width="31%" alt="Aggiornamento del contachilometri e del consumo">
  <img src="screens/blend-it.webp" width="31%" alt="Suddivisione dei litri fra HVO e gasolio">
</p>

## Miscela HVO e gasolio

Apri **HVO e gasolio**. Il calcolatore parte dai litri consumati meno i rabbocchi già registrati. Per esempio, con 24 L consumati e 5 L aggiunti restano da reintegrare 19 L. Con il rapporto iniziale 30/70, sono **5,70 L di HVO e 13,30 L di gasolio**.

Cambia il rapporto con il cursore o i tasti + e −. Se sai quanto carburante rimane e quanto HVO contiene, attiva **Correggi per il residuo** per puntare alla percentuale finale dell’intero serbatoio. Se la quantità da aggiungere non basta per raggiungerla, l’app mostra il valore ottenibile. La soglia del 30% è una preferenza di calcolo. Prima di usare HVO verifica la sigla XTL sullo sportellino o l’idoneità della vettura con il costruttore. Vedi le [indicazioni di Stellantis](https://www.media.stellantis.com/it-it/corporate/press/gamma-stellantis-compatibile-con-il-green-diesel-hvo).

Con **Cerca un distributore** puoi riportare entrambi i prezzi nel calcolatore e vedere il costo previsto. Dalla mappa aperta dalla home puoi anche scegliere **Mix 30/70**, aprire un impianto e premere **Calcola miscela**. Premi **Verifica rifornimento**, inserisci le quantità effettive lette alla pompa e conferma. Ottieni due righe distinte collegate alla stessa sosta. Il conteggio riparte solo dopo il secondo prodotto e solo se selezioni **Pieno completo**.

## Conviene deviare?

<img src="screens/detour-it.webp" align="right" width="222" alt="Confronto fra due prezzi e costo della deviazione">

Apri **Altro → Conviene deviare?** oppure parti da un distributore sulla mappa. Scegli lo stesso carburante per entrambi i prezzi. Come riferimento usa un impianto che incontreresti comunque. Inserisci il prezzo per litro, quanti litri vuoi comprare, il consumo e i chilometri in più fra andata e ritorno.

Con i prezzi della demo risparmi **4,78 €** su 45 litri dopo aver tolto il gasolio per 8,4 km extra. La distanza di pareggio indica fin dove conviene deviare considerando solo il carburante. Il calcolo esclude il valore del tempo, le commissioni e i pedaggi.

- Con **Calcola su strada** scegli il punto di partenza e il distributore. Aggiungi la destinazione se vuoi proseguire il viaggio. PitStop sottrae il tragitto diretto da quello con la sosta. Senza destinazione somma andata e ritorno. Il calcolo invia i punti a OSRM solo su richiesta. Puoi sempre inserire la distanza a mano.
- Per valute diverse usa il cambio manuale o il tasso indicativo della BCE, se disponibile.

<br clear="all">

### Distributori in Europa

1. Scegli il Paese e imposta la zona sulla mappa, con le coordinate o con il mirino del GPS. La distanza nell’elenco è in linea d’aria dal centro di ricerca.
2. **Tutti gli impianti** propone un download facoltativo di 3,56 MB. Contiene 173.615 punti in 51 Paesi e territori, escluso il Regno Unito. Puoi cercare anche senza connessione per nome, via o città. Le indicazioni sui prodotti dipendono dai dati disponibili. Verifica alla pompa. Dati © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
3. **Prezzi locali** usa fonti separate in Italia, Francia, Spagna, Portogallo continentale, Croazia, Moldova, Islanda, Danimarca e Germania. In Danimarca sono coperte alcune reti. In Germania serve una chiave personale [Tankerkönig · MTS-K](https://creativecommons.tankerkoenig.de/) e la ricerca invia al fornitore centro e raggio. Vedi [fonti e limiti](StationAtlas.md). Se manca il prezzo o il tipo di carburante, inseriscilo a mano.
4. Tocca l’impianto e **Aggiungi rifornimento**. Il modulo conserva il collegamento al distributore. Controlla il prezzo con lo scontrino. Un prezzo in valuta diversa, privo di data, più vecchio di sette giorni o calcolato per una miscela resta da inserire. L’abbinamento automatico delle foto continua a usare il MIMIT in Italia.

## Mappa dei distributori

Tocca l’icona della mappa accanto al veicolo o apri **Altro → Prezzi alla pompa**. Cerca il comune, l’indirizzo o l’ID di un impianto italiano. Con **Vicino a me** puoi centrare la mappa sulla posizione attuale. Per una ricerca per comune il GPS è facoltativo.

1. Scegli un carburante e, se vuoi, limita la ricerca al **Self**. Il filtro **Mix 30/70** richiede HVO e gasolio nello stesso impianto e mostra il costo medio ponderato in base alla proporzione scelta. I prezzi minimi dei due prodotti possono avere modalità di servizio diverse.
2. Tocca un gruppo per ingrandire la zona, poi un prezzo e la scheda in basso per i dettagli. L’icona **Elenco** permette di confrontare le offerte. Senza GPS puoi anche ordinare gli impianti visibili per distanza dal centro della mappa. Le distanze sono in linea d’aria.
3. Controlla la data del listino. **Verifica prezzi in tempo reale** consulta il singolo impianto dopo conferma. Tocca un prodotto per riportare i dati nel rifornimento o **Indicazioni · Google Maps** per aprire il percorso. Verifica gli importi effettivi prima di salvare.

<p align="center">
  <img src="screens/map-it.webp" width="31%" alt="Distributori a Torino con il prezzo del mix 30/70">
  <img src="screens/selected-it.webp" width="31%" alt="Posizione e prezzi dell’impianto scelto">
  <img src="screens/station-it.webp" width="31%" alt="Prezzi di HVO e gasolio, indicazioni e calcolo della miscela">
</p>

Nell’esempio di Torino, 30% di HVO a 2,029 €/L e 70% di gasolio a 2,059 €/L danno un costo medio di 2,050 €/L. Il mix è un calcolo di PitStop sui due prodotti. Alla pompa trovi i due prezzi separati.

Il telefono cerca nel listino nazionale scaricato dal MIMIT. La mappa usa MapLibre e i dati di [OpenFreeMap](https://openfreemap.org/), © [OpenMapTiles](https://openmaptiles.org/) e © [collaboratori OpenStreetMap](https://www.openstreetmap.org/copyright). Il [servizio cartografico](https://openfreemap.org/privacy/) riceve le richieste dei riquadri dell’area visualizzata e l’indirizzo IP. Il nome cercato resta sul telefono. [Google Maps](https://developers.google.com/maps/documentation/urls/get-started) riceve la destinazione quando chiedi le indicazioni. Se manca la connessione puoi consultare l’ultimo elenco scaricato.

## Registrare un rifornimento

**Una sosta, una scheda.** Con **Scegli foto** puoi selezionare insieme la pompa del gasolio, quella dell’HVO se lo hai acquistato e il contachilometri totale. L’ordine è indifferente. Controlla [la proposta](screens/stop-bundle-it.webp) e tocca **Salva rifornimento**. Nello storico, tocca [la voce della sosta](screens/stop-log-expanded-it.webp) per vedere le singole erogazioni. Se i litri sono molti meno del previsto per un pieno, PitStop ti avvisa. Puoi indicare un rifornimento parziale.

**Una foto alla volta.** Tocca **+**, poi **Pompa / scontrino**. Inquadra importo, quantità e prezzo al litro, oppure scegli una foto già scattata. Seleziona **Leggi sul dispositivo**, verifica i dati e tocca **Usa questi valori**. Per il chilometraggio, premi **Contachilometri** e inquadra il totale ODO con l’unità, evitando il parziale TRIP. In alternativa usa la lettura OBD se l’auto la fornisce.

Se il prodotto non si legge, scegli **Diesel** o **HVO**, digita un altro nome o premi **Cerca impianto e carburante · MIMIT**. Per localizzare il distributore usa **Vicino a me**, il comune, l’indirizzo o l’ID. Il prezzo da solo potrebbe corrispondere a più prodotti.

Puoi compilare manualmente due campi tra quantità, prezzo unitario e totale. PitStop calcola il terzo. Se aggiungi due prodotti allo stesso serbatoio, segna come pieno soltanto l’ultimo acquisto e solo se hai riempito il serbatoio. La media si calcola da pieno a pieno, includendo i rabbocchi intermedi. Se hai saltato una registrazione, usa **Rifornimento saltato** per iniziare un nuovo intervallo.

## Foto automatiche alla stazione

**Hai già fatto rifornimento?** Apri PitStop da fermo. Alla prima apertura del cruscotto scegli **Solo foto all’apertura** per controllare gli scatti anche senza il rilevamento continuo delle soste. Per farlo subito premi **Cerca alla pompa** dal cruscotto o dal modulo. Per modificare la preferenza vai in **Altro → Rileva rifornimenti → Cerca foto all’apertura**.

PitStop abbina gli scatti delle ultime 24 ore ai distributori prima di avviare la lettura. Usa la posizione della foto, gli orari delle soste rilevate o un tratto da fermo di una traccia salvata. Può includere un contachilometri senza coordinate scattato a breve distanza dalle foto della pompa. Esclude una foto localizzata altrove. Se mancano sia la posizione sia uno storico utile, puoi selezionare gli scatti insieme. Per leggere le coordinate originali occorrono il permesso di Android e la posizione attiva nella fotocamera quando scatti.

### Rianalizzare una giornata

1. Nella Home o in **Registro**, tocca **Rianalizza giornata** per oggi. Per un giorno passato premi il calendario accanto al pulsante, scegli la data e avvia l’analisi. Se Android ti ha dato accesso solo a certe foto, il controllo copre quelle disponibili.
2. PitStop cerca tra gli scatti della fotocamera da mezzanotte a mezzanotte nel fuso del telefono. Usa tutti quelli collegabili a ciascuna sosta, anche se li hai già analizzati. Il limite di foto del rilevamento automatico riguarda le scansioni ordinarie. Due visite allo stesso impianto a distanza di ore rimangono distinte. Se Android assegna la stessa ora di copia a più foto, PitStop verifica l’orario di scatto nei metadati quando l’indice ha la precisione del secondo. Se una foto trasferita compare sotto un altro giorno nella galleria, usa **Scegli foto** per includerla manualmente.
3. Controlla il [riepilogo](screens/day-review-it.webp). Ogni scheda mostra ora, distributore, chilometri, carburanti e spesa. Tocca il numero di foto per aprire gli originali e ingrandirli. Se manca una lettura, usa **Correggi lettura** o **Escludi foto**. Puoi sempre ripristinare la lettura originale prima di accettare. Con **Rileggi sosta** ripeti l’analisi solo per quell’impianto e quell’orario.
4. Se i valori [non coincidono](screens/day-merge-it.webp), scegli cosa tenere per ciascuna differenza. Quantità, prezzo unitario e importo costituiscono un unico pagamento. Quando la virgola sembra spostata, controlla il calcolo sotto il confronto e tocca **Usa i valori consigliati** se torna. Se invece l’unica foto della pompa e la voce registrata sono due acquisti diversi, usa **Sono due erogazioni** e controlla la somma. Se avevi registrato solo il totale, PitStop può proporre la divisione tra le due pompe quando litri e spesa tornano.
5. Seleziona le soste, controlla il totale della giornata e tocca **Accetta giornata**. La lettura non modifica il registro. Le voci già corrette o senza scatti corrispondenti rimangono intatte. I possibili doppioni senza una corrispondenza sicura restano esclusi.
6. In **Registro** puoi **annullare le modifiche alla giornata** o recuperare la versione precedente dell’ultima sosta modificata. Il ripristino riguarda l’ultima modifica compatibile, anche dopo aver chiuso l’app. Il confronto e la cronologia per annullare una modifica restano sul telefono e sono esclusi dal backup e dal server.

La barra in alto mostra l’avanzamento. Se blocchi il telefono, il lavoro può continuare. Se Android interrompe il processo, riaprendo PitStop riprendi dagli scatti rimasti, purché le foto siano disponibili e il permesso sia valido. Lo stato della lettura e l’ultimo confronto durano fino a 24 ore dall’avvio della scansione. Per una vecchia data puoi sempre ripetere l’analisi con le foto ancora presenti.

**Per rilevare anche le soste a schermo spento**, tocca **Attiva e dai i permessi** sulla prima schermata. Android chiede posizione precisa, accesso alle foto e notifiche. **Non ora** lascia disattivati i controlli. Puoi riattivarli da **Altro → Rileva rifornimenti**.

1. Imposta il limite **N** per le foto, da 2 a 50. Per due carburanti e il contachilometri servono almeno tre foto. Il valore iniziale è 10.
2. Se fai spesso rabbocchi, disabilita **Considera pieno completo**. Per verificare sempre le voci prima del salvataggio, disattiva **Salva soste verificate**.
3. Attiva il rilevamento con l’app aperta. Consenti posizione precisa, notifiche e accesso a tutte le foto. La selezione limitata di Android esclude le nuove foto. La prima volta serve una connessione per scaricare l’elenco nazionale.
4. Quando compare la notifica, PitStop confronta più posizioni consecutive vicino ai distributori. Usa la fotocamera del telefono per scattare **una foto per carburante e una del contachilometri totale**. Ad esempio, gasolio, HVO e ODO. Se fai la prima foto mentre PitStop sta ancora verificando che tu sia fermo, l’app la cerca a partire dal primo rilevamento della sosta.
5. PitStop legge sul telefono fino a N nuovi scatti. A fine sosta salva insieme le voci con importi coerenti, un solo chilometraggio attendibile e corrispondenze univoche. Controlla **Da verificare** quando un dato è ambiguo o manca una foto. Se non ci sono foto riconosciute, registra l’acquisto con **+**.

### Verifica delle soste

In **Altro → Rileva rifornimenti**, lascia attiva **Conferma all’apertura**. Se una sosta è in attesa, quando riapri la Home vedrai auto, ora, km, distributori possibili, quantità, prezzo al litro e totale. La scheda non interrompe la modifica di una voce, una sosta ancora in corso o un viaggio GPS. Puoi riaprirla dalla Home con **Verifica le scansioni**.

- **Controlla questa sosta** spiega il dubbio. Tocca **Verifica corrispondenze** per vedere tutti i motivi. Può bastare un centesimo di differenza, un prezzo non aggiornato, un chilometraggio incompatibile con l’OBD, un possibile doppione o un prodotto mancante.
- **Controlla i prezzi e le foto**. Per salvare automaticamente, PitStop richiede un elenco del giorno della sosta o del giorno precedente. Se il prezzo riporta una data, accetta fino a sette giorni di distanza. Quando una foto sembra contenere più scontrini, controlla ogni importo e inserisci separatamente gli acquisti mancanti.
- **Scegli dall’indirizzo** se due impianti sono compatibili. Controlla l’ID MIMIT, la modalità Self o Servito e i prezzi dei singoli prodotti. Se c’è parità, PitStop lascia la scelta aperta. Puoi anche usare **Cerca sulla mappa**.
- **[Gasolio e HVO](screens/equal-price-it.webp)** · Se ci sono due quantità diverse e l’auto usa gasolio, in assenza di etichette o prezzi univoci PitStop propone gasolio per la quantità maggiore e HVO per quella minore. È una stima modificabile basata sull’abitudine di acquistare più gasolio che HVO. Con quantità uguali non assegna il prodotto in base ai litri. Le etichette leggibili e i riscontri univoci del distributore hanno precedenza.
- **Foto acquisto** e **Foto contachilometri** mostrano lo scatto e il valore letto. Allarga con due dita o tocca due volte per ingrandire. Servono l’originale nella galleria e il permesso di lettura. Le proposte create prima della 1.3 non hanno il collegamento alla foto.
- Correggi i campi, deseleziona le foto ripetute e controlla **Pieno completo** e il riepilogo. **Conferma e salva** registra le voci selezionate insieme. **Più tardi** rimanda la verifica alla prossima apertura. **Scarta sosta** rimuove la proposta e lascia le foto in galleria.

<p align="center">
  <img src="screens/matches-it.webp" width="31%" alt="Due indirizzi possibili per una sosta con gasolio e HVO">
  <img src="screens/stations-review-it.webp" width="31%" alt="Scelta dell’impianto con indirizzo, identificativo e prezzi per prodotto">
  <img src="screens/confirmed-it.webp" width="31%" alt="Le due voci salvate nello stesso registro con ID MIMIT 900102">
</p>

*Esempio con veicolo, prezzi, indirizzi e identificativi di prova.*

**Vuoi confermare anche le corrispondenze univoche?** Disattiva **Salva soste verificate** prima della prossima sosta. Se i controlli tornano, [basta un tocco](screens/confirm-it.webp) per salvare oppure puoi modificare i dati. I controlli non misurano una probabilità di correttezza del 99%. Se le foto o i dati pubblici sono errati, anche un prezzo univoco può ingannare.

**Esempi su Android 9.** Nelle prove con foto sintetiche e listino MIMIT del 27 dicembre 2026, due distributori di Caltanissetta avevano coordinate e prezzo uguali. A Tortona era lo stesso impianto a offrire gasolio e HVO allo stesso prezzo. Le schermate mostrano come scegliere e controllare il riepilogo.

<p align="center">
  <img src="screens/mimit-choices-it.webp" width="31%" alt="Distributori MIMIT 63891 e 53146 con indirizzi e modalità di servizio diversi">
  <img src="screens/equal-price-it.webp" width="31%" alt="Scelta della foto dell’HVO tra due prodotti allo stesso prezzo">
  <img src="screens/purchase-summary-it.webp" width="31%" alt="Riepilogo a Tortona con 28 litri di gasolio e 12 litri di HVO">
</p>

**Il distributore nel registro.** Tutte le voci di una sosta confermata riportano il nome e l’ID dell’impianto. Puoi cercare l’ID nel registro e aprire la scheda MIMIT dalla modifica del rifornimento. Se correggi il distributore, la modifica vale anche per le altre voci della stessa sosta e auto. Un impianto personale ha un identificativo locale. Se preferisci inserire solo un nome o saltare il collegamento, scegli esplicitamente **Inserisci a mano o salta impianto**. PitStop non inventa un ID.

I riferimenti alle foto restano sul telefono finché la sosta attende conferma. Per evitare proposte ripetute e recuperare scatti collegati, l’app conserva anche una lista limitata di identificativi e orari degli scatti recenti, aggiornata a ogni ricerca. Il registro, i backup, il CSV e la sincronizzazione possono contenere nome e identificativo del distributore, che rivelano dove ti sei fermato. Le coordinate dei tuoi impianti privati e i riferimenti alle foto restano esclusi.

### Finestra intelligente

Quando attivi il rilevamento, trovi **Finestra intelligente** già selezionata. La prima stima è di 20 minuti. PitStop osserva i tuoi tempi per quell’auto e, dopo almeno due rifornimenti nello stesso posto, dà priorità alle abitudini presso quel distributore. Tiene conto anche di quando scatti l’ultima foto utile. Una pausa lunga dopo il rifornimento pesa meno di un’attesa alla pompa prima degli scatti.

Se di solito fai gasolio e HVO, PitStop tiene aperta la finestra anche quando hai già fotografato il contachilometri e un solo carburante. Considera fino a otto soste registrate negli ultimi 90 giorni, prima nello stesso impianto, altrimenti almeno due con quell’auto. Se riparti con un solo prodotto riconosciuto ti chiede di controllare l’eventuale foto mancante. Puoi confermare anche il solo gasolio. PitStop non aggiunge una seconda voce sulla base delle abitudini.

| Cosa succede | Cosa fa PitStop |
| --- | --- |
| Passi vicino a una pompa o ti fermi spesso senza fare carburante | Verifica velocità, precisione e spostamento tra le posizioni. Le soste senza rifornimento lo rendono più prudente in quel punto. |
| C’è coda o fai una pausa lunga prima delle foto | Se resti vicino e le letture sono incomplete, prolunga la finestra, fino a 90 minuti in automatico. Dopo le foto lascia tempo per il secondo prodotto. |
| Riparti subito | Cerca conferma da più posizioni distanti. Attende che Android finisca di indicizzare le foto della sosta ed esclude i nuovi scatti in viaggio. Se torni alla pompa in tempo, riprende la stessa sosta. |
| Il GPS salta o scompare | Un punto isolato non chiude la sosta. Se il segnale non torna, resta la scadenza indicata sullo schermo. |

Da fermo puoi usare **+ 10 min** per includere altri scatti, fino a due ore dall’arrivo, **Concludi adesso** per elaborare le foto o **Salta sosta** se non hai fatto carburante. Disattiva **Finestra intelligente** per tornare ai 20 minuti fissi dalla prossima sosta. Per una singola finestra a tempo, durante il monitoraggio scegli **Sosta manuale · 20 minuti**.

<p align="center">
  <img src="screens/smart-long-it.webp" width="36%" alt="Sosta lunga, tempo rimanente e comandi di chiusura o proroga">
  <img src="screens/smart-history-it.webp" width="36%" alt="Storico delle soste e stima per il veicolo">
</p>

**Storico soste** rimane sul telefono. Le ultime posizioni GPS servono in memoria per capire se sei fermo. Lo storico conserva per ogni auto fino a 48 soste degli ultimi 90 giorni, con identificativo dell’impianto, giorno, durata, ritardo dell’ultima foto utile, distanza approssimata a 25 m ed esito. **Cancella storico soste** azzera l’apprendimento per l’auto selezionata e lascia intatti registro, foto e viaggi. Lo storico non viene esportato né sincronizzato.

Per provare senza auto, la [guida per emulatori Android](Build.md#replay-a-visit-on-an-android-emulator) spiega come simulare un passaggio, una sosta breve, una pausa di oltre 20 minuti e un parcheggio senza rifornimento. Usa un veicolo di prova separato dal tuo registro.

Se manca un distributore o viaggi all’estero, da fermo usa **I miei impianti → Aggiungi qui**. Le coordinate restano nel telefono. Per questi impianti dovrai confermare i prodotti. Android, il risparmio energetico, il GPS o una fotocamera che salva in una cartella diversa possono ritardare o impedire il rilevamento. Dopo un riavvio o un arresto forzato verifica che la notifica sia presente.

L’app usa i [dati aperti del MIMIT](https://www.mimit.gov.it/it/open-data/elenco-dataset/carburanti-prezzi-praticati-e-anagrafica-degli-impianti). Il confronto avviene sul telefono. **Verifica prezzi in tempo reale** interroga [Osservaprezzi](https://carburanti.mise.gov.it/ospzSearch/) e comunica gli ID degli impianti vicini al Ministero. Questi ID possono rivelare la zona della sosta. L’opzione è disattivata all’inizio. I prezzi pubblicati possono differire da quelli effettivi. PitStop conserva i nomi commerciali, ad esempio Gasolio e HVOlution.

**Se riparti prima del salvataggio**, la lettura del contachilometri fotografata rimane quella della sosta. Le letture OBD successive aggiornano i chilometri percorsi da quel pieno. Per esempio, con 85.394 km alla pompa e 85.403 km alla fine del tragitto, il rifornimento resta a 85.394 km e la home mostra 9 km percorsi. Se l’ordine delle letture o la distanza è incoerente con il tempo trascorso, la sosta resta da confermare.

## Il cruscotto

A veicolo fermo, nella Home trovi contachilometri, km dal pieno, litri consumati e residui. Se il livello è noto e c’è una media di riferimento, l’app stima l’autonomia. La connessione automatica mantiene aperta la schermata che stai guardando. Il cruscotto si adatta anche allo schermo orizzontale. Il pulsante di espansione cambia vista senza interrompere la registrazione. Il simbolo di arresto ferma la sessione OBD. Il microfono arancione serve per i codici ONU.

<p align="center">
  <img src="screens/live-it.webp" width="31%" alt="Cruscotto con portata OBD">
  <img src="screens/driving-estimate-it.webp" width="31%" alt="Modalità guida con stima e velocità GPS">
  <img src="screens/parked-it.webp" width="31%" alt="Riepilogo a veicolo scollegato">
</p>

In guida trovi la portata di carburante, il consumo istantaneo e l’autonomia nella prima fascia sotto i quadranti. La bandierina indica i chilometri ancora percorribili, la pompa il livello nel serbatoio. Quando la centralina comunica una percentuale, l’app usa la capacità del serbatoio per stimare i litri e l’autonomia. Senza capacità mostra solo la percentuale.

Il riquadro del filtro evidenzia la **[rigenerazione attiva](screens/driving-regen-it.webp)** se la centralina la segnala. Il termometro sull’acqua, l’oliatore e la batteria identificano le due temperature e la tensione. In modalità guida puoi scorrere in basso per le medie e le temperature del DPF.

Le immagini usano un veicolo di prova. **Portata OBD** indica il dato della centralina in litri/ora. Se manca, **Stima** usa la velocità attuale e il consumo medio appreso dai pieni o impostato nel garage. Per esempio, a 80 km/h con una media di 6 L/100 km la stima è 4,8 L/h. Non rileva variazioni di carico o accelerazione. Sotto 5 km/h restano visibili solo i litri/ora misurati. I campi senza dati mostrano un trattino.

**Viaggio** indica i litri consumati da quando registri con OBD o GPS. **Oggi** somma i tratti registrati per l’auto selezionata dalla mezzanotte locale, anche se hai fatto rifornimento nel frattempo. A fine registrazione rimane visibile **Ultimo viaggio**. Un viaggio iniziato il giorno prima conserva il suo totale e contribuisce alla giornata soltanto per la parte dopo mezzanotte. I tratti coperti insieme da GPS e OBD contano una volta sola.

Tocca la riga per vedere i litri misurati e quelli stimati dalla distanza. Il simbolo **≈** indica che è stata usata anche la media dei consumi. **≥** segnala il minimo misurato se manca una media per stimare il resto. **—** indica che i dati non bastano. Senza misure OBD l’app non può sapere quanti litri consumi al minimo. Il conteggio esclude i viaggi senza registrazione.

<img src="screens/used-it.webp" width="290" alt="Dettaglio dei litri del viaggio e di oggi">

**Dal pieno** e **Usati** riguardano il periodo dall’ultimo pieno. Il simbolo ≈ indica una stima. Con più serbatoi il cruscotto considera quello dell’ultimo pieno registrato in litri.

### Marcia consigliata

Con il cambio manuale a sei marce, **≈ 4** tra i quadranti indica che PitStop stima la quarta. **Sali ↑ 5** suggerisce la quinta, **Tieni 4** suggerisce di rimanere in quarta e **Scala ↓ 3** suggerisce la terza. Se vedi solo **≈ 4** hai la stima della marcia, senza consiglio. Per attivare o disattivare la funzione a veicolo fermo, apri la schermata di collegamento OBD con l’adattatore scollegato e usa **Marcia consigliata**. La scelta vale per la singola auto.

La stima usa il [rapporto fra velocità e giri](https://www.mdpi.com/1424-8220/21/19/6344) e si adatta alle letture stabili di ogni marcia. PitStop parte da rapporti indicativi per un diesel a sei marce. Il [calcolo](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd/GearAdvisor.kt) considera il regime dopo il cambio, il carico, l’accelerazione e la temperatura disponibile. La freccia resta nascosta con dati incerti, in rilascio rilevato o durante una rigenerazione DPF segnalata. La marcia può essere imprecisa, soprattutto con la frizione premuta. Segui sempre le indicazioni dell’auto e le condizioni della strada.

Con il GPS del viaggio attivo, PitStop stima la pendenza dai dislivelli su almeno 125 metri e quattro posizioni recenti, tenendo conto della [precisione verticale](https://developer.android.com/reference/android/location/Location#getVerticalAccuracyMeters()). In salita riserva più giri alla marcia superiore e valuta prima la scalata se il motore è sotto carico. In discesa evita di suggerire una marcia più alta. La stima può seguire in ritardo un cambio di pendenza. Con quote mancanti o poco affidabili resta il calcolo OBD. Le quote non vengono salvate.

### GPS automatico con OBD

<img src="screens/gps-drive-it.webp" align="right" width="207" alt="Viaggio GPS manuale con stima del gasolio e adattatore scollegato">

1. Apri **Configura PitStop** in Home e attiva **Avvia GPS con OBD** per il veicolo. L’opzione è spenta all’installazione. Consenti posizione precisa e notifiche.
2. Se l’OBD parte dall’autoradio a schermo bloccato, il GPS richiede il permesso **Consenti sempre**. Se consenti la posizione solo durante l’uso, il GPS parte quando riapri PitStop con la sessione OBD attiva. **GPS · In attesa** indica che manca un segnale recente. **GPS · REC auto** indica che il GPS collegato all’OBD sta ricevendo posizioni. Con **GPS · OFF** la registrazione è spenta. Se compare un errore, controlla il GPS e i permessi di Android.
3. Il GPS associato si ferma quando termina la connessione o se il collegamento fallisce. Un viaggio GPS già avviato a mano mostra **GPS · REC** e rimane indipendente. Tocca l’indicatore GPS per aprire i comandi del viaggio.

Il cruscotto usa la velocità GPS quando manca quella della centralina e lo indica accanto all’unità di misura. Se il telefono fornisce solo le posizioni, PitStop può ricavare la velocità da due punti recenti con uno spostamento superiore al margine di errore. All’avvio di un viaggio scarta le posizioni precedenti.

Per impostazione predefinita il registratore salva distanze cumulative e orari. Puoi attivare separatamente il salvataggio del percorso per il [replay](#rivedi-il-tragitto). I tratti sovrapposti all’OBD vengono conteggiati una volta. Il rilevamento delle soste per le foto ha un interruttore separato.

<br clear="right">

## Viaggi e momenti

Apri **Viaggi e momenti** sotto il cruscotto o da **Altro**. Il riepilogo dell’ultimo viaggio rimane qui. Quando termini una registrazione puoi consultarlo senza interruzioni durante la guida.

<p align="center">
  <img src="screens/trips-it.webp" width="31%" alt="Riepilogo dell’ultimo viaggio e storico">
  <img src="screens/replay-it.webp" width="31%" alt="Percorso GPS e letture del viaggio sincronizzate">
  <img src="screens/moment-it.webp" width="31%" alt="Regime motore e sensori attorno a un momento segnato">
</p>

### Segna questo momento

Con OBD attivo il segnalibro nella vista guida, sul cruscotto o nella notifica conserva fino a **60 secondi prima e 60 dopo**. Per usare il comando vocale tocca il microfono della vista guida e pronuncia «PitStop, segna questo momento», «Salva questo momento» o «Segna adesso». Vale l’istante del tocco. Se la risposta vocale arriva dopo 20 secondi o nel frattempo cambia la sessione OBD, riprova con il segnalibro. Il comando è indipendente dal caricamento delle schede ONU. Il riconoscimento viene avviato su richiesta e dipende dal servizio vocale di Android. Usa i comandi da fermo o con l’aiuto di un passeggero.

Apri **Momenti** e scegli la scheda. Puoi riprodurre le letture, toccare un sensore nello schema dell’auto, aggiungere una nota o **condividere il CSV** con il meccanico. Il CSV riporta tempi relativi e valori dei sensori. Esclude nota, coordinate, orario, targa, identificativi e chilometraggio totale. La scheda mostra quanto è stato registrato realmente. Se la connessione è iniziata da poco o cade, il momento può essere più corto.

I giri motore possono essere presenti nel momento anche con il salvataggio dei giri nello storico disattivato. La registrazione normale resta separata. Il telefono conserva in memoria una finestra scorrevole e salva sul disco le letture rapide solo per i momenti che segni.

### Rivedi il tragitto

Per avere la traccia attiva **Conserva il percorso sul telefono** prima di una registrazione GPS. L’opzione è separata per ogni auto ed è disattivata all’inizio. In **Replay** trascina il cursore o cambia la velocità. Il disegno del percorso funziona offline. **Mappa stradale** scarica da OpenFreeMap i riquadri dell’area mostrata. Le registrazioni precedenti senza coordinate conservano i grafici disponibili.

Puoi eliminare la traccia di un viaggio o tutte le tracce dell’auto. I momenti rimangono disponibili se cancelli la singola sessione. Li puoi eliminare dalla galleria. Eliminando il veicolo vengono rimossi anche i suoi percorsi e momenti. Entrambi restano fuori dal backup del garage e dalla sincronizzazione. Prima di disinstallare l’app esporta i CSV che vuoi tenere.

### Tendenze e HVO Lab

<p align="center">
  <img src="screens/trends-it.webp" width="35%" alt="Stima DPF e confronto con i viaggi precedenti">
  <img src="screens/lab-it.webp" width="35%" alt="Consumi osservati con diverse quote di HVO">
</p>

- **Tendenze** confronta i tre viaggi recenti con almeno cinque precedenti di distanza e velocità simili. Considera separatamente consumo misurato, refrigerante e tensione. Gli scostamenti rimangono nella pagina. Da soli non identificano un guasto.
- La stima della **prossima rigenerazione DPF** si riferisce all’ultima lettura. Usa la mediana di tre fino a cinque intervalli osservati o la media della centralina. Se mancano dati affidabili, gli intervalli sono discordanti o la rigenerazione è già in corso, la distanza residua resta vuota.
- **HVO Lab** raggruppa i cicli tra due pieni in base alla quota acquistata al pieno iniziale. Per esempio, 15 L di HVO e 35 L di gasolio nella stessa sosta entrano nel gruppo 30%. Il carburante già presente può cambiare la miscela effettiva. **Uso simile** richiede almeno due cicli per ciascuna di due miscele, percorsi comparabili per velocità e lunghezza e copertura OBD di almeno il 60% della distanza. Temperatura, traffico, carico e stile di guida possono influire sui risultati. Vedi i [criteri di calcolo](Journeys.md).

## Collegare l’auto

A veicolo fermo inserisci l’adattatore compatibile ELM327 e accendi il quadro secondo le indicazioni del veicolo. Dalla Home tocca **Collega adattatore**. Seleziona il tuo ELM327 dall’elenco per avviare subito la lettura. I sensori vengono registrati durante la connessione.

**Dalla volta successiva** · Quando apri PitStop, l’app cerca l’adattatore Bluetooth salvato per quell’auto. Per iniziare automaticamente il viaggio attende una lettura effettiva. Se non sei vicino all’auto, puoi sospendere la ricerca. Puoi anche fermare la registrazione dal cruscotto o dalla notifica. Con più veicoli, associa l’adattatore a quello giusto. Se il vecchio registro ha una sola auto, PitStop recupera l’ultimo indirizzo valido.

**Anche ad app chiusa** · Tocca **Scegli Bluetooth auto** sulla Home, oppure **Vedi tutto → Avvio con il Bluetooth dell’auto**. Scegli l’autoradio che usi per musica e chiamate e conferma l’associazione richiesta da Android. Tieni l’auto vicina, il Bluetooth acceso e la posizione attiva durante la configurazione.

Quando il telefono si collega all’autoradio, PitStop cerca l’ELM327 per un massimo di 90 secondi. L’autoradio dà il segnale di partenza e l’adattatore legge i sensori. Se Android blocca l’avvio, una notifica può invitarti a riaprire l’app. Dopo un arresto forzato riaprila manualmente. Per disattivare la funzione, cambiare dispositivo o togliere il collegamento, usa **Altro → Adattatore OBD**.

<p>
  <img src="screens/pair-it.webp" width="31%" alt="Scelta dell’ELM327 tra i dispositivi associati">
  <img src="screens/auto-home-it.webp" width="31%" alt="Proposta di avvio OBD con l’autoradio nella Home">
  <img src="screens/autoradio-it.webp" width="31%" alt="Scelta separata dell’autoradio">
</p>

- **Bluetooth classico** richiede prima l’associazione nelle impostazioni di Android.
- **BLE** permette la ricerca di adattatori con servizio seriale compatibile.
- **Wi-Fi** si avvia manualmente. Collegati alla rete dell’adattatore. Inserisci il suo indirizzo IPv4 locale e la porta TCP. Su Android 17 consenti l’accesso alla rete locale.

PitStop dà priorità a velocità e giri motore. La frequenza dipende dai tempi dell’adattatore e della centralina. La versione 1.5.1 corregge un ritardo nelle richieste DPF che poteva lasciare vuota la fuliggine sugli adattatori lenti. Lo storico salva un campione ogni 15 secondi circa e l’ultimo valore alla chiusura. I giri restano in diretta. Per includerli anche nello storico attiva **Salva i giri nello storico** prima del collegamento. Il cruscotto tiene acceso lo schermo durante la registrazione. Puoi interromperla anche dalla notifica. Usa i comandi a veicolo fermo.

### Grandland X 1.5 diesel

Per la versione 130 CV con centralina Bosch MD1CS003 confermata, apri **OBD-II → DPF e fuliggine** e abilita **Grandland X · 1.5 BlueHDi** a registrazione ferma. In **Temperature di scarico** trovi entrata e uscita di DPF e precatalizzatore, DeNOx e sonde EGT quando disponibili. **Risposta ECU → Dettagli** mostra i risultati per ogni comando e le due interpretazioni possibili di D526. Consulta il [profilo Grandland](Grandland.md) prima di cambiare l’ordine dei byte o provare la sessione estesa.

<p align="center">
  <img src="screens/filter-it.webp" width="33%" alt="DPF, pressione differenziale e rigenerazione">
  <img src="screens/filter-history-it.webp" width="33%" alt="Letture e storico della fuliggine">
</p>

## Registro sul server facoltativo

Se usi il [server dietro Nginx](../server/README.md), dopo la sincronizzazione puoi scegliere **Registro → Distributore** anche da browser. Il filtro segue l’ID dell’impianto. Un rifornimento con gasolio e HVO compare come una sosta e due acquisti. Per le vecchie voci senza identificativo della sosta, ogni riga vale una visita. Se manca un importo, la spesa è indicata come parziale.

Puoi scegliere la lingua in alto a destra. Il sito parte dalle preferenze del browser e mantiene il filtro sul distributore anche se cambi lingua.

Il filtro agisce solo sul registro della pagina. Il riepilogo del veicolo, il grafico e l’esportazione del backup restano completi. Per vedere il filtro su un server già installato, aggiorna il programma mantenendo la directory dei dati. Il collegamento è disponibile anche usando il solo telefono.

<p align="center">
  <img src="screens/station-web-it.webp" width="72%" alt="Registro del distributore su computer con una sosta e due acquisti">
  <img src="screens/station-web-mobile.webp" width="25%" alt="Le stesse due erogazioni nel browser del telefono">
</p>

## Backup e riconoscimento

**Altro → Crea backup** salva veicoli, rifornimenti, spese, letture del contachilometri, distanze GPS e sessioni OBD in un file JSON leggibile. Scegli una destinazione privata e tieni una copia anche fuori dal telefono. In **Altro → Importa ed esporta** puoi aprire il JSON, controllare le auto e il numero di voci e confermare la sostituzione del registro. Esporta il registro ONU separatamente da **Voce e registro**. Le foto, le soste in attesa, le coordinate degli impianti privati, le tracce GPS, i momenti, le credenziali, i modelli e le preferenze restano fuori dal backup.

**Altro → Server personale** permette di sincronizzare il garage con la tua installazione privata [dietro Nginx](../server/README.md#linux-and-nginx). Usa l’indirizzo HTTPS che termina con `/pitstop/` e il token privato. Verifica l’anteprima prima di applicare le modifiche. Il server conserva la versione corrente e le cinque precedenti in JSON. La sincronizzazione è manuale. Un aggiornamento dell’APK non aggiorna il server.

### Come vengono lette le foto

1. **Scarica Gemma 4** in alto sul cruscotto avvia il download di **Gemma 4 E2B-it** (2,59 GB) anche su rete mobile. Puoi seguire l’avanzamento in alto, sospendere e riprendere. L’app controlla il file prima di usarlo. Se chiudi il suggerimento, lo ritrovi in **Altro**. Il modello scaricato da altre app non viene condiviso automaticamente.
2. Con l’app in primo piano e il modello pronto, PitStop prova prima Gemma 4. Se necessario prova [Gemini Nano](https://developers.google.com/ml-kit/genai/prompt/android/get-started) quando Android lo rende disponibile. **Altro** mostra gli stati separati. La schermata foto indica il lettore usato.
3. Il modello riceve fino a tre immagini della stessa sosta per volta, con istruzioni in inglese. PitStop verifica quantità, importo e prezzo unitario. In caso di risposta incompleta o incoerente può riprovare la singola foto, ingrandendo il display individuato. Il confronto con i chilometri già registrati esclude contatori incompatibili come l’autonomia residua.
4. Il lettore dei display a segmenti e l’OCR sono inclusi e funzionano anche senza modelli generativi. Una scansione Gemma già iniziata può proseguire a schermo bloccato. Se il rilevamento parte in background usa i lettori locali disponibili. All’apertura puoi ricontrollare le foto della sosta.

Per usare OpenAI occorre configurare separatamente il [server personale](../server/README.md) con una chiave API e scegliere l’analisi online per quella singola immagine. L’API può comportare costi. Le scansioni automatiche restano sul telefono.
