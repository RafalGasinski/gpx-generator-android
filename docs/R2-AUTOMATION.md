# Automatyzacja publikacji paczek i tymczasowy GPX dla Mapy.com

**Decyzja 2026-12-13: automatyczna integracja Mapy.com WWW wstrzymana.**
Koszt Workera, prywatnego bucketa, autoryzacji, kodów testerów i przyszłego
nadawania dostępu jest obecnie niewspółmierny do wygody jednej funkcji.
W aplikacji Mapy.com jest wśród stron z ręcznym importem: zapis GPX i otwarcie
strony. Usunięto z aktywnego UI osobny przycisk transferu, formularz połączenia
i wcześniejsze usuwanie pliku ze schowka. Prototyp zachowano na później.
Publikator paczek R2 pozostaje działającym, osobnym rozwiązaniem.

Wnioski do ewentualnego powrotu:

- Endpoint `/fnc/v1/gpx?url=...` wymaga adresu pliku osiągalnego przez odbiorcę;
  localhost nie sprawdził się w testach użytkownika. Publiczny HTTPS nie został
  jeszcze potwierdzony rzeczywistym importem w zalogowanym Mapy.com.
- Adres usługi jest publiczny i może być ustawiony w konfiguracji aplikacji;
  wpisywanie go ręcznie nie jest potrzebą użytkownika, tylko narzędziem testowym.
- Kod testera wydaje operator, nie tester; oznacza to ręczne przekazywanie
  i odnawianie dostępu. Klucze S3 i sekret podpisujący nie mogą trafić do APK.
- Play Integrity omówiono jako kandydat do automatycznego przyznawania dostępu
  dla dystrybucji Google Play, nie jako zatwierdzony projekt. Sposób dystrybucji,
  wersje instalowane z APK, limity i obsługa błędów wymagają decyzji przed wdrożeniem.
- Wygaśnięcie linku i fizyczne usunięcie to odrębne rzeczy. Nie usuwać po pierwszym
  GET: pobranie nie potwierdza importu, możliwe są ponowienia i logowanie.
- Usługa ma dotyczyć wyłącznie jawnego eksportu GPX. Nie zmienia lokalnego
  routingu ani sposobu automatycznej publikacji paczek drogowych.

Poniżej zachowano historię i projekt prototypu. Nie jest planem bieżącego wdrożenia Mapy.com.

Analiza na 2026-12-11. **Poniżej pierwotny projekt; stan implementacji opisano tutaj.**
Dodano publikator `publish` / `update --publish`, testowy Worker i klienta Android.
Instrukcje: [publikator](../tools/road_packs/INSTRUKCJA.md) oraz
[Worker i połączenie aplikacji](../tools/gpx_transfer/README.md).
Pierwszy etap autoryzuje testerów indywidualnymi podpisanymi kodami ważnymi 1–7 dni,
wpisywanymi w debug UI; nie ma wspólnego sekretu w APK. Usuwanie wymaga kodu właściciela,
zamiast proponowanego poniżej osobnego tokenu. Upload paczek jest na razie sekwencyjny.
**Aktualizacja 2026-12-13:** automatyczny upload potwierdzono na koncie R2
z lokalnymi poświadczeniami: 2 paczki syntetyczne i 2 katalogi (łącznie 4336 B),
kontrola SHA przez S3 i publiczny URL oraz ponowienie publikacji. Użytkownik
obejrzał zestaw w panelu. Pliki pozostawiono pod
`tests/r2-smoke-20261213T133352Z-1a801861/`; produkcyjny katalog nie zmienił się.
Pełnego nowego wydania Polski jeszcze nie zbudowano/publikowano w tym teście.
Worker GPX nadal nie jest wdrożony i nie potwierdzono importu Mapy.com.
Poniższe sekcje zachowują pierwotny projekt; do wydawania używaj aktualnej instrukcji.

## 1. Budowa i publikacja paczek jednym poleceniem

W momencie pierwotnej analizy `release_local.py` miał `update`, `build`, `verify`,
bez klienta S3. Obecnie dostępne są także `publish <bundle>` i `update --publish`;
walidacja czytnikiem Androida i routing JVM pozostają przed publikacją.

Pierwotna rekomendacja została wdrożona: ten sam punkt wejścia obsługuje opcjonalne
`update --publish` i osobne `publish <bundle>`. Publikacja istniejącego zestawu
nie wymaga pobierania PBF-ów ani ponownej budowy dróg.

R2 udostępnia API zgodne z S3, obsługiwane z Pythona przez `boto3`.
Pasuje to do obecnych narzędzi lepiej niż uruchamianie oddzielnego CLI dla każdego
pliku. Zależność uploadu można wydzielić do osobnego requirements, aby zwykłe
budowanie offline jej nie wymagało.

Proponowana kolejność:

1. Sprawdź konfigurację publikacji przed kosztownym pobieraniem źródeł.
2. Dobierz snapshot, pobierz brakujące źródła, zbuduj i zweryfikuj lokalne wydanie.
3. Przeczytaj katalog z zestawu. Wysyłaj wyłącznie wymienione w nim pliki;
   nie synchronizuj całego katalogu roboczego i nie usuwaj zdalnych starych wydań.
