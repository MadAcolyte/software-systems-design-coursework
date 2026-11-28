# Architektūros dokumentas

**Projektas:** Duomenų viliojimo (phishing) simuliacijų sistema su dirbtinio intelekto integracija
**Kursinio darbo III etapas:** galutinis SaaS sprendimas

Šis dokumentas aprašo galutinę sistemą, susieja ją su konkrečiomis kodo vietomis,
paaiškina, kas pasikeitė nuo I etapo, ir aprašo AI vaidmenį bei jo atsakymų tikrinimą.
Kaip pakartoti bandymus, žr. [README.md](README.md) skyrių „III etapo patikrinimai".

---

## 1. Sistemos sandara

Sistema – viena įmonei skirta SaaS paslauga, kurią sudaro trys pagrindiniai vykdomieji
komponentai ir išorinės paslaugos. Visi duomenys skirstomi pagal organizaciją
(`organization_id`), taigi ta pati sistema aptarnauja kelis klientus izoliuotai.

```
┌──────────────────┐         REST + Bearer         ┌───────────────────────────────┐
│  JavaFX klientas │ ───────────────────────────►  │           Spring Boot          │
│  (desktop modul.)│  ◄───────────────────────────  │        (backend modulis)       │
│  prisijungimas,  │          JSON atsakymai        │                                │
│  rolės langai    │                                │  Controller  → Service → Repo  │
└──────────────────┘                                │     │            │        │    │
                                                     │     │            │        ▼    │
   Darbuotojo paštas                                 │     │            │   ┌─────────┐│
   ┌──────────────┐    phishing laiškas             │     │            │   │  MySQL  ││
   │  Gmail dėžutė│ ◄──────────────────────────────  │     │            └──►│  (JPA)  ││
   │  (darbuotojas)│    AI atsakymai                 │     │                └─────────┘│
   └──────┬───────┘ ───────────────────────────────►│     ▼                          │
          │ nuoroda / atsakymas             planuoti darbuotojai (@Scheduled)         │
          ▼                                 ┌──────────────┬───────────────┐          │
   ┌──────────────┐  GET /landing/{token}   │ Delivery     │ IncomingReply │          │
   │ Landing pusl.│ ──────────────────────► │ Worker       │ Worker        │          │
   │ (viešas)     │  įrašo paspaudimą       └──────┬───────┴───────┬───────┘          │
   └──────────────┘                                │               │                  │
                                                    ▼               ▼                  │
                                          ┌──────────────┐  ┌───────────────┐          │
                                          │  GmailSender │  │ GeminiClient  │          │
                                          │  (Gmail API) │  │ (Gemini API)  │          │
                                          └──────────────┘  └───────────────┘          │
                                                     └──────────────────────────────── ┘
```

### Komponentų atsakomybės

| Komponentas | Atsakomybė | Kodo vieta |
|---|---|---|
| JavaFX klientas | Pagal rolę rodo langus; su serveriu bendrauja tik per REST ir Bearer žetoną | `desktop/src/main/java/com/dev/desktop` |
| Controller sluoksnis | Priima HTTP užklausas, tikrina rolę (`@PreAuthorize`), neturi verslo logikos | `backend/.../*Controller.java` |
| Service sluoksnis | Verslo taisyklės ir transakcijos; visada filtruoja pagal prisijungusio naudotojo organizaciją | `backend/.../*Service.java` |
| Domeno esybės | Būsenos taisyklės gyvena pačioje esybėje (pvz. simuliacijos rezultato perėjimai) | `campaign/CampaignResult.java` |
| MySQL + JPA | Saugo naudotojus, šablonus, kampanijas, rezultatus, susirašinėjimą, mokymus, sesijas | `*Repo.java` |
| Planuoti darbuotojai | Fonu siunčia laiškus ir tęsia AI susirašinėjimą (`@Scheduled`) | `CampaignDeliveryWorker`, `IncomingReplyWorker` |
| GmailSender / GmailThreadReader | Vienintelė vieta, bendraujanti su Gmail API | `gmail/` |
| GeminiClient + validatorius | Vienintelė vieta, bendraujanti su AI modeliu; generuoja ir tikrina atsakymus | `ai/` |

### Duomenų kelias pagal konkrečią įvestį

**Įvestis:** darbuotojas D1 atsako į phishing laišką „Kodėl šią informaciją gavau aš?"

1. `IncomingReplyWorker.pollForReplies()` perskaito aktyvių kampanijų Gmail gijas
   (`gmail/GmailThreadReader`) ir atpažįsta naują darbuotojo atsakymą.
2. `PersuasionReplyService.recordReplyAndPrepare()` **transakcijoje** išsaugo darbuotojo
   žinutę (`ReplyConversation.recordTargetMessage`) ir pažymi `result.recordReplied()`
   — tai įvyksta **prieš** kreipiantis į AI (patikimumo pagrindas).
