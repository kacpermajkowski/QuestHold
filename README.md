# QuestHold 0.8.24 · Wersja testowa

[Agent handoff](AGENTS.md) · [Specification](SPEC.md) · [Current progress](STATUS.md) · [MVP priorities](MVP.md) · [Detailed backlog](BACKLOG.md) · [UI principles and sources](design/PLAN-UI.md)

**Stan dystrybucji.** A i B domyślnie uruchamiają wariant chmurowy 0.8.24. Skrypt zachowuje dane i wznawia stan przez Quick Boot. Zamknij okna emulatorów normalnie i poczekaj na zapis przed kolejnym uruchomieniem. Opcja `-ColdBoot` pomija odczyt migawki, a `-Reinstall` wymusza ponowne zainstalowanie APK bez czyszczenia danych.

## Test na komputerze

Kliknij dwukrotnie [QuestHold.cmd](QuestHold.cmd) w głównym folderze projektu, aby uruchomić tylko emulator A. Skrypt wybiera najnowszy zarchiwizowany APK x86-64, sprawdza jego sumę kontrolną i zachowuje dane aplikacji. Jeśli emulator już działa, otworzy aplikację w tym samym oknie. Polecenie `.\QuestHold.cmd -Preview` sprawdza wybór bez uruchamiania emulatora.

Na tym komputerze uruchom w PowerShell z katalogu projektu `.\scripts\Emulators.ps1`. Skrypt używa dwóch emulatorów Android 13 Google APIs, QuestHold_Cloud_A i QuestHold_Cloud_B, na portach ADB 5554 i 5556. Lokalna para QuestHold_A i QuestHold_B zachowuje wcześniejsze profile i dane. Można ją uruchomić z parametrem `-Version 0.7.0` po zamknięciu pary chmurowej. Supabase przydziela chmurowym profilom nowe tożsamości.

1. Utwórz dwa różne profile. „Mam już profil” łączy dwa urządzenia z jedną osobą i służy do innego testu.
2. Na A wybierz „Nowy” i utwórz Hold. W sekcji Hold wybierz „Zaproś”, następnie „Utwórz jednorazowe z akceptacją” i „Kopiuj”. Wybierz „Inne”, żeby dostosować parametry.
3. Na B wybierz „Dołącz” i wklej link lub kod. Możesz również zeskanować QR.
4. Na A zaakceptuj wniosek bezpośrednio na liście holdów. W chmurze urządzenia pobierają zmiany z Supabase. Firebase sygnalizuje synchronizację w tle. Możesz też odświeżyć go ręcznie.
5. Na A wybierz „Role” przy nazwie holdu. Utwórz rolę, przypisz członka i ustaw uprawnienia. Znak ✓ daje uprawnienie, × je odbiera, a — pozostawia decyzję niższym rolom. Sprawdź efekt na B.
6. Dotknij awatara w nagłówku, żeby przejść do profilu, języka, urządzeń i motywu.

Debug na emulatorze z parametrem kompilacji `-PquestHoldLocal=true` lub bez konfiguracji Supabase łączy się przez adb reverse na porcie 17841 z lokalnym serwerem Node + PGlite. Symuluje on logowanie i wykonuje te same funkcje PostgreSQL. To środowisko testowe, bez gwarancji produkcyjnego uwierzytelniania. Używaj danych testowych. Baza pozostaje w .tools/relay-data. Po pobraniu danych aplikacja buforuje listy i kolejkuje dostępne operacje czatu oraz zadań, nagród i kar. Zarządzanie holdem, parowanie i wysłanie nowego pliku wymagają sieci. W razie konfliktu serwer przyjmuje pierwszą poprawną operację. Na fizycznym telefonie bez konfiguracji dostępny jest tylko profil lokalny.

Pakiety dla każdego checkpointu są w checkpoints/<wersja>/ na tym komputerze. Git śledzi źródła, tagi i SHA256SUMS.txt. Same pliki APK są lokalne. Po kompilacji trzech ABI skrypt `.\scripts\Checkpoint.ps1 -Version 0.8.24` sprawdza podpisy i odmawia nadpisania archiwum. Wymaga ANDROID_HOME i Build Tools 36.0.0.

Testowa aplikacja Android 9+ w Kotlinie i Jetpack Compose. Licencja [AGPL-3.0](LICENSE). Kierunek dalszych prac opisują [plan](PLAN.md) i [uprawnienia](UPRAWNIENIA.md).