4. Wysyłaj `releases/<id>/*.gpxroads`, początkowo najwyżej dwoma zadaniami naraz.
   Zapisuj SHA-256 w metadanych. Dla nowych kluczy użyj zapisu warunkowego
   `If-None-Match: *`, także przy zatwierdzeniu uploadu multipart.
5. Przy ponowieniu pomijaj dopiero zweryfikowane, zgodne obiekty. Inne bajty pod
   istniejącym kluczem wydania oznaczają błąd, nie zgodę na nadpisanie.
   ETag nie jest SHA-256 pliku. Sama deklaracja SHA w metadanych nie zastępuje
   porównania treści; pełna weryfikacja może strumieniowo pobrać i policzyć hash.
6. Sprawdź dostępność i zgodność całego zdalnego zestawu. Zapisz niezmienną kopię
   katalogu wydania, np. `releases/<id>/regions.json`, dla diagnostyki i rollbacku.
7. Dopiero wtedy podmień aktywny `catalog/regions.json`. Zachowaj jego poprzednią
   wersję lokalnie. Warunek `If-Match` na poprzednim ETag chroni przed nadpisaniem
   równoległej publikacji; dla pierwszego katalogu użyj `If-None-Match: *`.
8. Sprawdź katalog pod adresem używanym przez aplikację i wypisz raport.

Błąd przed krokiem 7 pozostawia aktywny katalog bez zmian; część nowych plików
może już istnieć i służyć do ponowienia. Nie jest to transakcja wielu obiektów S3.
Nie przywracaj automatycznie starego katalogu po niejednoznacznym błędzie sieci
bez ustalenia, który zapis faktycznie się zakończył.

Metadane: paczki `Cache-Control: public, max-age=31536000, immutable`, katalog
`Cache-Control: no-cache`. Przy własnej domenie sprawdzić także reguły CDN;
nadpisanie obiektu nie unieważnia samoistnie wcześniej zapisanej kopii w cache.
Nie cofać aktywnego snapshotu przypadkową publikacją archiwum. Jawny rollback
powinien być oddzielną operacją.

Konfiguracja operatora: nazwa bucketa, endpoint S3 konta, Access Key ID i Secret
Access Key tokenu R2 z Object Read & Write ograniczonym do bucketa paczek,
plus publiczny adres bazowy. Sekrety tylko w lokalnym profilu/środowisku lub
sekretach CI, nigdy w Git i APK. Nie potrzeba zmiany formatu paczek ani aplikacji.

Testy przed pierwszą publikacją: izolowany klient S3 i małe fixture'y; kolejność
publikacji, wznowienie, uszkodzenie, niezgodny istniejący obiekt, konflikt ETag,
awaria każdego etapu i brak publikacji katalogu przy niepełnym zestawie.
Potem osobny test na niewielkim zestawie w przeznaczonym do testów buckecie.

## 2. Tymczasowy hosting GPX dla Mapy.com

Kod ma już poprawną konstrukcję adresu:

```text
https://mapy.com/fnc/v1/gpx?url=<zakodowany-adres-HTTPS-pliku-GPX>
```

Obecnie `BrowserGpxTransfer` podaje adres lokalnego serwera `127.0.0.1`.
Publiczny HTTPS usuwa zależność od dostępu Mapy/przeglądarki do telefonu.
Dokumentacja potwierdza import spod zewnętrznego URL, obowiązek zalogowania
użytkownika oraz brak opłaty i klucza API dla tej funkcji URL. Nie opisuje
callbacku potwierdzającego aplikacji, że użytkownik zakończył import.

### Najpierw mały test bez zmian APK

Lokalny skrypt operatora może wysłać syntetyczny GPX do oddzielnego prywatnego
bucketa, wygenerować podpisany GET ważny np. 10 minut i wypisać link importu Mapy.
Cały podpisany URL trzeba zakodować jako jeden parametr, również jego `&` i `?`.
Po ręcznej próbie usunąć obiekt; lifecycle posprząta ewentualne pozostałości.
To sprawdzi akceptowanie podpisanych adresów przez Mapy.com. Nie potwierdzono
jeszcze tego rzeczywistym importem. Presigned GET R2 działa na domenie API S3,
nie na `r2.dev` ani własnej domenie.

### Docelowo: aplikacja → Worker → prywatny bucket

Rekomendowana osobna przestrzeń, np. bucket `gpx-generator-transfers`:

1. Użytkownik wybiera przekazanie GPX do Mapy.com; UI informuje o tymczasowym
   przesłaniu śladu. Generowanie trasy pozostaje lokalne.
2. Aplikacja wysyła GPX przez HTTPS do małego Cloudflare Workera. Worker ma
   binding R2 i zapisuje plik pod losowym, trudnym do odgadnięcia kluczem.
