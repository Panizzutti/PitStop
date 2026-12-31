# Grandland X 1.5 diesel · DPF e fuliggine

**Sperimentale, in sola lettura.** Il [manuale Opel del 2018](https://public-servicebox.opel.com/OVddb/OV/it_IT/Grandland_X/2018_2023/2018_75/manual_user/ID-OGDAOLSE1804-it_10_online.pdf#page=270) identifica il 1.5 diesel da 96 kW con i codici D15DTH e DV5RC. L’anno e la potenza da soli non confermano centralina, calibrazione e accesso ai singoli segnali.

Questo profilo è pensato per **Bosch MD1CS003**. È una implementazione indipendente basata sui segnali descritti dal progetto comunitario [PSA-RE](https://github.com/prototux/PSA-RE/tree/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003). [Car Scanner](https://www.carscanner.info/profile-database-changelog/) elenca un profilo per il motore 1.5 BlueHDi. PitStop non include il database di quell’app. Le formule qui sotto sono state verificate con risposte simulate, senza conferma su una Grandland reale.

## Prova sul veicolo

1. A veicolo fermo, verifica il tipo di centralina con la documentazione diagnostica del mezzo. Se non è confermato, mantieni il profilo OBD-II standard.
2. In **OBD-II → DPF e fuliggine**, attiva **Grandland X · 1.5 BlueHDi** senza una registrazione in corso. L’opzione è specifica del veicolo e resta sul telefono.
3. Collega l’adattatore ELM327 secondo le [istruzioni di connessione](Guida.md#collegare-lauto). Controlla se vengono visualizzati i parametri. Se la fuliggine manca, apri **DPF e fuliggine → Risposta ECU → Dettagli**. Il pulsante **Copia esito** include gli identificativi delle letture e l’esito di ciascuna richiesta, senza VIN, targa, posizione o risposte grezze.
4. Se la MD1CS003 è confermata ma la lettura diretta non funziona, termina la registrazione. Puoi attivare separatamente **Sessione DPF estesa** e ricollegarti da fermo. L’app invia la richiesta solo se riceve velocità zero. Una risposta negativa o assente lascia disponibili le letture dirette.
5. Termina la registrazione e riapri la sessione. In **Storico sessione** seleziona una misura e sposta il cursore. Puoi esportare le letture in CSV. Per un confronto usa l’adattatore con una sola app alla volta.

La massa di fuliggine in g, le stime in g/L e l’intasamento da ceneri in percentuale indicano grandezze diverse. La soglia OBD può dipendere anche da tempo e percorrenza. **Richiesta** e **Autorizzata** da sole non indicano una rigenerazione in corso. Il disegno è illustrativo. Per le spie e gli interventi sul veicolo segui il manuale del costruttore.

### Confronto con Car Scanner

Il [registro dei profili di Car Scanner](https://www.carscanner.info/profile-database-changelog/) elenca **Citroën/DS/Peugeot · 1.5 BlueHDi ECU MD1CS003**. La presenza del nome nel registro non prova che l’app interroghi gli stessi identificativi su una specifica Opel.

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

Le letture standard comprendono pressione differenziale `01 7A`, temperature `01 7C` e stato di rigenerazione `01 8B`, se disponibili. Il decodificatore controlla la maschera dei campi validi. Vedi le tabelle SAE J1979-DA per [pressione e temperature](https://f30.bimmerpost.com/forums/attachment.php?attachmentid=1800282&d=1523076762#page=71) e [stato e soglia di rigenerazione](https://f30.bimmerpost.com/forums/attachment.php?attachmentid=1800282&d=1523076762#page=87).

Con il profilo attivo, PitStop verifica con `ATDPN` il protocollo CAN 11 bit a 500 kbit/s. Sull’ELM usa `ATH1`, `ATSH6A8` e `ATCRA688` per le richieste mirate all’[indirizzo del motore](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/ecu.yml). Se l’adattatore rifiuta `ATCRA688`, prova un [filtro con maschera esplicita](https://www.elmelectronics.com/wp-content/uploads/2016/07/ELM327L_Data_Sheet.pdf#page=16) tramite `ATCF688` e `ATCM7FF`. Se anche questo fallisce, rinuncia alle richieste mirate.

L’opzione **Sessione DPF estesa** aggiunge una sola richiesta `10 03` per connessione, prima dei sensori. La [sequenza pubblicata per MD1CS003](https://www.forum-peugeot.com/Forum/threads/tuto-t%C3%A9l%C3%A9codage-et-calibration-dun-nac-rcc-cirocco-cmb_num-sans-diagbox-via-arduino.121767/page-156) riporta questa inizializzazione. Il [servizio diagnostico 0x10](https://www.autosar.org/fileadmin/standards/R4.3.1/CP/AUTOSAR_SWS_DiagnosticCommunicationManager.pdf#page=90) seleziona una sessione della centralina. PitStop richiede una sessione temporanea solo se `01 0D` restituisce zero e accetta `50 03` dall’indirizzo `688`. Se la velocità è sconosciuta o diversa da zero, salta il passaggio per tutta la connessione. Una conferma riguarda la richiesta iniziale e non garantisce che la centralina mantenga la sessione o esponga tutti i sensori.

Per i parametri accetta solo una risposta positiva `62` con intestazione `688`, lunghezza prevista e lo stesso identificativo della richiesta. Ripristina ricezione automatica, intestazione `7DF` e `ATH0` prima del ciclo standard successivo. Si ferma se l’adattatore non conferma il ripristino. Dopo tre mancate letture consecutive sospende il singolo identificativo per almeno un minuto. **NO DATA** indica assenza di risposta utile. **NRC** indica una risposta diagnostica negativa. Un trattino indica un dato non disponibile o non valido.

| Richiesta UDS | Lettura | Conversione dei dati, byte più significativo per primo |
| --- | --- | --- |
| [`22 D5 26`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D526.yml) | Massa della fuliggine | 2 byte ÷ 128 in g |
| [`22 D5 4A`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D54A.yml) | Fuliggine stimata ad anello aperto | 2 byte ÷ 1024 in g/L |
| [`22 D5 4B`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D54B.yml) | Fuliggine stimata ad anello chiuso | 2 byte ÷ 1024 in g/L |
| [`22 D5 20`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D520.yml) | Pressione differenziale | 2 byte con segno in mbar |
| [`22 D5 19`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D519.yml) | Distanza dall’ultima rigenerazione | 2 byte ÷ 16 in km |
| [`22 D5 25`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D525.yml) | Distanza media delle ultime 10 rigenerazioni | 2 byte ÷ 16 in km |
| [`22 D5 2F`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D52F.yml) | Intasamento da ceneri | 2 byte × 100 ÷ 1024 in % |
| [`22 D5 21`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D521.yml) | Rigenerazione richiesta | 1 byte, 0 o 1 |
| [`22 D5 28`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D528.yml) | Rigenerazione autorizzata | 1 byte, 0 o 1 |
| [`22 D4 9C`](https://github.com/prototux/PSA-RE/blob/b4f092cdd1f8001bb20d1d11861ddaf6c6c76ef2/diag/AEE2010.ev/CMM/CMM_MD1CS003/dids/D49C.yml) | Contachilometri se manca `01 A6` | 4 byte in km |

Durante il viaggio l’app raggruppa la massa di fuliggine e la pressione con al massimo altre due misure per volta. In questo modo limita i cambi di indirizzo CAN e lascia spazio alle letture di velocità, giri e portata. Se la centralina non risponde per tre volte allo stesso parametro, PitStop aspetta almeno un minuto prima di riprovarlo.

La lista delle richieste è chiusa. PitStop non impartisce comandi di rigenerazione forzata, cancellazione guasti o modifica delle impostazioni. Il codice si trova in [Elm.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd/Elm.kt) e [Particulates.kt](../mobile/src/main/kotlin/io/github/panizzutti/pitstop/obd/Particulates.kt).

## Prova senza auto

Avvia [il simulatore](Build.md#simulate-a-wi-fi-adapter) con `python3 tools/elm_simulator.py --grandland`. Su un emulatore Android crea un veicolo di prova, attiva il profilo e scegli il collegamento Wi-Fi a `10.0.2.2` sulla porta `35000`. I dati simulati vengono registrati nel veicolo selezionato.

Per provare una centralina simulata che richiede la sessione diagnostica, riavvia il simulatore con `python3 tools/elm_simulator.py --needs-session --latency-ms 34`. Con la sola lettura diretta è previsto `NRC 31` per `22 D5 26`. Riconnettiti con **Sessione DPF estesa** attiva. Nei primi 30 secondi il veicolo di prova è fermo. Il simulatore accetta la sessione e restituisce circa 12,5 g di fuliggine e 45 mbar. Sono valori artificiali per il test del protocollo.

La prima risposta simulata per la massa è `688 05 62 D5 26 06 40`. Il valore esadecimale `0640` corrisponde a 1600, quindi a **12,50 g**. La pressione differenziale è **45 mbar**. L’ultima rigenerazione risale a **208,5 km**. In questo esempio è richiesta e autorizzata ma non in corso. Sono dati di prova, senza valore di riferimento diagnostico.

<img src="screens/filter-sim.webp" width="290" alt="Letture salvate dopo aver scollegato il simulatore ELM327">
