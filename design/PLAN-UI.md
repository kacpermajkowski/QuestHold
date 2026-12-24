# QuestHold · interfejs Androida

[Reguły produktu](../SPEC.md) · [Uprawnienia](../UPRAWNIENIA.md)

Aktualne ekrany zapisuje `.\q screens`. [Makieta](preview.html) i jej [podgląd](ekrany.png) pokazują pierwszy projekt sprzed zmian. Używaj wspólnych komponentów Compose, polskiego i angielskiego oraz obu motywów.

## Układ i wygląd

- Odstępy w dp — 4 między powiązanymi liniami lub dymkami, 8 między ikoną i opisem, 12 wewnątrz dymka i za awatarem, 16 przy krawędzi i nad grupą, 24 między sekcjami formularza, 32 na starcie lub w pustym widoku.
- Wiersz odpowiada za odstępy. Osobne karty są tylko na Tablicy. Cień tylko pod panelem nad treścią i pod podniesioną lub otwartą kartą. Ikona 20–22 dp w kolumnie 48 dp. Tekst i separator od 52 dp. Typowy wiersz dwuliniowy 64 dp, po 10 dp w pionie. Ustawienia od 56 dp. Treść może zwiększyć wysokość.
- Systemowy krój z polskimi znakami. Rozmiar i interlinia w sp — ekran 25/32, panel 19/25, wiersz 16/22, wiadomość 15/21, opis 13/18, nawigacja 12/16. Interlinię podawaj względem rozmiaru, a tekst w stałym kształcie (inicjały, ikona Holdu) w dp. Wyróżnij tytuł i wybór. Promienie w dp — pola i przyciski 10, dymki 14, góra panelu 22. Na Tablicy karta 15, góra kolumny 18, otwarta karta i formularz 20.
- Morski akcent oznacza wybór lub działanie. Zaległość oznacz też tekstem i zegarem. Kontrast tekstu minimum 4,5∶1. Niezachodzące pola dotyku od 48 × 48 dp.

| Kolor | Jasny | Ciemny |
|---|---|---|
| Tło | `#FFFFFF` | `#151E1C` |
| Tekst | `#172C27` | `#EFF5F1` |
| Opis | `#54665F` | `#B0C2BA` |
| Akcja | `#106453` | `#8DDCC1` |
| Własny dymek | `#E3F2EB` | `#204339` |
| Błąd | `#A23629` | `#FFAB9D` |
| Karta zadania | `#FFFFFF` | `#2A3A34` |
| Nagroda, znak i etykieta | `#8A6200` | `#E9C46A` |
| Nagroda, tło | `#FBF5E2` | `#3A3727` |
| Kara, tło | `#FBF0EE` | `#3E322F` |

Znak i etykieta kary mają kolor błędu. Tło nagrody i kary jest delikatne, ale pełne, bez samego paska lub obrysu. Zawsze dodaj znak, prezent lub trójkąt ostrzeżenia.

Każda osoba ma jeden z dziewięciu kolorów, taki sam na wszystkich urządzeniach. Kolor wynika z jej identyfikatora, a przy dziewięciu osobach lub mniej się nie powtarza. Jasny odcień jest tłem ciemnej litery na karcie, w formularzu i wszędzie w ciemnym motywie. W jasnym motywie pasek osób używa głębokiego odcienia z białą literą. Zdjęcie profilowe zastępuje literę. „Dowolny” ma szare tło i znak grupy osób.

Przyciski mają trzy wagi. Wypełnienie dla głównej akcji, ton dla przydatnych, sam tekst dla rzadkich i niszczących. Przerywany obrys oznacza miejsce do wypełnienia: puste pole formularza lub przycisk wykonania. Zakończony wpis ma pieczątkę ze stanem. W archiwum stan inny niż wykonanie podaj słowem. Czas przypomnień i skracanej kary wpisuje się w minutach, godzinach lub dniach.

## Efekty

