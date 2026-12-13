# QuestHold · Uprawnienia do akceptacji

„Tak” i „Nie” oznaczają początkowe ustawienia Default. Keeper może je zmieniać. Role dodatkowe startują z „Nie ustawiono”. Każde uprawnienie rozstrzyga pierwsze jawne Tak lub Nie od góry stosu. Default jest zawsze na dole i nie ma opcji „Nie ustawiono”. Keeper należy do Default. Niezmienna rola Keeper ma najwyższy priorytet i przyznaje wszystkie uprawnienia. Ról systemowych nie można przypisać, odebrać ani usunąć.

## Hold i role

| Uprawnienie | Default |
|---|---|
| Zmiana nazwy, ikony i opisu | Nie |
| Zmiana limitu członków | Nie |
| Usuwanie członków | Nie |
| Banowanie | Nie |
| Cofanie banów | Nie |
| Tworzenie niższych ról | Nie |
| Edycja nazwy, koloru, trybu i ustawień czatu niższych ról | Nie |
| Zmiana uprawnień niższych ról | Nie |
| Zmiana kolejności niższych ról | Nie |
| Usuwanie niższych ról | Nie |
| Zarządzanie członkostwem niższych ról | Nie |

Proponowana granica delegacji to rola, która skutecznie przyznała dane uprawnienie. Zmiany tylko poniżej niej. Nie można modyfikować własnych przypisań, nadawać praw, których samemu się nie ma, ani obchodzić ograniczeń przez zmianę kolejności, wyjątki, zaproszenie czy usunięcie roli. Moderacja dotyczy tylko osób o niższej najwyższej roli. Tryb listy włącza wybrane osoby, tryb wyjątków obejmuje wszystkich poza wykluczonymi.

Tylko Keeper przekazuje własność, usuwa hold, zmienia Default i decyduje o ponowieniu zgłoszeń po sprzeciwie. Wyjście z holdu i zarządzanie własnymi urządzeniami nie zależą od ról.

## Zaproszenia

| Uprawnienie | Default |
|---|---|
| Tworzenie jednorazowego zaproszenia z akceptacją, bez dodatkowej roli | Tak |
| Ustawienie wielu użyć lub braku limitu | Nie |
| Pominięcie akceptacji | Nie |
| Nadanie dodatkowej roli przez zaproszenie | Nie |
| Cofnięcie własnego zaproszenia | Tak |
| Przeglądanie i cofanie cudzych zaproszeń | Nie |
| Przyjmowanie i odrzucanie wniosków | Nie |

Opcje rozszerzone wymagają prawa tworzenia. Nadanie roli wymaga także prawa zarządzania jej członkostwem. Termin ważności jest dostępny przy każdym zaproszeniu.

## Zadania i przypomnienia

| Uprawnienie | Default |
|---|---|
| Tworzenie zadań ze sobą jako zleceniodawcą | Tak |
| Wskazanie innego zleceniodawcy | Nie |
| Przypisanie wykonawcy | Tak |
| Ograniczenie widoczności | Tak |
| Dodanie nagrody | Tak |
| Dodanie kary | Tak |
| Ustawienie odnawiania | Tak |
| Ustawienie zwykłych powiadomień | Tak |
| Ustawienie trwałych powiadomień | Tak |
| Użycie własnego dźwięku | Tak |
| Zapętlenie dźwięku trwałego powiadomienia | **Nie** |
| Oznaczenie własnego zadania jako nieudanego | Tak |
| Oznaczenie cudzego widocznego zadania jako nieudanego | Nie |
| Usuwanie własnych zadań | Nie |
| Usuwanie cudzych widocznych zadań | Nie |

Archiwizacja wynika ze statusu końcowego. Własne zadanie na potrzeby archiwizacji oznacza zadanie utworzone przez daną osobę. Edycja należy do zleceniodawcy oraz Keepera. Tylko zleceniodawca może anulować zadanie. Zadanie dla siebie nie przyznaje nagrody ani kary. Edycja respektuje te same ograniczenia opcji co formularz tworzenia. Wykonanie zależy od przypisania i widoczności. Deklaracja zamiaru niczego nie rezerwuje.

## Nagrody i kary

| Uprawnienie | Default |
|---|---|
| Ręczne przyznawanie nagród | Tak |
| Wskazanie innej osoby jako dawcy nagrody | Nie |
| Usuwanie własnych przyznanych nagród | Nie |
| Usuwanie innych widocznych nagród | Nie |
| Ręczne nakładanie kar | Tak |

Ręczne nakładanie kar przez wszystkich to propozycja do akceptacji. Dawca kary może ją usunąć, anulować, rozpocząć, skrócić lub zakończyć wcześniej. Sam odbiorca nie może usunąć kary. Realizacja, zgłoszenie i sprzeciw wynikają z udziału w konkretnej nagrodzie lub karze. Żadna rola dodatkowa nie pomija 14-dniowego okresu w imieniu uczestnika.

## Czat

| Uprawnienie | Default |
|---|---|
| Wysyłanie wiadomości | Tak |
| Wysyłanie do określonej roli | Tak |
| Dodawanie multimediów, plików i nagrań | Tak |
| Reagowanie na wiadomości | Tak |
| Edycja własnych wiadomości | Tak |
| Usuwanie własnych wiadomości dla wszystkich | Tak |
| Usuwanie cudzych widocznych wiadomości | Nie |
| Przypinanie i odpinanie wiadomości | Nie |

Odczyt wynika z widoczności i kluczy. Wyłączenie wysyłania pozostawia tryb odczytu bez publikowania reakcji, odpowiedzi ani edycji. Rola odbiorców może zezwolić na wiadomości od osób spoza roli. Nie daje to nadawcy dostępu do pozostałych wiadomości tej roli. Uprawnienie moderacyjne samo w sobie nie odsłania treści.
