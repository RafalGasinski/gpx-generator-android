# Alternatywne trasy i pętle

Stan na 2026-12-14. W zakładce **Trasa** przycisk **Znajdź alternatywy**
uruchamia osobne wyszukiwanie. A to dotychczasowy wynik. B i C oznaczają
kolejność przyjęcia propozycji. Litera nie określa długości ani jakości trasy.

## Kiedy można szukać

| Stan wyniku | Zachowanie aplikacji |
| --- | --- |
| Świeżo wyznaczona trasa otwarta w trybie Całość, także z via, lub pętla | Wyszukiwanie jest dostępne dla dodatniego dystansu przy zwykłym obciążeniu pamięci. |
| Świeża trasa w trybie Etapami | Wszystkie etapy muszą mieć zwykłe obciążenie i zachowane dane do ponownego odczytu. |
| Ostrzeżenie o zasobach na choćby jednym etapie | Przycisk zastępuje informacja o ograniczeniu. |
| Wczytany zapis | Aby porównać warianty, trzeba ponownie wyznaczyć trasę w Planerze. Zapis nie zawiera pierwotnego zapytania do źródła dróg. |
| Anulowanie lub błąd | A i jej roadbook pozostają dostępne. Wyszukiwanie można ponowić. |
| Wyszukiwanie zakończone bez propozycji | Pozostaje A i komunikat o braku wystarczająco różnych dróg. Aby ponowić zakończone wyszukiwanie, wyznacz trasę od nowa. |

Po udanym wyszukiwaniu A pozostaje zaznaczona. Wybierz wiersz pod mapą,
aby zmienić aktywny ślad. Zmiana wariantu zachowuje przybliżenie mapy.
Powiększenie ułatwia porównanie fragmentów przebiegających blisko siebie.
W przypadku pętli na mapie zmieniają się też punkty pomocnicze.

## Jak powstają B i C

1. Po obliczeniu A aplikacja zachowuje w `AlternativeRequest` pierwotny start,
   granice obszaru, listę plików lub wybór źródła online, dopasowania punktów
   do segmentów oraz ewentualny plan pętli. Graf można zwolnić.
2. Po kliknięciu przycisku aplikacja ponownie odczytuje ten sam obszar
   i sprawdza aktualne liczby węzłów i dróg. Tylko poziom `NORMAL` pozwala
   zbudować graf dla alternatyw. Próg zależy od limitu sterty telefonu.
   W trybie online brak danych w pamięci podręcznej może oznaczać nowe
   zapytanie do Overpass.
3. Kolejne próby korzystają z jednego odbudowanego grafu na każdy obszar. Obowiązują te same
   reguły dostępu, kierunków, nawierzchni i [granic](BORDERS.md).
   Aplikacja sprawdza również przebieg zaakceptowanego śladu względem granic.
4. Jeżeli A ma roadbook, każda zaakceptowana propozycja otrzymuje własne
   instrukcje. Po zakończeniu zadania aplikacja zachowuje gotowe wyniki.
   Nie trzeba utrzymywać grafu podczas porównywania tras.

### Trasa otwarta

Start, meta i ręczne via zachowują kolejność i miejsce na drodze.
`RoadAnchor` identyfikuje odcinek, jego geometrię i położenie punktu.
Jeśli po ponownym odczycie drogi nie da się potwierdzić, wyszukiwanie
kończy się błędem bez przesuwania pinezek.

W maksymalnie trzech próbach A* mnoży koszt wykorzystanych segmentów kolejno
przez 1,45, 1,85 i 2,4. Najpierw uwzględnia ślad A, a po przyjęciu B oba
ślady. Mnożnik działa tylko przy wyborze drogi. Dystans GPX i kilometraż
roadbooka pozostają odległościami wzdłuż śladu. Wspólny odcinek, na przykład
jedyny most, pozostaje przejezdny.

### Etapy trasy otwartej

W Planerze wybierz **Etapami**. Każdy tryb daje jeden ciągły ślad GPX.

| Punkty w Planerze | Miejsca podziału |
| --- | --- |
| Bez via | Aplikacja sama wybiera łączenia na drogach. |
| Ręczne via | Domyślnie każdy odcinek między kolejnymi punktami ma własny graf. |
| Via i **Dziel też długie odcinki automatycznie** | Wszystkie ręczne via zostają w kolejności użytkownika. Na długich lub gęstych odcinkach aplikacja może wstawić dodatkowe łączenia. |

Wstępny podział bierze pod uwagę odległość w linii prostej i limit sterty.
Przy 512 MiB cel to maksymalnie 90 km, przy 256 MiB około 64 km.
Bez via od 20 km powstają co najmniej dwa etapy. Krótsza trasa może
pozostać jednym etapem. Po odczycie nadal obowiązują progi węzłów i dróg.
Przy ostrzeżeniu lub przekroczeniu limitu automat ponawia próbę po podziale
bieżącego odcinka na pół, o ile ma on przynajmniej 20 km i całość nie przekroczy
24 etapów. Dalej obowiązują zwykłe ograniczenia zasobów. Odczyt przed podziałem
może zwiększyć czas i transfer. Łączny czas uwzględnia próby, statystyki odczytu
są sumą ukończonych etapów.

