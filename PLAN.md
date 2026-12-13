# QuestHold · Plan wersji APK

Dokument do uzgodnienia przed implementacją. [Macierz uprawnień](UPRAWNIENIA.md) zawiera proponowane wartości początkowe. Zakładamy kilkudziesięciu użytkowników, bez płatnych usług i bez automatycznego podnoszenia planu.

## Od pierwszego uruchomienia do holdu

1. Użytkownik wybiera język, globalny pseudonim i opcjonalny avatar. Pseudonimy mogą się powtarzać. Nie ma hasła ani formularza rejestracji. Numer telefonu wróci do projektu przed wydaniem w Google Play.
2. Na nowym telefonie można zamiast tego wybrać połączenie z istniejącym urządzeniem. Dowolne aktywne urządzenie skanuje jednorazowy QR i potwierdza zgodny kod na obu ekranach. Nowy telefon dostaje własną sesję i klucze. Nie kopiujemy tokenu sesji. Bez ostatniego urządzenia nie ma odzyskiwania tożsamości.
3. Ekran urządzeń pokazuje właścicielowi liczbę i listę aktywnych urządzeń, ostatnią aktywność i możliwość odłączenia. Bez limitu liczby urządzeń. Propozycja dla innych członków to sam licznik na profilu.
4. Użytkownik tworzy hold albo dołącza przez link, QR lub frazę. Wszystkie trzy metody wskazują to samo zaproszenie. Nie ma limitu liczby holdów na osobę.
5. Hold ma nazwę, ikonę, opcjonalny opis i limit 8 osób, zwiększany do 1024 włącznie z Keeperem. Jednocześnie do 256 aktywnych zaproszeń. Zaproszenie może wygasnąć, zostać cofnięte, mieć limit użyć lub działać bez limitu, nadawać rolę i wymagać akceptacji. Wniosek zużywa użycie przy wysłaniu, odmowa go nie zwraca. Serwer sprawdza miejsce także przy przyjęciu.
6. Wyjście zachowuje powiązania z rolami, zadaniami, nagrodami i karami. Przy powrocie tej samej tożsamości wracają istniejące przypisania z uwzględnieniem zmian dokonanych w międzyczasie. Ban blokuje powrót. Keeper przed wyjściem przekazuje własność lub usuwa hold po potwierdzeniu.

## Ekrany

Natywny Android na telefony, Kotlin, Jetpack Compose i Material 3. Propozycja graficzna obejmuje grafit, chłodne szarości i przygaszony morski akcent. Jasny i ciemny motyw, polski i angielski. Status zawsze ma też etykietę lub ikonę. Przełącznik holdów u góry, bez zbiorczego widoku zadań.

| Zakładka | Główna ścieżka |
|---|---|
| Zadania | Aktywne → szczegóły → deklaracja lub wykonanie. Formularz pokazuje dodatkowe opcje na żądanie. Archiwum dostępne z listy. |
| Czat | Rozmowa → wybór zapamiętanej roli odbiorców → wiadomość → szczegóły dostarczenia i odczytu. |
| Nagrody | Do realizacji, przyznane, archiwum → szczegóły → realizacja, prośba lub sprzeciw. |
| Kary | Oczekujące, w toku, nałożone, archiwum → szczegóły → zgłoszenie, odliczanie lub sprzeciw. |
| Hold | Członkowie → profil. Osobno role, zaproszenia, wnioski i ustawienia dostępne według uprawnień. |

## Zadania

- Wymagane są nazwa, zleceniodawca i widoczność dla holdu, roli albo przypisanego wykonawcy. Zleceniodawca i Keeper zawsze mają dostęp. Przypisany wykonawca musi mieć dostęp. Jeśli twórca wskazał inną osobę jako zleceniodawcę, sam fakt utworzenia nie daje dodatkowego dostępu do treści.
- Opcjonalny opis ma formę dymków tekstowych i multimedialnych z plikami, linkami i emoji. Zleceniodawca może edytować opis oraz pozostałe parametry aktywnego zadania. Zmiana widoczności wymaga zmiany kluczy.
- „Podejmuję się” sygnalizuje zamiar. Wiele osób może go zadeklarować i wycofać. Wykonanie zgłasza przypisany wykonawca, a przy jego braku dowolna osoba z dostępem. Serwer przyjmuje pierwsze prawidłowe zgłoszenie, zamyka zadanie i rozlicza je raz. Keeper ma nadrzędne uprawnienia.
- Bez terminu wykonanie daje nagrodę, jeśli ją ustawiono. Po terminie nagroda przepada. Kara wymaga terminu i wykonawcy. Po przekroczeniu terminu jest przyznawana raz, niezależnie od tego, czy zadanie pozostaje otwarte, czy automatycznie kończy się porażką. Edycja nie znosi naliczonej kary ani nie nalicza jej ponownie.
- Tylko zleceniodawca może anulować zadanie bez naliczania nagrody lub kary. Cztery wyniki archiwalne to wykonanie w terminie, wykonanie po terminie, porażka i anulowanie. Propozycja dla bezterminowych zadań to pierwszy wynik z etykietą „Wykonano”.
- Odnowienie według harmonogramu lub po zamknięciu poprzedniej instancji. Odstępy to 1–167 godzin, 1–30 dni, 1–53 tygodnie, 1–11 miesięcy lub co rok. Każda instancja ma osobne rozliczenie. Propozycja dla brakującego dnia to ostatni dzień miesiąca w strefie harmonogramu.

