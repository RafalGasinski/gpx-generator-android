# Tymczasowy GPX dla Mapy.com — etap testowy

**Wstrzymane decyzją użytkownika 2026-12-13.** Prototyp pozostaje w repozytorium,
ale testowy transfer i formularz konfiguracji usunięto z aktywnego UI aplikacji.
Mapy.com jest na liście stron z ręcznym importem. Poniższe kroki są zachowaną
instrukcją prototypu, nie bieżącym zadaniem wdrożenia.
Wnioski i warunki powrotu: [R2-AUTOMATION.md](../../docs/R2-AUTOMATION.md).

Worker jest gotowy do lokalnych testów i wdrożenia na Twoim koncie. Nie jest
jeszcze wdrożony. Nie ma kluczy R2 w aplikacji. Pierwszy etap korzysta z osobnych,
podpisanych kodów testerów ważnych 1–7 dni, wpisywanych w buildzie debug.
To nie jest jeszcze mechanizm rejestracji użytkowników publicznej aplikacji.

## Konfiguracja Cloudflare

1. Utwórz **prywatny** bucket `gpx-generator-transfers`, oddzielny od paczek.
   Nie włączaj publicznego `r2.dev` ani publicznej domeny tego bucketa.
2. Sprawdź `wrangler.toml`: nazwa bucketa, Workera i unikalny na koncie
   `namespace_id` ogranicznika. Domyślne `1001` zmień, jeśli jest już używane.
3. Zainstaluj/zaloguj CLI Wrangler 4.36 lub nowszy. Z katalogu projektu:

   ```sh
   npx wrangler login
   npx wrangler deploy --config tools/gpx_transfer/wrangler.toml
   npx wrangler secret put TOKEN_SIGNING_KEY --config tools/gpx_transfer/wrangler.toml
   ```

   Podaj własny silny, losowy sekret o długości minimum 32 znaków. Zachowaj go
   lokalnie w bezpiecznym miejscu. Nie jest to klucz R2, nie wpisuj go w aplikacji
   i nie wklejaj do rozmowy. Bez niego Worker odmawia obsługi (HTTP 503).
4. CLI poda adres `https://gpx-generator-transfers.<konto>.workers.dev`.
   Nie trzeba zmieniać DNS domeny bloga. Worker ma binding tylko do bucketa GPX.
5. W ustawieniach tego bucketa dodaj regułę lifecycle usuwania obiektów
   z prefiksu `transfers/` po jednym dniu, jako awaryjne sprzątanie. Nie ustawiaj
   tej reguły na bucket paczek. Cron Workera działa co 5 minut.

Ograniczenia: GPX do 5 MiB, 10 uploadów na minutę na kod testera w lokalizacji
Cloudflare (limit przybliżony), dostęp przez 10 minut. Worker kontroluje czas
odczytu niezależnie od crona. Fizyczne usunięcie następuje przy sprzątaniu,
bez gwarancji konkretnej sekundy. R2 lifecycle może działać z opóźnieniem.

## Kod dostępu testera i Android

1. W lokalnym środowisku ustaw `TOKEN_SIGNING_KEY` na ten sam sekret co w Workerze.
   Nie zapisuj go w repozytorium. Wydaj kod, np. na 24 godziny:

   ```sh
   python3 tools/gpx_transfer/issue_upload_token.py --hours 24
   ```

   Wynik to kod testera, nie sekret podpisujący. Użyj `--subject <UUID-testera>`,
   aby przy odnowieniu zachować tożsamość dla limitowania. Zmiana sekretu Workera
   unieważni wszystkie dotychczasowe kody uploadu. Linki już przesłanych plików
   zachowają własny krótki czas ważności.
2. W nowym APK debug, w wyniku trasy → Edytory WWW → **Połączenie z usługą GPX
   (test)** wpisz główny adres HTTPS Workera oraz wygenerowany kod testera.
   Nie wpisuj S3 Access Key, Secret Access Key ani `TOKEN_SIGNING_KEY`.
3. Kliknij **Otwórz ślad w Mapy.com (test)** i potwierdź przesłanie. GPX trafia
   do schowka dopiero po tej akcji. Trasa nadal jest generowana lokalnie.
4. W przeglądarce zaloguj się i zakończ import w Mapy.com. Status wysłania GPX
   nie jest potwierdzeniem importu. Worker pozwala na HEAD i ponowne GET.
5. Opcjonalnie kliknij **Usuń ostatni GPX ze schowka**, aby wcześniej odwołać
   link. Usunięcie ze schowka nie kasuje kopii zapisanej w Mapy.com.

Połączenie zapisuje się w prywatnym `noBackupFilesDir` aplikacji, poza Android
Backup. Token nie jest zaszyty w APK, nie daje uprawnień administracyjnych,
dotyczy uploadu i usuwania obiektów tego testera. Osoba posiadająca token może
wykonywać te operacje do jego wygaśnięcia. Zaszycie wspólnego tokenu w publicznym
APK nie jest planowanym rozwiązaniem. Przed publicznym wydaniem potrzebny będzie
docelowy sposób wydawania i odnawiania dostępu. Formularz konfiguracji jest debug-only.

## API i testy

- `POST /v1/transfers`, `Content-Type: application/gpx+xml`,
  `Authorization: Bearer <kod>` → `{url, expiresAt}` (czas Unix w milisekundach).
- `GET` / `HEAD /files/<losowy-UUID>.gpx` → GPX do terminu wygaśnięcia.
  URL sam jest krótkotrwałym uprawnieniem. Nie loguj go i nie włączaj cache.
- `DELETE /files/<UUID>.gpx` z kodem właściciela → usunięcie.
- Cron usuwa wygasłe obiekty, również po zamknięciu telefonu.

Worker sprawdza wielkość, UTF-8 i podstawową otoczkę GPX oraz odrzuca DTD;
nie jest pełnym walidatorem XML. Pełną walidację importu wykonuje Mapy.com.
Brak zewnętrznych bibliotek Pythona/Node do testów tej usługi:

```sh
node --test tools/gpx_transfer/test/worker.test.mjs
./gradlew :app:testDebugUnitTest --offline --max-workers=1
```

Testy używają pamięciowego R2 i odpowiedzi HTTP w interceptorze. Nie wysyłają
tras do sieci. Po wdrożeniu wymagany jest rzeczywisty test Mapy.com: zalogowany
użytkownik, logowanie po otwarciu linku, wygasły link, ręczne usunięcie i cron.
