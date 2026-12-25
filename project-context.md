# Projektkontextus – Saját Android Dokumentumnézegető

## 1. A projekt célja
Egy **faék egyszerűségű, teljesen reklámmentes, 100%-ban offline**, kizárólag olvasásra (megtekintésre) szolgáló Android-alkalmazás létrehozása saját használatra.

### Alapelvek
- **Csak megtekintés (viewer)**: Semmilyen szerkesztőfelület, formázó eszköztár vagy felesleges menü nem kerül az alkalmazásba. A csak olvasási mód tesztelhető követelmény: cellára vagy szövegre koppintva sem lehet szerkesztésbe lépni, és az alkalmazás nem kér írási jogot az eredeti fájlhoz.
- **Teljes offline működés**: Az alkalmazás nem kér `INTERNET` jogosultságot az `AndroidManifest.xml` fájlban.
- **Helyes, eredetihez közeli megjelenítés**: Az Office-fájloknál (beleértve a régi bináris formátumokat, diagramokat, összevont cellákat, tabulátorvonalakat és diák elrendezését) pontos vizuális megjelenítés szükséges. A PowerPoint-animációk lejátszása nem követelmény.
- **Nyelv és megjelenés**: Kizárólag magyar nyelvű **DokuNéző** felhasználói felület (MTA 12. helyesírási szabályzata szerint), kézi nap/hold témaváltóval (alapértelmezetten világos téma, a rendszerbeállítástól függetlenül, `SharedPreferences`-ben mentve).

---

## 2. Támogatott fájlformátumok
| Kategória | Kiterjesztések | Megjelenítőmotor |
| :--- | :--- | :--- |
| Szöveges dokumentumok | `.doc`, `.docx` | LibreOfficeKit (natív C++ motor + Android megjelenítőréteg) |
| Táblázatok | `.xls`, `.xlsx` | LibreOfficeKit + felső munkalapválasztó chip |
| Prezentációk | `.ppt`, `.pptx` | LibreOfficeKit + lebegő diaváltó (animáció nélkül) |
| PDF-dokumentumok | `.pdf` | Beépített Android `PdfRenderer` API |

---

## 3. Architektúra és stratégiai döntések

### Választott megvalósítási út: „A” út (előre fordított natív motor újrafelhasználása)
- **Indoklás**: A valós tesztfájlokon az OpenDocument Reader súlyos megjelenítési hibákat produkált (hiányzó diagramok, hibás oszlopszélesség, eltűnő felsorolásjelek és tabulátorvonalak, hibás áttetszőség és elcsúszó képek). A LibreOffice Viewer motorja ezzel szemben pontos, az eredetihez közeli megjelenítést adott.
- **Konkrét kiadásjelölt**: F-Droid `26.2.7.3`, ARM64 (`arm64-v8a`), `versionCode 135` (forrástag: `libreoffice-26.2.7.3`, `StrippedUIEditing` buildváltozat).
- **Megközelítés**: A kiválasztott nyílt forráskódú (MPL-2.0) kiadásból **együtt** vesszük át a teljes szükséges Android-modult: a natív `.so` könyvtárakat, a futásidejű erőforrásokat (`assets`), a szükséges `res/` erőforrásokat, manifestbejegyzéseket, buildbeállításokat és a hozzájuk tartozó Java/Bootstrap megjelenítőréteget. Erre épül a saját Kotlin + AppCompat XML felhasználói felület (`SharedPreferences`-alapú előzménytárolással, a LibreOffice-modul témájával való teljes összhang és minimális függőségkészlet érdekében) és a natív `PdfRenderer` modul.
- **Tartalék („B” út)**: Ha az 1. mérföldkő futásidejű próbája során az előre fordított motor beépítése elakad (pl. csomagazonosító-ütközés vagy feloldhatatlan JNI-függőség miatt), WSL2 / Linux környezetben célzott `LibreOffice/core` buildre állunk át. *(Fontos: ha egy megjelenítési hiba magában az F-Droid 26.2.7.3 kiadásban is fennáll, azt a változatlan motor saját fordítása önmagában nem javítja ki.)*

