# Guida TV aperta: studio di fattibilità e piano operativo

## Stato della versione 0.4.0

La guida XMLTV è disponibile per 69 paesi e territori, raggruppati per continente. L’Italia resta il paese predefinito e conserva le fonti dirette RaiPlay e Mediaset e i link LIVE verificati. Ogni paese ha una cache, preferiti e filtri propri. All’avvio l’app apre la Griglia.

## Stato della versione 0.3.0

Promemoria singoli e per serie, scheda con campanella, preferenze di notifica e ripristino dopo il riavvio sono implementati. Le serie includono le repliche con lo stesso titolo e canale. I promemoria singoli mantengono l’orario scelto. Resta da gestire lo spostamento di una trasmissione.

## Stato della versione 0.2.0

Prima serata, ricerca locale e Rivedi per RaiPlay e Mediaset Infinity sono implementati. La ricerca esclude i canali e i gruppi nascosti. Prima serata segue i filtri di visibilità e il fuso orario del dispositivo. Restano da sviluppare i promemoria e la fonte diretta Sky.

## Stato della versione 0.1.0

La candidata al rilascio include le fasi 0–3, la griglia, le dirette e le guide RaiPlay e Mediaset. I filtri consentono di nascondere singoli canali e limitare la griglia ai preferiti. Si può aggiornare la guida dalla barra superiore o trascinando verso il basso in In onda e Canali.

Prima della pubblicazione restano la verifica offline e dei filtri, la firma con la chiave di distribuzione e la prova degli aggiornamenti GitHub. Le sezioni successive descrivono il piano originale.

Stato: pianificazione, nessun codice. Le fonti sono state verificate con richieste reali il 13 dicembre 2026.

## 1. Obiettivo

Un'app Android con la guida TV dei canali italiani, estendibile ai paesi europei, che:

- mostra cosa va in onda adesso e dopo sui canali preferiti;
- mostra il palinsesto di ogni canale giorno per giorno;
- mostra i dettagli di un programma: trama, episodio, genere, immagine, orario, repliche;
- usa solo fonti gratuite, senza account né chiavi API;
- segue lo stesso stile tecnico di SkyHere (vedi §5).

Nome provvisorio: **TvHere** (`it.tvhere.app`). Repository: `tvhere`. Si possono cambiare entrambi prima della prima release.

## 2. Il problema delle fonti

In Italia non esiste un EPG pubblico con licenza aperta. Rai, Mediaset, La7, Warner Bros. Discovery e Sky pubblicano i propri palinsesti sui loro siti, ciascuno nel proprio formato. I dati DVB-EIT trasmessi via etere sono leggibili solo con un sintonizzatore, quindi non da un telefono qualsiasi.

Le fonti utilizzabili sono di due tipi: aggregatori XMLTV di terze parti e endpoint JSON delle emittenti.

### 2.1 Fonti verificate

| Fonte | Contenuto | Formato | Esito della prova | Note |
| --- | --- | --- | --- | --- |
| **epgshare01** `epg_ripper_IT1.xml.gz` | 196 canali italiani: Rai, Mediaset, La7, WBD (Nove, DMAX, Real Time…), Sky, DAZN, Eurosport, all-news, kids | XMLTV gzip, 1,7 MB | 200, 20 276 programmi, finestra di circa 5 giorni (dal 12 al 17 dicembre) | Terza parte senza SLA né licenza dichiarata. Include titolo, descrizione, categorie, immagine, `S16 E2`, anno |
| **epgshare01**: altri paesi | DE1, FR1, ES1, UK1, AT1, CH1, NL1, BE2, PT1, PL1, GR1, HR1, SE1, NO1, DK1, FI1, CZ1, SK1, HU1, RO1, BG1, RS1, IE1, MT1, CY1, LU1… | XMLTV gzip | Indice letto | Lo stesso parser copre tutta l'Europa |
| **RaiPlay** `raiplay.it/palinsesto/app/{canale}/{gg-mm-aaaa}.json` | Tutti i canali Rai, un file per canale e giorno | JSON, circa 55 KB al giorno | 200 | Ricco: descrizione, stagione, immagini, durata, `weblink` per rivedere su RaiPlay, `has_video` |
| **Sky Guida TV** `apid.sky.it/gtv/v1/events?from&to&channels&env=DTH` | Canali Sky e molti canali in chiaro | JSON paginato | 200 | Genere e sottogenere, stagione ed episodio, immagini, numero canale Sky, loghi chiari e scuri |
| **Mediaset** `api-ott-prod-fe.mediaset.net/…/allListingFeedEpg` | Canali Mediaset | JSON | 200, ma risposta vuota con i parametri provati | Da indagare. epgshare01 copre comunque Mediaset |
| **La7** | La7, La7 Cinema | Pagina HTML | Redirect | Scraping fragile. Si usa epgshare01 |
| **iptv-org/epg** (GitHub) | Grabber open source (Node.js) per centinaia di siti, inclusi molti italiani | Genera XMLTV | Elenco `guides.json` letto | Non pubblica più guide già pronte: va eseguito in proprio |
| TVmaze `schedule?country=IT` | — | JSON | Vuoto per l'Italia | Scartata |

