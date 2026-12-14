# GPX Generator Android

Aplikacja dla motocyklistów, którzy chcą jechać bocznymi drogami. Wyznacza
trasę na telefonie, omija autostrady i drogi ekspresowe, a wynik zapisuje jako
ślad GPX. Możesz porównać do trzech wariantów i przygotować roadbook
ze schematami skrzyżowań. OsmAnd jest opcjonalny.

## Pierwsza trasa

1. W **Planerze** ustaw start i metę. Wpisz nazwę miejsca, podaj współrzędne
   lub ustaw pinezki na mapie. Aby zacząć z bieżącej pozycji, wybierz
   **Użyj mojej lokalizacji**. Możesz też wybrać **Pętlę**, kierunek i dystans
   od 10 do 200 km.
2. W **Mapach** wybierz **Online** (dane z Overpass i pamięci podręcznej)
   lub **Offline**. Przed jazdą offline pobierz regiony albo użyj opcji
   **Dobierz dane do aktualnej trasy** i zatwierdź pobranie brakujących paczek.
3. Wróć do **Planera**. Ustaw preferencje dotyczące szutru i granic. Jeśli
   chcesz instrukcje, zaznacz **Generuj również roadbook** przed wyznaczeniem.
   Wybierz **Wygeneruj trasę po drogach** lub **Wygeneruj pętlę**.
4. W zakładce **Trasa** porównaj warianty, otwórz roadbook, zapisz trasę
   lub przekaż wybrany ślad do nawigacji.

Paczki drogowe pozwalają obliczyć trasę bez sieci. Podkład mapy i część
wyszukiwań miejsc mogą nadal potrzebować internetu. Brakujące dane drogowe
w trybie offline wymagają jawnego pobrania. Aktualizacje znajdziesz
w **Mapy → Offline**.

## Co wybrać w planerze

| Cel | Ustawienie |
| --- | --- |
| Odwiedzić konkretne miejsca | Dodaj do pięciu punktów via i ustaw ich kolejność. |
| Zmniejszyć zapotrzebowanie na pamięć | Na trasie otwartej wybierz **Etapami**. Bez via aplikacja dobierze podział. Jeśli wskażesz via, możesz też włączyć **Dziel też długie odcinki automatycznie**. Każdy etap ma osobny graf, a wynikiem jest jeden ciągły ślad. |
| Wrócić do startu | Wybierz **Pętlę**. Aplikacja sama dobierze punkty pomocnicze. Zadany dystans jest orientacyjny. |
| Pozostać w kraju startu | Pozostaw wyłączone przekraczanie granic. Po włączeniu obsługiwane są Polska, Niemcy, Czechy, Słowacja i Litwa w granicach dostępnych danych. |

## Jak porównać warianty

Po wyznaczeniu trasy lub pętli wybierz **Trasa → Znajdź alternatywy**.
A pozostaje pierwotną trasą. Aplikacja może zaproponować B i C, jeśli znajdzie
wystarczająco różne drogi. Dotknij wiersza pod mapą, żeby zmienić aktywny
wariant. Różnice dystansu są liczone względem A. Zapis, roadbook, udostępnianie
i eksport dotyczą tylko aktywnego wariantu.

Wyszukiwanie ponownie odczytuje dane. W trybie online może to oznaczać
kolejne pobranie. Anulowanie lub błąd zachowują A. Opcja jest dostępna
dla świeżo wyznaczonej trasy, także etapowej, bez ostrzeżenia o pamięci.
Wszystkie warianty zachowują ręczne via. Automatyczne łączenia etapów
są wspólne dla A, B i C. Nie pojawiają się jako postoje w GPX ani roadbooku.
Po wczytaniu zapisanego śladu trzeba najpierw ponownie wyznaczyć trasę.
[Szczegóły wyszukiwania i ograniczenia](docs/ALTERNATIVES.md).

## Roadbook i zapisane trasy

- **Trasa → Otwórz roadbook** pokazuje siatkę instrukcji. Dotknij kratki,
  żeby ją powiększyć. Dotknięcie schematu lub prawej strzałki przechodzi
  dalej. Lewa strzałka cofa o jedną instrukcję.
- **Trasa → Zapisz trasę** zapisuje wybrany ślad i jego roadbook, jeśli powstał.
  Aby zachować kilka wariantów, zapisz każdy osobno przed zmianą parametrów.
- W **Zapisanych** rozwiń wpis przez **Pokaż mapę**. Możesz wczytać trasę
  z powrotem do zakładki **Trasa** bez obliczeń. Jeśli masz już wynik,
  aplikacja poprosi o potwierdzenie podmiany.
- **Zapisz kopię GPX** pozwala wybrać folder poza prywatnym katalogiem aplikacji.
  Kopia zawiera ślad i punkty. Roadbook jest przechowywany osobno w aplikacji.
- W **Opcjach** zmienisz motyw, sprawdzisz status OsmAnd i wyczyścisz
  pamięć podręczną dróg. Pomiary czasu i pamięci znajdziesz w zakładce
  **Trasa → Pokaż diagnostykę trasy** po wyznaczeniu.

## Budowanie i testy

Projekt korzysta z Kotlin, Jetpack Compose i Material 3. Wymaga Android SDK 35,
a minimalny poziom API aplikacji to 26. Kod jest kompilowany dla JVM 17.
[Konfiguracja demona Gradle](gradle/gradle-daemon-jvm.properties) wskazuje
JetBrains JVM 25.

Po przygotowaniu SDK i zależności uruchom testy i zbuduj APK z katalogu głównego projektu.

```sh
./gradlew :app:testDebugUnitTest --offline --max-workers=1
./gradlew :app:assembleDebug --offline --max-workers=1
```

Przy pierwszym uruchomieniu może być konieczne pominięcie `--offline`, aby
Gradle pobrał zależności. Zwykłe testy JVM nie wymagają telefonu ani paczek
produkcyjnych. APK powstaje w `app/build/outputs/apk/debug/app-debug.apk`.

## Dokumentacja

- [Integracje z nawigacją i edytorami WWW](docs/INTEGRATION_NOTES.md)
- [Granice i Schengen](docs/BORDERS.md) oraz [plan optymalizacji RAM](docs/PLAN-RAM.md)
- [Testy i scenariusze manualne](docs/TESTING.md)
- [Architektura i zasady pracy](AGENTS.md) oraz [historia decyzji i pomiarów](docs/MEMORY.md)
- [Budowanie i publikacja paczek drogowych](tools/road_packs/INSTRUKCJA.md)

## Dane i pochodzenie

Dane drogowe © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright),
ODbL 1.0. Informacje o pochodzeniu danych znajdują się również w paczkach i GPX.

W pierwotnym projekcie podczas sprawdzenia nie znaleziono pliku `LICENSE`.
Przed przenoszeniem z niego kodu należy ustalić prawa do wykorzystania.
