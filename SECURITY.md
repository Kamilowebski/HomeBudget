# Bezpieczeństwo

## Model zagrożeń

Sieć Wi-Fi, adres IP, usługi NSD i odebrane dane są niezaufane. Przewidywane są próby podszycia się pod urządzenie, ponowienia starej wiadomości, wysłania nadmiarowych danych, modyfikacji pliku kopii i dostępu do telefonu bez znajomości PIN. Właściciel budżetu ufa osobom posiadającym zatwierdzone urządzenia zgodnie z ich rolą.

## Dane i blokada

- Room działa na SQLCipher z losowym 256-bitowym kluczem bazy. Klucz jest opakowany przez AES-GCM w Android Keystore i przechowywany w katalogu wyłączonym z kopii Androida.
- Zdjęcia i załączniki są dodatkowo szyfrowane przez AES-GCM i powiązane z identyfikatorami rekordu przez dane uwierzytelniane. Aplikacja ogranicza bajty wejściowe i rozdzielczość podczas dekodowania, kompresuje zdjęcia do JPEG i usuwa metadane przy ponownym kodowaniu.
- Opcjonalny PIN ma od 6 do 12 cyfr. Weryfikator wykorzystuje PBKDF2-HMAC-SHA256 z indywidualną solą i 600 tysiącami iteracji. Kolejne nieudane próby powodują zapisywaną blokadę czasową. Blokada interfejsu następuje po dwóch minutach bezczynności, a biometria korzysta z systemowego BiometricPrompt z klasą BIOMETRIC_STRONG. Blokadę zrzutów można włączyć w ustawieniach.
- PIN chroni dostęp przez interfejs. Keystore pozwala aplikacji i jej lokalnym zadaniom odczytać bazę bez podawania PIN. Zrootowany telefon, złośliwy system lub obserwacja odblokowanego urządzenia mogą umożliwić przejęcie danych. Odporność Keystore na fizyczny dostęp zależy od modelu urządzenia.
- Włączono jawne wyłączenie automatycznej kopii Androida i transferu danych aplikacji. Dane finansowe nie są umieszczane w logach aplikacji ani w treści powiadomień. Rozpoznawanie tekstu korzysta z modelu ML Kit w APK. W manifeście usunięto backend i komponenty wysyłki Google DataTransport dołączane przez tę bibliotekę.

## Sieć

- Połączenie wymaga TLS 1.3 z certyfikatami ECDSA generowanymi w Android Keystore. Certyfikaty są sprawdzane pod względem ważności, samopodpisu i oczekiwanego odcisku SHA-256. Klient musi otrzymać odcisk właściciela z autentycznego źródła. Właściciel zatwierdza parowanie i porównuje odcisk klienta. W fazie parowania certyfikat nowego klienta daje wyłącznie dostęp do procesu zatwierdzania.
- Zaproszenie zawiera 144 bity losowości. Wygasa według monotonicznego zegara po trzech minutach. Błędny kod można wprowadzić pięć razy w czasie ważności. Jednorazowe wykorzystanie powoduje utworzenie prośby oczekującej na zgodę. Na sesji TLS dane i tożsamości są chronione przez standardowy protokół. Warstwa danych ignoruje ponowne zastosowanie aktualnej lub starszej wersji rekordu.
- Odbiorca sprawdza rolę i wiąże połączenie z zatwierdzonym urządzeniem, autorem i budżetem. Budżety prywatne są wykluczone z protokołu. Ramki, zdjęcia, liczba rekordów w porcji i głębokość danych JSON mają limity. Wykrycie mDNS nie przyznaje dostępu.
- Właściciel nasłuchuje tylko na lokalnym IP aktywnego interfejsu Wi-Fi. Brak przekierowania portów, UPnP, chmury i kont. Domownicy synchronizują się przez ten sam telefon właściciela.
- Cofnięcie uprawnień blokuje kolejną synchronizację. Nie gwarantuje usunięcia wcześniej pobranych danych, zdjęć, eksportów ani kopii. Zatwierdzony użytkownik może w granicach roli wysłać niepożądane zmiany. Lokalna sieć może zakłócić NSD lub chwilowo zająć połączenie. Właściciel przyjmuje po jednym połączeniu z ograniczonym czasem oczekiwania.
- Obserwator odczytuje budżet w aplikacji i może zachować swoją kopię lokalnych danych. Potwierdzony odbiór kopii zapasowej nie gwarantuje odzyskania dostępu do współdzielenia.

## Eksport

Kopie przenośne korzystają z AES-256-GCM i PBKDF2-HMAC-SHA256 z nową solą i nonce przy każdym eksporcie. Integralność jest sprawdzana przed przywróceniem. Hasło jest wymagane przy imporcie na każdym urządzeniu. CSV i PDF zawierają jawne dane, o czym aplikacja informuje przed zapisaniem pliku. Dostawca plików wybrany w Android Storage Access Framework może synchronizować zapisany plik według swoich ustawień.

Nie przeprowadzono zewnętrznego audytu bezpieczeństwa. Przed wdrożeniem na większą skalę potrzebne są testy z fizycznymi urządzeniami i różnymi implementacjami sieci domowych.
