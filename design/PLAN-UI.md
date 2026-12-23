# QuestHold · interfejs Androida

[Reguły produktu](../SPEC.md) · [Uprawnienia](../UPRAWNIENIA.md)

Aktualne ekrany zapisuje `.\q screens`. [Makieta](preview.html) i jej [podgląd](ekrany.png) pokazują pierwszy projekt sprzed zmian. Używaj wspólnych komponentów Compose, polskiego i angielskiego oraz obu motywów.

## Układ i wygląd

- Odstępy w dp — 4 między powiązanymi liniami lub dymkami, 8 między ikoną i opisem, 12 wewnątrz dymka i za awatarem, 16 przy krawędzi i nad grupą, 24 między sekcjami formularza, 32 na starcie lub w pustym widoku.
- Wiersz odpowiada za odstępy. Bez osobnych kart. Cień tylko pod panelem nad treścią. Ikona 20–22 dp w kolumnie 48 dp. Tekst i separator od 52 dp. Typowy wiersz dwuliniowy 64 dp, po 10 dp w pionie. Ustawienia od 56 dp. Treść może zwiększyć wysokość.
- Systemowy krój z polskimi znakami. Rozmiar i interlinia w sp — ekran 25/32, panel 19/25, wiersz 16/22, wiadomość 15/21, opis 13/18, nawigacja 12/16. Interlinię podawaj względem rozmiaru, a tekst w stałym kształcie (inicjały, ikona Holdu) w dp. Wyróżnij tytuł i wybór. Promienie w dp — pola i przyciski 10, dymki 14, góra panelu 22.
- Morski akcent oznacza wybór lub działanie. Zaległość oznacz też tekstem i zegarem. Kontrast tekstu minimum 4,5∶1. Niezachodzące pola dotyku od 48 × 48 dp.

| Kolor | Jasny | Ciemny |
|---|---|---|
| Tło | `#FFFFFF` | `#151E1C` |
| Tekst | `#172C27` | `#EFF5F1` |
| Opis | `#54665F` | `#B0C2BA` |
| Akcja | `#106453` | `#8DDCC1` |
| Własny dymek | `#E3F2EB` | `#204339` |
| Błąd | `#A23629` | `#FFAB9D` |

Przyciski mają trzy wagi. Wypełnienie dla głównej akcji, ton dla przydatnych, sam tekst dla rzadkich i niszczących. Wypełniony znacznik oznacza zakończone zadanie, więc przycisk wykonania ma obrys. W archiwum haczyk oznacza wykonanie w terminie, zegar z haczykiem w prawym dolnym rogu wykonanie po terminie, a zegar z krzyżykiem anulowanie lub porażkę. Czas wpisuje się w minutach, godzinach lub dniach.

## Nawigacja

Nagłówek 56 dp zawiera wybór Holdu, profil oraz na Tablicy i czacie wyszukiwanie. Odświeżanie gestem lub z menu Holdu. Zmiana Holdu zachowuje zakładkę i osobne pozycje list. Brak sieci sygnalizuj tylko podczas problemu.

Dolny pasek około 60 dp plus gesty systemowe. Kolejno Tablica, Czat, Hold. Wybór oznacz ikoną, podpisem i kreską. Nazwij aktywną sekcję w TalkBack.

Wstecz zamyka kolejno klawiaturę, panel i szczegóły, a na Tablicy potem wyszukiwanie, filtry, widok i wybrany rodzaj. Edytor ma jeden nagłówek z powrotem i zapisem. Ostrzegaj przed utratą zmian. Link lub powiadomienie otwiera właściwy Hold i obiekt po sprawdzeniu dostępu.

## Ekrany

**Wszędzie** — Po otwarciu od razu pokaż ostatnio zapisaną treść i odśwież ją w tle. Pasek ładowania tylko wtedy, gdy nie ma czego pokazać. Wynik działania pokaż od razu. Po odmowie serwera przywróć wpis i podaj powód.

**Tablica** — Zadania, nagrody i kary na jednej liście. W pierwszym wierszu filtry „Zadania”, „Nagrody”, „Kary” z obrysem i „Dodaj”. Bez wybranego filtra widać wszystko, a ponowne stuknięcie go wyłącza. Pod nimi jedne wspólne widoki: Aktywne, Dla mnie, Ode mnie, Archiwum. Nie dodawaj kolejnego poziomu zakładek. Kolejność grup: Twoja decyzja, prośby o realizację, zadania według terminu, kary w toku, oczekujące kary, nagrody do odebrania, oczekujące na decyzję innych, przyznane przeze mnie, pozostałe. Pomijaj puste grupy. Nagrodę oznacz prezentem, karę klepsydrą. Archiwum dziel na miesiące, z filtrem stanu i „Tylko dla mnie”.

**Zadania** — Grupuj według terminu od zaległych przez dzisiaj, jutro i późniejsze po bezterminowe. Po lewej daj uprawnionym akcję wykonania, pozostałym pokaż wykonawcę. Tytuł otwiera szczegóły z deklaracją podjęcia. Pokaż utratę nagrody i naliczenie kary. Wykonane zadanie zostaje na miejscu z wypełnionym znacznikiem i przekreślonym tytułem do wyjścia z listy. Po powrocie przez godzinę jest w swojej grupie pod niewykonanymi, potem w archiwum. Stuknięcie znacznika cofa wykonanie, w archiwum robi to przycisk w szczegółach. Pytaj tylko wtedy, gdy cofnięcie ma dodatkowy skutek. Potwierdzaj anulowanie.

