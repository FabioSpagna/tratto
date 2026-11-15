# Tratto – Linee guida di stile

Riferimento unico per l'aspetto dell'app. Ogni schermata e componente deve rispettarlo;
le eccezioni vanno decise con l'utente e annotate in fondo.

## Principio
Estetica **"carta digitale"**, ispirata ai tablet e-paper tipo reMarkable: minimale, silenziosa,
la pagina al centro e l'interfaccia che sparisce. A differenza dell'e-paper, **l'inchiostro è a
colori** e la **pressione/inclinazione della penna** controllano il tratto per scrivere e disegnare.

> Ispirazione di stile, non copia: niente loghi, icone, font o asset di reMarkable.

Regola d'oro: **l'interfaccia è monocromatica, il colore appartiene solo all'inchiostro**
(e alle copertine dei quaderni).

## Colori dell'interfaccia
| Token | Chiaro | Scuro ("carta notte") | Uso |
|---|---|---|---|
| `paper` | `#F7F5F0` | `#1C1B19` | Sfondo app e pagine |
| `paperAlt` | `#EFECE5` | `#262522` | Pannelli, toolbar, schede |
| `ink` | `#1A1A1A` | `#ECE9E2` | Testo, icone, bordi principali |
| `inkMuted` | `#6B6862` | `#A29E96` | Testo secondario, icone inattive |
| `hairline` | `#D9D5CC` | `#3A3833` | Bordi sottili (1dp), divisori, righe pagina |
| `accent` | `#1E3A8A` | `#8FA8E8` | Solo selezione, focus, stato attivo: con parsimonia |
| `danger` | `#9B2C2C` | `#E59A9A` | Eliminazioni |

