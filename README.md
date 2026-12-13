# QuestHold 0.1.0 · Etap 1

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

W projekcie testowym Supabase włącz Anonymous Sign-Ins i zastosuj [migrację](supabase/migrations/202612130001_devices.sql). Dodaj do lokalnego, ignorowanego przez Git pliku local.properties poniższe wpisy i przebuduj APK. Nie umieszczaj w APK sekretów serwera ani service_role.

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
```

## Granice obecnej wersji

- Klucz urządzenia libsignal oraz prywatny stan aplikacji są przechowywane w pliku szyfrowanym AES-GCM z kluczem Android Keystore. Jednorazowe sesje Signal służą do przekazania początkowego pseudonimu i klucza profilu. Zdjęcie i późniejsze zmiany profilu pozostają lokalne.
- Backend zna identyfikatory, modele urządzeń, klucze publiczne i czas ostatniej synchronizacji. Parowanie wymaga sieci. Poświadczenia nie dają dostępu do tabel prywatnych przez publiczne API.
- RoleKeys i przekazanie klucza nagrody to prototypy sprawdzane testami JVM. Nie są jeszcze podłączone do członkostw i interfejsu. Przed wydaniem potrzebne są trwałe sesje czatu, dystrybucja kluczy, rotacja po odłączeniu, testy na urządzeniach i przegląd bezpieczeństwa.
- Holdy, zadania, czat, nagrody, kary i FCM są przewidziane w kolejnych etapach. To wydanie debug nie służy do danych wrażliwych.
