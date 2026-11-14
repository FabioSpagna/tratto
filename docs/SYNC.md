# Tratto – Sincronizzazione (Fase 6)

Decisione utente (2026-11-14): **un solo motore di sync su file**, con due canali di trasporto:
1. **Cartella** scelta con il selettore di Android (Storage Access Framework, `ACTION_OPEN_DOCUMENT_TREE`).
   Usa le app già installate come fornitori: Google Drive, OneDrive, Dropbox, Synology Drive e altri.
2. **WebDAV** diretto: Synology NAS (pacchetto WebDAV Server), Nextcloud/ownCloud, pCloud, Koofr, Box, altri NAS.

Niente SDK proprietari, niente account sviluppatore o registrazioni OAuth, nessun server nostro.
L'app resta **offline-first**: tutto funziona senza rete, e la sync è opzionale e configurata dall'utente.

## Principi
- **Non si sincronizza il file SQLite**: con copie concorrenti si corromperebbe. Si sincronizzano **record** (quaderni,
  pagine, tratti, caselle di testo, note vocali) e **blob** (audio).
- **Ogni dispositivo scrive solo i propri file** sul remoto: log di modifiche append-only. Così non ci sono mai
  conflitti di scrittura sul cloud, anche su storage "stupidi" senza lock (cartelle cloud, WebDAV).
- **Merge deterministico** in locale:
  - i **tratti sono immutabili**: si aggiungono o si cancellano, mai modificati. La gomma parziale = cancella
    il tratto + aggiunge i pezzi rimasti. Le pagine si fondono quindi per unione, senza conflitti;
  - i metadati (titolo, colore, ordine, sfondo, testo delle caselle) usano **last-writer-wins per campo**, con
    orologio logico ibrido (HLC) + id dispositivo per spareggiare;
  - le cancellazioni sono **tombstone** (`deletedAt`), eliminate fisicamente solo dopo che tutti i dispositivi noti
    le hanno viste.

## Layout sul remoto
```
Tratto/
  sync.json                      # versione formato, id libreria
  devices/<deviceId>/
    device.json                  # nome dispositivo, ultimo HLC
    log/<seq>.trlog              # batch di modifiche (protobuf/CBOR compresso), append-only
    snapshot/<seq>.trsnap        # compattazione periodica dei propri log
  blobs/<sha256>                 # audio e allegati, indirizzati per contenuto
```
Formato binario versionato. I tratti usano lo stesso codec di `core:ink-codec`.

## Requisiti sul modello dati (già dalla Fase 2)
Valgono **subito** per evitare migrazioni pesanti dopo:
- id **UUID v7** (stringa o 2×Long) per ogni entità sincronizzabile, mai autoincrement;
- `createdAt`, `updatedAt` come **HLC** (Long), `deletedAt` nullable (tombstone, già previsto per il cestino);
- `deviceId` del dispositivo, generato al primo avvio;
- tabella **outbox** (`change_log`): ogni scrittura dei repository registra la modifica nella **stessa transazione**;
- tratti immutabili (nessun UPDATE sui tratti: solo INSERT e soft delete).

## Componenti
- `core:sync`: motore (outbox → log remoti, lettura dei log altrui, merge, compattazione), interfaccia
  `SyncTransport { list(prefix); read(path); write(path, bytes); delete(path) }`.
- Implementazioni: `SafFolderTransport` (DocumentFile / DocumentsContract), `WebDavTransport` (OkHttp, PROPFIND/PUT/GET).
- WorkManager: sync periodica + dopo le modifiche (debounce), vincoli di rete; opzione "solo Wi-Fi".
- UI in `feature:settings`: scelta destinazione, stato ultima sync, errori in italiano, "Sincronizza ora".

## Rischi e mitigazioni
| Rischio | Mitigazione |
|---|---|
| Fornitori SAF lenti o limitati (Google Drive solo online, Dropbox/Synology Drive possono non permettere la selezione di una cartella in scrittura) | **Spike all'inizio della Fase 6**: prova di ogni fornitore sul tablet (elenco, lettura, scrittura, file grandi). Se un fornitore non funziona: ti propongo alternative (WebDAV, API nativa solo per quel fornitore) con pro e contro |
| Dati su cloud di terzi | **Cifratura end-to-end opzionale** con passphrase (da decidere con l'utente in Fase 6) |
| Credenziali WebDAV | Cifrate con chiave nell'Android Keystore, mai in chiaro; solo HTTPS (HTTP solo in rete locale, con avviso) |
| Divergenza dopo bug di merge | Merge puro e deterministico in Kotlin, coperto da test (proprietà: commutativo, idempotente) |

## Aperto (decisioni utente in Fase 6)
- Cifratura end-to-end sì/no, e se obbligatoria.
- Sync automatica o solo manuale come default; solo Wi-Fi di default.
