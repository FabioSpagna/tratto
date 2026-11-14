# Progetto "Tratto" – App Android per appunti a mano con riconoscimento della scrittura

## 1. Contesto e obiettivo
Voglio un'app Android nativa, di qualità professionale, per prendere appunti a mano su tablet
con riconoscimento della scrittura. Sviluppiamo in VS Code; build e installazione da riga di
comando (Gradle + adb). Io testo fisicamente sul tablet e ti do feedback.

- Dispositivo: Lenovo Yoga Tab (serie Pro/Plus), penna attiva Lenovo Tab Pen Pro
  (pressione, inclinazione, tasti laterali). Il tablet è collegato via USB con debug USB attivo.
- Lingua di riconoscimento: italiano (poi inglese).
- Uso: appunti di studio/lavoro, schemi, evidenziazioni.
- Nome app: "Tratto" (package: it.tratto.notes – modificabile).

## 2. Stack tecnico
Verifica sempre le ultime versioni STABILI (no alpha, a meno che non sia l'unica opzione e me lo dica).
- Kotlin, Jetpack Compose, Material 3, ottimizzato per tablet (orizzontale e verticale)
- Disegno a bassa latenza: androidx.ink (Jetpack Ink) e androidx.graphics (front-buffer rendering)
- Riconoscimento: Google ML Kit Digital Ink Recognition, offline, modello "it" scaricato al primo avvio
- Persistenza: Room (SQLite) con schema esportato; tratti salvati in formato vettoriale compatto
  (x, y, pressione, inclinazione, timestamp)
- Architettura: MVVM + repository, moduli per funzionalità, Hilt, Coroutines/Flow
- Build: Gradle Kotlin DSL + version catalog (libs.versions.toml)
- Test: JUnit, Turbine per Flow, Robolectric dove utile, test strumentali per Room

## 3. Setup del progetto Claude (fallo PRIMA del codice)

### 3.1 CLAUDE.md
Esiste già un CLAUDE.md con contesto e decisioni: aggiornalo (non sostituirlo) con:
- descrizione del progetto, stack e architettura (aggiornata quando cambia);
- comandi esatti: build, test, lint, installazione, avvio, logcat;
- convenzioni: codice e commenti in inglese, testi UI in italiano in strings.xml, niente stringhe hardcoded;
- tabella dello stato delle fasi, aggiornata a ogni fine fase;
- registro delle decisioni tecniche e perché.

### 3.2 Subagenti (.claude/agents/*.md)
Ogni file ha il frontmatter con name, description (quando usarlo), tools consentiti, e un corpo con
ruolo, responsabilità, confini e formato del report finale (cosa ha fatto, file toccati, punti aperti).

- **android-architect**: struttura dei moduli, modello dati, interfacce, valutazione dei rischi.
  Solo lettura/pianificazione, non scrive codice di produzione.
- **ink-engineer**: canvas, MotionEvent della penna (pressione, inclinazione, tasti, palm rejection:
  disegna solo TOOL_TYPE_STYLUS, le dita fanno zoom/pan), rendering, latenza, gomma, lazo.
- **recognition-engineer**: ML Kit Digital Ink, gestione dei modelli lingua, conversione tratti → Ink,
  RecognitionContext/WritingArea per migliorare la precisione, indicizzazione per la ricerca.
- **data-engineer**: Room, schema, migrazioni, serializzazione dei tratti, esportazione PDF/testo, backup.
- **ui-designer**: UI Compose per tablet, toolbar penna, libreria quaderni, tema chiaro/scuro,
  accessibilità (contrasto, aree di tocco ≥ 48dp, content description).
- **qa-reviewer**: scrive i test, rivede bug, prestazioni, perdite di memoria e problemi di thread.
  Non modifica il codice di produzione: segnala con file e riga.

Regole:
- In parallelo solo ricerca, analisi e review.
- Il codice si scrive un modulo alla volta; due agenti non toccano mai gli stessi file.
- Il codice di ogni fase passa da qa-reviewer prima della mia approvazione.

### 3.3 Skill (.claude/skills/<nome>/SKILL.md)
Ogni skill ha il frontmatter con name e description chiara (quando va usata), poi istruzioni passo-passo.
Se servono script (PowerShell, perché sono su Windows), mettili nella cartella della skill.

1. **android-build**: compila (`./gradlew assembleDebug`), installa (`adb install -r`), avvia l'app
   (`adb shell am start`), legge `adb logcat` filtrato sul package e riassume errori e crash con causa probabile.
2. **device-check**: cattura uno screenshot dal tablet (`adb exec-out screencap -p > file.png`) e lo guarda
   per verificare l'interfaccia; poi genera per me una checklist breve di prove manuali con la penna
   per la funzionalità appena fatta.
3. **ink-performance**: resetta e legge `adb shell dumpsys gfxinfo <package>` dopo una sessione di scrittura,
   riporta frame lenti/jank e percentili, confronta con la misura precedente (salvata in un file del progetto)
   e suggerisce dove intervenire.
4. **mlkit-recognition**: linee guida per ML Kit nel progetto: download del modello solo con conferma,
   gestione assenza di rete, riconoscimento fuori dal main thread, uso di preContext e WritingArea,
   caching dei risultati, test con tratti registrati (fixture JSON).
5. **room-migration**: ogni modifica allo schema richiede incremento di versione, schema esportato,
   migrazione scritta e test di migrazione. Mai fallbackToDestructiveMigration.
6. **app-icon**: specifiche dell'icona adattiva (tela 108dp, zona sicura 66dp, livelli foreground,
   background e monochrome, PNG 512×512 per lo Store), come generare i Vector Drawable
   e come verificarli sul launcher.