## Test bez serwera

1. Zainstaluj APK właściwy dla procesora. Na współczesnych telefonach zwykle jest to arm64-v8a.
2. Przełącz język, wybierz zdjęcie i pseudonim. Pusty pseudonim powinien blokować zapis.
3. Zmień motyw i edytuj profil. Zamknij aplikację, uruchom ją ponownie w trybie samolotowym i sprawdź zachowanie danych.
4. Wersja lokalna wyświetla jedno urządzenie. Usunięcie danych aplikacji usuwa lokalną tożsamość. Do testów używaj danych przykładowych.

## Budowanie

Wymagane są JDK 21, Android SDK Platform 35, Build Tools 36.0.0 i ustawione ANDROID_HOME lub sdk.dir. Na Windows uruchom z katalogu projektu:

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

Pliki wynikowe znajdują się w app/build/outputs/apk/debug. Wersje testowe wymagają tego samego klucza debug do aktualizacji bez utraty danych.

## Test z serwerem

W projekcie testowym Supabase włącz Anonymous Sign-Ins i zastosuj wszystkie [migracje SQL](supabase/migrations) w kolejności nazw. Dodaj do lokalnego, ignorowanego przez Git pliku local.properties poniższe wpisy i przebuduj APK. Nie umieszczaj w APK sekretów serwera ani service_role.

```properties
SUPABASE_URL=https://PROJECT_REF.supabase.co
SUPABASE_PUBLISHABLE_KEY=sb_publishable_...
```

1. Na urządzeniu A utwórz profil. Po rejestracji pojawi się „Dodaj urządzenie”.
2. Na czystej instalacji B wybierz „Mam już profil”. Na A zeskanuj QR z B. Przed zatwierdzeniem porównaj kod na obu ekranach. QR jest poufny i ważny przez pięć minut.
3. Na B wybierz „Sprawdź połączenie”. Na A odśwież listę. Oba telefony powinny pokazywać dwa urządzenia i ten sam początkowy pseudonim.
4. Odłącz B z poziomu A. Odświeżenie na B powinno zakończyć się odmową. Odłączenie nie usuwa zdalnie lokalnej kopii profilu.
5. Sprawdź odmowę użycia wygasłego QR oraz próbę ponownego użycia już zatwierdzonego zaproszenia.

Test SQL na lokalnym PostgreSQL w PGlite używa testowej funkcji auth.uid(). Z katalogu głównego:

```powershell
npm.cmd install --prefix tests --ignore-scripts --no-save @electric-sql/pglite@0.6.3
node tests/devices.mjs
node tests/holds.mjs
node tests/chat.mjs
node tests/game.mjs
node tests/blobs.mjs
node tests/alerts.mjs
node tests/sync.mjs
node tests/storage.mjs
```

Przy działającym lokalnym serwerze na porcie 17841 uruchom także `.\gradlew.bat -PlocalIntegration=1 :app:testDebugUnitTest`. Scenariusze integracyjne używają jednorazowych tożsamości testowych i sprzątają utworzone holdy. Sprawdzają szyfrowanie i działanie klienta JVM. Android Keystore wymaga odrębnego testu na Androidzie.

## Testy funkcjonalne

- Zakładki Zadania, Czat, Nagrody, Kary i Hold są dostępne po otwarciu grupy. Od 0.6.2 kod zaproszenia można też podać jako 16 angielskich słów.
- W czacie wybór odbiorców pozostaje do następnej zmiany. Stuknięcie wyświetla czytających, przytrzymanie otwiera reakcje, szczegóły dostarczenia i akcje. Keeper odsłania rolę trzema stuknięciami. Wyjście lub utrata aktywności czyści ten wybór.
- Opis zadania składa się z dymków tekstowych i załączników. Menu dymka pozwala zmienić kolejność, edytować tekst lub usunąć element. Zapis zadania obejmuje też bieżący tekst w polu opisu. Wersja 0.8.3 sprawdza przy zapisie, czy od otwarcia formularza ktoś zmienił treść zadania.
- Zadanie bez przypisanego wykonawcy może mieć wielu chętnych i jednego zwycięzcę. Nagroda przepada po terminie, a kara powstaje raz. W trybie z dalszym wykonaniem zadanie pozostaje otwarte.
- Pierwsze zgłoszenie kary przez odbiorcę rozpoczyna 14 dni na sprzeciw. Dopiero po tym okresie bez sprzeciwu rusza pełny czas kary. Dawca może zacząć wcześniej. Test SQL przyspiesza koniec obu okresów w osobnej bazie.
- Włącz zgodę na powiadomienia z ekranu zadań lub profilu. Każda reguła może mieć osobny dźwięk i tekst na czacie. Zapisz regułę przyciskiem „Dodaj przypomnienie”, a następnie zapisz zadanie. Android może opóźniać alarmy, wyciszać powiadomienia albo umożliwić ich usunięcie.

