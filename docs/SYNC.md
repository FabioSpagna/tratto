# Tratto – Sincronizzazione e formato aperto (Fase 6)

Revisione del 2026-11-28 con l'utente: la sincronizzazione passa per il **cloud personale** e i quaderni vivono lì
in un **formato aperto**, leggibile e modificabile anche fuori da Tratto (PC, altre app) e **riusabile da Tratto
stesso** senza perdere nulla. Dispositivi: tablet e telefono (anche pieghevole). Sincronizzazione automatica.

## Principi
- **I file nel cloud sono il formato di Tratto**, non un'esportazione: Tratto li scrive e li rilegge senza perdite
  (pressione, inclinazione, tempi dei punti, strumento, ordine dei livelli, posizione del testo, letture dubbie).
- **Modificabili fuori da Tratto**: il testo è Markdown, la scrittura è SVG. Un file scritto o cambiato a mano viene
  capito: ciò che Tratto non trova (dati extra) prende valori normali.
- **Offline-first**: il database locale (Room) resta la verità sul dispositivo; il cloud è il punto d'incontro.
- **Fusione a tre vie per pagina**: Tratto ricorda l'ultima versione sincronizzata di ogni file (la "base") e la
  confronta con quella locale e quella remota. Nessuna modifica si perde: i conflitti veri tengono entrambe le versioni.
- Nessun server di Tratto, nessuna analitica.

## Struttura nel cloud
```
Tratto/
  Riunione/                       ← una cartella per quaderno, col suo titolo
    notebook.json                 ← id, titolo, colore copertina, ordine e sfondo delle pagine
    page-3f2a1c9b.svg             ← scrittura a mano della pagina (SVG standard + dati Tratto)
    page-3f2a1c9b.md              ← testo della pagina (Markdown)
  Lista spesa/
    …
  .tratto/                        ← stato tecnico (dispositivi, cestino), nascosto
```
- Le pagine hanno **nomi stabili** (`page-` + 8 caratteri del loro id): riordinare non rinomina file;
  l'ordine sta in `notebook.json`.
- Rinominare un quaderno rinomina la cartella.

### `notebook.json`
```json
{ "format": 1, "id": "…uuid…", "title": "Riunione", "cover": "#2F3E5C",
  "pages": [ { "id": "…uuid…", "file": "page-3f2a1c9b", "background": "LINED", "width": 1000, "height": 1414 } ] }
```

### Pagina: SVG (scrittura)
```xml
<svg xmlns="http://www.w3.org/2000/svg" xmlns:tratto="https://tratto.app/ns/1"
     width="210mm" height="297mm" viewBox="0 0 1000 1414">
  <path id="s-…uuid…" d="M 100 200 L 103.5 201 …" fill="none" stroke="#1A1A1A" stroke-width="3"
        stroke-linecap="round" stroke-linejoin="round"
        tratto:tool="BALLPOINT" tratto:z="12" tratto:created="1764331200000" tratto:points="…base64…"/>
</svg>
```
- `d` è il tratto visibile per qualsiasi programma; `tratto:points` contiene i punti esatti (codec di
  `core:ink-codec`, base64): se c'è, vince.
- Un `<path>` o `<polyline>` senza dati Tratto (disegnato con un altro programma) diventa inchiostro con quel colore
  e spessore, pressione normale. Un tratto cancellato altrove (path rimosso) viene cancellato.
- Evidenziatore: colore con `stroke-opacity`.

### Pagina: Markdown (testo)
```markdown
<!-- tratto:box id=…uuid… x=120 y=184.5 w=640 size=24 -->
## Riunione lunedì
ore 10 in sala B

<!-- tratto:box id=…uuid… x=120 y=420 w=640 size=24 doubts=cosa%09casa%09cassa -->
portare i documenti
```
- Ogni casella di testo è preceduta da un commento invisibile con posizione e letture dubbie.
- Testo aggiunto a mano **dopo** un commento appartiene a quella casella; testo **senza** commento (file nuovo o in
  testa) diventa caselle nuove in fondo alla pagina.
- Un `.md` nuovo in una cartella di quaderno = una pagina nuova; una cartella nuova con `notebook.json` o soli `.md`
  = un quaderno nuovo.

## Fusione (per file, a tre vie)
| Base → locale | Base → remoto | Risultato |
|---|---|---|
| uguale | uguale | niente |
| cambiato | uguale | si scrive il locale |
| uguale | cambiato | si importa il remoto |
| cambiato | cambiato | **SVG**: unione dei tratti per id, cancellazioni da entrambi i lati rispettate. **MD**: per casella; se la stessa casella è cambiata da entrambi, restano tutte e due (la seconda marcata "conflitto"). **notebook.json**: campo per campo, ordine pagine unito |

La base è salvata localmente (hash + contenuto dell'ultima versione sincronizzata), mai nel cloud.

## Trasporti (dove stanno i file)
- **Synology**: accesso come DS file (API di DSM, QuickConnect o indirizzo, utente e password; codice MFA chiesto una
  sola volta, poi il dispositivo è ricordato). Niente pacchetti o porte da configurare sul NAS.
- **Google Drive**: "Accedi con Google" (permesso `drive.file`: Tratto vede solo i file che crea). Richiede una
  registrazione una tantum del progetto su Google Cloud, fatta dallo sviluppatore.
- **Altro server**: WebDAV (Nextcloud, ownCloud, altri NAS).
- La password dei server resta cifrata con una chiave dell'Android Keystore; token Google gestiti da Play services.

## Quando
Automatica: all'apertura e alla chiusura dell'app, ogni 15 minuti in uso, e poco dopo aver smesso di scrivere.
Pulsante "Sincronizza ora". Gli errori sono spiegati in parole semplici.

## Componenti
- `core:notebook-format` (Kotlin puro, test su JVM): quaderno ↔ file (`notebook.json`, SVG, Markdown), senza perdite.
- `core:sync`: confronto e fusione a tre vie, trasporti (Synology DSM, Google Drive, WebDAV), gestore automatico.
- UI in `feature:settings`: Synology · Google Drive · Altro server, stato, "Sincronizza ora", "Disconnetti".
