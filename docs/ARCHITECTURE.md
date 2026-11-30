# Architektura HomeBudget

`app` łączy ekran Compose z `HomeModel` (MVVM), obsługuje systemowy wybór plików i zdjęć, blokadę, powiadomienia i sesję LAN. Moduły `feature-*` zawierają widoki i edytory. Zależności warstwy widoków wskazują na `domain` oraz współdzielony kontroler wyboru z modułu transakcji.

`domain` definiuje encje, obliczenia, OCR parser, wykrywanie podobnych paragonów i analizy. `core` formatuje PLN i konwertuje wartości na grosze. Wszystkie kwoty finansowe są typu `Long`. Do liczenia prognozy używany jest `BigInteger`, a konwersja na ułamek zmiennoprzecinkowy występuje w geometrii wykresów.

`data` zapisuje i obserwuje budżet w Room przez `database`. Rekord ma klucz złożony z UUID budżetu, typu i UUID encji, JSON metadanych, opcjonalny zaszyfrowany BLOB, wersję logiczną i numer sekwencji. Pozycje paragonu są częścią rekordu paragonu. Wydatki paragonu mają deterministyczne UUID, powstają w tej samej transakcji Room i sumują się do kwoty paragonu. Podczas synchronizacji niekompletny zestaw pozycji nie jest uwzględniany w saldzie. Jeżeli dwa urządzenia bez połączenia zapiszą paragony o identycznym NIP-ie, numerze, dacie, godzinie i kwocie, oba pozostają w archiwum. Tylko jeden jest uwzględniany w bilansie, chyba że użytkownik jawnie zatwierdził drugi zapis. Zdjęcia są dekodowane na żądanie. Wersja schematu 2 dodaje indeksy dla pobierania przyrostowego. Room zachowuje schematy JSON i test przejścia z wersji 1.

`security` obsługuje klucze Keystore, szyfrowanie i weryfikację PIN. `network` definiuje TLS, ramki i zaproszenia. `sync` definiuje uprawnienia i porządek wersji. Zapis zdalny korzysta z reguł oraz walidacji w `data`.

## Synchronizacja

Jedno urządzenie pełni rolę właściciela i pośredniczy w wymianie między pozostałymi. Każde urządzenie pracuje na własnej bazie SQLCipher. Właściciel nasłuchuje na prywatnym adresie Wi-Fi na porcie TCP 41963 tylko podczas używania aktywnego budżetu współdzielonego. Reklamuje usługę `_homebudget._tcp.` przez NSD. Kod parowania lub wpisany ręcznie adres pozwalają połączyć się, gdy NSD jest niedostępne.

Po zestawieniu TLS 1.3 dwa urządzenia posiadają certyfikaty tożsamości, a właściciel sprawdza listę zatwierdzonych urządzeń. Przepływ parowania może rozpocząć się z nowym certyfikatem podczas ważności zaproszenia. Zapis następuje po zgodzie właściciela. Użytkownik otrzymuje rolę uprawniającą do pracy z danymi budżetu lub rolę obserwatora. Właściciel samodzielnie edytuje ustawienia budżetu i uprawnienia.

Każde żądanie korzysta z ramki z prefiksem długości i JSON w wersji 1. Klient wysyła zmienione rekordy ze swoim UUID autora i kursorem ostatnio odebranej sekwencji właściciela. Właściciel zatwierdza działanie, scala rekordy w transakcji i odpowiada porcją zmian po podanym kursorze. Sekwencja jest lokalna dla właściciela i niezależna od wersji logicznej. Porządek konfliktów to wersja logiczna, znacznik usunięcia w przypadku remisu, a potem identyfikator autora. Rekord lokalny otrzymuje wersję wyższą od najwyższej zaobserwowanej. Usunięcia są replikowane jako tombstones. Po przerwaniu działa ponowienie z ostatniego kursora. Zmiany można bezpiecznie zastosować drugi raz.

## Formaty i ograniczenia

- Kopia HBK1 zawiera rekordy i załączniki związane z budżetami, z limitem 32 MiB danych przed szyfrowaniem. Odtwarzanie zweryfikowanej kopii jest atomowe dla bazy. Urządzenie odbiorcze zabezpiecza zdjęcia własnym Keystore. PIN, klucze TLS i autoryzacje nie są eksportowane.
- Protokół ogranicza ramkę do 12 MB, załącznik do 1,5 MB, a porcję do 500 rekordów. W dużych budżetach widoki nadal trzymają metadane bieżącego budżetu w pamięci. Indeksy i leniwe widoki ograniczają koszt, ale metadane nie są stronicowane.
- Rozpoznawanie paragonów jest heurystyczne. Typografia, tekst na tle i układ mieszany wpływają na wyniki. Historia cen obejmuje pozycje z rozpoznaną lub wpisaną ceną jednostkową.
- Rachunki i limity wykorzystują WorkManager. System może opóźnić sprawdzenie. Synchronizacja jest aktywna na pierwszym planie i nie uruchamia stale działającej usługi.
