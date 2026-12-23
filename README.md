# QuestHold

Aplikacja na Androida 9+ do wspólnych zadań, nagród, kar i rozmów w grupach (Holdach). Wersja testowa debug. Używaj danych przykładowych. [Licencja AGPL-3.0](LICENSE).

[Stan prac](STATUS.md) · [Wymagania](SPEC.md) · [Kolejka prac](BACKLOG.md) · [Interfejs](design/PLAN-UI.md) · [Proces zmian](WORKFLOW.md) · [Instrukcje dla agentów](AGENTS.md) · [Mapa projektu](BRIEF.md)

## Budowanie

Wymagane są JDK 21, Android SDK Platform 35, Build Tools 36.0.0 oraz `ANDROID_HOME` lub `sdk.dir`. Uruchamiaj polecenia w PowerShell z katalogu projektu.

- **Bez chmury** użyj `.\gradlew.bat -PquestHoldLocal=true :app:testDebugUnitTest :app:assembleDebug`. Lokalny serwer Node i PGlite korzysta z portu 17841 i katalogu `.tools/relay-data`. Na telefonie bez serwera działa tylko profil lokalny.
- **Z chmurą** skonfiguruj [Supabase i Firebase](supabase/README.md), następnie uruchom `.\q build`. Skrypt używa pamięci podręcznej Gradle w trybie offline. Przy pierwszym pobieraniu zależności użyj `.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug`.

APK dla arm64-v8a, armeabi-v7a i x86_64 trafiają do `app/build/outputs/apk/debug/`, a każda kompilacja zastępuje poprzednie. Wersje oznaczają tagi Git. Aktualizacja bez utraty danych wymaga tego samego klucza podpisu.

## Testy lokalne

Do testów SQL i integracyjnych potrzebny jest Node.js. Zainstaluj PGlite poleceniem `npm.cmd install --prefix .tools --ignore-scripts --no-save @electric-sql/pglite@0.6.3`.

| Polecenie | Zakres |
|---|---|
| `.\q test` | Testy JVM bez integracji, z konfiguracją chmurową |
| `.\q integration` | Pełne testy JVM z tymczasową bazą w pamięci |
| `.\q screens [opcje]` | Zrzuty prawdziwych ekranów bez urządzenia, w `.tools/screens`. Opcje łącz myślnikiem: `en`, `dark`, `large` (tekst 200%), `narrow` (320 dp), `instant` (tylko sprawdzenie natychmiastowych wyników). Pierwsze uruchomienie wymaga pobrania Robolectric poleceniem `.\gradlew.bat :app:testDebugUnitTest -Pscreens=all` |
| `.\q sql all` | devices, holds, game, chat, alerts, storage, sync, blobs, polling, rules |
| `.\q sql concurrency` | Równoczesne działania w prawdziwym Postgresie. Wymaga uruchomionego Dockera i obrazu `postgres:17` |
| `.\q sql <nazwa>` | Jeden zestaw, na przykład `.\q sql polling` |
| `.\q one <klasa lub klasa.test>` | Jedna klasa lub jeden test z tymczasową bazą |
| `.\q look "chat; quest" [en,pl-dark]` | Wybrane ekrany na jednym obrazku `.tools/look/sheet.png`. Szczegóły w [procesie zmian](WORKFLOW.md) |
| `.\q results` | Ostatni raport JVM bez kompilacji |

## Test ręczny na tym komputerze

Po uzyskaniu zgody na emulatory i ADB użyj [QuestHold.cmd](QuestHold.cmd) dla jednego urządzenia lub `.\scripts\Emulators.ps1` dla dwóch. Oba używają APK z ostatniego `.\q build` i instalują je ponownie tylko wtedy, gdy różni się od zainstalowanego. Para chmurowa korzysta z Google APIs. Opcja `-ColdBoot` pomija migawkę, a `-Reinstall` ponawia instalację bez czyszczenia danych.

1. Utwórz dwa różne profile. Na A utwórz Hold i zaproś B. Na B dołącz przez link, kod lub QR. Na A zatwierdź wniosek.
2. Przypisz B rolę. Sprawdź widoczność zadania i wiadomości przed zmianą uprawnień i po niej. Zleć zadanie, wykonaj je na B i sprawdź wynik w archiwum.
3. Osobno sprawdź połączenie urządzeń. Na czystym B wybierz „Mam już profil”. Zeskanuj poufny QR na A w ciągu pięciu minut i porównaj kody. Sprawdź liczbę urządzeń, odłączenie B i odmowę ponownego użycia QR.

## Instalacja i odzyskiwanie

- **Instalacja** — Wybierz APK zgodne z procesorem, w większości telefonów arm64-v8a. Zezwól Androidowi na instalację z tego źródła. Przy pierwszym uruchomieniu utwórz profil lub połącz go z telefonem, który już go ma.
- **Aktualizacja** — Zainstaluj nowe APK na starym. Nie odinstalowuj aplikacji ani nie czyść jej danych, bo usuwa to klucze i niewysłane zmiany.
- **Drugie urządzenie** — Nie ma hasła ani odzyskiwania przez serwer. Połącz drugi telefon w profilu, zanim będzie potrzebny. Po utracie jednego odłącz go z drugiego.
- **Utrata wszystkich urządzeń** — Profilu nie da się odzyskać. Utwórz nowy i poproś o zaproszenie. Jeśli był Keeperem, nikt inny nie przejmie Holdu, dlatego przekaż go wcześniej.

## Ograniczenia

Historia wymaga dostępnego urządzenia z kluczami. Serwer widzi metadane, w tym pseudonimy i role. Odłączenie urządzenia nie usuwa zdalnie kopii offline. Załączniki mają limit 8 MiB i planowany okres przechowywania 30 dni. Dostęp do starszych stron czatu i plików spoza pamięci podręcznej wymaga sieci. Android może opóźniać przypomnienia. Jeśli telefon nie rozpoznaje języka offline, dyktowanie może wysłać dźwięk do jego usługi mowy.
