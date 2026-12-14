# Przekazywanie trasy do nawigacji i edytorów

Stan na 2026-12-14. Aplikacja wyznacza ślad na telefonie. Do eksportu używa
wyniku widocznego w zakładce **Trasa**. Jeśli porównujesz [warianty](ALTERNATIVES.md),
najpierw wybierz właściwy wiersz pod mapą. Te same funkcje eksportu są
dostępne po wczytaniu trasy z **Zapisanych**.

## Co trafia do pliku

[GpxExporter](../app/src/main/java/pl/example/gpxgenerator/gpx/GpxExporter.kt)
zapisuje jeden ślad GPX 1.1 (`trk` z jednym `trkseg`). Start, via i meta
są osobnymi punktami `wpt`. Plik nie zawiera dodatkowej trasy `rte`, która
mogłaby zostać narysowana jako prosta między punktami. W GPX są też nazwa,
czas UTC i informacja o źródle danych OpenStreetMap.

**Zapisz trasę** tworzy prywatny wpis w aplikacji. Opcjonalny roadbook
jest sąsiednim plikiem `roadbook-v1.json`. Aby uzyskać samodzielny GPX
w wybranym folderze, rozwiń wpis w **Zapisanych** i wybierz **Zapisz kopię GPX**.
Każdy wariant trzeba zapisać osobno.

## Aplikacje Android

- **Trasa → Otwórz w aplikacji** pokazuje wykryte aplikacje z listy
  [NavAppDetector](../app/src/main/java/pl/example/gpxgenerator/routing/NavAppDetector.kt),
  m.in. OsmAnd, Beeline, DMD², Locus Map i Mapy.cz. Aplikacja przekazuje URI pliku
  przez `FileProvider` z prawem odczytu i typem `application/gpx+xml`.
  Standardowo próbuje `ACTION_VIEW`, a przy braku odbiorcy tej akcji
  w wybranej aplikacji próbuje `ACTION_SEND`.
- **Royal Enfield** i **Royal Enfield (UE)** mają osobne skróty dla pakietów
  `com.royalenfield.reprime` i `com.eu.royalenfield.reprime`. Skrót pojawia się,
  gdy w danym pakiecie Android znajdzie eksportowaną aktywność obsługującą GPX,
  do której Generator ma wymagane uprawnienia. Sprawdzamy URI z `FileProvider`
  bez tworzenia pliku. Po kliknięciu ponawiamy sprawdzenie i kierujemy plik
  do wybranej aktywności. Pierwszeństwo ma `ACTION_VIEW`. Jeśli dostępne jest
  tylko `ACTION_SEND`, używamy go od razu. Samo wykrycie odbiorcy nie gwarantuje
  importu śladu. Pozostałe skróty nadal zależą od instalacji aplikacji.
- **Udostępnij plik GPX** otwiera systemowy wybór odbiorcy. Można go użyć,
  gdy aplikacji nie ma na liście skrótów.
- **OsmAnd** jako główna aplikacja ma [osobną obsługę](../app/src/main/java/pl/example/gpxgenerator/routing/OsmAndHelper.kt).
  Jeśli wywołanie z plikiem się nie powiedzie, aplikacja próbuje otworzyć
  `osmand.api://navigate` ze startem, metą i profilem motocyklowym.
  Ten wariant awaryjny pomija via i geometrię. Aby zachować konkretny ślad
  lub pętlę, wczytaj plik GPX w aplikacji docelowej.

**Opcje → Status OsmAnd → Odśwież** sprawdza dostępność aplikacji i próbuje
nawiązać połączenie AIDL. Obliczanie trasy, porównanie wariantów i eksport
GPX działają również bez tego połączenia. Dawne rozważania o AIDL dotyczyły
[interfejsu OsmAnd](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-api/src/net/osmand/aidlapi/IOsmAndAidlInterface.aidl).

### Beeline i wskazówki skrętu

