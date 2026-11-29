# Duomenų viliojimo (phishing) simuliacijų sistema su dirbtiniu intelektu

Keliems klientams (organizacijoms) skirta SaaS sistema, kuri tikrina darbuotojų kibernetinio saugumo
sąmoningumą: siunčia mokomuosius phishing laiškus, o darbuotojui atsakius, dirbtinis intelektas (Gemini)
tęsia susirašinėjimą tariamo siuntėjo vardu. Sistema registruoja darbuotojo veiksmus (atsakymas,
nuorodos paspaudimas, pranešimas apie laišką) ir nustato rezultatą.

Sudėtis: Spring Boot serveris (`backend/`), JavaFX darbalaukio programa (`desktop/`), Android programėlė
analitikui ir darbuotojui (`android/`), MySQL duomenų bazė.

Architektūros dokumentas: [ARCHITECTURE.md](ARCHITECTURE.md). I etapo projektavimo dokumentas:
[docs/1-etapo-dokumentacija.md](docs/1-etapo-dokumentacija.md).

## Reikalingi įrankiai

| Įrankis | Versija | Kam reikia |
| --- | --- | --- |
| Docker Desktop (su Docker Compose v2) | 4.x | Serverio ir MySQL paleidimui konteineriuose |
| JDK | 21 (nustatytas `JAVA_HOME`) | Darbalaukio programai ir testams |
| Maven | nereikia diegti – naudojamas `mvnw.cmd` | Surinkimui ir testams |
| Android Studio su emuliatoriumi | neprivaloma | Tik Android programėlei (`android/`) |

Pirmą kartą surenkant reikia interneto ryšio (Docker atvaizdams ir Maven priklausomybėms atsisiųsti).
Testams duomenų bazės serverio nereikia – jie naudoja H2 atminties DB.

## Paruošimas (vieną kartą)

1. Nukopijuokite konfigūracijos pavyzdį:

   ```powershell
   Copy-Item backend/.env.example backend/.env
   ```

2. Faile `backend/.env` įrašykite savo reikšmes (tikri raktai į saugyklą nekeliami – `.env` yra `.gitignore`):

   | Kintamasis | Reikšmė |
   | --- | --- |
   | `GMAIL_CLIENT_ID`, `GMAIL_CLIENT_SECRET` | Google Cloud Console → *APIs & Services* → *Credentials* → OAuth kliento ID („Web application“). Įjunkite Gmail API ir leidžiamu peradresavimo adresu įrašykite `http://localhost:8080/gmail/oauth/callback`. |
   | `GMAIL_TOKEN_ENCRYPTION_KEY` | Atsitiktinis 32 baitų raktas Base64 formatu (juo šifruojami Gmail žetonai DB). Sugeneruokite komanda žemiau. |
   | `GEMINI_API_KEY` | Google AI Studio API raktas. Be jo sistema veikia, bet AI į darbuotojų atsakymus neatsako. |
   | `DB_USERNAME`, `DB_PASSWORD` | Paleidžiant per Docker nenaudojami – galima palikti tuščius. |

   Šifravimo rakto generavimas:

   ```powershell
   [Convert]::ToBase64String((1..32 | ForEach-Object { Get-Random -Maximum 256 }) -as [byte[]])
   ```

   Kiti kintamieji (`GEMINI_MODEL`, `PERSUASION_MAX_REPLIES`, `APP_BASE_URL` ir kt.) neprivalomi – jų
   numatytosios reikšmės aprašytos `backend/.env.example`.

## Paleidimas

### Serveris ir duomenų bazė (viena komanda)

Iš saugyklos šakninio katalogo:

```powershell
docker compose --env-file backend/.env up --build
```

Komanda surenka serverio atvaizdą, paleidžia MySQL, palaukia, kol ji pasiruoš, ir paleidžia serverį adresu
`http://localhost:8080`. Visa konfigūracija perduodama aplinkos kintamaisiais iš `backend/.env`
(žr. [compose.yaml](compose.yaml)). Naujai duomenų bazei automatiškai įkeliami demonstraciniai duomenys
([database/README.md](database/README.md)).

Sustabdyti – `Ctrl+C`. Grąžinti pradinius demonstracinius duomenis (ištrina visus DB duomenis):

```powershell
docker compose down -v
```

### Darbalaukio programa

Kai serveris veikia, kitame terminale:

```powershell
.\mvnw.cmd -pl desktop javafx:run
```

Atsidaro prisijungimo langas; prisijungus rodomi naudotojo rolei skirti langai.

### Android programėlė (analitikui ir darbuotojui)

Reikia Android Studio ir Android emuliatoriaus.

