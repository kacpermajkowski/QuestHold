# QuestHold · Uprawnienia

Listy pokazują początkowe ustawienia Default, zgodne z [Permissions.kt](app/src/main/java/app/questhold/Permissions.kt). Keeper może je zmieniać. Role dodatkowe startują z „Nie ustawiono”. Rozstrzyga pierwsze jawne Tak lub Nie od góry stosu. Default jest zawsze na dole i ma tylko Tak lub Nie. Keeper należy do Default, ma najwyższy priorytet i wszystkie uprawnienia. Ról systemowych nie można przypisać, odebrać ani usunąć.

## Hold i role

- **Nie** — zmiana nazwy, ikony i opisu; zmiana limitu członków; usuwanie członków; banowanie; cofanie banów; tworzenie niższych ról; edycja nazwy, koloru, trybu i ustawień czatu niższych ról; zmiana uprawnień niższych ról; zmiana kolejności niższych ról; usuwanie niższych ról; zarządzanie członkostwem niższych ról.

Delegowanie sięga tylko ról poniżej tej, która przyznała dane uprawnienie. Nie można zmieniać własnych przypisań, nadawać praw, których samemu się nie ma, ani obchodzić ograniczeń kolejnością, wyjątkami, zaproszeniem czy usunięciem roli. Moderacja dotyczy tylko osób o niższej najwyższej roli. Rola obejmuje wybrane osoby albo wszystkich poza wykluczonymi.

Tylko Keeper przekazuje własność, usuwa Hold, zmienia Default decyduje o ponowieniu zgłoszeń po sprzeciwie i wybiera, jakie powiadomienia wysyła Hold. Wyjście z Holdu i własne urządzenia nie zależą od ról.

## Zaproszenia

- **Tak** — tworzenie jednorazowego zaproszenia z akceptacją, bez dodatkowej roli; cofnięcie własnego zaproszenia.
- **Nie** — ustawienie wielu użyć lub braku limitu; pominięcie akceptacji; nadanie dodatkowej roli przez zaproszenie; przeglądanie i cofanie cudzych zaproszeń; przyjmowanie i odrzucanie wniosków.

Opcje rozszerzone wymagają prawa tworzenia. Nadanie roli wymaga też prawa zarządzania jej członkostwem. Termin ważności jest dostępny zawsze. Link znika od razu, gdy jego twórca straci którekolwiek potrzebne prawo, i nie wraca po jego odzyskaniu. Gdy zapraszający stracił prawo do nadania roli z prośby, przyjąć lub odrzucić ją może tylko Keeper.

## Zadania i przypomnienia

- **Tak** — tworzenie zadań ze sobą jako zleceniodawcą; przypisanie wykonawcy; ograniczenie widoczności; dodanie nagrody; dodanie kary; ustawienie odnawiania; ustawienie zwykłych przypomnień; ustawienie trwałych przypomnień; użycie własnego dźwięku; oznaczenie własnego zadania jako nieudanego.
- **Nie** — wskazanie innego zleceniodawcy; zapętlenie dźwięku trwałego przypomnienia; oznaczenie cudzego widocznego zadania jako nieudanego; usuwanie własnych zadań; usuwanie cudzych widocznych zadań.

Edytuje, przenosi na inny dzień i przekazuje innej osobie tylko zleceniodawca, z tymi samymi ograniczeniami co przy tworzeniu. Keeper też nie może tego robić w cudzym zadaniu. Przekazanie wymaga prawa przypisania wykonawcy. Anuluje tylko zleceniodawca. Wykonanie zależy od przypisania i widoczności. Przez 24 godziny może je cofnąć tylko osoba, która je oznaczyła, albo twórca zadania. Keeper i zleceniodawca nie mają tu dodatkowego prawa. Deklaracja zamiaru niczego nie rezerwuje. „Własne” przy oznaczaniu porażki i usuwaniu znaczy utworzone przez tę osobę. Zadanie dla siebie nie daje nagrody ani kary.

## Nagrody i kary

- **Tak** — ręczne przyznawanie nagród; ręczne nakładanie kar.
- **Nie** — wskazanie innej osoby jako dawcy nagrody; usuwanie własnych przyznanych nagród; usuwanie innych widocznych nagród.

Przy tworzeniu nagrody lub kary wybiera się, kto ją zaczyna:

- **Od razu** — zaczyna się sama w chwili przyznania.
- **Odbiorca** — nagrodę odbiera odbiorca. Karę zaczyna tylko on, bez zgody dawcy. Nie może tego zrobić nawet Keeper.
- **Dawca** — zaczyna dawca albo Keeper, jeśli sam nie jest odbiorcą. Odbiorca może poprosić o rozpoczęcie.

Trwającą nagrodę może zakończyć odbiorca, dawca lub Keeper. Dawca kary i Keeper mogą ją usunąć, anulować, skrócić lub zakończyć wcześniej. Odbiorca nie może jej usunąć. Przekazanie zadania innej osobie usuwa karę, którą już za nie naliczono. Realizacja, zgłoszenie i sprzeciw wynikają z udziału w nagrodzie lub karze. Żadna rola nie pomija 14 dni w imieniu uczestnika.

## Czat

- **Tak** — wysyłanie wiadomości; wysyłanie do określonej roli; dodawanie multimediów, plików i nagrań; reagowanie na wiadomości; edycja własnych wiadomości; usuwanie własnych wiadomości dla wszystkich.
- **Nie** — usuwanie cudzych widocznych wiadomości; przypinanie i odpinanie wiadomości.

Odczyt wynika z widoczności i kluczy. Bez prawa wysyłania zostaje sam odczyt, bez reakcji, odpowiedzi i edycji. Rola może przyjmować wiadomości od osób spoza niej. Nadawca nie widzi wtedy pozostałych wiadomości tej roli. Moderacja nie odsłania treści.
