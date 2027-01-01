# Grandland X 1.5 diesel · DPF e fuliggine

**Sperimentale, in sola lettura.** Il [manuale Opel del 2018](https://public-servicebox.opel.com/OVddb/OV/it_IT/Grandland_X/2018_2023/2018_75/manual_user/ID-OGDAOLSE1804-it_10_online.pdf#page=270) identifica il 1.5 diesel da 96 kW con i codici D15DTH e DV5RC. L’anno e la potenza da soli non confermano centralina, calibrazione e accesso ai singoli segnali.

Il profilo è dedicato alla **Bosch MD1CS003**. La versione 1.7.2 rivede l’ordine dei byte e aggiunge le temperature del precatalizzatore e del sistema DeNOx. Le prove con un ELM327 simulato verificano richieste e conversioni. **La disponibilità dei sensori e l’ordine dei byte della fuliggine sulla singola Grandland restano da verificare.**

## Prova sul veicolo

1. A veicolo fermo, verifica il tipo di centralina con la documentazione diagnostica del mezzo. Se non è confermato, mantieni il profilo OBD-II standard.
2. In **OBD-II → DPF e fuliggine**, attiva **Grandland X · 1.5 BlueHDi** senza una registrazione in corso. L’opzione è specifica del veicolo e resta sul telefono.
3. Collega l’adattatore ELM327 secondo le [istruzioni di connessione](Guida.md#collegare-lauto). Controlla se vengono visualizzati i parametri. Se la fuliggine manca, apri **DPF e fuliggine → Risposta ECU → Dettagli**. Il pulsante **Copia esito** include gli identificativi delle letture e l’esito di ciascuna richiesta, senza VIN, targa, posizione o risposte grezze.
4. Se la MD1CS003 è confermata ma la lettura diretta non funziona, termina la registrazione. Puoi attivare separatamente **Sessione DPF estesa** e ricollegarti da fermo. L’app invia la richiesta solo se riceve velocità zero. Una risposta negativa o assente lascia disponibili le letture dirette.
5. Termina la registrazione e riapri la sessione. In **Storico sessione** seleziona una misura e sposta il cursore. Puoi esportare le letture in CSV. Per un confronto usa l’adattatore con una sola app alla volta.

La massa di fuliggine in g, le stime in g/L e l’indice di intasamento in percentuale indicano grandezze diverse. Se manca la massa, PitStop mostra la stima ad anello chiuso oppure quella ad anello aperto con la propria unità in g/L. La soglia OBD può dipendere anche da tempo e percorrenza. **Richiesta** e **Autorizzata** da sole non indicano una rigenerazione in corso. Il disegno è illustrativo. Per le spie e gli interventi sul veicolo segui il manuale del costruttore.

### Confronto con Car Scanner

Per il confronto è stato selezionato **Peugeot · 1.5 BlueHDi ECU MD1CS003** in [Car Scanner](https://www.carscanner.info/profile-database-changelog/) 2.2.67 su un emulatore Android. Un simulatore ELM327 locale ha registrato le richieste e fornito risposte con byte diversi, per esempio `40 06` e `01 09`. Le letture visualizzate nella schermata dei sensori indicano come quel profilo interpreta i byte simulati. La prova non certifica la formula della centralina reale. Il backup SQLite di Car Scanner contiene le registrazioni e le impostazioni. Non ha fornito la tabella delle formule. PitStop implementa un proprio decodificatore e non distribuisce file di Car Scanner.

La versione 1.7.2 tiene conto di altri due riscontri. [ESP32 DPF Monitor](https://github.com/fpkekko/esp32-dpf-monitor) usa l’ordine BE per le distanze `D519` e `D525`. Il [decodificatore di obd-dashboard](https://github.com/shiner66/obd-dashboard/blob/main/backend/app/services/rbs.py) e le [note sulla MD1CS003](https://github.com/shiner66/obd-dashboard/blob/main/project/uploads/obd-platform-briefing.md) documentano discrepanze con Car Scanner su un’altra Opel 1.5 con questa centralina. PitStop usa BE per le distanze, le densità e l’indice `D52F`.

Due etichette richiedono cautela.

- **D526.** Car Scanner, in inglese, assegna a `D526` e `D527` lo stesso nome relativo all’additivo. Il progetto comunitario [PSA-RE](https://github.com/prototux/PSA-RE/tree/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids) distingue la massa di fuliggine `D526` dall’additivo `D527`. PitStop segue questa interpretazione e legge solo il primo dei due. Le fonti non concordano sull’ordine di `D526`. PitStop parte da BE. **Risposta ECU → Dettagli** mostra anche la conversione alternativa. Se un dato di riferimento per la propria ECU conferma la seconda, abilita **Inverti i byte della fuliggine · D526** per quel veicolo e riconnettiti. Non scegliere il valore più basso solo perché sembra plausibile. Le due stime in g/L sono densità e non vanno confrontate direttamente con una massa in g.
- **D52F.** Il profilo di confronto indica la fuliggine, mentre PSA-RE indica le ceneri. PitStop mostra la dicitura neutra **Indice di intasamento · D52F** e scarta valori oltre il 100%. Il campo tecnico `ashPercent` resta invariato per la compatibilità dei backup. Anche [questo confronto tra utenti Peugeot](https://www.forum-peugeot.com/Forum/threads/obd2-dpf.131744/) documenta la distinzione tra i parametri. Una conferma per la propria auto richiede la documentazione della specifica centralina.

**Storico.** Le sessioni salvate fino alla 1.7.1 possono contenere valori errati per `D526`, `D54A`, `D519`, `D525` e `D52F`. L’aggiornamento li lascia invariati. PitStop salva le misure e non conserva i messaggi grezzi necessari a una rilettura affidabile.

Se hai già verificato la centralina, puoi fare un confronto a veicolo fermo. In Car Scanner seleziona i sensori da leggere e avvia la [registrazione dei dati](https://www.carscanner.info/records/). Salva i valori con le rispettive unità. Scollega l’app prima di collegare PitStop. Annota l’ora dei due rilevamenti e confronta innanzitutto la distanza dall’ultima rigenerazione, che a veicolo fermo dovrebbe restare stabile. Confronta poi la massa in grammi con la stessa grandezza, separatamente dalla densità in g/L. La pressione differenziale può cambiare con il regime del motore.

Se trovi valori incompatibili, disattiva il profilo sperimentale e conserva i dati per la verifica. Un CSV dei valori permette di confrontare le misure. Per confermare anche le richieste occorre una traccia con intestazioni, identificativi e risposte. Evita di condividere pubblicamente VIN, targa, posizione e log completi.

### Se la fuliggine non compare

<img src="screens/dpf-response-it.webp" align="right" width="230" alt="Esempio simulato con pressione valida e lettura della fuliggine rifiutata">

Apri **DPF e fuliggine → Risposta ECU → Dettagli**. I risultati riguardano l’ultima risposta a ciascuna richiesta della sessione, anche quando il dato è ormai scaduto sul cruscotto.

| Esito | Significato |
| --- | --- |
| **OK** | PitStop ha ricevuto e decodificato la misura. |
| **NO DATA** | L’adattatore non ha restituito dati per la richiesta. |
| **NRC 31** | La centralina ha risposto con il codice UDS [`requestOutOfRange`](https://www.autosar.org/fileadmin/standards/R4.3.1/CP/AUTOSAR_SWS_DiagnosticCommunicationManager.pdf#page=107). L’identificativo potrebbe non essere disponibile per questa centralina o nella sessione attuale. |
| **CAN ERROR**, **?** | L’adattatore segnala un errore sul bus o un comando sconosciuto. |
| **—** | La risposta è assente, incompleta o incompatibile con il profilo. |

Nell’esempio simulato, la pressione di **45 mbar** proviene da `01 7A`, anche se la centralina non risponde a `22 D5 20` e rifiuta la lettura della fuliggine. Il trattino non significa zero grammi. Per segnalare l’esito usa **Copia esito**.

Il riferimento ΔP sotto le misure distingue **OBD-II 01 7A** da **MD1 22 D5 20**. Quando entrambe le letture sono valide, PitStop mostra la seconda. I dettagli elencano anche gli esiti delle richieste standard inviate per temperatura (`01 7C`) e rigenerazione (`01 8B`). Un eventuale rifiuto della sessione `10 03` è distinto da quello di una singola misura.

<br clear="right">

## Richieste diagnostiche

La connessione parte con il [protocollo standard ELM327](https://www.elmelectronics.com/wp-content/uploads/2017/04/ELM327L_DSB.pdf#page=46). PitStop legge le mappe di disponibilità dei PID, i sensori supportati e i DTC memorizzati. Richiede le informazioni sul consumo `09 17` solo se annunciate da `09 00`. La relativa [tabella OBFCM](https://testek.sk/PDF/Tapak_OBD02.pdf#page=13) descrive i contatori cumulativi. Possono mancare sui veicoli più vecchi.

Le letture standard comprendono pressione differenziale `01 7A`, temperature prima e dopo il DPF `01 7C`, [sonde dei gas di scarico](https://www.dashlogic.com/docs/technical/obdii_pids) della bancata 1 `01 78` e stato di rigenerazione `01 8B`, se disponibili. Il decodificatore controlla la maschera dei campi validi. Vedi le tabelle SAE J1979-DA per [pressione e temperature](https://f30.bimmerpost.com/forums/attachment.php?attachmentid=1800282&d=1523076762#page=71) e [stato e soglia di rigenerazione](https://f30.bimmerpost.com/forums/attachment.php?attachmentid=1800282&d=1523076762#page=87).

Con il profilo attivo, PitStop verifica con `ATDPN` il protocollo CAN 11 bit a 500 kbit/s. Sull’ELM usa `ATH1`, `ATSH6A8` e `ATCRA688` per le richieste mirate all’[indirizzo del motore](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/ecu.yml). Se l’adattatore rifiuta `ATCRA688`, prova un [filtro con maschera esplicita](https://www.elmelectronics.com/wp-content/uploads/2016/07/ELM327L_Data_Sheet.pdf#page=16) tramite `ATCF688` e `ATCM7FF`. Se anche questo fallisce, rinuncia alle richieste mirate.

Nel confronto sono stati osservati anche `ATD0`, `ATAT1`, `ATAL` e `ATST64`. PitStop prepara il [controllo del flusso ELM327](https://www.elmelectronics.com/wp-content/uploads/2016/07/ELM327DS.pdf#page=60) con `ATFCSH6A8` e `ATFCSD300000` e seleziona `ATFCSM1` solo per il gruppo di richieste mirate. Al termine ripristina `ATFCSM0`. Gli adattatori che rifiutano questa funzione possono comunque restituire le misure, che entrano in un solo frame. Il rapporto in **Dettagli** indica il metodo utilizzato.

Car Scanner ha eseguito le letture di prova direttamente, senza `10 03`. Anche PitStop usa le letture dirette per impostazione iniziale. L’opzione **Sessione DPF estesa** aggiunge una sola richiesta `10 03` per connessione, prima dei sensori. La [sequenza pubblicata per MD1CS003](https://www.forum-peugeot.com/Forum/threads/tuto-t%C3%A9l%C3%A9codage-et-calibration-dun-nac-rcc-cirocco-cmb_num-sans-diagbox-via-arduino.121767/page-156) riporta questa inizializzazione. Il [servizio diagnostico 0x10](https://www.autosar.org/fileadmin/standards/R4.3.1/CP/AUTOSAR_SWS_DiagnosticCommunicationManager.pdf#page=90) seleziona una sessione della centralina. PitStop richiede una sessione temporanea solo se `01 0D` restituisce zero e accetta `50 03` dall’indirizzo `688`. Se la velocità è sconosciuta o diversa da zero, salta il passaggio per tutta la connessione. Una conferma riguarda la richiesta iniziale e non garantisce che la centralina mantenga la sessione o esponga tutti i sensori.

Per i parametri accetta solo una risposta positiva `62` con intestazione `688`, lunghezza prevista e lo stesso identificativo della richiesta. Ripristina ricezione automatica, intestazione `7DF` e `ATH0` prima del ciclo standard successivo. Si ferma se l’adattatore non conferma il ripristino. Dopo tre mancate letture consecutive sospende il singolo identificativo per almeno un minuto. **NO DATA** indica assenza di risposta utile. **NRC** indica una risposta diagnostica negativa. Un trattino indica un dato non disponibile o non valido.

### Dove viene misurata la temperatura

La scheda **Temperature di scarico** separa entrata e uscita del DPF (`01 7C`), entrata e uscita del precatalizzatore (`22 D5 2E` e `22 D5 55`), DeNOx (`22 D5 43`) e le singole sonde EGT 1–4 (`01 78`). Ogni coppia ha una propria etichetta. Un sensore EGT numerato da solo non identifica il lato del filtro. Le misure assenti restano vuote.

<img src="screens/exhaust-locations-it.webp" width="290" alt="Esempio con temperatura di entrata e uscita per componente">

### Richieste del profilo

**LE** indica il byte meno significativo per primo, **BE** il più significativo per primo. La colonna dei dati mostra solo i byte dopo `62` e l’identificativo. I valori sono esempi indipendenti inviati dal simulatore. I link portano alle definizioni di PSA-RE. Le conversioni riportate sono quelle predefinite di PitStop 1.7.2.

| Richiesta UDS | Lettura | Conversione | Dati | Esempio |
| --- | --- | --- | --- | --- |
| [`22 D5 26`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D526.yml) | Massa associata alla fuliggine | BE ÷ 128 | `06 40` | 12,50 g |
| [`22 D5 4A`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D54A.yml) | Fuliggine stimata ad anello aperto | BE ÷ 1024 | `14 00` | 5,00 g/L |
| [`22 D5 4B`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D54B.yml) | Fuliggine stimata ad anello chiuso | BE ÷ 1024 | `09 00` | 2,25 g/L |
| [`22 D5 20`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D520.yml) | Pressione differenziale | BE con segno | `FF FC` | −4 mbar |
| [`22 D5 19`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D519.yml) | Distanza dall’ultima rigenerazione | BE ÷ 16 | `0D 08` | 208,5 km |
| [`22 D5 25`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D525.yml) | Media delle ultime 10 rigenerazioni | BE ÷ 16 | `19 00` | 400 km |
| [`22 D5 2F`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D52F.yml) | Indice di intasamento | BE × 100 ÷ 1024 | `02 01` | 50,1% |
| [`22 D5 21`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D521.yml) | Rigenerazione richiesta | 0 o 1 | `01` | Sì |
| [`22 D5 28`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D528.yml) | Rigenerazione autorizzata | 0 o 1 | `00` | No |
| [`22 D5 2E`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D52E.yml) | Ingresso precatalizzatore | BE con segno ÷ 10 − 273,14 | `21 34` | 576,86 °C |
| [`22 D5 55`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D555.yml) | Uscita precatalizzatore | BE con segno ÷ 10 − 273,14 | `20 44` | 552,86 °C |
| [`22 D5 43`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D543.yml) | DeNOx | BE con segno ÷ 16 | `18 F0` | 399 °C |
| [`22 D4 9C`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D49C.yml) | Contachilometri se manca `01 A6` | BE su 4 byte | `00 01 4D 92` | 85.394 km |

Le risposte di prova sono incluse in [FilterTest.kt](../mobile/src/test/kotlin/io/github/panizzutti/pitstop/FilterTest.kt). La distanza dall’ultima rigenerazione è **208,5 km** con `0D 08` e **128,8125 km** se si scambiano i byte. Usare campioni asimmetrici evita che un errore nell’ordine dei byte passi inosservato.

Durante il viaggio l’app raggruppa la massa di fuliggine e la pressione con al massimo altre due misure per volta. In questo modo limita i cambi di indirizzo CAN e lascia spazio alle letture di velocità, giri e portata. Se la centralina non risponde per tre volte allo stesso parametro, PitStop aspetta almeno un minuto prima di riprovarlo.

La lista delle richieste è chiusa. PitStop non impartisce comandi di rigenerazione forzata, cancellazione guasti o modifica delle impostazioni. Il codice si trova in [Elm.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd/Elm.kt) e [Particulates.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd/Particulates.kt).

## Prova senza auto

Avvia [il simulatore](Build.md#simulate-a-wi-fi-adapter) con `python3 tools/elm_simulator.py --grandland`. Su un emulatore Android crea un veicolo di prova, attiva il profilo e scegli il collegamento Wi-Fi a `10.0.2.2` sulla porta `35000`. I dati simulati vengono registrati nel veicolo selezionato.

Per provare una centralina simulata che richiede la sessione diagnostica, riavvia il simulatore con `python3 tools/elm_simulator.py --needs-session --latency-ms 34`. Con la sola lettura diretta è previsto `NRC 31` per `22 D5 26`. Riconnettiti con **Sessione DPF estesa** attiva. Nei primi 30 secondi il veicolo di prova è fermo. Il simulatore accetta la sessione e restituisce circa 12,5 g di fuliggine e 45 mbar. Sono valori artificiali per il test del protocollo.

La prima risposta simulata per la massa è `688 05 62 D5 26 06 40`. I byte `06 40`, letti dal più significativo, formano `0640` in esadecimale. Il valore 1600 diviso per 128 dà **12,50 g**. La pressione differenziale è **45 mbar**. L’ultima rigenerazione risale a **208,5 km**. In questo esempio è richiesta e autorizzata ma non in corso. Sono dati di prova, senza valore di riferimento diagnostico.

<img src="screens/filter-sim.webp" width="290" alt="Letture salvate dopo aver scollegato il simulatore ELM327">