Po zainstalowaniu [Beeline](https://play.google.com/store/apps/details?id=co.beeline)
wybierz **Trasa → Otwórz w aplikacji → Beeline**. Generator przekazuje lokalny
GPX aktywnego wariantu. W Beeline ustaw profil motocyklowy i podczas importu
wybierz **Turn-by-turn**. Beeline dopasowuje ślad do swojej sieci dróg, więc
przed jazdą porównaj przebieg z oryginałem, szczególnie na drogach bocznych.
Tryb **Breadcrumb** zachowuje geometrię bez instrukcji skrętu.
[Opis trybów importu](https://support.beeline.co/en/articles/11155912-gpx-import-modes-turn-by-turn-breadcrumb-and-waypoint)
pozostawia wybór w Beeline. Skrót nie wymusza trybu ani rozpoczęcia nawigacji.

[Instrukcja Beeline](https://support.beeline.co/en/articles/10570038-importing-and-exporting-gpx-routes)
podaje limit GPX do 4 MB i długość poniżej 1500 km dla Turn-by-turn.
Podział obliczeń na etapy nadal daje jeden plik. Jeśli import z przycisku
nie działa, zapisz kopię GPX i w Beeline użyj **Plan ride → Options → Import GPX route**.

## Edytory WWW

| Wybór w zakładce Trasa | Co robi aplikacja | Co sprawdzić w przeglądarce |
| --- | --- | --- |
| **Otwórz ślad w gpx.studio** | Otwiera edytor z parametrem `files` i udostępnia GPX lokalnie na telefonie. | Sprawdź, czy widać ślad i punkty. Jeśli transfer się nie uda, skorzystaj z ręcznego importu. |
| **Ręczny import pliku → gpx.studio** | Zapisuje GPX we wskazanym miejscu i otwiera edytor. | Wybierz **Plik → Otwórz** i wskaż zapisany GPX. |
| **Ręczny import pliku → Mapy.com** | Po zapisaniu GPX otwiera [stronę importu](https://mapy.com/pl/gpx) w przeglądarce. | Zaloguj się i zaimportuj plik. W razie potrzeby wybierz **Narzędzia → Importuj GPX**. |
| **Kurviger Web**, **TomTom MyDrive**, **Calimoto Web**, **Garmin Explore** | Zapisuje plik i otwiera wybrany serwis. | Użyj funkcji importu danego serwisu. |

Przy ręcznym imporcie anulowanie wyboru miejsca zapisu zatrzymuje operację.
Otwarcie strony lub wysłanie pliku do przeglądarki nie potwierdza jeszcze
importu. Porównaj przebieg i punkty z aktywnym wariantem w aplikacji.

### Bezpośredni transfer do gpx.studio

[BrowserGpxTransfer](../app/src/main/java/pl/example/gpxgenerator/routing/BrowserGpxTransfer.kt)
wystawia pojedynczy GPX pod losowym adresem na `127.0.0.1` i oczekuje na
pobranie przez przeglądarkę na tym samym telefonie przez maksymalnie dwie
minuty. Jeśli przeglądarka zablokuje dostęp lokalny, pozostaje ręczny import.
Po powrocie do aplikacji sprawdź komunikat o ostatnim żądaniu.

### Mapy.com i R2

Otwarcie pliku w aplikacji Mapy.cz i import na stronie Mapy.com to dwie
oddzielne ścieżki. Aktywne UI nie wysyła GPX do R2. [Prototyp transferu przez
Worker](R2-AUTOMATION.md) jest wstrzymany. R2 obsługuje natomiast
[publikację paczek drogowych](../tools/road_packs/INSTRUKCJA.md).

Szczegóły implementacji zawierają [WebExportActions](../app/src/main/java/pl/example/gpxgenerator/ui/WebExportActions.kt)
i [WebNavHelper](../app/src/main/java/pl/example/gpxgenerator/routing/WebNavHelper.kt).