Otrzymane i Przyznane mają osobne listy. Rozwijane sekcje Nagród i Kar pokazują liczbę oczekujących i trwających wpisów. Po lewej czas na odbiór i długość po rozpoczęciu, po prawej stan i sposób rozpoczęcia. W toku zostaje jeden licznik, mocniejsze tło i pasek. Nazwa do czterech linii, pełna w informacjach. Przycisk startu lub kłódka przed ikoną informacji. Kłódka wyjaśnia u dołu, kto może rozpocząć.

## Nawigacja

Nagłówek 56 dp zawiera wybór Holdu, profil oraz na Tablicy i czacie wyszukiwanie. Odświeżanie gestem lub z menu Holdu. Zmiana Holdu zachowuje zakładkę i osobne pozycje list. Brak sieci sygnalizuj tylko podczas problemu.

Dolny pasek około 60 dp plus gesty systemowe. Kolejno Tablica, Efekty, Czat, Hold. Wybór oznacz ikoną, podpisem i kreską. Nazwij aktywną sekcję w TalkBack.

Wstecz zamyka kolejno klawiaturę, panel i szczegóły, a na Tablicy potem przenoszenie, wyszukiwanie, filtr stanu i wybrany rodzaj, wraca do kolumny Dzisiaj i do widoku „Wszystko”. W formularzu najpierw zamyka wybór pod kartą. Edytor ma jeden nagłówek z powrotem i zapisem. Ostrzegaj przed utratą zmian. Link lub powiadomienie otwiera właściwy Hold i obiekt po sprawdzeniu dostępu.

## Ekrany

**Wszędzie** — Po otwarciu od razu pokaż ostatnio zapisaną treść i odśwież ją w tle. Pasek ładowania tylko wtedy, gdy nie ma czego pokazać. Wynik działania pokaż od razu. Po odmowie serwera przywróć wpis i podaj powód.

**Tablica** — Od góry pasek osób, widoki i kolumny. Kolumny to Zaległe, Dzisiaj, Jutro, Później, Bez terminu i Gotowe. Tablica otwiera się na Dzisiaj. Bieżąca kolumna jest na środku, a obok widać brzegi sąsiednich. Przesunięcie lub stuknięcie brzegu zmienia kolumnę. Nagłówek podaje nazwę, datę i liczbę wpisów, dla zaległych na czerwono. W jednym wierszu są widoki „Wszystko”, „Dla mnie”, „Ode mnie” oraz skróty „Dziś” i „Gotowe”. Nie dodawaj przycisku dodawania ani kolejnego poziomu zakładek. W kolumnie najpierw zadania według terminu, potem pole „Wpisz nowe zadanie”, a pod nim nagrody i kary, najpierw te, które czekają na decyzję. Pole zostaje na ekranie przy przewijaniu. Nie ma go w Zaległych i Gotowych. W Gotowych są tylko zadania, bez informacji o nagrodach i karach: najpierw dzisiejsze, a pod „Wcześniej” archiwum według miesięcy z filtrem stanu. Pusta kolumna mówi to jednym zdaniem.

**Pasek osób** — Najpierw „Dowolny”, potem ta osoba i pozostali. Pierścień dzieli się na dzisiejsze zadania, a wykonane mają pełny kolor. Czerwona liczba podaje zaległe. Znak plus mówi, że stuknięcie zaczyna nowe zadanie dla tej osoby. Pasek nie filtruje. Przy wielu osobach przewija się w bok.

