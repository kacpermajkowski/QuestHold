# QuestHold 0.2.0 · Holdy i role

## Test na komputerze

Na tym komputerze uruchom w PowerShell z katalogu projektu `.\scripts\Emulators.ps1`. Skrypt korzysta z lokalnego SDK i obrazu AOSP Android 13 w .tools, dwóch osobnych AVD QuestHold_A i QuestHold_B oraz Node i PGlite w .tools/node_modules. Nie czyści danych przy ponownym uruchomieniu. Porty ADB to 5554 i 5556.

1. Utwórz dwa różne profile. „Mam już profil” łączy dwa urządzenia z jedną osobą i służy do innego testu.
2. Na A załóż hold, otwórz Zaproszenia i wygeneruj zaproszenie z akceptacją. Przytrzymaj kod pod QR, zaznacz i skopiuj.
3. Na B wybierz Dołącz do holdu i wklej kod. Działa również link questhold://join/ z 32-znakowym kodem bez myślników.
4. Na A odśwież listę i zaakceptuj wniosek w sekcji Członkowie. Na B naciśnij ikonę odświeżenia.
5. Na A utwórz rolę, otwórz ją ponownie i przydziel osobie B. Ustaw uprawnienia. Po odświeżeniu sprawdź efekty na B.

Debug na emulatorze bez konfiguracji Supabase łączy się przez adb reverse na porcie 17841 z lokalnym serwerem Node + PGlite. Symuluje on logowanie i wykonuje te same funkcje PostgreSQL. To środowisko testowe, bez gwarancji produkcyjnego uwierzytelniania. Używaj danych testowych. Baza pozostaje w .tools/relay-data. Zmiany wymagają połączenia, odczyt korzysta z ostatniej zapisanej kopii, odświeżanie jest ręczne. Na fizycznym telefonie bez konfiguracji dostępny jest tylko profil lokalny.

Pakiety dla każdego checkpointu są w checkpoints/<wersja>/ na tym komputerze. Git śledzi źródła, tagi i SHA256SUMS.txt. Same pliki APK są lokalne. Po kompilacji trzech ABI skrypt `.\scripts\Checkpoint.ps1 -Version 0.2.0` sprawdza podpisy i odmawia nadpisania archiwum. Wymaga ANDROID_HOME i Build Tools 36.0.0.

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

W projekcie testowym Supabase włącz Anonymous Sign-Ins i zastosuj kolejno [migrację urządzeń](supabase/migrations/202612130001_devices.sql) i [migrację holdów](supabase/migrations/202612130002_holds.sql). Dodaj do lokalnego, ignorowanego przez Git pliku local.properties poniższe wpisy i przebuduj APK. Nie umieszczaj w APK sekretów serwera ani service_role.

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
```

## Granice obecnej wersji

- Klucz urządzenia libsignal oraz prywatny stan aplikacji są przechowywane w pliku szyfrowanym AES-GCM z kluczem Android Keystore. Jednorazowe sesje Signal służą do przekazania początkowego pseudonimu i klucza profilu. Zdjęcie i późniejsze zmiany profilu pozostają lokalne.
- Backend zna identyfikatory, modele urządzeń, klucze publiczne i czas ostatniej synchronizacji. Parowanie wymaga sieci. Poświadczenia nie dają dostępu do tabel prywatnych przez publiczne API.
- RoleKeys i przekazanie klucza nagrody to prototypy sprawdzane testami JVM. Nie są jeszcze podłączone do członkostw i interfejsu. Przed wydaniem potrzebne są trwałe sesje czatu, dystrybucja kluczy, rotacja po odłączeniu, testy na urządzeniach i przegląd bezpieczeństwa.
- Nazwy, opisy grup, pseudonimy i konfiguracja ról są obecnie metadanymi serwera. Zaproszenie używa kodu szesnastkowego, linku lub QR. Integracja dystrybucji kluczy z rolami, kolejka offline, czat, zadania, nagrody, kary i FCM pozostają w planie.