### 2.2 Aspetti legali

I palinsesti sono protetti da diritto d'autore e dal diritto *sui generis* sulle banche dati delle emittenti. Per un'app personale e open source, gratuita e senza pubblicità, il rischio è basso ma non nullo. Per contenerlo:

- l'app scarica i dati direttamente sul telefono, senza un nostro server che li ripubblichi;
- nessun dato di palinsesto finisce nel repository o nell'APK. Sono ammessi solo l'elenco dei canali e la mappatura degli ID;
- la schermata Informazioni cita le fonti e i marchi appartengono ai rispettivi titolari;
- i loghi dei canali si caricano dalle fonti al momento della visualizzazione e non si includono nell'APK.

## 3. Architettura dei dati proposta

### Opzione A: solo client (consigliata per iniziare)

1. Il telefono scarica l'XMLTV del paese scelto, che per l'Italia è IT1. Usa una GET condizionale (`If-Modified-Since`/`ETag`) al massimo ogni 6 ore, oppure su richiesta.
2. Il file viene letto in streaming con `XmlPullParser` di Android, senza librerie.
3. I programmi finiscono in SQLite (`android.database.sqlite`, senza Room). Tabelle: `channel`, `programme`, `favorite`, `reminder`. Indici su `(channel_id, start)` e su `start`. Circa 20 000 righe per l'Italia: l'import richiede qualche secondo in background.
4. Si eliminano i programmi più vecchi di 1 giorno.
5. **Arricchimento facoltativo**: quando si apre il dettaglio di un programma Rai, l'app legge il JSON RaiPlay per avere immagine, link per rivedere e descrizione completa. Per i canali Sky usa allo stesso modo Sky Guida TV.

Pro: nessun server e nessun costo. È lo stesso schema di SkyHere, dove il telefono parla direttamente con le fonti.
Contro: dipende da epgshare01. In caso di guasto si ripiega su provider diretti (vedi §7).

### Opzione B: aggregatore sul Raspberry Pi (fase successiva, facoltativa)

Il Pi che già pubblica gli eventi INGV esegue ogni notte i grabber `iptv-org/epg` per i siti italiani, normalizza e unisce le fonti, poi produce file JSON compatti per giorno. Questa opzione dà più controllo: ID canale stabili, deduplicazione e numeri LCN corretti. Il prezzo è la manutenzione e il fatto che si ripubblicano dati altrui da un endpoint pubblico. Va valutata solo se l'opzione A si rivela instabile.

### Modello canali

Un asset `channels-it.json` incluso nell'app definisce l'elenco canonico:

```json
{ "id": "rai1", "name": "Rai 1", "lcn": 1, "groups": ["dtt", "rai"],
  "sources": { "xmltv": ["Rai1.it", "Rai.1.HD..101.it"], "raiplay": "rai-1", "sky": 0 } }
```