**Karta** — Na aktywnej karcie u góry z lewej zaokrąglona etykieta z imieniem i zdjęciem lub inicjałem. W zadaniu dla dowolnej osoby pokaż do dwóch nakładających się zdjęć osób, które je podjęły. Przy ponad dwóch osobach pokaż pierwsze imię i liczbę pozostałych. Po prawej termin, przy dużym tekście lub długiej dacie niżej. Pod nimi tytuł. Uprawniony ma po prawej okrągły przycisk wykonania. Powtarzanie oznacz pieczęcią. Nagroda i kara zadania to jeden cichy pasek na dole karty, każda na swoim tle. Utraconą nagrodę przekreśl. Samodzielna nagroda lub kara ma całą kartę na swoim tle i jedną najczęstszą akcję. Zaległe zadanie ma czerwony obrys i czas, a nowe lub zmienione przez chwilę obrys akcentu. Wykonane zadanie zostaje na miejscu, przygaszone, z pieczątką i „Cofnij”, do zmiany kolumny lub widoku. Pytaj przed cofnięciem tylko wtedy, gdy ma dodatkowy skutek.

**Otwarta karta** — Stuknięcie karty pokazuje ją dużą na przyciemnionej Tablicy. Zawiera opis, pliki, od kogo jest, kto się podjął, widoczność, powtarzanie i przypomnienia. Przy nagrodzie i karze podaj, jak długo trwa i kto ją zaczyna, a w trakcie czas do końca. Rozróżnij czas na sprzeciw od czasu wykonania. Pod kartą jest wypełniona główna akcja i najczęstsze przyciski, a rzadkie i niszczące w menu. Przed potwierdzeniem wyjaśnij skutek. Potwierdzaj anulowanie.

**Przenoszenie** — Przytrzymanie karty podnosi ją i lekko przechyla. Pozostałe karty przygasają, a na dole pojawia się panel z siedmioma dniami i „Bez terminu”. Kartę można upuścić na osobę, dzień w panelu lub widoczną kolumnę Dzisiaj, Jutro albo Bez terminu. Cel pod palcem wyróżnij. Karta przy brzegu paska osób przewija go. Upuszczenie poza celem niczego nie zmienia. Puszczenie bez przesunięcia zostawia kartę podniesioną, a cel wybiera się wtedy stuknięciem. To samo robi „Przenieś” na otwartej karcie i w działaniach TalkBack. Gdy zadanie dał ktoś inny, powiedz, kto może je przenieść. Gdy ktoś już je ma, pokaż obie osoby i zapytaj. Nazwij karę, która zniknie, i nagrodę, która pozostaje niedostępna. Po zmianie pokaż komunikat z „Cofnij”.

**Formularz** — Wygląda jak gotowa karta. Kto i kiedy u góry, pod nimi tytuł i notatka z plikami, niżej powtarzanie i przypomnienie, na dole nagroda i kara. Puste miejsca mają przerywany obrys. Stuknięcie miejsca otwiera pod kartą jeden wybór, a kolejne go zamyka. Fokus w tytule nowego wpisu. Dzień wybiera się z siedmiu najbliższych lub kalendarza, godzinę przyciskami albo co 15 minut. Treść nagrody i kary wpisuje osoba, bez podpowiedzi. Czas ustawia suwak od 1 do 30 dni, z „Bez końca” na końcu, i pole z liczbą. Pod nim trzy przyciski „Początek” i zdanie, co oznacza wybór. „Więcej opcji” zawiera zleceniodawcę, widoczność, rolę i automatyczną porażkę, a wybrane podaje w etykiecie. „Albo daj” zmienia rodzaj bez utraty nazwy i wpisanych pól. Brak osoby lub dnia zaznacz na czerwono i dodaj przycisk, który otwiera właściwy wybór. Zmiana osoby nie rozszerza widoczności.

**Czat** — Przytrzymanie „Wyślij” rozwija nad przyciskiem wybór odbiorców z nazwą, kolorem i członkami roli. Można przesunąć palec na wiersz i puścić albo puścić i stuknąć. Wybór nie wysyła wiadomości. Gdy odbiorcą nie jest cały Hold, etykieta „Tylko: rola” zostaje w polu, otwiera wybór, a krzyżyk przywraca cały Hold. Zapamiętaj odbiorców w Holdzie. Przy otwartej klawiaturze ukryj pasek zakładek. Po utracie prawa wysyłki wymagaj jawnego wyboru. Pole rośnie do pięciu linii. Załączniki po lewej, wysyłka lub mikrofon po prawej. Pokaż podgląd cytatu i pliku. Zmiana odbiorców, daty lub zdarzenie przerywa grupę.