## Nagrody i kary

Są opisowymi zobowiązaniami. Nie można przyznać sobie nagrody ani kary, również przez zadanie otwarte lub wskazanie innego dawcy. Zawierają nazwę z obsługą emoji oraz strony. Kara zawiera też powód. Z zadania dziedziczą widoczność. Ręczne są domyślnie prywatne, z opcją roli lub całego holdu. Obie strony i Keeper mają dostęp.

| Zdarzenie | Skutek |
|---|---|
| Odbiorca realizuje nagrodę | Od razu trafia do archiwum. Można też wysłać dawcy prośbę o realizację. |
| Dawca oznacza realizację | Odbiorca ma 14 dni na sprzeciw. Bez sprzeciwu realizacja staje się ostateczna. |
| Mija ważność niezrealizowanej nagrody | Nagroda wygasa i trafia do archiwum. Propozycja dla trwającego sporu to uwzględnienie daty zgłoszenia i ponowna ocena ważności po sprzeciwie. |
| Dawca rozpoczyna karę | Natychmiastowe wykonanie albo start ustalonego licznika. |
| Odbiorca zgłasza rozpoczęcie kary | Przez 14 dni licznik stoi. Brak sprzeciwu dawcy uruchamia pełny czas kary lub kończy karę jednorazową. Dawca może wcześniej sam uruchomić wykonanie. |
| Wpływa sprzeciw | Powrót do poprzedniego stanu. Keeper określa osobno dla holdu, czy wolno ponowić zgłoszenie po sprzeciwie. Nie ma procedury odwoławczej. |
| Kara trwa | Dawca może skrócić czas, zakończyć wcześniej lub anulować. Nie może wydłużyć czasu ani zmienić opisu. Po upływie czasu następuje archiwizacja. |

## Czat, klucze i pliki

- Jeden czat na hold. Odbiorcą jest Default (cały hold, w tym Keeper) albo jedna dodatkowa rola. Nadawca należy do roli lub rola pozwala na wiadomości spoza niej. Wybrany zakres pozostaje aktywny w danym holdzie. Po utracie prawa wysyłka jest blokowana do ponownego wyboru, bez automatycznego rozszerzenia widoczności.
- Poza zakresem widać fakt wysłania i wymaganą rolę. Potrójne stuknięcie Keepera odsłania tę rolę na bieżącą sesję. Propozycja końca sesji to opuszczenie czatu, zmiana holdu, blokada lub przejście aplikacji do tła. Samo odblokowanie roli nie oznacza odczytu całej historii.
- Odczyt następuje po pokazaniu odszyfrowanej treści na ekranie. Ikona sygnalizuje odczyt przez Keepera. Stuknięcie pokazuje czytających, przytrzymanie otwiera pełne listy dostarczeń i odczytów. Dostarczenie oznacza odbiór przez co najmniej jedno urządzenie użytkownika, nie zapis na serwerze. Ukryty dymek nie liczy się jako odczyt. Potwierdzenia offline synchronizują się później.
- Zakres podstawowy obejmuje odpowiedzi, reakcje, edycję, usuwanie, zdjęcia, filmy, pliki, głos, naklejki, GIF-y, wskaźnik pisania, odczyty, wyszukiwanie lokalne i przypinanie. Cytowanie nie może ujawnić treści szerszej grupie. Do późniejszego ustalenia pozostają znikające wiadomości, jednorazowe multimedia, połączenia i rozmowy prywatne.
- Zdarzenia systemowe obejmują utworzenie i zamknięcie zadania, utratę nagrody, przyznanie kary i skonfigurowane przypomnienia. Szczegóły widzą wyłącznie uprawnieni.
- Signal Protocol ma zabezpieczać komunikację między urządzeniami. Dodatkowy mechanizm historii ról wymaga osobnego przeglądu bezpieczeństwa. Każda rola i cały hold mają wersjonowane klucze. Klucze treści opakowujemy dla właściwych odbiorców, w tym Keepera. Zaufane urządzenie przekazuje nowemu członkowi dostęp do historii. Jeśli brak dostępnego urządzenia z kluczami, interfejs pokazuje oczekiwanie. Serwer nie odszyfrowuje danych.
- Po utracie dostępu blokujemy pobieranie, wymieniamy klucze przed kolejną wysyłką i usuwamy lokalne dane po synchronizacji. Dotyczy też usunięcia urządzenia i zmiany Keepera. Nie można zdalnie cofnąć wykonanych kopii ani natychmiast wyczyścić telefonu offline. Przekazywanie historii celowo daje nowym członkom dostęp do wcześniejszych treści.
- Załączniki szyfrujemy na urządzeniu po kompresji. Po usunięciu kopii serwerowej zachowujemy zaszyfrowany opis pliku i identyfikator. Uprawniony odbiorca może poprosić o ponowne przesłanie. Serwer kieruje prośbę do urządzeń nadawcy, które sprawdzają uprawnienia i dostępność kopii. Stan „Oczekiwanie na nadawcę” zmienia się na dostępność po weryfikacji pliku lub na informację o braku kopii. Bez kopii odzyskanie pliku jest niemożliwe.