- I numeri LCN del digitale terrestre ordinano i canali: 1 Rai 1, 2 Rai 2, 3 Rai 3, 4 Rete 4, 5 Canale 5, 6 Italia 1, 7 La7, 8 TV8, 9 Nove, e così via. L'elenco completo va verificato sulla numerazione LCN vigente.
- Gruppi e pacchetti: Digitale terrestre, Sky, DAZN, Tivùsat, Canali esteri.
- epgshare01 duplica alcuni canali con ID diversi, ad esempio `Rai1.it` e `Rai.1.HD..101.it`. La mappatura sceglie la fonte con più dati e tiene le altre come riserva.
- Per gli altri paesi l'app parte dalla lista `<channel>` dell'XMLTV, senza LCN e in ordine alfabetico. In seguito si possono aggiungere asset `channels-de.json` e simili.

## 4. Funzioni

### MVP (0.1)

- **In onda**: per ogni canale preferito, il programma attuale con barra di avanzamento e il programma successivo. È la scheda iniziale.
- **Palinsesto del canale**: scelta del giorno (ieri, oggi e i 4 giorni successivi), lista oraria che scorre da sola fino al programma in corso, che resta evidenziato.
- **Dettaglio programma**: titolo, titolo dell'episodio, stagione ed episodio, orario e durata, genere, anno, paese, descrizione, immagine. Pulsanti per condividere, aggiungere al calendario (Intent `ACTION_INSERT`, senza permessi) e cercare altre messe in onda.
- **Gestione canali**: preferiti, riordino, canali nascosti, filtro per pacchetto.
- Temi Chiaro, Scuro e Sistema. Lingue inglese e italiano. Aggiornamento tirando verso il basso. Aggiornamenti dell'app da GitHub Releases.

### 0.2

- **Prima serata**: tutti i canali in un colpo d'occhio dalle 20:30 alle 23:30, con filtri Film, Serie, Sport, Intrattenimento, Bambini. È l'uso più tipico in Italia.
- **Promemoria**: notifica N minuti prima (5, 10, 15). Usa allarmi esatti, come gli avvisi ISS di SkyHere, e si ripianifica dopo il riavvio. Opzione "ogni episodio" per le serie, che riconosce titolo e canale.
- **Ricerca** testuale su tutti i programmi dei prossimi giorni, con risultati raggruppati per titolo.
- **Rivedi**: per i programmi Rai già andati in onda, link al `weblink` di RaiPlay. Per gli altri, ricerca sulla piattaforma dell'emittente.

### 0.3

- **Griglia EPG** classica: canali in verticale, tempo in orizzontale, linea dell'ora attuale e scorrimento sincronizzato. È una View personalizzata, come i grafici orari di SkyHere.
- **Europa**: impostazione Paese, che carica l'XMLTV corrispondente. Si possono combinare più paesi, ad esempio Italia più Svizzera per chi vive al confine.
- **Sport**: evidenzia le dirette, come Serie A su DAZN e Sky e Formula 1. Filtro "solo dirette" quando la fonte lo indica.

### Idee successive

- Widget "In onda ora" sui preferiti.
- Diretta streaming legale: link alle dirette di RaiPlay, Mediaset Infinity e La7 per il canale scelto.
- Valutazione dei film tramite TMDB, che richiede una chiave gratuita. Va fatta solo se si accetta di gestire una chiave.
- Avviso "il tuo programma è stato spostato" quando un promemoria non corrisponde più al palinsesto aggiornato.
- Visualizzazione dei canali regionali (TGR, emittenti locali) in base alla posizione.

## 5. Stile tecnico (come SkyHere)

- Java 17, Android Gradle Plugin 8.7.3, `compileSdk 35`, `minSdk 26`, Groovy `build.gradle`.
- **Nessuna dipendenza AndroidX né Kotlin**: solo framework Android, `HttpURLConnection` (riusando lo schema `net/HttpText` e `net/Background`) e `org.json`. Firebase non serve.
- Layout XML più helper Java per le View (`ui/…`). Font Roboto incluso. Risorse `values`, `values-it`, `values-night`.
- Build Debug con `applicationIdSuffix '.debug'`, accanto alla release. Versione `x.y.z+<git sha>` come in SkyHere.
- Aggiornamenti tramite GitHub Releases (`update/GitHubUpdates`) e APK firmato `TvHere.apk`.
- Test JVM con fixture reali ridotte in `app/src/test/resources`. Per `XmlPullParser` serve kxml2, già usato in SkyHere.
- README in inglese con lo stesso schema: Download, Feedback, Screenshots, Features, Notifications, Data sources, Build and run.