Dotknięcie mikrofonu od razu rozwija go w górę i w dół. Przeciągnięcie w dół nagrywa, w górę dyktuje. Stuknięcie zostawia oba wybory otwarte. Nagrywanie zastępuje pole paskiem z poziomem głosu, czasem, usunięciem, pauzą i wysłaniem. Nagranie to osobna wiadomość z odtwarzaniem w dymku, nie załącznik. Dyktowanie zostawia pole i pokazuje tylko „Zakończ”. Słowa pojawiają się w polu w trakcie mówienia. Powiedz, gdy mowę rozpoznaje usługa telefonu poza urządzeniem.

Stuknięcie pokazuje czytających, przytrzymanie otwiera reakcje, odpowiedź, pełne potwierdzenia i dozwolone akcje. Odczyt Keepera oznacz opisaną tarczą. Ukryty dymek ujawnia tylko rolę. Keeper widzi treść wszystkich ról od razu. Rozróżnij oczekiwanie na klucze od „Poproś o plik”, „Oczekiwanie na nadawcę” i „Brak kopii”.

**Hold i profil** — Jedna lista administracji z licznikami, wyszukiwaniem osób i uprawnieniami według priorytetu. Przytrzymanie roli podnosi ją do przeciągnięcia, a role, które można przestawić, lekko się kołyszą. „Zaproś” otwiera wybór lub formularz. Dopiero utworzenie zapisuje zaproszenie. Usuwanie Holdu na końcu ustawień z nazwą i skutkami. W profilu pseudonim, zdjęcie, język, motyw i ostatnia aktywność urządzeń.

**Powiadomienia** — Osobna strona w Holdzie, z przełącznikami w czterech grupach. Zmienia je tylko Keeper, dla wszystkich. Pozostali widzą je nieaktywne z wyjaśnieniem. Grupa ma ikonę, a szerszy rodzaj krótki opis pod nazwą. W systemie powiadomienie ma własny układ. Kolorowa etykieta mówi, co się stało, większy tekst podaje przedmiot, a obok jest ikona Holdu. Po rozwinięciu etykieta ma tło, a osoba inicjał. Nagrody są złote, kary i niewykonane zadania czerwone, reszta morska. Przypomnienie odlicza czas do terminu, gdy zostało mniej niż 24 godziny. Nagłówek podaje nazwę Holdu. Mała ikona to sam biały kontur rodzaju. Powiadomienia jednego Holdu tworzą grupę.

**Pierwszy start** — Język, pseudonim, opcjonalne zdjęcie lub „Połącz urządzenie”. Przy QR porównaj kody. Wyjaśnij utratę ostatniego urządzenia przed odłączeniem. Bez Holdu pokaż „Utwórz” i „Dołącz” przez link lub QR. Uprzedź o zużyciu zaproszenia i pokaż stan wniosku.

## Odbiór

- Przy standardowym tekście jedno stuknięcie wystarcza do zmiany zakładki, wykonania zadania, sprawdzenia odczytu lub otwarcia ról z Holdu. Dwa do dodania prostego zadania, deklaracji lub zmiany odbiorców, bez wpisywania tekstu.
- Sprawdź 320, 360 i 412 dp przy 100%, 130% i 200%, oba języki i motywy, długie nazwy, klawiaturę, brak sieci i uprawnień, ładowanie, puste wyniki, błąd i ponowienie. Przy dużym tekście pola formularza oraz nagroda i kara stają jedno pod drugim. Bez przewijania podstawowych akcji w bok, poza kolumnami i paskiem osób. Przy powiększeniu zachowaj treść i akcje.
- Sprawdź TalkBack, etykiety, fokus po zamknięciu, przytrzymanie i przenoszenie bez przeciągania.
