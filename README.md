# HomeBudget

Natywna aplikacja do domowego budżetu na Androida 10 i nowszego. Budżety prywatne działają lokalnie. Budżety współdzielone synchronizują się z telefonem właściciela przez domowe Wi-Fi. Aplikacja oferuje interfejs polski i angielski oraz walutę PLN.

## Kompilacja

Potrzebujesz JDK 17 lub 21, Android SDK Platform 35 i Build Tools 35.0.0. Otwórz ten katalog w Android Studio albo ustaw `ANDROID_HOME` na katalog SDK. Wrapper pobiera Gradle 8.11.1 oraz zależności z oficjalnych repozytoriów.

```sh
./gradlew :domain:test :sync:test :network:test :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
```

W Windows użyj `gradlew.bat`. Druga komenda wymaga uruchomionego emulatora lub urządzenia z ADB. GitHub Actions buduje debug APK, wykonuje testy i dodaje APK do artefaktu `HomeBudget-debug`.

## Instalacja

Po kompilacji otwórz na telefonie plik `app/build/outputs/apk/debug/app-debug.apk` lub użyj ADB po włączeniu debugowania USB.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Jeśli Android poprosi o zgodę na instalację APK, przyznaj ją aplikacji, za pomocą której otwierasz plik. Aktualizacje wymagają tego samego podpisu. Przed zmianą podpisu wykonaj zaszyfrowaną kopię danych.

### Podpisana wersja release

W Android Studio wybierz **Build → Generate Signed Bundle / APK → APK → app → release**. Utwórz lub wskaż własny magazyn kluczy i przechowuj go wraz z hasłem poza repozytorium. Używaj tego samego klucza do kolejnych aktualizacji. Wersja release jest domyślnie niepodpisana w konfiguracji Gradle. Własne wydanie zweryfikuj narzędziem `apksigner verify --verbose <plik.apk>`.

## Użytkowanie

- Na pulpicie otwórz zarządzanie budżetem, aby ustawić limit miesięczny, portfele, kategorie, domowników, cele i terminy. Wydatki cykliczne księgują się po terminie przez WorkManager na urządzeniu właściciela. Rachunki i subskrypcje księgujesz po potwierdzeniu.
- Paragony można wprowadzać ręcznie, fotografować i importować z galerii. Uzupełnij datę i kwotę, gdy OCR pozostawi je puste. W formularzu da się poprawić każdą pozycję i przypisać kategorię. Kwota paragonu jest rozdzielana między kategorie. Nierozpoznana część trafia do wydatków bez kategorii.
- W statystykach wybierz zakres dat, zestawienie i okres agregacji. Dotknij słupka, aby otworzyć jego szczegóły. Prognoza ekstrapoluje wydatki bieżącego miesiąca do jego końca.
- W ustawieniach można włączyć PIN, silną biometrię, blokadę zrzutów oraz powiadomienia. Załączniki są zdjęciami po kompresji. Przed przywróceniem kopii wykonaj kopię bieżących danych. Import zastępuje budżety na telefonie. Budżety z kopii odzyskują dane jako prywatne.

## Współdzielenie przez Wi-Fi

1. Na telefonie właściciela otwórz **Ustawienia → Nowy budżet → Współdzielony**. Wybierz ten budżet i zostaw aplikację otwartą.
2. W ustawieniach właściciela utwórz kod parowania. Przekaż go bezpośrednio domownikowi. Kod zawiera adres IP i odcisk certyfikatu właściciela. Jest jednorazowy i wygasa po trzech minutach.
3. Na drugim telefonie wybierz **Dołącz do budżetu**, podaj nazwę urządzenia i wklej pełny kod. Możesz wskazać wykryty adres właściciela lub wpisać jego aktualny adres IP.
4. Porównaj odciski certyfikatów na obu ekranach. Na telefonie właściciela zatwierdź urządzenie i wybierz rolę **Użytkownik** lub **Obserwator**. Na drugim telefonie ponownie wybierz **Połącz**.
5. Synchronizacja działa przy otwartym budżecie na urządzeniu właściciela i aktywnej aplikacji na urządzeniu domownika. Możesz ją też uruchomić ręcznie. Sieć gościnna może wymagać wyłączenia funkcji izolacji klientów na routerze, aby urządzenia mogły się połączyć.
6. Dostęp cofniesz na liście zaufanych urządzeń. Dane pobrane wcześniej mogą pozostać na odłączonym telefonie.

## Dokumentacja

- [Architektura i protokół](docs/ARCHITECTURE.md)
- [Model zagrożeń i ograniczenia](SECURITY.md)
- [Licencja MIT](LICENSE)