### Struttura dei package

```
it/tvhere/app/
  MainActivity, SettingsActivity, TvTheme, TvLanguage
  net/        HttpText, Background
  epg/        Channel, Programme, ChannelCatalog (asset + mapping), EpgDatabase (SQLite),
              EpgRefresh (orchestrazione e cache), NowNext
  sources/    XmltvSource (epgshare01), RaiPlaySource, SkyGuideSource, SourceRegistry
  dashboard/  NowTab, ChannelTab, PrimeTimeTab, SearchTab, ProgrammeDialog
  views/      ProgressBarView, EpgGridView (0.3)
  notifications/ ReminderAlarms, ReminderReceiver
  ui/         Formats, Views, Fonts, DisplayPreferences
  update/     GitHubUpdates
```

## 6. Piano operativo

| Fase | Contenuto | Uscita |
| --- | --- | --- |
| 0 | Scheletro Gradle copiato da SkyHere senza Firebase. Tema, lingue, MainActivity a schede, GitHubUpdates, icona | App che si avvia, CI locale con `./gradlew test` |
| 1 | `XmltvSource` con parser in streaming, fixture IT1 ridotta, gestione dei fusi (`+0000` e `+0100` nello stesso file), `EpgDatabase`, import e pulizia | Test verdi su parser e fusi |
| 2 | `channels-it.json` con i circa 60 canali principali (DTT più Sky più DAZN) e la mappatura degli ID, `ChannelCatalog` | Elenco canali ordinato per LCN |
| 3 | Schede In onda, Palinsesto e Dettaglio, preferiti e riordino | **0.1.0**, prima release firmata |
| 4 | Prima serata, ricerca, promemoria, arricchimento RaiPlay e Sky | **0.2.0** |
| 5 | Griglia EPG, selezione del paese europeo, sport | **0.3.0** |
| 6 | Widget, opzione B sul Pi se necessaria | 0.4+ |

### Test da prevedere

- Parser XMLTV: programmi senza `stop`, categorie multiple, `episode-num` nei formati `onscreen` e `xmltv_ns`, caratteri speciali.
- Normalizzazione: sovrapposizioni e buchi tra programmi consecutivi, duplicati da fonti diverse.
- Calcolo di "in onda" e "successivo" vicino a mezzanotte e nei cambi d'ora (ultima domenica di marzo e di ottobre).
- Parser RaiPlay (`hour` e `duration` locali) e Sky (UTC).
- Pianificazione dei promemoria e loro ripristino dopo il riavvio.

## 7. Rischi e mitigazioni

| Rischio | Probabilità | Mitigazione |
| --- | --- | --- |
| epgshare01 chiude o cambia gli URL | Media | `SourceRegistry` con fonti dirette (Rai e Sky coprono la maggior parte dei canali) e URL della fonte configurabile nelle impostazioni avanzate. Come ultima risorsa, l'opzione B |
| ID dei canali che cambiano nell'XMLTV | Alta | Mappatura con più alias, avviso in debug per i canali senza dati, test sulla fixture |
| Endpoint Rai o Sky modificati | Media | Usati solo per l'arricchimento: se falliscono, l'app continua a funzionare |
| Dati incompleti per i canali minori | Alta | Si mostra "Palinsesto non disponibile" invece di un canale vuoto |
| Diffida di un'emittente | Bassa | Nessuna ripubblicazione, rimozione della fonte con un aggiornamento |
| Download pesante su rete mobile | Bassa | 1,7 MB compressi ogni 6 ore al massimo. Opzione "solo Wi-Fi" |

## 8. Verdetto

**Fattibile.** Per l'Italia la copertura è buona già con una sola fonte (epgshare01 IT1: 196 canali, 5 giorni, descrizioni e immagini). Rai e Sky offrono JSON diretti e ricchi da usare come arricchimento e riserva. L'Europa è coperta dallo stesso formato XMLTV per quasi tutti i paesi. Il punto debole è la mancanza di una fonte ufficiale e aperta: l'architettura deve quindi isolare le fonti dietro un'interfaccia comune e degradare senza errori bloccanti.