1. Android Studio → **Open** → pasirinkite aplanką [android/](android/). Android Studio pats sukurs
   `android/local.properties` su Android SDK keliu.
2. Kai serveris veikia, paleiskite emuliatorių ir spauskite **Run 'app'**.
3. Prisijunkite analitiku arba darbuotoju (žr. prisijungimo duomenis žemiau).

Programėlė jungiasi prie `http://10.0.2.2:8080` – emuliatoriuje tai kompiuterio `localhost`
(`android/app/src/main/java/com/example/kursinio_android_app/Utils.java`).

## Prisijungimo duomenys (demonstraciniai)

| Organizacija | Rolė | El. paštas | Slaptažodis |
|---|---|---|---|
| 1 | Kibernetinio saugumo vadovas (`CYBERSECURITY_MANAGER`) | `manager@demo-org.test` | `Manager123!` |
| 1 | Kibernetinio saugumo analitikas (`CYBERSECURITY_ANALYST`) | `analyst@demo-org.test` | `Analyst123!` |
| 1 | Kibernetinio saugumo inžinierius (`CYBERSECURITY_ENGINEER`) | `engineer@demo-org.test` | `Engineer123!` |
| 1 | Darbuotojas (`EMPLOYEE`) | `employee1@demo-org.test` | `Employee123!` |
| 1 | Darbuotojas (`EMPLOYEE`) | `employee2@demo-org.test` | `Employee123!` |
| 1 | Darbuotojas (`EMPLOYEE`) | `employee3@demo-org.test` | `Employee123!` |
| 1 | Darbuotojas, **deaktyvuotas** (prisijungti negali) | `former.employee@demo-org.test` | `Employee123!` |
| 2 | Kibernetinio saugumo vadovas (`CYBERSECURITY_MANAGER`) | `manager@other-org.test` | `Manager123!` |
| 2 | Kibernetinio saugumo analitikas (`CYBERSECURITY_ANALYST`) | `analyst@other-org.test` | `Analyst123!` |
| 2 | Kibernetinio saugumo inžinierius (`CYBERSECURITY_ENGINEER`) | `engineer@other-org.test` | `Engineer123!` |
| 2 | Darbuotojas (`EMPLOYEE`) | `employee@other-org.test` | `Employee123!` |

`.test` adresai neegzistuoja – norėdami tikrai gauti phishing laiškus, darbuotojų el. paštą pakeiskite į
realų adresą (per inžinieriaus langą „Users“).

## Demonstracijos žingsniai

1. Paleiskite serverį ir darbalaukio programą (žr. „Paleidimas“).
2. Prisijunkite kaip **inžinierius** ir lange „Configuration“ prijunkite siuntėjo Gmail dėžutę.
3. Prisijunkite kaip **vadovas** ir sukurkite kampaniją: pasirinkite šabloną, analitiką ir darbuotojus.
4. Prisijunkite kaip **analitikas**, paleiskite kampaniją ir išsiųskite laiškus.
5. Darbuotojo pašte atsakykite į laišką – per ~30 s AI atsako toje pačioje gijoje.
6. Paspauskite laiške esančią nuorodą – atsidaro mokomasis puslapis, rezultatas tampa „Nesėkmė“.
7. Analitiko lange peržiūrėkite rezultatus.

Prieigos teisių, klientų izoliacijos, kliento nustatymų ir bebūsenio API patikrinimas per API (curl
komandos): [docs/demo-etapas3.md](docs/demo-etapas3.md).

## Testai

```powershell
.\mvnw.cmd clean verify
```

Paleidžiami:

- 4 pagrindinio modulio ir izoliacijos testai: įprastas atvejis, konfliktinis atvejis, klaidos atvejis
  ir klientų duomenų izoliacija;
- pagrindinio kokybės atributo (saugumo) testas `AccessControlMatrixTest` – 225 prieigos patikros;
- antro kokybės atributo (patikimumo) testas `ReliabilityTest` – 3 patikros, kad sutrikus AI ar Gmail
  darbuotojų atsakymai ir simuliacijos būsena išlieka duomenų bazėje.

Tik vieno atributo bandymas:

```powershell
.\mvnw.cmd -pl backend test "-Dtest=AccessControlMatrixTest"
```

```powershell
.\mvnw.cmd -pl backend test "-Dtest=ReliabilityTest"
```

Iš viso 232 patikros; visos turi praeiti. Testų aprašymas – [ARCHITECTURE.md](ARCHITECTURE.md).

Realaus AI modelio atsakymų vertinimas: [docs/ai-quality-evaluation.md](docs/ai-quality-evaluation.md).
