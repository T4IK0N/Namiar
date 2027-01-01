# Namiar

**Oszczędzające baterię udostępnianie lokalizacji dla rodziny i znajomych, na Twoim własnym serwerze.** Aplikacja na Androida w stylu Life360 z małym serwerem, który stawiasz sam. Darmowe mapy, bez reklam, bez śledzenia i bez zewnętrznej chmury.

Polski · [English](README.md)
## Funkcje

- **Mapa kręgu na żywo**: widzisz, gdzie są wszyscy, z jaką prędkością się poruszają, jak świeże są dane i ile mają baterii.
- **Kręgi z kodami zaproszeń**: tworzysz grupę, wysyłasz krótki kod (lub korzystasz z menu udostępniania) i inni dołączają w kilka sekund. Bez kont i haseł.
- **Prędkość i stan ruchu**: prędkość pochodzi bezpośrednio z układu GNSS (efekt Dopplera) i jest pokazywana jako postój / ruch / jazda.
- **Zaprojektowana pod baterię**: GPS jest wyłączony, gdy stoisz w miejscu, a aplikację budzi dopiero faktyczne oddalenie się (zobacz [Jak oszczędza baterię](#jak-oszczędza-baterię)).
- **W pełni darmowa i self-hosted**: Twój serwer, Twoja baza. Mapy pochodzą z [OpenFreeMap](https://openfreemap.org) przez [MapLibre](https://maplibre.org), bez klucza API.
- **Jasny i ciemny motyw**, interfejs po polsku.
- **Gotowa pod Kotlin Multiplatform**: wspólny protokół, klient i polityka baterii, które może wykorzystać aplikacja na iOS.

## Jak oszczędza baterię

Czas pracy na baterii to główny cel projektu. Cała polityka mieszka w jednym obiekcie niezależnym od platformy (`TrackingPolicy` w module `shared`), a serwis na Androidzie tylko tłumaczy ją na żądania lokalizacji.

| Sytuacja | Priorytet GPS | Interwał | Min. dystans |
|---|---|---|---|
| Jazda (> ok. 20 km/h) | Wysoka dokładność | 4 s | 25 m |
| Spacer | Zbalansowany pobór mocy | 10 s | 10 m |
| Wolno / postój | Zbalansowany pobór mocy | 20 s (60 s bez zgody na lokalizację w tle) | 15 m |
| **Bezruch przez 3 min** | **GPS wyłączony**, geofence 100 m | brak | brak |

Dodatkowe zabiegi:

- **Postój = zero GPS.** Po 3 minutach w promieniu 40 m aplikacja usuwa żądania lokalizacji i rejestruje geofence. Wyjście z niego ponownie budzi serwis.
- **Brak timerów.** Wysyłka jest wyzwalana wyłącznie nową lokalizacją, więc nie ma dodatkowych wybudzeń.
- **Na żywo tylko, gdy ktoś patrzy.** Serwer informuje telefon (`liveRequested`), czy ktoś ma otwartą mapę. Jeśli nikt nie patrzy, punkty są zbierane i wysyłane paczką co 30 s. Jeśli ktoś patrzy, lecą od razu przez HTTPS.
- **Widzowie łączą się tylko przy widocznym ekranie.** WebSocket otwiera się w `onStart`, a zamyka w `onStop`.
- **Filtrowanie szumu.** Odczyty z dokładnością gorszą niż 60 m są odrzucane, prędkości poniżej 1 m/s liczą się jako postój, a zmiany trybów mają histerezę, żeby nie przeskakiwały.
- **Małe ładunki.** Kompaktowe paczki JSON, jeden współdzielony klient HTTP, pingi keep-alive tylko na połączeniu na żywo.

## Architektura

```
Aplikacja Android (Kotlin, Compose)   Twój serwer (Docker Compose)
┌───────────────────────────┐         ┌──────────────────────────────────┐
│ TrackingService           │  HTTPS  │ Reverse proxy / tunel (TLS)      │
│  FusedLocationProvider    ├────────►│   └─► API Ktor                   │
│  + tryb postoju (geofence)│ paczki  │         ├─ REST: kręgi, upload   │
│ shared/ (KMP)             │         │         ├─ WebSocket: na żywo    │
│  TrackingPolicy, klient,  │◄────────┤         └─ Uwierzytelnianie JWT  │
│  bufor, uploader          │   WS    │ PostgreSQL (historia + ost. poz.)│
│ MapLibre + OpenFreeMap    │ (live)  └──────────────────────────────────┘
└───────────────────────────┘
```

### Struktura repozytorium

| Moduł | Opis |
|---|---|
| `protocol/` | Modele danych (Kotlin Multiplatform) wspólne dla aplikacji i serwera |
| `shared/` | Logika klienta w KMP: klient HTTP/WebSocket (Ktor), `TrackingPolicy`, bufor punktów, uploader |
| `androidApp/` | Aplikacja Android: interfejs Jetpack Compose, mapa MapLibre, serwis lokalizacji na pierwszym planie, odbiornik geofence |
| `server/` | Serwer Ktor z Exposed + PostgreSQL, kanał na żywo przez WebSocket, JWT |
| `docker-compose.yml` | Konfiguracja produkcyjna: PostgreSQL i API |

### Stos technologiczny

Kotlin 2.0 · Ktor 3 (serwer i klient) · kotlinx.serialization · Exposed · PostgreSQL 16 · Jetpack Compose (Material 3) · Google Play Services Location (Fused provider i Geofencing) · MapLibre Native · kafelki OpenFreeMap

## Szybki start

### 1. Uruchom serwer

Potrzebujesz serwera z Linuxem i Dockerem oraz publicznego adresu HTTPS dla API, zapewnionego przez własne reverse proxy lub tunel (np. Cloudflare Tunnel).

```bash
git clone https://github.com/T4IK0N/namiar.git
cd namiar
```

Uzupełnij `.env`:

| Zmienna | Opis |
|---|---|
| `POSTGRES_PASSWORD` | Hasło do bazy danych |
| `JWT_SECRET` | Minimum 32 znaki, wygeneruj przez `openssl rand -hex 32` |
| `RETENTION_DAYS` | Jak długo przechowywać historię lokalizacji (domyślnie i maksymalnie `7`) |

Uruchom całość:

```bash
docker compose up -d --build
curl https://namiar.example.com/health   # -> ok
```

Stos sam nie obsługuje HTTPS. Skieruj swoje reverse proxy lub tunel na API (`api:8080` w sieci Dockera). Musi przepuszczać WebSocket. Przy Cloudflare Tunnel nie trzeba otwierać portów 80 ani 443.

Limity pamięci w pliku compose utrzymują cały stos w małych rozmiarach (ok. 320 MB dla API i 256 MB dla PostgreSQL).

### 2. Zbuduj aplikację na Androida

1. Otwórz projekt w **Android Studio** (Ladybug lub nowsze, JDK 17).
2. Uruchom konfigurację `androidApp` na urządzeniu z Google Play Services (Android 8.0+).
3. Przy pierwszym uruchomieniu wpisz adres serwera (`https://…`) i swoje imię.
4. Jedna osoba tworzy krąg, pozostałe dołączają kodem zaproszenia.
5. Włącz **Udostępniaj moją lokalizację** i nadaj uprawnienia. Gdy aplikacja zapyta, wybierz *Zawsze zezwalaj*. Bez tego nie zadziała tryb postoju z geofence'em, a aplikacja będzie dalej próbkować GPS (co 60 s) zamiast go wyłączać.

### Budowanie samego serwera (bez Android SDK)

```bash
NAMIAR_SERVER_ONLY=1 ./gradlew :server:installDist
```

Dokładnie to robi obraz Dockera.

## Przegląd API

Wszystkie endpointy poza `/health` i `/v1/register` wymagają nagłówka `Authorization: Bearer <token>`.

| Metoda | Ścieżka | Opis |
|---|---|---|
| `GET` | `/health` | Sprawdzenie stanu |
| `POST` | `/v1/register` | Tworzy anonimowe konto, zwraca `userId` i JWT |
| `GET` | `/v1/circles` | Kręgi bieżącego użytkownika |
| `POST` | `/v1/circles` | Tworzy krąg |
| `POST` | `/v1/circles/join` | Dołącza do kręgu kodem zaproszenia |
| `GET` | `/v1/circles/{id}/members` | Członkowie z ostatnią znaną lokalizacją |
| `POST` | `/v1/locations` | Wysyła paczkę punktów, zwraca `liveRequested` |
| `WS` | `/v1/live` | Strumień aktualizacji lokalizacji osób, z którymi dzielisz krąg |

## Prywatność i bezpieczeństwo

- Wszystko zostaje na Twoim serwerze. Nie ma analityki, reklam ani zewnętrznych SDK poza Google Play Services (do lokalizacji) i serwerem kafelków mapy.
- Konta są anonimowe: wyświetlana nazwa i losowy identyfikator, bez adresu e-mail i numeru telefonu.
- Historia lokalizacji jest usuwana po `RETENTION_DAYS`. Tylko członkowie kręgu widzą się nawzajem.
- Ruch jest szyfrowany TLS (zapewnia je reverse proxy lub tunel). Jeśli TLS kończy się u zewnętrznego dostawcy (tak działa Cloudflare Tunnel), może on technicznie odczytać ten ruch. Lokalizacje **nie** są szyfrowane end-to-end, więc administrator serwera może je odczytać.
- Rejestracja jest domyślnie otwarta. Jeśli serwer jest publiczny, postaw go za VPN-em albo dodaj klucz rejestracji lub limit zapytań.

## Znane ograniczenia

- Bufor punktów jest w pamięci. Jeśli proces zostanie zabity bez dostępu do sieci, niewysłane punkty przepadną (w planach zapis w SQLDelight).
- Śledzenie nie wznawia się samo po restarcie telefonu (Android 14 zabrania startu serwisu lokalizacji na pierwszym planie z poziomu uruchomienia systemu). Otwórz aplikację i włącz udostępnianie ponownie.
- Wymaga Google Play Services. Telefony bez nich (np. GrapheneOS) nie są jeszcze obsługiwane.
- Nie ma jeszcze aplikacji na iOS, przygotowane są tylko wspólne moduły.

## Plan rozwoju

- [ ] Aplikacja na iOS (`CLLocationManager` ze wspólnym `TrackingPolicy`)
- [ ] Trwały bufor offline (SQLDelight)
- [ ] Miejsca oraz powiadomienia o przyjściu i wyjściu
- [ ] Widok historii tras
- [ ] Szyfrowanie end-to-end kluczem kręgu
- [ ] Klucz rejestracji i limity zapytań na serwerze
- [ ] Obsługa urządzeń bez Google Play Services (LocationManager, UnifiedPush)