[Automat](../app/src/main/java/pl/example/gpxgenerator/generator/AutomaticStages.kt)
szuka w pobliżu planowanego podziału odcinka zgodnego z kierunkiem jazdy.
Sprawdza do czterech kandydatów w promieniu około 4 km od wyliczonego miejsca.
Przy ponawianiu daje pierwszeństwo drogom oddalonym o co najmniej 750 m od
wcześniej sprawdzonych miejsc.
Na etapie z takim łączeniem poszerza zbyt wąski obszar, aby zostawić miejsce
na objazd. Jeśli nie ma przejazdu, można wskazać ręczne via, np. przy moście.
Dobór map szacuje obszary etapów i uwzględnia zgłoszony brak pokrycia.
Nie pobiera niczego bez decyzji użytkownika.

Łączenie leży wewnątrz skierowanego segmentu i zachowuje kierunek na obu
grafach. Nie zużywa limitu via, nie dodaje pinezki ani kratki w roadbooku.
Ręczne via nadal mogą wymagać zawrócenia. Po zapisaniu śladu aplikacja
pamięta tryb podziału. Ponowne wyznaczenie może wybrać inne drogi.

[Wyszukiwanie etapowe](../app/src/main/java/pl/example/gpxgenerator/generator/StagedAlternatives.kt)
zachowuje w B i C wszystkie miejsca łączenia z A. Każdy graf odtwarza raz
i oblicza na nim do dwóch przebiegów odcinka. Do następnego etapu przenosi
ślady, instrukcje i dane diagnostyczne. Sprawdza do czterech zestawień
odcinków, w tym naprzemiennych. Limity długości i pokrywania dotyczą całych
tras, więc fragment poprowadzony jedyną dostępną drogą może być wspólny.
Błąd lub ostrzeżenie przy odtwarzaniu etapu przerywa całe wyszukiwanie.
A pozostaje dostępna.

### Pętla

Aplikacja zaczyna od obrotu pary punktów pomocniczych udanej pętli o −15°
i +15° wokół startu. Próbuje tylko par mieszczących się w pierwotnym obszarze,
a następnie pozostałych par z planu. Nadal sprawdza domknięcie, możliwość
przejazdu przez punkty pomocnicze oraz udział powtórzonych odcinków.

### Kryteria przyjęcia

| Kryterium | Obecny limit |
| --- | --- |
| Wspólny dystans z każdą wcześniejszą propozycją | Do 70% długości krótszej z porównywanych tras |
| Długość względem A | Do 130% długości A |
| Odchylenie alternatywnej pętli od zadanego dystansu | Do 20% w obie strony |
| Liczba dodatkowych wariantów | 0–2 |

Przykładowo dla pętli na 100 km z wynikiem A równym 90 km dopuszczalny
zakres B i C wynosi 80–117 km. Obowiązują oba ograniczenia długości.

Porównanie uwzględnia odcinki przejechane w obu kierunkach. Identyczność
odcinka wynika z pary współrzędnych jego końców. Zmiana podziału dróg między
odczytami lub częściowe pokrycie odcinków mogą zaniżyć podobieństwo.
Progi są wstępne. Wyszukiwanie kończy się po przyjęciu dwóch propozycji
albo wyczerpaniu prób.

## Co mierzy diagnostyka

A zachowuje pomiary pierwszego wyznaczenia. Dla B i C łączny czas, odczyt
danych, budowa grafu i maksimum sterty dotyczą wspólnego wyszukiwania.
Nie sumuj ich między wariantami. Czasy A* i tworzenia roadbooka w B lub C
dotyczą wybranego wariantu. Maksimum jest próbkowane dla całej sterty
Java/Kotlin aplikacji. Koszt na fizycznym telefonie wymaga osobnego pomiaru.

## Kod i weryfikacja

- [Odtworzenie grafu](../app/src/main/java/pl/example/gpxgenerator/generator/RouteCandidateGenerator.kt)
  i [kontrola zasobów](../app/src/main/java/pl/example/gpxgenerator/memory/RouteResourcePolicy.kt)
- [Porównanie śladów i wybór wariantów](../app/src/main/java/pl/example/gpxgenerator/generator/RouteAlternatives.kt)
  oraz [dobór punktów pętli](../app/src/main/java/pl/example/gpxgenerator/generator/LoopRoutePlanner.kt)
- [Testy syntetyczne](../app/src/test/java/pl/example/gpxgenerator/generator/RouteAlternativesTest.kt),
  [testy na lokalnych paczkach](../app/src/test/java/pl/example/gpxgenerator/generator/ProductionRoadPackCheck.kt)
  i [scenariusze na telefonie](TESTING.md#alternatywy-po-wyznaczeniu-trasy)