## Architektura i synchronizacja

| Warstwa | Odpowiedzialność |
|---|---|
| Android | Compose, lokalna baza Room z ochroną treści i kluczy przez Android Keystore, kolejka operacji offline, WorkManager, lokalne przypomnienia. |
| Supabase Auth | Anonimowa sesja dla każdego urządzenia powiązana z jedną tożsamością aplikacji. Odłączona sesja traci dostęp także przy ważnym tokenie. |
| PostgreSQL | Kontrola dostępu przez RLS i transakcyjne funkcje. Zaufany czas serwera, wersje rekordów, unikalne identyfikatory operacji, weryfikacja uprawnień przy zapisie i synchronizacji. |
| Storage, Realtime | Prywatne szyfrogramy plików, synchronizacja przyrostowa, aktywne połączenia głównie dla otwartych widoków. Limit członków nie gwarantuje 1024 równoczesnych połączeń. |
| Harmonogram i Edge Functions | Rozliczenia terminów, wygasanie, ponowienia, kolejka zdarzeń i FCM bez treści. Po uruchomieniu aplikacja nadrabia pominięte zdarzenia. |

**Model danych.** Tożsamości i urządzenia → członkostwa, bany, role, wyjątki i uprawnienia → zaproszenia i wnioski. Serie zadań → instancje, deklaracje i rozliczenia → nagrody, kary, zgłoszenia i sprzeciwy. Osobno wiadomości, potwierdzenia, załączniki, prośby o odtworzenie, wersje kluczy, koperty urządzeń i kolejka zdarzeń.

**Granica szyfrowania.** Treści wiadomości, zadania, nagród, kar, powody, multimedia i dźwięki pozostają zaszyfrowane. Serwer potrzebuje metadanych, w tym identyfikatorów stron, zakresów dostępu, terminów, stanów i reguł rozliczeń. Automat przyznaje wcześniej zaszyfrowany zasób. Gdy odbiorca nie był znany, przekazanie klucza może wymagać dostępności uprawnionego urządzenia. To krytyczny test przed budową funkcji.

**Offline.** Odczyt lokalny i zmiany oczekujące na zatwierdzenie. Operacje konkurencyjne rozstrzyga pierwsza prawidłowa transakcja na serwerze. Wynik odmowy pokazujemy w aplikacji. Operacje wymagające wymiany kluczy czekają na synchronizację. Domyślna propozycja oceny terminu to czas przyjęcia przez serwer.

**Powiadomienia.** Wiele reguł na zadanie, dla osób z dostępem lub tylko wykonawcy. Zwykłe przed terminem albo cykliczne od razu po dodaniu reguły. Dźwięk wyłączony, systemowy lub własny. Trwałe z dźwiękiem jednorazowym lub w pętli za uprawnieniem. Wyciszenie na 15 minut. Otwarte zaległe zadanie zachowuje przypomnienia, każdy końcowy status je wyłącza. Obowiązują ograniczenia Androida dotyczące usuwania powiadomień, dźwięku i pracy w tle.

## Etapy i warunki odbioru

Każdy etap implementacji kończy się testowym APK, migracjami backendu i scenariuszem weryfikacji. Projekt na AGPL-3.0.

1. **Fundament i próba E2EE.** Dwa telefony, dołączenie urządzenia, przekazanie historii, zmiana roli, odłączenie telefonu, test braku dostępu do nowych treści i test przekazania nagrody nieznanemu wcześniej odbiorcy. Sprawdzenie integracji libsignal przed rozbudową UI.
2. **Hold i role.** Profile, zarządzanie członkami, wszystkie formy zaproszeń. Testy równoczesnego użycia ostatniego zaproszenia, limitu miejsc i prób podniesienia własnych uprawnień.
3. **Czat.** Zakresy roli, sesja Keepera, odczyty, multimedia i odtworzenie załącznika. Testy po utracie roli i po powrocie z trybu offline.
4. **Zadania.** Widoczność, formularz, deklaracje, cykle, archiwum i konflikty. Dwa urządzenia próbują zamknąć to samo zadanie. Powstaje jedno rozliczenie.
5. **Nagrody i kary.** Ręczne i automatyczne przyznawanie, spory, liczniki. Testy granic 14 dni, anulowania, wygaśnięcia i ponowienia operacji.
6. **Przypomnienia i wydanie.** FCM, dźwięki, powiadomienia lokalne, restart telefonu, limity darmowego planu, przegląd bezpieczeństwa, oba języki i motywy, podpisany APK.