7. **phase-complete**: checklist di fine fase in ordine:
   build pulita → test → `./gradlew lint` senza errori nuovi → review di qa-reviewer → device-check →
   ink-performance (se tocca il canvas) → aggiornamento CLAUDE.md → commit → riepilogo per me con
   cosa provare a mano. Si ferma e aspetta il mio OK.

## 4. Modo di lavorare
1. Inizia in plan mode: proponi un piano dettagliato (moduli, modello dati, rischi tecnici e come mitigarli,
   ordine di lavoro). Aspetta la mia approvazione.
2. Inizializza git subito e fai commit piccoli e descrittivi; un branch per fase, merge su main a fase approvata.
3. Lavora per fasi (sezione 5). A fine fase usa la skill phase-complete. Non andare avanti senza il mio OK.
4. Se una libreria o API non funziona come previsto sul tablet, fermati e proponimi le alternative
   con pro e contro: niente aggiramenti silenziosi.
5. Se una decisione è mia (UX, priorità, compromessi), chiedimela con opzioni chiare.
6. Dopo ogni fase, quando opportuno, esegui anche le review integrate (/code-review, /security-review).

## 5. Fasi e criteri di accettazione

**Fase 0 – Ambiente e scheletro**
Verifica JDK 17+, Android SDK, variabili ANDROID_HOME/PATH, adb e `adb devices`. Se manca qualcosa,
dimmi esattamente cosa installare e come. Crea lo scheletro (moduli, Hilt, tema, navigazione),
aggiorna CLAUDE.md, crea agenti e skill.
✔ L'app vuota compila, si installa e si avvia sul tablet.

**Fase 1 – Canvas di scrittura**
Penna sensibile alla pressione, matita (inclinazione), evidenziatore semitrasparente, gomma (tratto intero e
parziale), palette colori, spessori, annulla/ripeti illimitato per pagina, zoom e pan con due dita,
palm rejection.
✔ Scrittura fluida, nessun ritardo percepibile, il palmo non lascia segni, jank trascurabile in gfxinfo.

**Fase 2 – Quaderni e salvataggio**
Libreria quaderni (copertina, nome, colore) → pagine; sfondi a righe, quadretti, puntini, bianco;
salvataggio automatico; riordino ed eliminazione (con cestino).
✔ Chiudo e riapro e ritrovo tutto identico; un quaderno da 50+ pagine resta fluido.

**Fase 3 – Riconoscimento della scrittura**
Lazo per selezionare → "Converti in testo" (copia o inserisci come casella di testo modificabile);
indicizzazione in background delle pagine; indicatore di stato del modello lingua.
✔ Con calligrafia normale in italiano il testo è in larga parte corretto, funziona offline.

**Fase 4 – Ricerca ed esportazione**
Ricerca nelle note scritte a mano con evidenziazione del risultato nella pagina; esportazione
pagina/quaderno in PDF (vettoriale) e testo; condivisione con il menu Android.

**Fase 5 – Rifinitura**
Tasti della penna configurabili (se il sistema li passa all'app), tema scuro, backup/ripristino in file locale,
impostazioni, onboarding breve al primo avvio, icona definitiva.

**Futuro (non ora)**: annotazione PDF, immagini, sincronizzazione cloud, formule, forme automatiche.

## 6. Icona
Usa la skill app-icon. Icona adattiva in Vector Drawable:
- Stile: vedi docs/DESIGN.md (carta digitale).
- Background: colore carta pieno (#F7F5F0).
- Foreground: un unico tratto di penna blu inchiostro (#1E3A8A) a spessore variabile che forma una "t" corsiva,
  dentro la zona sicura.
- Livello monochrome (icone a tema Android 13+).
- PNG 512×512 per lo Store.
Proponimi 2–3 varianti in anteprima (SVG/PNG) prima di integrarne una.

## 7. Standard di qualità
- Nessuna operazione pesante sul main thread (I/O, riconoscimento, serializzazione).
- Rotazione schermo e app in background senza perdita di dati.
- Gestione errori visibile e comprensibile all'utente, in italiano.
- Codice leggibile, funzioni piccole, niente codice morto; test per logica di dominio, salvataggio e migrazioni.

## 8. Vincoli
- Tutto offline; nessun dato inviato a server esterni, nessuna analytics.
- Solo librerie gratuite, mantenute e con licenza compatibile.
- Non usare API deprecate se esiste un'alternativa stabile.

## Inizio
Parti dalla Fase 0: verifica l'ambiente, poi presentami il piano completo, inclusa l'impostazione di
CLAUDE.md, agenti e skill. Non scrivere codice dell'app finché non approvo il piano.
