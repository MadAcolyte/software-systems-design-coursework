# III etapo demonstracija — curl / API

> **Reikalavimas:** *Serveris tikrina prisijungusio naudotojo teises skaityti ir keisti kliento
> duomenis. Parodote, ką leidžia skirtingos rolės ir kaip vieno kliento nustatymas keičia tik jo
> sistemos elgesį. API užklausai apdoroti nereikia ankstesnės užklausos būsenos serverio procese.
> Sistema pasileidžia konteineriuose viena README komanda ir gauna konfigūraciją iš aplinkos kintamųjų.*

Keturios savybės, kurias reikia parodyti:

| # | Savybė | Komisijos klausimas |
|---|---|---|
| ① | Autorizacija serverio pusėje (skaitymas **ir** keitimas) | Ar serveris pats tikrina, kam kas leidžiama? |
| ② | Skirtingos rolės + klientų izoliacija (multi-tenant) | Ar rolės skiriasi ir ar klientai nesimaišo? |
| ③ | Būsenos neturėjimas (stateless) | Ar serverį galima perkrauti / skaliuoti? |
| ④ | Docker + konfigūracija iš aplinkos kintamųjų | Ar paleidžiama viena komanda, be paslapčių kode? |

---

## ⚠️ Prieš pradedant — PowerShell spąstai

- `curl` PowerShell'e yra `Invoke-WebRequest` slapyvardis → naudok **`curl.exe`**.
- PowerShell sugadina JSON su kabutėmis, perduodamą į `.exe`. Todėl **POST/PUT kūną paduodame iš
  failo** (`--data "@failas.json"`), niekada ne tiesiai eilutėje. GET/DELETE (be kūno) veikia iškart.
- Visi kintamieji (`$base`, `$m1`, ...) turi būti nustatyti **tame pačiame** PowerShell lange.

Atsako kodai, kuriuos skiriame:

| Kodas | Tekstas | Reikšmė |
|-------|---------|---------|
| `401` | `Authentication required` | nėra/blogas žetonas — autentikacijos sluoksnis (prieš roles) |
| `403` | `Access denied` | prisijungęs, bet **netinkama rolė** (Spring Security `@PreAuthorize`) |
| `403` | `User must belong to...` | tinkama rolė, bet **svetima organizacija** (dalykinė logika) |

---

## 0. Paruošimas — adresas ir žetonai

```powershell
$base = "http://localhost:8080"
```
```powershell
$m1 = (Invoke-RestMethod $base/auth/login -Method Post -ContentType application/json -Body '{"email":"manager@demo-org.test","password":"Manager123!"}').accessToken
```
```powershell
$a  = (Invoke-RestMethod $base/auth/login -Method Post -ContentType application/json -Body '{"email":"analyst@demo-org.test","password":"Analyst123!"}').accessToken
```
```powershell
$e1 = (Invoke-RestMethod $base/auth/login -Method Post -ContentType application/json -Body '{"email":"engineer@demo-org.test","password":"Engineer123!"}').accessToken
```
```powershell
$m2 = (Invoke-RestMethod $base/auth/login -Method Post -ContentType application/json -Body '{"email":"manager@other-org.test","password":"Manager123!"}').accessToken
```
```powershell
$e2 = (Invoke-RestMethod $base/auth/login -Method Post -ContentType application/json -Body '{"email":"engineer@other-org.test","password":"Engineer123!"}').accessToken
```

Demo duomenys (iš `database/README.md`): organizacija **1** = `demo-org.test`, organizacija **2** =
`other-org.test`. Abi turi po vieną vadovą, analitiką, inžinierių ir darbuotoją (organizacija 1 – dar du
darbuotojus ir vieną deaktyvuotą).

---

## ① Serveris tikrina teises skaityti ir keisti

**Be žetono → `401`** (filtras atmeta prieš kontrolerį):
```powershell
curl.exe -i $base/campaigns
```

**Analitikas su žetonu skaito sąrašą → `200`** (savo kampanijos):
```powershell
curl.exe -i -H "Authorization: Bearer $a" $base/campaigns
```

**Analitikas bando SUKURTI kampaniją → `403` „Access denied"**
(`@PreAuthorize(MANAGER)` ant `POST /campaigns` — kūrimui reikia vadovo):
```powershell
Set-Content -Path body.json -Value '{"name":"x","templateId":1,"analystId":2,"targetIds":[4,5,6]}' -Encoding ascii
```
```powershell
curl.exe -i -X POST -H "Authorization: Bearer $a" -H "Content-Type: application/json" --data "@body.json" $base/campaigns
```

> **Ką tai parodo:** skaitymas ir keitimas tikrinami serverio pusėje, nepriklausomai nuo UI.
> 401 = nėra tapatybės, 403 = tapatybė yra, bet nėra teisės.

---

## ② Skirtingos rolės + kliento izoliacija

### 2a. Sukuriame kampaniją kaip org 1 vadovas (įsirašome ID)
Šablonas 1, analitikas 2, darbuotojai 4/5/6 — visi iš org 1. → `200`:
```powershell
$cid = (Invoke-RestMethod $base/campaigns -Method Post -Headers @{Authorization="Bearer $m1"} -ContentType application/json -Body '{"name":"Demo etapas","templateId":1,"analystId":2,"targetIds":[4,5,6]}').id
```

