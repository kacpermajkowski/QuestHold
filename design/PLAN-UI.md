# QuestHold · plan nowego interfejsu Androida

Punktem wyjścia jest wersja 0.6.4. To propozycja zmiany części wizualnej [planu aplikacji](../PLAN.md). Reguły zadań, uprawnień, szyfrowania i synchronizacji pozostają w mocy.

**[Otwórz klikalną makietę](preview.html)** w przeglądarce. Wypróbuj dodanie zadania, zmianę filtra, wykonanie, wybór roli w czacie i wysyłkę. Przełącznik motywu znajduje się obok telefonu, a na małym ekranie pod nim. Dane są fikcyjne i znikają po odświeżeniu. Ustawienia, szczegóły rozliczeń, odczyty i opcje zaawansowane pokazują przykładowy układ. Makieta nie łączy się z serwerem.

![Zadania w jasnym motywie i czat w ciemnym](ekrany.png)

## 1. Co zmieniamy i dlaczego

Analiza kodu ekranów w [katalogu aplikacji](../app/src/main/java/app/questhold/) wskazuje, gdzie użytkownik musi szukać funkcji i skąd biorą się duże różnice w odstępach.

| Miejsce w wersji 0.6.4 | Problem | Decyzja |
|---|---|---|
| `MainActivity.kt` i `Holds.kt / HoldTabs` | Nagłówek i dwa piętra zakładek w administracji zajmują łącznie około 146 dp u góry. | U góry tylko kontekst Holdu i profil. Pięć sekcji na dole. W administracji jedna pionowa lista. |
| `MainActivity.kt / Panel` i `EntryView.kt` | Wewnętrzne marginesy kart, odstępy listy i wysokości kontrolek sumują się. | Za odstęp między wierszami odpowiada wiersz. Lista nie dodaje kolejnej przerwy. |
| `EntryView.kt` | Akcje i filtry przewijają się w bok. Skracanie kary konkuruje z decyzją o jej rozpoczęciu. | W wierszu tylko najczęstsza dozwolona czynność. Pozostałe polecenia w szczegółach w pionie. |
| `ChatView.kt` | Wybór roli jest daleko od miejsca wysyłki. | Nazwa odbiorców tuż nad tekstem. Widoczna także przy otwartej klawiaturze. |
| `Holds.kt / QuickInvite` | Ikona udostępniania może od razu tworzyć zaproszenie. | „Zaproś” otwiera wybór aktywnego zaproszenia lub formularz nowego. Dopiero „Utwórz zaproszenie” zmienia stan. |

### Technologia