3. Worker zwraca URL odczytu, termin ważności i oddzielny token usunięcia.
   Adres w domenie `workers.dev` pozwala zacząć bez zmian DNS bloga.
4. Aplikacja otwiera już istniejący endpoint Mapy.com z nowym URL.
5. Worker pozwala odczytywać plik do terminu wygaśnięcia, np. przez 10 minut.
   To proponowany parametr do testów, nie ograniczenie R2 ani Mapy.com.
6. Po wygaśnięciu Worker odmawia odczytu. Harmonogram, np. co 5 minut, usuwa
   wygasłe obiekty; opcjonalny DELETE pozwala wcześniej odwołać udostępnienie.
   Lifecycle R2 z retencją np. jednego dnia stanowi dodatkowe sprzątanie awaryjne.

Nie zapisuj kluczy S3 ani administracyjnego tokenu Cloudflare w APK. Worker może
korzystać z bindingu R2 bez przekazywania kluczy S3 klientowi. Autoryzację uploadu
trzeba dobrać jako osobny element wdrożenia; stały wspólny sekret w APK nie jest
ochroną produkcyjną. Ogranicz rozmiar i liczbę uploadów, waliduj GPX, pozwalaj
usuwać tylko własny obiekt i nie traktuj CORS ani nagłówka Origin jako autoryzacji.

Bucket transferów powinien pozostać prywatny, bez równoległego publicznego
`r2.dev`: inaczej da się ominąć kontrolę czasu Workera. Odczyt GET/HEAD nie może
wymagać nagłówka autoryzacji naszej aplikacji — odbiorcą jest Mapy.com. Losowy
URL jest czasowym uprawnieniem do konkretnego pliku; nie powinien trafiać do logów.
Jeśli odczyt będzie wykonywany z JS, dopuścić wymagane originy w CORS.

Nie kasuj pliku po pierwszym GET: może to być próba pobrania, ponowienie albo
etap przed logowaniem użytkownika. Sam GET potwierdza dostarczenie bajtów,
nie udany import. Ścisłe wygaśnięcie dostępu i fizyczne usunięcie to dwa różne
zdarzenia. Lifecycle nie gwarantuje usuwania co do minuty; Cloudflare podaje
typowe usuwanie do 24 godzin od wygaśnięcia. Cron również nie daje twardego SLA.
Nie opieraj sprzątania na działającej aplikacji Android ani na długim timerze
w pojedynczym żądaniu Workera. Dla transferów użyj `Cache-Control: no-store`
i omijaj cache CDN. Usunięcie naszej kopii nie usuwa śladu zapisanego w Mapy.com.

Testy: realny import HTTPS w zalogowanej przeglądarce, logowanie po otwarciu
linku, GET/HEAD/powtórzenia, wygasły link, anulowanie, brak możliwości odczytu
bezpośrednio z bucketa, odrzucenie dużego pliku i sprzątanie po zamknięciu aplikacji.

## Koszty i kolejność prac

R2 Standard ma darmowy limit 10 GB-miesiąc, 1 mln operacji klasy A i 10 mln klasy B
miesięcznie, bez opłaty za egress. Workers Free obejmuje 100 tys. żądań dziennie,
z własnym limitem CPU. Limity są współdzielone w ramach odpowiedniej usługi konta,
nie przyznawane na każdy bucket. Mała skala paczek i krótkich transferów może
zmieścić się w darmowych limitach; nie jest to gwarancja bezpłatności każdego ruchu.
Nie wybieraj Infrequent Access dla krótkotrwałych GPX.

Proponowana kolejność wdrażania: publikator istniejącego wydania → połączenie
z `update` → mały test R2–Mapy → Worker i integracja APK → ewentualny harmonogram CI.
Sama analiza niczego nie publikuje ani nie konfiguruje na koncie.

## Źródła

- [R2 i boto3](https://developers.cloudflare.com/r2/examples/aws/boto3/).
- [Warunkowe zapisy S3](https://developers.cloudflare.com/r2/api/s3/conditional-operations/).
- [Spójność R2 i cache](https://developers.cloudflare.com/r2/reference/consistency/).
- [Tokeny R2](https://developers.cloudflare.com/r2/api/tokens/).
- [Import GPX w Mapy.com](https://developer.mapy.com/further-uses-of-mapycz/mapy-cz-url/).
- [Ogłoszenie funkcji GPX i jej warunki](https://developer.mapy.com/open-gpx-files-from-your-app-directly-in-mapy-com/).
- [Podpisane URL](https://developers.cloudflare.com/r2/api/s3/presigned-urls/).
- [Worker i binding R2](https://developers.cloudflare.com/r2/api/workers/workers-api-reference/).
- [Harmonogram Workera](https://developers.cloudflare.com/workers/configuration/cron-triggers/).
- [Lifecycle](https://developers.cloudflare.com/r2/buckets/object-lifecycles/).
- [Cennik R2](https://developers.cloudflare.com/r2/pricing/) i [Workers](https://developers.cloudflare.com/workers/platform/pricing/).