### 2b. Kliento izoliacija (multi-tenant)
**Org 1 vadovas skaito savo kampaniją → `200`:**
```powershell
curl.exe -i -H "Authorization: Bearer $m1" $base/campaigns/$cid
```
**Org 2 vadovas skaito svetimą kampaniją → `403` „User must belong to the campaign organization":**
```powershell
curl.exe -i -H "Authorization: Bearer $m2" $base/campaigns/$cid
```

> **Ką tai parodo:** organizacija = „klientas". Vienos organizacijos duomenys nematomi kitai, nors
> abu yra prisijungę vadovai. Tai daugelio nuomininkų izoliacija (`CampaignAccess`).

### 2c. Skirtingos rolės AI konfigūracijai
`config/ai` turi `@PreAuthorize(CYBERSECURITY_ENGINEER)`.

**Inžinierius SKAITO → `200`:**
```powershell
curl.exe -i -H "Authorization: Bearer $e1" $base/config/ai
```
**Vadovas (kita rolė) SKAITO → `403` „Access denied":**
```powershell
curl.exe -i -H "Authorization: Bearer $m1" $base/config/ai
```
**Analitikas KEIČIA → `403` „Access denied":**
```powershell
Set-Content -Path cfg.json -Value '{"geminiModel":"gemini-1.5-flash","maxReplies":7,"maxGenerationAttempts":3}' -Encoding ascii
```
```powershell
curl.exe -i -X PUT -H "Authorization: Bearer $a" -H "Content-Type: application/json" --data "@cfg.json" $base/config/ai
```

### 2d. Nustatymas keičia tik tos organizacijos elgesį
**Org 1 inžinierius keičia `maxReplies` → `200`:**
```powershell
curl.exe -i -X PUT -H "Authorization: Bearer $e1" -H "Content-Type: application/json" --data "@cfg.json" $base/config/ai
```
**Skaitymas patvirtina naują org 1 reikšmę (`"maxReplies":7`):**
```powershell
curl.exe -s -H "Authorization: Bearer $e1" $base/config/ai
```
**Org 2 inžinierius skaito savo nustatymus – reikšmė nepasikeitė (`"maxReplies":3`):**
```powershell
curl.exe -s -H "Authorization: Bearer $e2" $base/config/ai
```

> **Ką tai parodo:** AI nustatymai raktinami pagal `organizationId` (`AiSettingsService`), todėl org 1
> pakeitimas neliečia org 2 – tas pats veiksmas abiejose organizacijose grąžina skirtingas reikšmes.

---

## ③ Būsenos neturėjimas — sesija duomenų bazėje, ne proceso atmintyje

**Žetonas veikia → `200`:**
```powershell
curl.exe -i -H "Authorization: Bearer $e1" $base/auth/me
```
**Backend proceso perkrovimas:**
```powershell
docker compose restart backend
```
**Tas pats žetonas PO perkrovimo vis dar veikia → `200`:**
```powershell
curl.exe -i -H "Authorization: Bearer $e1" $base/auth/me
```
**Deaktyvuotas naudotojas negali prisijungti → `401`:**
```powershell
Set-Content -Path login.json -Value '{"email":"former.employee@demo-org.test","password":"Employee123!"}' -Encoding ascii
```
```powershell
curl.exe -i -X POST -H "Content-Type: application/json" --data "@login.json" $base/auth/login
```

> **Ką tai parodo:** procesas prarado visą atmintį (perkrovimas), o užklausa vis tiek veikia — nes
> sesija yra duomenų bazėje (`UserSession`), ne RAM. Tai skaliavimo ir patikimumo sąlyga.

---

## ④ Docker + konfigūracija iš aplinkos kintamųjų

**Visa sistema viena README komanda** (MySQL duomenų bazė + API):
```powershell
docker compose --env-file backend/.env up --build
```
**Patvirtinimas, kad konfigūracija ateina iš env, ne iš kodo** — laukas `geminiApiKeyConfigured`
atspindi raktą faile `backend/.env`:
```powershell
curl.exe -i -H "Authorization: Bearer $e1" $base/config/ai
```

> **Ką tai parodo:** viena komanda pakelia visumą; paslaptys (DB slaptažodžiai, Gemini/Gmail raktai)
> įterpiamos per aplinkos kintamuosius (`compose.yaml` + `backend/.env`), ne saugykloje.

---

## Eiliškumas gynimui (≈5 min)

1. **`docker compose ... up`** → ④ (tegul kyla fone).
2. **Paruošimas** (žetonai iš 0 skyriaus).
3. **①** — `GET /campaigns` be žetono (401) → su žetonu (200) → analitikas kuria (403).
4. **②** — sukurk `$cid`, org 2 vadovas → 403 cross-org; rolės ant `config/ai` (inžinierius 200 / vadovas 403).
5. **③** — `docker compose restart backend`, tas pats žetonas `/auth/me` → 200.
6. **④** — parodyk `compose.yaml` + `backend/.env`; `geminiApiKeyConfigured` iš env.