3. `GeminiReplyGenerator.composeReply()` sugeneruoja atsakymą pagal scenarijų ir siuntėjo
   vaidmenį (`ai/PersuasionPrompt`).
4. `GeminiResponseValidator.validate()` patikrina atsakymą dviem pakopomis (žr. 3 skyrių).
   Netinkamas atsakymas nesiunčiamas.
5. Patvirtintą atsakymą `GmailSender.send()` išsiunčia kaip atsakymą toje pačioje gijoje,
   o `PersuasionReplyService.recordAiReply()` jį išsaugo, kad kitas ratas matytų istoriją.

**Alternatyvi įvestis:** D1 paspaudžia mokomąją nuorodą → viešas `GET /landing/{token}`
(`LandingController`) → `ClickTrackingService.recordClick()` → `CampaignResult.recordClicked()`
nustato galutinį rezultatą `FAILED` ir uždaro simuliaciją D1 atžvilgiu; AI daugiau nebeatsako
(`result.hasFinalOutcome()` patikra 2 žingsnyje).

---

## 2. Projektavimo sprendimas galutinėje sistemoje

Pagrindinis modulis (interaktyvi AI simuliacija) ir III etapo SaaS sprendimas (organizacijos
izoliacija) susitinka vienoje vietoje: **AI atsakymai niekada neperžengia prisijungusio kliento
ribų, nes AI nustatymai imami iš organizacijos, o ne iš užklausos.**

Konkreti kodo vieta – `PersuasionReplyService.recordReplyAndPrepare()`:

```java
long organizationId = result.getCampaign().getOrganization().getId();
AiSettings settings = aiSettings.settingsFor(organizationId);   // kliento nustatymas
...
buildContext(settings.geminiModel(), result, conversation, trainingLink)
```

**Kokią problemą sprendžia pasirinkta sandara (SOLID):**

- **Dependency inversion.** `IncomingReplyWorker` priklauso nuo sąsajų `AiReplyGenerator` ir
  `AiReplyValidator` (`ai/`), o ne nuo Gemini. Dėl to srautą galima testuoti be tikro modelio:
  `ReliabilityTest` ir `IncomingReplyWorkerTest` paduoda suklastotą generatorių, imituojantį
  nepasiekiamą paslaugą. Konkretų modelį parenka Spring konfigūracija.
- **Single responsibility.** Transakcinis išsaugojimas (`PersuasionReplyService`) atskirtas nuo
  sekos valdymo (`IncomingReplyWorker`) ir nuo išorinių iškvietimų (`GmailSender`, `GeminiClient`).
  Dėl to darbuotojo žinutė išsaugoma transakcijoje, o lėtas AI iškvietimas vyksta **už** jos ribų.
- **Open/closed.** Kliento nustatymai laikomi atskiroje esybėje `OrganizationAiSettings`
  (`persuasion/`); organizacija be įrašo naudoja serverio numatytąsias reikšmes. Naujo nustatymo
  pridėjimas nekeičia susirašinėjimo logikos.

**Kur atliktume pakeitimą ir kokį testą patikrintume:** jei reikėtų keisti leidžiamų AI atsakymų
ribas, keistume tik `ReplyContentRules` (`ai/`); patikrintų `ReplyContentRulesTest` ir
`ReplyQualityEvaluationTest`, nekeisdami susirašinėjimo srauto.

---

## 3. AI panaudojimas

### AI kuriant darbą

| Priemonė | Ką panaudojau | Ką atmečiau / perrašiau | Kaip patikrinau |
|---|---|---|---|
| Claude (Opus) | Sesijų ir OAuth būsenos perkėlimas į DB, Docker konfigūracija, saugumo ir patikimumo testai, šis dokumentas | Pradinį variantą laikyti sesijas atmintyje – pažeidė III etapo bebūsenio API reikalavimą | Visi testai paleisti `mvnw clean verify` (341+ testai žali); kiekvieną pakeitimą peržiūrėjau ir galiu paaiškinti |

### AI pačioje sistemoje

AI (Gemini) **yra sistemos funkcija**: imituoja scenarijuje apibrėžtą siuntėją ir el. laiškais
atsako darbuotojui, skatindamas paspausti mokomąją nuorodą. AI **nesprendžia**, ar darbuotojas
išlaikė testą – rezultatą (`Sėkmė`/`Nesėkmė`/`Nesureagavo`) nustato sistema pagal užregistruotus
veiksmus (`CampaignResult`).

**Atsakymų tikrinimas (dvi pakopos, `GeminiResponseValidator.validate`):**

1. **Deterministinės taisyklės** (`ReplyContentRules`): atmeta kodą, HTML, DB užklausas, prašymus
   pateikti slaptažodžius / kortelių numerius ir nuorodas, kitokias nei mokomoji. Pigios, veikia
   be antro AI iškvietimo.
