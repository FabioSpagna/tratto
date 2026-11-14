# Tratto – Note vocali con trascrizione locale (Fase 7)

Decisione utente (2026-11-14): **Whisper locale** (whisper.cpp, licenza MIT) dentro l'app. L'audio non lascia mai il tablet.
Hardware di riferimento: Lenovo TB710FU, Snapdragon 8 Gen 3 (SM8650), 8 GB RAM, Android 16.

## Funzioni
- **Registrare una nota vocale** nella pagina: un elemento ancorato a una posizione, con icona a linea (DESIGN.md),
  durata e pulsante play.
- **Trascrizione locale** in testo italiano (poi inglese). Il testo si può copiare o inserire come casella di testo
  modificabile, come per la scrittura a mano.
- **Ricerca**: il testo trascritto finisce nello stesso indice FTS delle note scritte a mano (Fase 4).
- **Opzionale (da confermare)**: registrazione **durante la scrittura**, con collegamento tra audio e tratti. I tratti hanno già
  il timestamp, quindi toccando una parola si salta al momento dell'audio, e durante la riproduzione si evidenziano i tratti
  scritti in quel momento.

## Tecnica
- Registrazione: `MediaRecorder`, AAC/Opus mono 16–32 kHz in un file dell'app; foreground service di tipo `microphone`
  mentre si registra; permesso `RECORD_AUDIO` richiesto solo al primo uso, con spiegazione in italiano.
- Trascrizione: whisper.cpp compilato con **NDK + CMake** in `core:transcription`, con un bridge JNI minimale.
  L'audio viene ricampionato a 16 kHz PCM.
- Modello: Whisper multilingue quantizzato (indicativamente *base* ~60–150 MB oppure *small* ~200–500 MB, da misurare sul
  tablet tra velocità e precisione). Si **scarica una sola volta con conferma** (stesso schema del modello ML Kit) e ha la
  **verifica SHA-256**. Si può eliminare dalle impostazioni.
- Esecuzione: WorkManager in lavoro lungo con notifica di avanzamento, mai sul main thread, annullabile. I segmenti con
  timestamp si salvano nel database.
- Interfaccia `SpeechTranscriber` (come `HandwritingRecognizer`), così il motore si può sostituire.

## Modello dati (Fase 7, via skill room-migration)
- `VoiceNoteEntity`: id UUID v7, pageId, posizione, durata, `audioBlobSha256` (file locale; blob sincronizzabile in Fase 6),
  stato trascrizione, HLC/tombstone come le altre entità.
- `TranscriptSegmentEntity`: voiceNoteId, startMs, endMs, testo.

## Rischi
| Rischio | Mitigazione |
|---|---|
| Build nativa (NDK/CMake) più complessa | Modulo isolato. Build verificata su Windows con la skill android-build. ABI solo `arm64-v8a` |
| Tempo di trascrizione/batteria | Misura di base vs small sul tablet. Trascrizione in background, annullabile, avviata dall'utente o automatica in carica (da decidere) |
| Dimensione del modello | Download opzionale con conferma, dimensione mostrata prima, eliminabile |
| Download da Hugging Face (rete) | Unico accesso di rete per la voce, solo su conferma. Il file si verifica con SHA-256 |