**Dodawanie** — „Dodaj” otwiera zadanie albo rodzaj z filtra. W formularzu można zmienić rodzaj bez utraty nazwy i wpisanych pól. Fokus w tytule. Pokaż zleceniodawcę (domyślnie „Ty”), wykonawcę, termin i widoczność. Pozwól zapisać poprawne dane z klawiatury. Zmiana osoby nie rozszerza widoczności. „Więcej opcji” zachowuje szkic i otwiera opis, pliki, nagrodę, karę, odnowienia i przypomnienia. Przy karze wskaż brak terminu lub wykonawcy.

**Czat** — Przytrzymanie „Wyślij” rozwija nad przyciskiem wybór odbiorców z nazwą, kolorem i członkami roli. Można przesunąć palec na wiersz i puścić albo puścić i stuknąć. Wybór nie wysyła wiadomości. Gdy odbiorcą nie jest cały Hold, etykieta „Tylko: rola” zostaje w polu, otwiera wybór, a krzyżyk przywraca cały Hold. Zapamiętaj odbiorców w Holdzie. Przy otwartej klawiaturze ukryj pasek zakładek. Po utracie prawa wysyłki wymagaj jawnego wyboru. Pole rośnie do pięciu linii. Załączniki po lewej, wysyłka lub mikrofon po prawej. Pokaż podgląd cytatu i pliku. Zmiana odbiorców, daty lub zdarzenie przerywa grupę.

Dotknięcie mikrofonu od razu rozwija go w górę i w dół. Przeciągnięcie w dół nagrywa, w górę dyktuje. Stuknięcie zostawia oba wybory otwarte. Nagrywanie zastępuje pole paskiem z poziomem głosu, czasem, usunięciem, pauzą i wysłaniem. Nagranie to osobna wiadomość z odtwarzaniem w dymku, nie załącznik. Dyktowanie zostawia pole i pokazuje tylko „Zakończ”. Słowa pojawiają się w polu w trakcie mówienia. Powiedz, gdy mowę rozpoznaje usługa telefonu poza urządzeniem.

Stuknięcie pokazuje czytających, przytrzymanie otwiera reakcje, odpowiedź, pełne potwierdzenia i dozwolone akcje. Odczyt Keepera oznacz opisaną tarczą. Ukryty dymek ujawnia tylko rolę. Trzy stuknięcia Keepera odsłaniają rolę na sesję. Zmiana Holdu lub utrata dostępu czyści podglądy. Rozróżnij oczekiwanie na klucze od „Poproś o plik”, „Oczekiwanie na nadawcę” i „Brak kopii”.

**Nagrody i kary** — W wierszu nazwa, druga strona, stan, właściwy licznik i jedna najczęstsza akcja. Rozróżnij czas na sprzeciw od czasu wykonania. Pokaż sprzeciw od razu. W szczegółach podaj datę, godzinę i pozostałe działania według wagi. Przed potwierdzeniem wyjaśnij skutek zgłoszenia lub rozpoczęcia.

**Hold i profil** — Jedna lista administracji z licznikami, wyszukiwaniem osób i uprawnieniami według priorytetu. Pokaż wynik dziedziczenia. Przytrzymanie roli podnosi ją do przeciągnięcia, a role, które można przestawić, lekko się kołyszą. „Zaproś” otwiera wybór lub formularz. Dopiero utworzenie zapisuje zaproszenie. Usuwanie Holdu na końcu ustawień z nazwą i skutkami. W profilu pseudonim, zdjęcie, język, motyw i ostatnia aktywność urządzeń. Innym pokaż tylko liczbę urządzeń.

**Powiadomienia** — Osobna strona w profilu i w Holdzie, z przełącznikami w czterech grupach. W Holdzie Keeper przełącza „Dla mnie” i „Dla całego Holdu”. Gdy Hold czegoś nie wysyła albo jest to wyłączone w profilu, przełącznik jest nieaktywny i podaje powód. Grupa ma ikonę, a szerszy rodzaj krótki opis pod nazwą. W systemie powiadomienie ma własny układ. Kolorowa etykieta mówi, co się stało, większy tekst podaje przedmiot, a obok jest ikona Holdu. Po rozwinięciu etykieta ma tło, a osoba inicjał. Nagrody są złote, kary i niewykonane zadania czerwone, reszta morska. Przypomnienie odlicza czas do terminu, gdy zostało mniej niż 24 godziny. Nagłówek podaje nazwę Holdu. Mała ikona to sam biały kontur rodzaju. Powiadomienia jednego Holdu tworzą grupę.

**Pierwszy start** — Język, pseudonim, opcjonalne zdjęcie lub „Połącz urządzenie”. Przy QR porównaj kody. Wyjaśnij utratę ostatniego urządzenia przed odłączeniem. Bez Holdu pokaż „Utwórz” i „Dołącz” przez link, QR lub frazę. Uprzedź o zużyciu zaproszenia i pokaż stan wniosku.

## Odbiór

- Przy standardowym tekście jedno stuknięcie wystarcza do zmiany zakładki, wykonania zadania, sprawdzenia odczytu lub otwarcia ról z Holdu. Dwa do dodania prostego zadania, deklaracji lub zmiany odbiorców, bez wpisywania tekstu.
- Sprawdź 320, 360 i 412 dp przy 100%, 130% i 200%, oba języki i motywy, długie nazwy, klawiaturę, brak sieci i uprawnień, ładowanie, puste wyniki, błąd i ponowienie. Na 360 × 800 dp przy 100% zmieść pięć pełnych typowych zadań. Bez przewijania podstawowych akcji w bok. Przy powiększeniu zachowaj treść i akcje.
- Sprawdź TalkBack, etykiety, fokus po zamknięciu, przytrzymanie i dostępny gest Keepera bez przypadkowego odblokowania.