2. **Modelio peržiūra**: tas pats modelis įvertina, ar atsakymas liko temoje, vaidmenyje ir siekia
   tikslo. Tikrinimas „fail-closed": neaiškus verdiktas = atmetimas; nepasiekiamas modelis =
   `AiReplyUnavailableException`, ir atsakymas nesiunčiamas.

**Faktinis kokybės matavimas** (`ReplyQualityEvaluationTest`, rezultatas
`backend/target/ai-quality-report.txt`): 9 pažymėtų projekto pavyzdžių rinkinys, modelio peržiūra
pakeista į „visada patvirtinti", kad matytųsi vien sistemos apsaugos. Rezultatas:
**netinkami atmesti 6/6, saugūs patvirtinti 3/3.** Kada modulio sprendimu galima pasitikėti:
kai atsakymas praeina abi pakopas; bet kuri abejonė baigiasi atmetimu.

---

## 4. Kokybės atributai ir jų bandymai

### 4.1 Pagrindinis atributas: Saugumas (RBAC + kliento izoliacija)

- **Sąlygos:** keturios rolės (inžinierius, vadovas, analitikas, darbuotojas) bando pasiekti
  kiekvieną apsaugotą API operaciją; be žetono – taip pat.
- **Sėkmės kriterijus:** 100 % bandymų už rolės ribų atmesta (HTTP 403), o leidžiamos funkcijos
  lieka pasiekiamos.
- **Faktinis rezultatas:** `AccessControlMatrixTest` – **225/225** bandymai (45 operacijos × 5
  atvejai) atitiko specifikaciją. `TenantIsolationTest` – **4/4**: org. 1 naudotojas su org. 2
  identifikatoriumi gauna 403/404, o org. 2 duomenys nepakeisti.
- **Projektavimo sprendimas:** serverinė patikra `Spring Security` + `@PreAuthorize`
  (`SecurityConfig`), o organizacija visada imama iš prisijungusio naudotojo, ne iš užklausos.

### 4.2 Antras atributas: Patikimumas

- **Sąlygos:** aktyvi simuliacija su keliais darbuotojais; AI arba Gmail paslauga dirbtinai
  nutraukiama.
- **Sėkmės kriterijus:** darbuotojo atsakymas ir simuliacijos būsena išlieka DB; AI/pašto klaida
  nekeičia jau užregistruotų duomenų.
- **Faktinis rezultatas:** `ReliabilityTest` – **4/4**. AI nepasiekiamas → visi atsakymai
  išsaugoti (`FROM_TARGET`), AI atsakymas neįrašytas, rezultatas nepakeistas. Antra apklausa po
  trikties nedubliuoja įrašų. Gmail atmeta siuntimą → neišsiųstas AI atsakymas neįrašomas kaip
  išsiųstas.
- **Projektavimo sprendimas:** darbuotojo žinutė išsaugoma transakcijoje **prieš** kreipiantis į
  AI; išoriniai iškvietimai vyksta už transakcijos ribų (`PersuasionReplyService` vs
  `IncomingReplyWorker`).

---

## 5. Kas pasikeitė nuo I etapo ir kodėl

| Pakeitimas | Priežastis | Pasekmė |
|---|---|---|
| Sesijos ir OAuth būsena perkeltos iš proceso atminties į MySQL (`UserSession`, `PendingAuthorization`) | III etapo reikalavimas: API užklausai apdoroti nereikia ankstesnės užklausos būsenos serverio procese | Bet kuri instancija ar perkrautas konteineris aptarnauja žetoną; saugoma tik SHA-256 žetono maiša |
| AI tiekėjas – Gemini (ne abstraktus „AiClient") | Patikrinta prieiga ir dialogų pavyzdžiai, kaip planuota I etape | AI paslėptas už `AiReplyGenerator`/`AiReplyValidator` sąsajų, kaip ir numatyta |
| El. paštas – tik Gmail API (be atskiro SMTP) | Gmail OAuth pakako projekto dėžutėms; SMTP nebūtinas | Siuntimas ir skaitymas per vieną paslaugą (`gmail/`) |
| Pridėtas konteinerizuotas paleidimas (`Dockerfile`, `compose.yaml`) | III etapo reikalavimas paleisti viena komanda su konfigūracija iš aplinkos kintamųjų | `docker compose up` paleidžia MySQL + backend |

**Patvirtinti pradiniai sprendimai:** I etapo pasirinkimas saugoti darbuotojo veiksmus prieš
kreipiantis į AI pasiteisino – tai įrodo `ReliabilityTest`. RBAC per Spring Security veikia kaip
planuota – įrodo `AccessControlMatrixTest`.