**Rekomenduję Kotlin i Jetpack Compose z własnymi komponentami zbudowanymi na Compose UI i Foundation.** Obecna aplikacja używa biblioteki AndroidX Material 3. [Dokumentacja Androida o własnych systemach wizualnych](https://developer.android.com/develop/ui/compose/designsystems/custom) pokazuje, jak zastąpić również całą tę warstwę. Zachowujemy istniejące modele, nawigację systemową, integracje Androida i obsługę danych.

| Rozwiązanie | Zastosowanie i koszt |
|---|---|
| [Compose Foundation](https://developer.android.com/jetpack/androidx/releases/compose-foundation) | Podstawa dla list, tekstu, pól, gestów i układu. Sami odpowiadamy za stany, fokus, obszary dotyku i semantykę. |
| [Compose Unstyled](https://composeunstyled.com/docs/components/) | Kandydat do panelu od dołu i rozwijanego menu. Oddzielne moduły pozwalają wybrać tylko używane kontrolki i nadać im własny wygląd. Trzeba sprawdzić zgodność z projektem. |
| Zmiana samego motywu Material 3 | Pozwala zmienić barwy, kształty i typografię. Pozostawia dzisiejszą hierarchię ekranów i wymagałaby dodatkowej przebudowy wszystkich wierszy. |

Najpierw wykonać próbę panelu i menu z Kotlinem 2.2.10, Compose BOM 2025.05.01 oraz minSdk 28. Warunki przyjęcia biblioteki to poprawny powrót systemowy, fokus po zamknięciu, TalkBack, klawiatura i brak kolizji zależności. Jeśli próba się nie powiedzie, użyć Compose UI `Dialog` i `Popup` z własnym układem. Aplikacja korzysta z jednego zestawu komponentów niezależnie od wyniku próby. Biblioteka nie została dodana do projektu.

### Wzorce z istniejących aplikacji

- [Linear na Androida i iOS](https://linear.app/changelog/2025-10-16-mobile-app-redesign) przenosi główne ścieżki na dół i eksponuje tworzenie u góry. W QuestHold „Dodaj” pojawia się przy nazwie listy. Na czacie tę rolę przejmuje pole pisania.
- [Slack na telefonie](https://slack.com/blog/productivity/simpler-more-organized-slack-mobile-app) rozdziela stałe miejsca docelowe i poruszanie się wewnątrz sekcji. U nas zmiana Holdu zachowuje otwartą zakładkę, a każda lista pamięta pozycję osobno dla danego Holdu.
- [Szybkie dodawanie w Todoist](https://www.todoist.com/help/todoist/features/use-task-quick-add-in-todoist-va4Lhpzz) pokazuje, jak zacząć od samego tytułu i dodać szczegóły na żądanie. W QuestHold widoczność pozostaje jawna przed zapisem.
- [Stream Chat dla Compose](https://getstream.io/chat/docs/sdk/android/v6/compose/message-components/messages-screen/) pokazuje grupowanie kolejnych wiadomości. W QuestHold zmiana odbiorców zawsze rozpoczyna nową grupę, nawet gdy pisze ta sama osoba.

## 2. Wymiary i wygląd

Przyjmujemy jedną skalę odstępów, zgodnie z zasadą opisaną w [IBM Carbon](https://www.carbondesignsystem.com/building-blocks/foundations/spacing/overview). Konkretne liczby poniżej są propozycją dla QuestHold.

| Odstęp | Jedno przeznaczenie |
|---|---|
| 4 dp | Tytuł i informacja pod nim lub dwa dymki w grupie |
| 8 dp | Ikona z podpisem, elementy jednej kontrolki |
| 12 dp | Odstęp między awatarem a tekstem, wnętrze dymka |
| 16 dp | Boczne marginesy ekranu i przerwa nad kolejną grupą listy |
| 24 dp | Rozdzielenie niezależnych sekcji formularza |
| 32 dp | Wyłącznie większe przerwy na ekranie startowym i pustych widokach |

- **Geometria listy.** Ikona 20–22 dp w kolumnie dotyku 48 dp. Tytuły zadań i separatory zaczynają się 52 dp od lewej krawędzi. Wiersz z dwiema liniami ma zwykle 64 dp, w tym 10 dp nad i pod tekstem. Pojedynczy wiersz ustawień ma minimum 56 dp. Treść wielowierszowa zwiększa wysokość. Bez cieni i osobnej karty na każdy wpis.
- **Typografia.** Systemowy krój Androida z polskimi znakami. Tytuł ekranu 25/32 sp, panelu 19/25 sp, wiersza 16/22 sp, treści czatu 15/21 sp, informacji pomocniczych 13/18 sp, podpisu nawigacji 12/16 sp. Pierwsza liczba oznacza rozmiar, druga interlinię. Pogrubienie wyróżnia tytuł i bieżący wybór.
- **Kolor.** Jeden morski akcent oznacza działanie lub wybór. Zaległość ma także tekst i ikonę zegara. Cienkie linie oddzielają wiersze. Zaokrąglenia 10 dp dla przycisków i pól, 14 dp dla dymków, 22 dp tylko dla górnej krawędzi panelu.

| Zastosowanie | Jasny | Ciemny |
|---|---|---|
| Tło | `#FFFFFF` | `#151E1C` |
| Tekst | `#172C27` | `#EFF5F1` |
| Informacja pomocnicza | `#54665F` | `#B0C2BA` |
| Akcja | `#106453` | `#8DDCC1` |
| Tło własnej wiadomości | `#E3F2EB` | `#204339` |
| Błąd lub zaległość | `#A23629` | `#FFAB9D` |

Dla tekstu, informacji pomocniczej, akcji i błędu na głównym tle najniższy obliczony kontrast wynosi 6,10∶1 w jasnym motywie i 9,13∶1 w ciemnym. Dla pozostałych par tekstu i tła sprawdzać co najmniej 4,5∶1 według [WCAG 2.2](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html). Interaktywne elementy otrzymują niezachodzące na siebie pola minimum 48 × 48 dp zgodnie z [zaleceniami Androida](https://developer.android.com/develop/ui/compose/accessibility/api-defaults).

## 3. Mapa ekranów i zachowanie

### Wspólna rama

Nagłówek 56 dp zawiera nazwę Holdu z rozwinięciem po lewej i globalny profil po prawej. Na czacie obok profilu jest wyszukiwarka. Odświeżanie gestem oraz poleceniem w menu Holdu. Komunikat o braku sieci pojawia się tylko podczas problemu.

Dolny pasek ma około 60 dp plus systemowy obszar gestów. Kolejność jest stała — Zadania, Czat, Nagrody, Kary, Hold. Ikona, podpis i krótka kreska wskazują wybór. Przy dużej czcionce pasek może rosnąć. Jeśli etykiety się nie mieszczą, zastępujemy dwie ostatnie pozycje i Nagrody przyciskiem „Więcej” z pełną listą trzech miejsc. Zapewnić etykietę aktywnej sekcji w nagłówku i TalkBack. Decyduje pomiar tekstu w danym języku.

Systemowe Wstecz zamyka kolejno klawiaturę, panel, szczegóły. Lista zachowuje pozycję. Pełny edytor ma własny nagłówek z powrotem i zapisem. Formularz ostrzega przed utratą wprowadzonych zmian. Link i powiadomienie prowadzą do właściwego Holdu i konkretnego obiektu po sprawdzeniu dostępu.

### Zadania

1. Lista grupuje zadania według terminu. Zaległe są pierwsze, następnie dzisiejsze, jutrzejsze, dalsze daty i bezterminowe. Puste grupy znikają. Filtr przy tytule daje widoki aktywnych, dla mnie, zleconych i archiwalnych. Wybrany filtr jest widoczny.
2. Lewa kolumna pozwala zgłosić wykonanie, jeśli masz do tego prawo. W pozostałych wierszach pokazuje przypisaną osobę. Stuknięcie tytułu otwiera szczegóły. Przy braku wykonawcy można zadeklarować „Podejmuję się”. Deklaracja nie blokuje innych. Po terminie pokaż utratę nagrody i naliczoną karę, jeśli dotyczą zadania.
3. Po zgłoszeniu wykonania wiersz pozostaje chwilowo na miejscu z zablokowaną akcją i statusem wysyłki. Chroni to kolejne zadanie przed podwójnym stuknięciem. Po przyjęciu przez serwer zadanie trafia do archiwum. Przy konflikcie pokazujemy wynik serwera. Anulowanie wymaga potwierdzenia skutku.
4. „Dodaj” ustawia kursor w tytule. Widoczne są zleceniodawca, wykonawca, termin i zakres widoczności. Zleceniodawca domyślnie „Ty”. Jeśli uprawnienia pozwalają i ustawienia są prawidłowe, można od razu zapisać z klawiatury. Nie rozszerzać samoczynnie widoczności po zmianie osoby.
5. „Więcej opcji” otwiera pełny edytor z zachowaniem szkicu. Osobne sekcje na opis i pliki, nagrodę, karę, odnowienia i przypomnienia. Przy karze bez terminu lub wykonawcy wskazujemy oba brakujące pola. Pętla dźwięku domyślnie bez uprawnienia. W powiadomieniu wyciszenie na 15 minut. Otwarte zaległe zadanie zachowuje przypomnienia.

### Czat

- Nad polem pisania stale widoczny przycisk „Cały Hold” lub nazwa roli. Pamięta wybór osobno dla każdego Holdu. Utrata prawa blokuje wysyłkę do chwili jawnego wyboru. Przy otwartej klawiaturze znika pasek zakładek. Pole rośnie do pięciu linii, potem przewija własny tekst.
- Po lewej załączniki, po prawej wysyłanie lub nagrywanie. Cytat i załącznik pokazują podgląd przed wysłaniem. Odmowa przy próbie cytowania do szerszej grupy. Grupowanie wiadomości przerywa też zmiana daty lub zdarzenie systemowe.
- Stuknięcie odsłania listę odczytów, przytrzymanie daje reakcje, odpowiedź, pełne informacje o dostarczeniu i odczycie oraz uprawnione działania. Tarcza z opisem dla czytnika oznacza odczyt Keepera. Zasłonięty dymek ujawnia tylko wymaganą rolę. Potrójne stuknięcie Keepera odsłania rolę na sesję. Nie rejestrować odczytu niewidocznej treści.
- Dla niedostępnego załącznika pokazać „Poproś o plik”, „Oczekiwanie na nadawcę” albo „Brak kopii”. Oczekiwanie na klucze to osobny stan. Zmiana Holdu lub utrata dostępu usuwa prywatną treść ze wszystkich podglądów.

### Nagrody i kary

Najpierw pozycje wymagające decyzji użytkownika. Wiersz zawiera nazwę, drugą stronę, stan i czas właściwy dla danego stanu. „12 dni na sprzeciw” i „Pozostały 2 dni kary” muszą być rozróżnialne. W szczegółach podać także konkretną datę i godzinę.

| Sytuacja | Akcja i informacja przed zatwierdzeniem |
|---|---|
| Odbiorca nagrody | „Odebrano” zamyka nagrodę. „Poproś o realizację” wysyła prośbę. |
| Dawca nagrody | „Zgłoś realizację” rozpoczyna 14 dni na sprzeciw odbiorcy. |
| Odbiorca kary | „Zgłoś rozpoczęcie” otwiera 14 dni na sprzeciw. Licznik wykonania jeszcze stoi. |
| Dawca kary | „Rozpocznij teraz” natychmiast rozpoczyna karę lub kończy jednorazową. Skrócenie i anulowanie dostępne w szczegółach. |
| Zgłoszenie w toku | Uprawniona strona od razu widzi sprzeciw i czas na decyzję. Po sprzeciwie poprzedni stan. Ponowienie zgodnie z ustawieniem Holdu. |

### Hold, profil i pierwsze uruchomienie

- **Hold** prowadzi do osób, ról, zaproszeń, wniosków i ustawień według uprawnień. Liczniki pokazują oczekujące sprawy. Przy dużym składzie dostępne wyszukiwanie po pseudonimie. Usunięcie Holdu tylko na końcu ustawień, ze wskazaniem nazwy i skutków.
- **Role** mają kolejność priorytetów i wyszukiwarkę uprawnień w grupach tematycznych. Domyślna rola ma „Tak / Nie”. Dodatkowe mają także „Dziedzicz” z podglądem wyniku. Osoba z delegacją edytuje wyłącznie niższe priorytety. Szczegóły w [macierzy](../UPRAWNIENIA.md).
- **Profil** zawiera pseudonim, zdjęcie, język, motyw i urządzenia z ostatnią aktywnością. Innym pokazujemy samą liczbę urządzeń. Łączenie przez QR wymaga porównania kodu. Przed odłączeniem wyjaśnić konsekwencje utraty ostatniego urządzenia.
- **Pierwszy start** daje wybór języka, pseudonim, opcjonalne zdjęcie i osobną ścieżkę „Połącz urządzenie”. Bez Holdu pokazujemy „Utwórz” oraz „Dołącz” przez link, QR lub frazę. Przed wnioskiem informujemy o zużyciu użycia zaproszenia. Oczekujący wniosek ma widoczny stan.

## 4. Kolejność wdrażania i odbiór

1. Wydzielić kolory, typografię, odstępy i stany. Zbudować przycisk, wiersz, pole, menu i panel. Sprawdzić Compose Unstyled na jednym formularzu. Zrobić porównawcze zrzuty starego i nowego widoku z tymi samymi danymi.
2. Wprowadzić wspólną nawigację, listę zadań i szybkie dodawanie. Dopiero po sprawdzeniu ścieżek z tabeli niżej przenieść pełny edytor.
3. Przebudować czat, przetestować klawiaturę, zmiany ról, dostarczenia, odczyty i ukrywanie treści z dwoma użytkownikami.
4. Przenieść nagrody i kary, sprawdzić każdą stronę sporu i różne stany czasu. Następnie Hold, role, zaproszenia, profil i parowanie urządzeń.
5. Sprawdzić wszystkie ekrany w obu motywach i językach, usunąć pozostałe komponenty Material 3 i dopiero po weryfikacji zależności usunąć bibliotekę. Zachowywać checkpointy w Git. Instalację na emulatorach użytkownika zostawić na gotową aplikację.

| Czynność od otwartej sekcji | Docelowa liczba stuknięć bez wpisywania tekstu |
|---|---|
| Zmiana głównej zakładki przy standardowym rozmiarze tekstu | 1 |
| Zgłoszenie wykonania dostępnego zadania | 1 |
| Nowe proste zadanie z poprawnymi wartościami domyślnymi | 2 — Dodaj, Zapisz |
| Deklaracja podjęcia zadania bez wykonawcy | 2 — szczegóły, Podejmuję się |
| Zmiana odbiorców czatu | 2 — odbiorcy, rola |
| Sprawdzenie odczytu wiadomości | 1 |
| Otwarcie listy ról z zakładki Hold | 1 |

**Warunki odbioru Androida.** Sprawdzić 320, 360 i 412 dp, czcionki 100%, 130% i 200%, polski i angielski, długie nazwy, tryb offline, brak uprawnień, ładowanie, puste wyniki, błąd zapisu i ponowienie. Na ekranie 360 × 800 dp przy 100% powinno mieścić się przynajmniej pięć pełnych typowych zadań. Żadna podstawowa akcja nie wymaga poziomego przewijania. Przy powiększeniu pierwszeństwo ma pełna treść i dostęp do akcji. Przejść ścieżki z TalkBack, sprawdzić nazwy elementów, kolejność fokusu, obsługę przytrzymania i dostępność gestu Keepera bez przypadkowego odblokowania.

**Zakres obecnej weryfikacji.** W przeglądarce Edge przetestowano pięć widoków przy szerokościach 320, 360 i 412 px oraz na planszy komputerowej. Sprawdzono szerokość treści, dodawanie i zamykanie zadania, filtrowanie, zmianę roli, wysyłkę i przełączanie motywu. Są to próby makiety HTML. Pomiary w dp, działanie klawiatury Androida, skalowanie tekstu, TalkBack, zgodność bibliotek i liczby stuknięć w docelowej aplikacji wymagają osobnego sprawdzenia po implementacji.