- Niente sfumature, niente ombre/elevazione Material: separazione con hairline da 1dp o con il cambio `paper`/`paperAlt`.
- Niente colori dinamici (Material You): il tema è sempre questo.
- In modalità scura, i colori dell'inchiostro **restano quelli salvati**; la pagina scura è solo una vista
  (l'esportazione PDF è sempre su carta chiara).

## Tipografia
- **Titoli** (nome quaderno, intestazioni): serif, es. *Source Serif 4* o *Noto Serif*.
- **Interfaccia**: sans, es. *Inter* o *Noto Sans*.
- Font **inclusi nell'app** (licenza OFL), non scaricati: l'app è offline.
- Pochi pesi (Regular, Medium); niente maiuscolo forzato sui pulsanti.

## Icone e forme
- Icone a **linea sottile** (1.5px su 24dp), angoli leggermente arrotondati, monocromatiche (`ink` / `inkMuted`).
- Stato attivo = icona su piccolo riquadro `ink` con icona `paper` (inversione), non colore.
- Raggi piccoli (4–8dp), niente FAB grandi o "pillole" colorate.
- Aree di tocco sempre ≥ 48dp anche se l'icona è piccola.

## Animazioni
- Minime e brevi: dissolvenze 100–150ms, nessun rimbalzo o effetto elastico.
- Il canvas non anima mai il tratto: deve comparire subito sotto la punta.

## Layout

### Editor (schermata principale)
- Pagina a **tutto schermo**, scorrimento verticale continuo di pagine A4 (vedi CLAUDE.md).
- **Toolbar verticale sottile** sul bordo sinistro (spostabile a destra per i mancini nelle impostazioni):
  strumenti, colore corrente, spessore, annulla/ripeti, lazo, gomma.
- La toolbar si **riduce a un pulsante** in un angolo con un tocco; in modalità ridotta resta solo la pagina.
- Pannelli (colori, spessori, tipo di pagina) si aprono **accanto alla toolbar** come riquadri `paperAlt`
  con hairline, non come bottom sheet a tutta larghezza.
- In alto, barra minimale e semitrasparente: indietro, nome quaderno, numero pagina, menu.

### Libreria
- Griglia di **miniature reali** della prima pagina (o copertina a colore pieno) con titolo serif sotto
  e data in `inkMuted`.
- Cartelle e quaderni con lo stesso stile; ordinamento e vista elenco/griglia in alto a destra.
- Nessun elemento decorativo: lo spazio vuoto è parte del design.

### Sfondi pagina
Bianco, righe, quadretti (5mm), puntini, righe per scrittura musicale opzionale in futuro.
Linee in `hairline`, molto leggere, mai in competizione con l'inchiostro.

## Strumenti di scrittura (con pressione)
Basati **solo sui pennelli stabili** di `androidx.ink` (`StockBrushes`): nessuna API sperimentale
(decisione utente, vedi "Eccezioni decise"). Se un comportamento non è ottenibile con l'API stabile,
l'ink-engineer si ferma e propone alternative.

| Strumento | Pennello stabile | Pressione | Note |
|---|---|---|---|
| Fineliner | `marker`, spessore sottile | nessuna (spessore costante) | Scrittura pulita, preferita per il riconoscimento |
| Penna a sfera | `pressurePen` | su spessore | Default per gli appunti |
| Pennarello | `marker`, spessore largo | nessuna | Bordi pieni |
| Evidenziatore | `highlighter` | nessuna | Semitrasparente, disegnato **sotto** l'inchiostro |
| Gomma | – | – | Tratto intero o parziale; il tasto gomma della penna, se presente, la attiva |

**Rinviati** finché l'API dei pennelli personalizzati non diventa stabile: pennello (pressione forte + inclinazione),
matita (pressione su opacità, inclinazione su larghezza), calligrafica (angolo della punta).
Pressione e inclinazione vengono comunque **sempre salvate** con ogni punto, così questi strumenti potranno anche
ri-disegnare i tratti esistenti quando arriveranno.

- **Curva di pressione** regolabile nelle impostazioni (morbida / normale / dura) con anteprima: applicata alla
  pressione in ingresso prima di passarla a Ink (nessuna API sperimentale); il database conserva la pressione grezza.
- **Spessori**: 5 preset per strumento + regolazione fine.
- Ogni strumento ricorda il proprio ultimo colore e spessore.

## Palette dell'inchiostro
Palette curata di default, scelta per essere leggibile sia su carta chiara sia su carta notte:

| Nome | Colore |
|---|---|
| Nero | `#1A1A1A` |
| Grigio grafite | `#5F5E5A` |
| Blu | `#1F4FB5` |
| Rosso | `#C2362F` |
| Verde | `#2E7D4F` |
| Arancio | `#D9822B` |
| Viola | `#6B3FA0` |
| Marrone | `#7A4B2A` |

Evidenziatori (opacità ~35%): giallo `#F5D90A`, verde `#7BE07B`, rosa `#F58FB8`, azzurro `#7CC7F2`.

- Più un selettore libero (ruota HSV + esadecimale) e **colori recenti** (ultimi 6).
- In modalità scura il nero viene mostrato come `ink` chiaro solo a video, così resta leggibile.

## Icona dell'app
Coerente con lo stile carta: sfondo `paper` (`#F7F5F0`) pieno, un unico tratto di penna a spessore
variabile che forma una "t" corsiva in blu inchiostro `#1E3A8A`. Livello monochrome con la sola sagoma.
Dettagli tecnici nella skill `app-icon`.

## Eccezioni decise
| Data | Eccezione | Motivo |
|---|---|---|
| 2026-11-14 | Strumenti limitati ai pennelli stabili di androidx.ink 1.0.0 (fineliner, sfera, pennarello, evidenziatore); pennello, matita e calligrafica rinviati | I pennelli personalizzati sono `@ExperimentalInkCustomBrushApi` in 1.0.0 e anche in 1.1.0-alpha11; l'utente preferisce zero API sperimentali |
| 2026-11-15 | Toolbar orizzontale nella barra in alto (non più verticale a sinistra); le pagine partono sotto la barra; i pannelli si aprono sotto il loro pulsante | Richiesta dell'utente: penne e menu in alto, il primo foglio non deve finire sotto la barra |
| 2026-11-15 | Icone delle penne a colori, stilizzate con volume (lato chiaro/lato in ombra), disegnate nel colore dell'inchiostro; stato attivo = riquadro chiaro + barretta `ink`. Gomma, lazo e azioni restano a linea monocromatica | Richiesta dell'utente: icone troppo spente, "siamo a colori" |
| 2026-11-15 | Testo digitato in markdown (titoli, grassetto, corsivo, elenchi) mostrato già formattato; titolo solo se la scrittura è molto più grande del solito, grassetto con pressione più forte del solito | Richiesta dell'utente: dimensione in base al contesto, non a ogni variazione della scrittura |
