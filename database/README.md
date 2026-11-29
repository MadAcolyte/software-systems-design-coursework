# Duomenų bazė su demonstraciniais duomenimis

`phishing_simulation.sql` sukuria `phishing_simulation` duomenų bazę (MySQL 8), visas lenteles
ir užpildo jas demonstraciniais duomenimis. **Skriptas ištrina esamas lenteles** – visi duomenys
prarandami.

## Paleidimas

### Automatiškai su Docker Compose

`compose.yaml` prijungia šį skriptą prie MySQL `/docker-entrypoint-initdb.d`, todėl jis paleidžiamas
pats, kai MySQL kuria **naują** duomenų tomą (pirmas `docker compose up`). Vėlesni paleidimai
duomenis išsaugo. Norint grąžinti demonstracinius duomenis, tomą reikia ištrinti:

```powershell
docker compose down -v
```

```powershell
docker compose --env-file backend/.env up --build
```

### Rankiniu būdu į veikiančią Docker bazę

Komandas leiskite iš repozitorijos šaknies:

```powershell
docker compose cp database/phishing_simulation.sql mysql:/tmp/seed.sql
```

```powershell
docker compose exec mysql sh -c 'mysql -u"$MYSQL_USER" -p"$MYSQL_PASSWORD" --default-character-set=utf8mb4 < /tmp/seed.sql'
```

Vietiniame MySQL:

```powershell
mysql -u root -p --default-character-set=utf8mb4 -e "source database/phishing_simulation.sql"
```

(Nenaudokite `Get-Content ... | mysql` – Windows PowerShell 5.1 sugadina lietuviškas raides.)

Po importo backend'ą paleiskite iš naujo (seni prisijungimo seansai ištrinti).

## Prisijungimo duomenys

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

Kiekviena organizacija turi po vieną kiekvienos rolės naudotoją, todėl tą patį veiksmą galima palyginti
abiejose organizacijose ir parodyti, kad vienos organizacijos naudotojai nemato kitos duomenų.

## Kiti duomenys

- **Phishing šablonai** (sukūrė inžinierius): „Drive storage almost full“ (EASY),
  „IT: password expires today“ (MEDIUM), „Supplier: updated bank details on invoice“ (HARD) ir
  vienas archyvuotas („Parcel delivery failed“). Visi turi `{{link}}` vietą sekimo nuorodai.
- **Mokymai** (sukūrė ir priskyrė analitikas): 2 mokymai, 4 priskyrimai darbuotojams (vienas
  užbaigtas ir įvertintas, vienas su perskaityta medžiaga, du nepradėti).
- Kampanijų, Gmail ryšių ir AI nustatymų nėra – juos sukurkite per programą.

## Pastabos

- `.test` el. pašto adresai neegzistuoja. Norėdami kampanijos laiškus gauti iš tikrųjų, darbuotojų
  el. paštą pakeiskite į realius adresus (per programą arba `UPDATE users SET email = ...`).
- Slaptažodžiai saugomi PBKDF2-HMAC-SHA256 maišomis (600 000 iteracijų) – tuo pačiu formatu,
  kurį rašo backend'o `PasswordHasher`.
- Schema sutampa su ta, kurią sugeneruoja Hibernate, todėl backend'as jos nekeičia.