## Opcjonalny FCM

Zarejestruj aplikację `app.questhold` w Firebase. Budowa z obsługą push wymaga czterech dodatkowych właściwości w local.properties. Są to FIREBASE_APP_ID, FIREBASE_PROJECT_ID, FIREBASE_SENDER_ID i FIREBASE_API_KEY. Nie umieszczaj kluczy serwerowych w APK.

Aby udostępnić pliki, w projekcie Supabase z aktywnym Storage wdróż [funkcję media](supabase/functions/media/index.ts). Ostatnia migracja tworzy prywatny bucket questhold-private. Brak wdrożenia funkcji uniemożliwi przesyłanie załączników w trybie chmurowym.

W Supabase funkcja [deliver](supabase/functions/deliver/index.ts) używa sekretów FCM_SERVICE_ACCOUNT (JSON z kontem usługi) i QUESTHOLD_CRON_SECRET. Po wdrożeniu wywołuj ją przez Supabase Cron metodą POST z nagłówkiem x-questhold-cron zawierającym sekret. W aktualnym wdrożeniu zadanie `questhold-deliver` działa co minutę i pobiera sekret z Vault. Wysyłany jest sygnał synchronizacji bez treści. Bez harmonogramu terminy rozliczane są przy odczycie bądź zmianie danych. Do testu FCM używamy obrazu Google APIs.

## Ograniczenia

- To wersja debug. Supabase i Firebase są skonfigurowane do testów. Audyt bezpieczeństwa pozostaje do wykonania. Nie używaj poufnych danych. Do publicznego wydania potrzebne są osobne podpisy, weryfikacja numerem telefonu i testy na fizycznych urządzeniach.
- Treść każdej wersji wiadomości otrzymuje osobny klucz AES-GCM. Od 0.8.1 urządzenie nadawcy tworzy klucz dla każdej roli i wymienia go po zmianie składu, urządzeń lub Keepera oraz po restarcie procesu. Klucz wiadomości jest opakowany kluczem nadawcy. Koperty libsignal dostarczają oba składniki uprawnionym urządzeniom. Starsze klienty i odbiorcy historii otrzymują pojedyncze klucze wiadomości. Od 0.8.2 zgodne urządzenia używają trwałych sesji libsignal dla czatu. Stan sesji i klucze odczytanych wiadomości są zapisywane w zaszyfrowanym magazynie urządzenia. Historia dla nowych członków wymaga dostępności uprawnionego urządzenia z poprzednimi kluczami i otwarcia odpowiedniej historii. Nie ma gwarancji usunięcia kopii offline. Serwer widzi metadane, w tym pseudonimy i role.
- Lokalna pamięć korzysta z zaszyfrowanych plików i Android Keystore. Załączniki mają limit 8 MB i roboczy okres przechowywania 30 dni. Tryb lokalny przechowuje zaszyfrowane kopie w PGlite. Wariant chmurowy używa prywatnego Supabase Storage. Wymaga jeszcze testu na rzeczywistym projekcie i pomiaru limitów Free. Automatyczne sprzątanie jest częścią harmonogramu funkcji deliver. Wyszukiwanie obejmuje załadowany wycinek rozmowy. Starsze wiadomości można pobierać kolejnymi stronami.
- Dostępne są wiadomości tekstowe, załączniki, nagrania, reakcje i dziewięć wbudowanych naklejek. Naklejki można wysyłać z podpisem i wybierać offline. Rozmowy audio i wideo oraz wątki prywatne pozostają do ustalenia. Przypomnienia cykliczne i kolory ról mają ograniczone możliwości konfiguracji. Synchronizacja korzysta z odpytywania. Dostęp do plików spoza bufora i historia zależą od sieci.
