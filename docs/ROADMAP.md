# Tratto – Roadmap (aggiornata il 14/11/2026)

Stato: fasi 0–4 completate (canvas, quaderni, riconoscimento, ricerca/esportazione). Fase 5 avviata in anticipo
(foglio bianco/nero, conversione automatica, barra per cancellare). Ordine proposto qui sotto, dal più utile.

## Fase 5 – Rifinitura (prossima)
1. **Miniature reali in libreria**: anteprima della prima pagina come copertina (render in background, cache su disco).
2. **Tasti penna configurabili**: doppio tocco → gomma / lazo / annulla; tasto laterale tenuto → gomma / evidenziatore.
3. **Lingua del riconoscimento** nelle impostazioni (più lingue, modello scaricato con conferma) + lingua dell'app.
4. **Backup/ripristino** in un file locale scelto dall'utente (SAF), con verifica di integrità.
5. **Onboarding** breve al primo avvio (3 schermate: penna/dita, lazo/barra, conversione automatica).
6. **Icona definitiva**: 2–3 varianti in anteprima, poi integrazione (skill app-icon).
7. **Selettore colore libero** (ruota HSV + esadecimale) e **colori recenti**.
8. **Curva di pressione** (morbida/normale/dura) applicata agli input prima di Ink.

## Migliorie di esperienza ("cose più belle")
- **Selezione avanzata**: dopo il lazo, *spostare, ridimensionare, ricolorare, copiare/incollare* tratti e testo.
- **Riconoscimento più preciso**: alternative del riconoscitore mostrate come suggerimenti sul testo
  (tocco → scegli la parola giusta); dizionario personale per i termini ricorrenti.
- **Forme automatiche**: tieni la penna ferma a fine tratto → linea, freccia, rettangolo, cerchio perfetti.
- **Pagina infinita opzionale** o pagine di altri formati (A5, quadrato, lavagna orizzontale).
- **Indice del quaderno**: pannello laterale con miniature delle pagine, trascina per riordinare.
- **Segnalibri e titoli**: righe evidenziate come titolo diventano un sommario navigabile.
- **Modalità presentazione**: pagina a schermo intero, puntatore laser con la penna.
- **Tema "carta" personalizzabile**: colori del foglio (avorio, grigio, verde lavagna) oltre a bianco/nero.
- **Prestazioni su quaderni grandi**: cache bitmap per pagina e caricamento pigro dei tratti (obiettivo 200+ pagine).

## Fase 6 – Sincronizzazione (docs/SYNC.md)
Cartella cloud via SAF + WebDAV, log per dispositivo, merge deterministico; parte con la prova dei fornitori.

## Fase 7 – Voce e AI locale (docs/VOICE-NOTES.md)
Note vocali con whisper.cpp; **LLM locale opzionale** per correggere grammatica e contesto del testo convertito;
registrazione sincronizzata con la scrittura (tocca una parola → riascolta quel momento).

## Futuro
Annotazione PDF, immagini, formule, collaborazione tra dispositivi in tempo reale.
