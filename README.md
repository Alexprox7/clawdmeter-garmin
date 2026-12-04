# Clawdmeter per Garmin e Android

*English summary: your Claude Code usage (5-hour session and weekly limit) and a "Claude needs you" alert on a Garmin watch face (Venu Sq 2) and in a minimal OLED Android app with home/lock-screen widget. Same data source as [Clawdmeter](https://github.com/HermannBjorgvin/Clawdmeter): a small bridge on your PC reads the usage with Claude Code's own login and publishes only the numbers on a private ntfy channel. Guide below in Italian.*

Ispirato a **[Clawdmeter](https://github.com/HermannBjorgvin/Clawdmeter)** di HermannBjorgvin, il misuratore da scrivania con le animazioni di Clawd. Questo progetto porta la stessa idea al polso e sul telefono:

- **Quadrante Garmin** (Venu Sq 2): ora, data, le due barre d'uso e Clawd che saluta, lavora o salta quando Claude ti cerca.
- **App Android OLED**: sfondo nero puro, Clawd animato e le due barre. Ha un widget per la schermata home e, dove il telefono lo permette, per il blocco schermo. Quando Claude ti cerca (un permesso da approvare, una domanda…) arriva una **notifica con vibrazione**.

> Progetto non ufficiale, non affiliato ad Anthropic. **Clawd** è la mascotte di Anthropic: le sue animazioni **non sono incluse** né in questo repository né nell'app. Vengono scaricate dal repository di Clawdmeter: dallo script di compilazione del quadrante e dall'app al primo avvio (vedi [Le animazioni di Clawd](#le-animazioni-di-clawd)).

```
PC: hook di Claude Code ──> bridge/clawd_bridge.py ──> api.anthropic.com/api/oauth/usage
                                   │                  (se limitata: un messaggio minimo a Haiku,
                                   │                   come Clawdmeter)
                                   ├─> ntfy.sh/<canale>         riga di dati (solo numeri)
                                   └─> ntfy.sh/<canale>-alert   testo dell'avviso
Orologio: ogni 5 min, tramite Garmin Connect sul telefono ──> ntfy.sh/<canale>
App Android: connessione in tempo reale ──> ntfy.sh/<canale> + <canale>-alert
```

## Indice

1. [Il bridge sul PC](#1-il-bridge-sul-pc) (obbligatorio)
2. [L'app Android](#2-lapp-android)
3. [Il quadrante Garmin](#3-il-quadrante-garmin)
4. [Le animazioni di Clawd](#le-animazioni-di-clawd)
5. [Privacy](#privacy) · [Problemi frequenti](#problemi-frequenti) · [Limiti](#limiti)

---

## 1. Il bridge sul PC

Il bridge è uno script Python, senza dipendenze, che si aggancia a Claude Code tramite gli *hook*. Ogni volta che usi Claude Code:

- legge il tuo uso (al massimo ogni 5 minuti) con lo stesso accesso della CLI `claude`, come fa Clawdmeter. Se quell'accesso è scaduto, lancia `claude -p /usage` per farlo rinnovare alla CLI. Non tocca mai il token in altro modo;
- se Anthropic limita le richieste d'uso (errore 429), aspetta quanto chiede il server e nel frattempo legge gli stessi numeri dalla risposta a un messaggio minimo a Haiku ("Reply with just: ok"), lanciato senza hook, strumenti né sessione salvata. È il metodo di riserva di Clawdmeter e pesa pochissimo sul tuo limite;
- segna se Claude sta lavorando e se ti sta cercando (richiesta di permesso, domanda);
- pubblica una riga di soli numeri su un canale [ntfy.sh](https://ntfy.sh) **casuale**, creato all'installazione.

**Requisiti:** Windows, macOS o Linux, Python 3.8+, [Claude Code](https://claude.com/claude-code) installato e con l'accesso fatto (`claude`, poi `/login`), con un piano che abbia limiti d'uso (Pro/Max).

> **Importante:** il bridge legge l'accesso della **CLI** `claude`, non quello dell'app Claude desktop o del sito. Se usi Claude Code dall'app desktop, fai comunque `/login` nella CLI **con lo stesso account**. Con un account diverso o un abbonamento scaduto vedrai "--" e il motivo in `~/.clawdwatch/state.json` (vedi [Problemi frequenti](#problemi-frequenti)).

```sh
git clone https://github.com/Alexprox7/clawdmeter-garmin.git
cd clawdmeter-garmin
python bridge/clawd_bridge.py install
```

`install` copia lo script in `~/.clawdwatch/` e aggiunge gli hook a `~/.claude/settings.json`, salvando prima una copia di backup in `settings.json.clawdwatch-bak`. Il canale privato viene salvato in `~/.clawdwatch/config.json`.

| Comando | A cosa serve |
|---|---|
| `python bridge/clawd_bridge.py pair` | mostra il QR e il codice per associare l'app Android (per il QR: `pip install qrcode`) |
| `python bridge/clawd_bridge.py test-alert` | manda un avviso di prova a telefono e orologio |
| `python bridge/clawd_bridge.py topic` | stampa il canale privato |
| `python bridge/clawd_bridge.py uninstall` | toglie gli hook |
| `python bridge/clawd_bridge.py selftest` | controlli interni |

Dopo aver modificato `bridge/clawd_bridge.py`, rilancia `install`: la copia che gira davvero è quella in `~/.clawdwatch/`.

**Aggiornare:** `git pull`, poi `python bridge/clawd_bridge.py install`. Il canale privato resta lo stesso, quindi app e orologio non vanno riassociati.

## 2. L'app Android

Android 9 o successivo. Nessun account, nessuna libreria esterna: l'app riceve solo le percentuali dal canale privato.

### Installare

- **Da un file già pronto:** scarica `Clawdmeter.apk` dalla [pagina Releases](https://github.com/Alexprox7/clawdmeter-garmin/releases/latest) e aprilo sul telefono. Android chiede di consentire l'installazione da quella fonte. Per aggiornare, installa la nuova versione sopra la vecchia: associazione e impostazioni restano.
- **Compilandola tu** (serve JDK 17+ e l'Android SDK, per esempio quelli di Android Studio):
  ```sh
  cd android
  ./gradlew assembleRelease            # Windows: gradlew.bat assembleRelease
  ```
  Il file è `android/app/build/outputs/apk/release/app-release.apk`. Con il telefono collegato in debug USB: `adb install -r app/build/outputs/apk/release/app-release.apk`.

### La procedura guidata

Al primo avvio l'app ti guida in tre passi:

1. **Sul PC:** installa il bridge (sezione 1).
2. **Associa:** sul PC lancia `python bridge/clawd_bridge.py pair`. Inquadra il QR con la fotocamera del telefono e apri il link: l'app si compila da sola. In alternativa scrivi il codice `clawd-…` mostrato sotto il QR. L'app controlla che il canale risponda prima di salvarlo.
3. **Avvisi:** tocca *Attiva gli avvisi*. Android chiede il permesso per le notifiche e di escludere l'app dall'ottimizzazione della batteria: accetta entrambi, altrimenti Android chiude la connessione quando lo schermo è spento.

Per cambiare PC o canale: *Associa di nuovo*, in basso nell'app. Gli avvisi si accendono e spengono con *Avvisi: attivi/spenti*.

### Il widget

Tieni premuto sulla schermata home → *Widget* → *Clawdmeter*. Mostra Clawd, lo stato e le due barre. La barra diventa rossa dal 90%. Toccandolo si apre l'app, che si aggiorna subito.

- **Con gli avvisi attivi** il widget si aggiorna in tempo reale.
- **Senza** si aggiorna ogni 15 minuti, il minimo che Android concede.
- **Blocco schermo:** Android standard non ha più widget sul blocco schermo dalla versione 5. Il widget è dichiarato anche per il blocco schermo, quindi compare dove il produttore lo permette (per esempio alcuni Samsung, o tablet con Android 15+).

### Gli avvisi

Quando Claude Code ti chiede un permesso o ti fa una domanda, il bridge invia il testo sul canale `<canale>-alert`. L'app lo riceve subito e mostra la notifica *Claude ti cerca!* con vibrazione. Quando rispondi sul PC la notifica sparisce da sola.

Per restare in ascolto Android richiede una piccola notifica fissa ("Clawdmeter è in ascolto"). È silenziosa e si può nascondere: tienila premuta → *Impostazioni* → disattiva la categoria *Connessione in tempo reale*. Il consumo è quello di una connessione ferma, come per l'app ntfy.

## 3. Il quadrante Garmin

Testato su **Venu Sq 2**. Altri modelli vanno aggiunti in `watchface/manifest.xml` e richiedono di adattare l'impaginazione.

### Strumenti (una volta sola)

1. **Java** (JDK 17 o successivo).
2. **SDK Connect IQ:** scarica l'*SDK Manager* da [developer.garmin.com/connect-iq/sdk](https://developer.garmin.com/connect-iq/sdk/). Installa l'ultimo SDK e, nella scheda *Devices*, il **Venu Sq 2**.
3. **Chiave sviluppatore**, che firma i quadranti. Va creata una volta e **conservata**: senza la stessa chiave non puoi aggiornare un quadrante già installato. Con Git Bash (Windows) o un terminale (macOS/Linux):
   ```sh
   mkdir -p ~/.clawdwatch && cd ~/.clawdwatch
   openssl genrsa -out developer_key.pem 4096
   openssl pkcs8 -topk8 -inform PEM -outform DER -in developer_key.pem -out developer_key.der -nocrypt
   ```
   In alternativa, VS Code con l'estensione *Monkey C* di Garmin: *Monkey C: Generate a Developer Key*. Altro percorso? Imposta la variabile `CIQ_KEY`.
4. **Python 3 + Pillow** (`pip install pillow`) per convertire le animazioni.

### Compilare e installare

```sh
python tools/fetch_clawd.py      # animazioni di Clawd -> watchface/source/ClawdFrames.mc
sh watchface/build.sh            # -> watchface/bin/ClawdWatch.prg
```

**Versione lite** (Clawd sempre fermo, anche quando lavora o ti cerca: restano la cornice e la scritta arancioni):

```sh
LITE=1 sh watchface/build.sh     # stesso file, stesso quadrante: installa l'una o l'altra
```

`build.sh` trova da solo l'SDK scelto nell'SDK Manager (oppure usa `CIQ_SDK`). Ci scrive dentro il canale privato del bridge, quindi **installa prima il bridge sullo stesso PC**. Su Windows lancialo da Git Bash.

Per installare:

1. Collega l'orologio via USB e apri *GARMIN → Apps* nella sua memoria (su macOS serve [OpenMTP](https://openmtp.ganeshrvel.com/) o simili).
2. Copia `ClawdWatch.prg`.
3. **Scollega il cavo**: l'orologio installa solo dopo.
4. Tieni premuto il quadrante e scegli **Clawd Watch**.

Il telefono deve avere **Garmin Connect** ed essere collegato all'orologio: è attraverso il telefono che l'orologio scarica i dati.

Facoltativo: per provarlo nel simulatore, lancia `connectiq` (simulatore) e poi `monkeydo watchface/bin/ClawdWatch.prg venusq2`, entrambi nella cartella `bin` dell'SDK.

### Cosa mostra

| Stato | Clawd | Quando |
|---|---|---|
| Inattivo | fermo, con la mano alzata (nessuna animazione) | Claude non sta lavorando |
| Lavora | portatile, lente o granchio animati (uno diverso a ogni sguardo) | dopo un tuo prompt, finché Claude non finisce |
| Ti cerca | salta, con cornice lampeggiante e "CLAUDE TI CERCA!" | richiesta di permesso o domanda |

Clawd si anima solo quando c'è una novità: da fermo il quadrante si disegna una volta per sguardo invece di ~11 volte al secondo, e consuma meno batteria. Nella versione lite non si anima mai.

Sotto Clawd ci sono le barre **5h** (con il tempo che manca all'azzeramento) e **7g** (con giorno e ora dell'azzeramento), più il tempo dall'ultimo aggiornamento. Con lo schermo sempre acceso il quadrante mostra solo l'ora, in grigio, spostandola un po' ogni minuto per proteggere l'AMOLED.

## Le animazioni di Clawd

Clawd è un personaggio protetto da copyright di Anthropic. Il repository di Clawdmeter non ha una licenza che ne permetta la ridistribuzione, quindi qui **non sono incluse**. `tools/fetch_clawd.py`:

- le scarica da [HermannBjorgvin/Clawdmeter](https://github.com/HermannBjorgvin/Clawdmeter/tree/main/research/clawd-official), fermo a un commit preciso;
- controlla l'impronta SHA-256 di ogni file;
- le salva in `assets/clawd/` (ignorata da git);
- genera `watchface/source/ClawdFrames.mc` (ignorato da git).

L'app Android fa lo stesso da sola al primo avvio (circa 0,9 MB, stesso commit, stesse impronte) e le conserva nella sua memoria privata. Finché non le ha, mostra solo le barre.

**Usare animazioni tue sul quadrante:**

1. Metti la GIF in `assets/clawd/`.
2. In `tools/extract_clawd.py` cambia il nome del file nel dizionario `ANIMS` (es. `"CRAB": "mia.gif"`).
3. Lancia `python tools/extract_clawd.py assets/clawd watchface/source/ClawdFrames.mc` e ricompila.

**Requisiti della GIF:**

- **sfondo trasparente;**
- **pixel art:** viene campionata su 55×37 "pixel grandi", disegnati 5×5 sull'orologio;
- **colori:** al massimo 3 più il quasi-nero. Per cambiarli modifica insieme `PALETTE` in `extract_clawd.py` e `SPRITE_COLORS` in `ClawdView.mc`;
- **velocità:** 90 ms per frame;
- **peso:** pochi KB.

**Usare animazioni tue nell'app:** in `android/app/src/main/java/app/clawdmeter/Clawd.kt` cambia `URL_BASE`, i nomi dei file e le impronte SHA-256 nell'elenco `Pose`.

## Privacy

- Il login di Claude **non lascia mai il PC**: il bridge lo legge solo per chiedere l'uso ad Anthropic, come Clawdmeter.
- Su ntfy.sh, un servizio pubblico, viaggiano solo:
  - la riga di numeri (percentuali, orari di azzeramento, "lavora", "ti cerca");
  - il **testo degli avvisi** di Claude Code. Per esempio *"Claude needs your permission to use Bash"*: di solito non contiene codice, ma può nominare uno strumento o un file.
- Chi conosce il nome del canale può leggerli. Il nome è casuale (64 bit) e resta in `~/.clawdwatch/config.json`: non pubblicarlo.
- Per cambiarlo:
  1. cancella `config.json`;
  2. rilancia `install` e `pair`;
  3. ricompila il quadrante.

## Problemi frequenti

| Sintomo | Soluzione |
|---|---|
| Barre a "--" o "In attesa di Claude Code" | Usa Claude Code una volta: il bridge pubblica a ogni prompt. Poi guarda `usage_err` in `~/.clawdwatch/state.json` |
| `usage_err: no CLI login` | Lancia `claude` e fai `/login` |
| Barre a "--" con "Il PC non legge l'uso" | Il bridge non riesce a leggere l'uso: il motivo è in `usage_err` in `~/.clawdwatch/state.json` |
| `usage_err: probe: Claude Code can't use your Claude subscription…` | La CLI `claude` ha l'accesso fatto con un account il cui abbonamento non è attivo. Il bridge legge **solo** l'accesso della CLI, non quello dell'app Claude desktop: lancia `claude`, poi `/logout` e `/login` con l'account che usi davvero |
| `usage_err: HTTPError 429` | Anthropic limita le richieste d'uso: il bridge aspetta quanto chiede il server (almeno 10 minuti) e poi riprova da solo. Nel frattempo le barre di una finestra già azzerata mostrano "--" |
| L'app dice "canale ancora vuoto" | ntfy conserva i messaggi circa 12 ore: basta un prompt a Claude Code |
| Avvisi in ritardo o assenti | Notifiche consentite? App esclusa dall'ottimizzazione batteria? Su alcuni telefoni (Xiaomi, Huawei…) serve anche consentire l'avvio automatico: vedi [dontkillmyapp.com](https://dontkillmyapp.com) |
| L'orologio non si aggiorna | Garmin Connect deve essere aperto in background e il telefono connesso. L'orologio controlla ogni 5 minuti |
| `Connect IQ SDK not found` | Scegli un SDK nell'SDK Manager, oppure imposta `CIQ_SDK` sulla sua cartella |
| Il quadrante non compare | Hai scollegato il cavo? Il file deve stare in `GARMIN/Apps` |

## Limiti

- Il quadrante si aggiorna **al massimo ogni 5 minuti** (minimo Garmin per il background) e **non può vibrare**: per la vibrazione al polso usa le notifiche del telefono (l'app Clawdmeter o l'app ntfy, iscritta a `<canale>-alert`), che Garmin Connect inoltra all'orologio.
- Le animazioni sull'orologio girano per circa 10 secondi dopo che giri il polso, e solo quando Claude lavora o ti cerca.
- I quadranti installati via USB non hanno impostazioni da Garmin Connect: ogni modifica passa da ricompilare.
- L'endpoint d'uso di Claude Code non è documentato: se Anthropic lo cambia, il bridge va aggiornato (come Clawdmeter).

## Licenza

Il codice di questo repository è rilasciato con licenza MIT (vedi `LICENSE`). Clawd, le sue animazioni e i marchi Claude e Anthropic appartengono ad Anthropic e non sono coperti da questa licenza.

## Progetti gemelli

- **[Bunker OS](https://github.com/Alexprox7/bunker-os)**: quadrante retro-terminale a fosfori verdi per Garmin.
- **[Garmin Face Studio](https://github.com/Alexprox7/garmin-face-studio)**: editor visuale per creare quadranti Garmin senza scrivere codice, con un modello che ricostruisce questo quadrante.