### Célplatform és felhasználói elvárások
- **Minimális Android-verzió**: Android 10 (`minSdk = 29`)
- **Cél- és fordítási SDK**: Android 15 (`compileSdk = 35`, `targetSdk = 35`)
- **CPU-architektúra**: `arm64-v8a` (64 bites modern készülékek; ezzel elkerülhető a felesleges többszörös `.so` méretnövekedés)
- **Kezdőképernyő**: Letisztult **DokuNéző** főoldal – beépített helyi fájlböngészővel (lista- és rácsnézet, *Letöltések* kezdőmappa), tartalék rendszer-fájlválasztóval és formátumszűrős legutóbbi fájlok listával.
- **Rendszerintegráció**: `ACTION_VIEW` intent-szűrők, hogy a fájlkezelőből és más alkalmazásokból a „Megnyitás ezzel” menüponton keresztül közvetlenül nyithatók legyenek a dokumentumok.
- **Telepítés és tesztelés**: Kész APK-fájl átmásolása a telefonra és kézi telepítés. Az 1. mérföldkőben képernyőn megjeleníthető és másolható diagnosztikai hibanapló segíti a kezelhető kivételek (pl. `UnsatisfiedLinkError`) vizsgálatát, a natív összeomlások (pl. `SIGSEGV`) felderítéséhez pedig tartalékként megőrizzük az ADB (`adb logcat`) hibakeresés lehetőségét is.

---

## 4. Fejlesztői környezet (ellenőrzött tények)
- **Operációs rendszer**: Windows (PowerShell 5.1)
- **Munkakönyvtár**: `d:\dev\Android viewers`
- **Java JDK**: Microsoft OpenJDK 17 (`17.0.21.1`) – `C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot\`
- **Android SDK**: `%LOCALAPPDATA%\Android\Sdk`
  - Telepített platform: `android-35`
  - Telepített build-tools: `34.0.0`, `35.0.0`
  - Telepített eszközök: `cmdline-tools`, `platform-tools` (`adb.exe` elérhető)
  - *Megjegyzés*: Az `ANDROID_HOME` környezeti változó jelenleg nincs beállítva, ezért a projekt gyökerében lévő `local.properties` fájlban kötelező megadni az `sdk.dir` útvonalat.
- **Android Studio**: Jelenleg nincs telepítve az alapértelmezett útvonalon; a fordítás parancssori Gradle Wrapperrel (`gradlew.bat`) történik.

---

## 5. Mérföldkövek és aktuális állapot (`1.0.0` kiadás kész)
1. **0. fázis (kész)**: Projektváz, Gradle-konfiguráció és a kiindulási F-Droid `arm64-v8a` LibreOffice Viewer kiadás (`26.2.7.3`) beszerzése, komponenseinek feltérképezése.
2. **1. mérföldkő (kész)**: Minimális, saját `applicationId`-jű APK fordítása és valós telefonon történő tesztelése a referenciafájlokkal (`.doc`, diagramos `.xls`, régi `.ppt`).
3. **2. mérföldkő (kész)**: Natív `PdfRenderer` PDF-megjelenítő és biztonságos dokumentum-útválasztó (`DocumentRouter`) implementálása.
4. **3. mérföldkő (kész)**: Végleges, csak olvasó **DokuNéző** Kotlin + AppCompat XML felület (kezdőképernyő, helyi fájlböngésző, legutóbbi fájlok, kézi témaváltó, Excel felső munkalapválasztó, PowerPoint lebegő diaváltó, „Megnyitás ezzel” intent-kezelés).
5. **4. mérföldkő (kész – `1.0.0`)**: Hibakezelés, gyorsítótár- és renderelési javítások, aláírt Release APK készítése és végleges tesztelés.

---

## 6. Kapcsolódó dokumentumok
- [CHANGELOG.md](CHANGELOG.md) – Verziókövetett változásnapló (`1.0.0`).
- [README.md](README.md) – A projekt rövid leírása, használata és fordítási útmutatója.
- [IMPLEMENTATION_PLAN.md](IMPLEMENTATION_PLAN.md) – Részletes, lépésről lépésre kidolgozott megvalósítási terv.
